// PEANUTS: the in-game Trainer's engine (peanuts_trainer.h). It searches the game's own writable data: main's and the other loaded modules'
// data and bss (module_t data_off..key_page_off) and the opened guest heap; it never scans or writes code, read-only data, another module's key
// page or the host's own memory. The search is stepped from the launcher's worker thread (a slice per call), so a multi-GB heap never holds the
// present thread or the UI. Frozen addresses are written back once per presented frame (pn_trainer_tick, called by peanuts_tick), only when the
// game changed them. The values and addresses are kept in memory for this run only: nothing is written to a file, a game file or a save.
#include "peanuts_trainer.h"
#include "../host/dm.h"
#include <errno.h>
#include <inttypes.h>
#include <math.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#define TR_MAX_CAND 200000u
#define TR_MAX_FROZEN 128
#define TR_MAX_RANGE 96
#define TR_NOTE_MAX 64
#define TR_CHUNK (1u << 20)
#define TR_STEP_BYTES (8u << 20)

typedef struct { const char *name; unsigned size, kind; } tr_type;   // kind 0 unsigned, 1 signed, 2 f32, 3 f64
static const tr_type g_types[] = {
    {"u8", 1, 0}, {"u16", 2, 0}, {"u32", 4, 0}, {"u64", 8, 0},
    {"s8", 1, 1}, {"s16", 2, 1}, {"s32", 4, 1}, {"s64", 8, 1},
    {"f32", 4, 2}, {"f64", 8, 3},
};
#define TR_NTYPES (int)(sizeof g_types / sizeof g_types[0])

enum { TR_IDLE, TR_SCANNING, TR_DONE, TR_CANCELLED, TR_ERROR };

typedef struct { uint64_t a, b; int kind; module_t *m; } tr_range;   // 0 main, 1 another module, 2 the heap
typedef struct { uint64_t addr, last; } tr_cand;
typedef struct { uint64_t addr; uint8_t type; uint64_t value; uint8_t on; char note[TR_NOTE_MAX]; } tr_frozen;

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static tr_range g_range[TR_MAX_RANGE]; static int g_nrange;
static tr_cand *g_cand; static size_t g_ncand;
static tr_frozen g_frozen[TR_MAX_FROZEN]; static int g_nfrozen;
static int g_state = TR_IDLE, g_run;
static uint64_t g_scanned, g_total;
static const tr_type *g_type;
static int g_mode; static uint64_t g_v1, g_v2;
static int g_ri; static uint64_t g_rawoff;
static char g_msg[160];

static const char *tr_state_name(int s) {
    switch (s) { case TR_SCANNING: return "scanning"; case TR_DONE: return "done"; case TR_CANCELLED: return "cancelled"; case TR_ERROR: return "error"; default: return "idle"; }
}

static const tr_type *tr_type_find(const char *name) {
    if (!name) return NULL;
    for (int i = 0; i < TR_NTYPES; i++) if (!strcasecmp(g_types[i].name, name)) return &g_types[i];
    return NULL;
}
static int tr_type_index(const tr_type *t) { return t ? (int)(t - g_types) : -1; }

static uint64_t tr_mask(const tr_type *t) { return t->size == 8 ? ~0ull : ((1ull << (8 * t->size)) - 1); }
static int64_t tr_signed(const tr_type *t, uint64_t raw) {
    unsigned sh = 64 - 8 * t->size;
    return (int64_t)(raw << sh) >> sh;
}
static float tr_f32(uint64_t raw) { uint32_t u = (uint32_t)raw; float f; memcpy(&f, &u, 4); return f; }
static double tr_f64(uint64_t raw) { double d; memcpy(&d, &raw, 8); return d; }
static int tr_nan(const tr_type *t, uint64_t raw) { return t->kind == 2 ? isnan(tr_f32(raw)) : t->kind == 3 ? isnan(tr_f64(raw)) : 0; }

static int tr_equal(const tr_type *t, uint64_t a, uint64_t b) {
    if (t->kind == 2) { float x = tr_f32(a), y = tr_f32(b); if (isnan(x) || isnan(y)) return a == b;
        float d = fabsf(x - y), tol = fabsf(y) * 1e-4f + 1e-3f; return d <= tol; }
    if (t->kind == 3) { double x = tr_f64(a), y = tr_f64(b); if (isnan(x) || isnan(y)) return a == b;
        double d = fabs(x - y), tol = fabs(y) * 1e-9 + 1e-6; return d <= tol; }
    if (t->kind == 1) return tr_signed(t, a) == tr_signed(t, b);
    return (a & tr_mask(t)) == (b & tr_mask(t));
}

// -1, 0 or 1 as a reads under b (the type's own order: unsigned, signed or float)
static int tr_cmp(const tr_type *t, uint64_t a, uint64_t b) {
    if (t->kind == 2) { float x = tr_f32(a), y = tr_f32(b); if (isnan(x) || isnan(y)) return 0; return x < y ? -1 : x > y ? 1 : 0; }
    if (t->kind == 3) { double x = tr_f64(a), y = tr_f64(b); if (isnan(x) || isnan(y)) return 0; return x < y ? -1 : x > y ? 1 : 0; }
    if (t->kind == 1) { int64_t x = tr_signed(t, a), y = tr_signed(t, b); return x < y ? -1 : x > y ? 1 : 0; }
    uint64_t x = a & tr_mask(t), y = b & tr_mask(t); return x < y ? -1 : x > y ? 1 : 0;
}

static void tr_fmt(const tr_type *t, uint64_t raw, char *out, size_t n) {
    if (t->kind == 2) { snprintf(out, n, "%g", tr_f32(raw)); return; }
    if (t->kind == 3) { snprintf(out, n, "%g", tr_f64(raw)); return; }
    if (t->kind == 1) { snprintf(out, n, "%lld", (long long)tr_signed(t, raw)); return; }
    snprintf(out, n, "%llu", (unsigned long long)(raw & tr_mask(t)));
}

static const char *tr_trim(const char *s, char *buf, size_t n) {
    if (!s) s = "";
    snprintf(buf, n, "%s", s);
    char *p = buf, *e = buf + strlen(buf);
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') p++;
    while (e > p && (e[-1] == ' ' || e[-1] == '\t' || e[-1] == '\r' || e[-1] == '\n')) e--;
    *e = 0;
    return p;
}

static int tr_parse_raw(const tr_type *t, const char *text, uint64_t *raw) {
    char buf[96]; const char *s = tr_trim(text, buf, sizeof buf);
    if (!*s) return -1;
    char *e; errno = 0;
    if (t->kind == 2) {
        float f = strtof(s, &e);
        if (e == s || *e || errno == ERANGE || !isfinite(f)) return -1;
        uint32_t u; memcpy(&u, &f, 4); *raw = u; return 0;
    }
    if (t->kind == 3) {
        double d = strtod(s, &e);
        if (e == s || *e || errno == ERANGE || !isfinite(d)) return -1;
        memcpy(raw, &d, 8); return 0;
    }
    if (t->kind == 1) {
        long long v = strtoll(s, &e, 0);
        if (e == s || *e || errno == ERANGE) return -1;
        if (t->size < 8) {
            long long lo = -(1ll << (8 * t->size - 1)), hi = (1ll << (8 * t->size - 1)) - 1;
            if (v < lo || v > hi) return -1;
        }
        *raw = (uint64_t)v; return 0;
    }
    if (*s == '-') return -1;
    unsigned long long v = strtoull(s, &e, 0);
    if (e == s || *e || errno == ERANGE) return -1;
    if (t->size < 8 && v > tr_mask(t)) return -1;
    *raw = v; return 0;
}

// ---- the regions a value may be in: modules' data and bss, and the opened heap ----

static void tr_ranges(void) {
    g_nrange = 0;
    for (int i = 0; i < g_nmod && g_nrange < TR_MAX_RANGE; i++) {
        module_t *m = &g_mod[i];
        if (!m->loaded || m->nro || !m->base || !m->data_off || m->key_page_off <= m->data_off || m->key_page_off > m->size) continue;
        uint64_t b = (uint64_t)(uintptr_t)m->base;
        g_range[g_nrange++] = (tr_range){b + m->data_off, b + m->key_page_off, strcmp(m->name, "main") ? 1 : 0, m};
    }
    uint64_t hb = 0; size_t hn = 0;
    dm_guest_heap_range(&hb, &hn);
    if (hb && hn && g_nrange < TR_MAX_RANGE) g_range[g_nrange++] = (tr_range){hb, hb + (uint64_t)hn, 2, NULL};
}

static tr_range *tr_find(uint64_t addr, uint64_t len) {
    if (!len || addr + len < addr) return NULL;
    for (int i = 0; i < g_nrange; i++) if (addr >= g_range[i].a && addr + len <= g_range[i].b) return &g_range[i];
    return NULL;
}

static int tr_read(uint64_t addr, unsigned len, uint64_t *out) {
    tr_range *r = tr_find(addr, len);
    if (!r) return -1;
    if (r->kind == 2) return dm_guest_heap_read(addr, out, len) ? -1 : 0;
    uint64_t v = 0; memcpy(&v, (void *)(uintptr_t)addr, len); *out = v; return 0;
}

static int tr_write(uint64_t addr, unsigned len, uint64_t value) {
    tr_range *r = tr_find(addr, len);
    if (!r) return -1;
    if (r->kind == 2) return dm_guest_heap_write(addr, &value, len) ? -1 : 0;
    dm_guest_write_prepare((void *)(uintptr_t)addr, len);
    memcpy((void *)(uintptr_t)addr, &value, len);
    return 0;
}

// "0x<hex>", "<module>+0x<off>" or "heap+0x<off>"
static int tr_parse_addr(const char *text, uint64_t *out) {
    char buf[128]; const char *s = tr_trim(text, buf, 128);
    if (!*s) return -1;
    const char *plus = strchr(s, '+');
    if (plus) {
        char name[32]; size_t n = (size_t)(plus - s);
        if (!n || n >= sizeof name) return -1;
        memcpy(name, s, n); name[n] = 0;
        char *e; errno = 0;
        unsigned long long off = strtoull(plus + 1, &e, 0);
        if (e == plus + 1 || *e || errno == ERANGE) return -1;
        if (!strcasecmp(name, "heap")) {
            uint64_t hb = 0; size_t hn = 0; dm_guest_heap_range(&hb, &hn);
            if (!hb || off >= hn) return -1;
            *out = hb + off; return 0;
        }
        for (int i = 0; i < g_nmod; i++) {
            module_t *m = &g_mod[i];
            if (!m->loaded || m->nro || !m->base || strcasecmp(m->name, name)) continue;
            if (off >= m->size) return -1;
            *out = (uint64_t)(uintptr_t)m->base + off; return 0;
        }
        return -1;
    }
    char *e; errno = 0;
    unsigned long long v = strtoull(s, &e, 0);
    if (e == s || *e || errno == ERANGE) return -1;
    *out = v; return 0;
}

static void tr_name(uint64_t addr, char *out, size_t n) {
    for (int i = 0; i < g_nrange; i++) {
        const tr_range *r = &g_range[i];
        if (addr < r->a || addr >= r->b) continue;
        if (r->kind == 2) { snprintf(out, n, "heap+0x%llx", (unsigned long long)(addr - r->a)); return; }
        snprintf(out, n, "%s+0x%llx", r->m ? r->m->name : "module", (unsigned long long)(addr - (uint64_t)(uintptr_t)r->m->base));
        return;
    }
    snprintf(out, n, "0x%llx", (unsigned long long)addr);
}

static int tr_frozen_index(uint64_t addr) {
    for (int i = 0; i < g_nfrozen; i++) if (g_frozen[i].addr == addr) return i;
    return -1;
}

// A note as a row can carry it: no tab or line break, at most TR_NOTE_MAX-1 bytes of UTF-8
static void tr_note_copy(char *dst, const char *src) {
    size_t n = 0;
    while (src && *src) {
        unsigned char c = (unsigned char)*src;
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
        if (n + len + 1 > TR_NOTE_MAX) break;   // a whole UTF-8 character, never half of one
        for (size_t i = 0; i < len && src[i]; i++) dst[n++] = (src[i] == '\t' || src[i] == '\r' || src[i] == '\n') ? ' ' : src[i];
        src += len;
    }
    dst[n] = 0;
}

static void tr_append(char *out, size_t cap, size_t *len, const char *fmt, ...) {
    va_list ap; va_start(ap, fmt);
    int n;
    if (out && *len < cap) n = vsnprintf(out + *len, cap - *len, fmt, ap);
    else n = vsnprintf(NULL, 0, fmt, ap);
    va_end(ap);
    if (n > 0) *len += (size_t)n;
}

static uint64_t tr_align(uint64_t a, unsigned sz) { return (a + sz - 1) & ~(uint64_t)(sz - 1); }

// ---- the launcher interface ----

__attribute__((visibility("default"))) int nxhost_trainer_available(void) { return 1; }

__attribute__((visibility("default"))) size_t nxhost_trainer_status(char *out, size_t cap) {
    pthread_mutex_lock(&g_mu);
    size_t len = 0;
    tr_append(out, cap, &len, "%s\t%llu\t%llu\t%zu\t%d\t%s\n", tr_state_name(g_state),
              (unsigned long long)g_scanned, (unsigned long long)g_total, g_ncand, g_run, g_msg);
    pthread_mutex_unlock(&g_mu);
    return len;
}

__attribute__((visibility("default"))) int nxhost_trainer_start(const char *type, int mode, const char *v1, const char *v2) {
    const tr_type *t = tr_type_find(type);
    if (!t || (mode != 0 && mode != 1)) return -1;
    uint64_t a = 0, b = 0;
    if (tr_parse_raw(t, v1 ? v1 : "", &a)) return -1;
    if (mode == 1) {
        if (tr_parse_raw(t, v2 ? v2 : "", &b) || tr_cmp(t, a, b) > 0) return -1;
    }
    pthread_mutex_lock(&g_mu);
    if (!g_cand) g_cand = malloc(sizeof *g_cand * TR_MAX_CAND);
    if (!g_cand) {
        g_state = TR_ERROR; snprintf(g_msg, sizeof g_msg, "out of memory");
        pthread_mutex_unlock(&g_mu); return -1;
    }
    g_type = t; g_mode = mode; g_v1 = a; g_v2 = b;
    g_ncand = 0; g_scanned = 0; g_ri = 0; g_rawoff = 0;
    tr_ranges();
    g_total = 0;
    for (int i = 0; i < g_nrange; i++) {
        uint64_t s = tr_align(g_range[i].a, t->size);
        if (s < g_range[i].b && g_range[i].b - s >= t->size) g_total += (g_range[i].b - s) / t->size * t->size;
    }
    g_run++; if (!g_run) g_run = 1;
    if (!g_total) {
        g_state = TR_DONE; snprintf(g_msg, sizeof g_msg, "no game memory to search yet");
    } else {
        g_state = TR_SCANNING; snprintf(g_msg, sizeof g_msg, "searching");
    }
    int run = g_run;
    pthread_mutex_unlock(&g_mu);
    return run;
}

__attribute__((visibility("default"))) int nxhost_trainer_step(int run) {
    pthread_mutex_lock(&g_mu);
    if (run != g_run) { pthread_mutex_unlock(&g_mu); return 2; }
    if (g_state != TR_SCANNING) { int done = g_state == TR_DONE ? 1 : 2; pthread_mutex_unlock(&g_mu); return done; }
    uint8_t *buf = malloc(TR_CHUNK);
    if (!buf) { g_state = TR_ERROR; snprintf(g_msg, sizeof g_msg, "out of memory"); pthread_mutex_unlock(&g_mu); return -1; }
    uint64_t budget = TR_STEP_BYTES;
    const unsigned sz = g_type->size;
    while (budget && g_state == TR_SCANNING && g_ri < g_nrange) {
        tr_range *r = &g_range[g_ri];
        uint64_t a = r->a + g_rawoff;
        uint64_t s = tr_align(a, sz);
        if (s >= r->b) { g_ri++; g_rawoff = 0; continue; }
        uint64_t avail = r->b - s;
        if (avail < sz) { g_ri++; g_rawoff = 0; continue; }   // the last bytes cannot hold a value
        uint64_t len = avail;
        if (len > TR_CHUNK) len = TR_CHUNK;
        if (len > budget) len = budget;
        len &= ~(uint64_t)(sz - 1);
        if (len < sz) break;   // the step's budget is spent: the next call starts here again
        int bad;
        if (r->kind == 2) bad = dm_guest_heap_read(s, buf, (size_t)len) != 0;
        else { memcpy(buf, (void *)(uintptr_t)s, (size_t)len); bad = 0; }
        if (!bad) {
            for (uint64_t o = 0; o + sz <= len; o += sz) {
                uint64_t v = 0; memcpy(&v, buf + o, sz);
                int hit = g_mode == 1 ? (!tr_nan(g_type, v) && tr_cmp(g_type, v, g_v1) >= 0 && tr_cmp(g_type, v, g_v2) <= 0)
                                      : tr_equal(g_type, v, g_v1);
                if (!hit) continue;
                if (g_ncand >= TR_MAX_CAND) {
                    g_state = TR_DONE;
                    snprintf(g_msg, sizeof g_msg, "%zu found (limit: narrow the value)", g_ncand);
                    break;
                }
                g_cand[g_ncand++] = (tr_cand){s + o, v};
            }
        }
        g_rawoff = s - r->a + len;
        g_scanned += len;
        budget = budget > len ? budget - len : 0;
    }
    free(buf);
    if (g_state == TR_SCANNING && g_ri >= g_nrange) {
        g_state = TR_DONE;
        snprintf(g_msg, sizeof g_msg, "%zu found", g_ncand);
    }
    int done = g_state == TR_SCANNING ? 0 : 1;
    pthread_mutex_unlock(&g_mu);
    return done;
}

__attribute__((visibility("default"))) int nxhost_trainer_cancel(int run) {
    pthread_mutex_lock(&g_mu);
    if (run != g_run || g_state != TR_SCANNING) { pthread_mutex_unlock(&g_mu); return -1; }
    g_state = TR_CANCELLED;
    snprintf(g_msg, sizeof g_msg, "stopped: %zu found", g_ncand);
    pthread_mutex_unlock(&g_mu);
    return 0;
}

__attribute__((visibility("default"))) int nxhost_trainer_refine(int mode, const char *v1, const char *v2) {
    if (mode < 0 || mode > 5) return -1;
    pthread_mutex_lock(&g_mu);
    if (g_state == TR_SCANNING) {
        snprintf(g_msg, sizeof g_msg, "stop the search first");
        pthread_mutex_unlock(&g_mu); return -1;
    }
    const tr_type *t = g_type;
    if (!t) { pthread_mutex_unlock(&g_mu); return -1; }
    uint64_t a = 0, b = 0;
    if (mode == 0 || mode == 1) {
        if (tr_parse_raw(t, v1 ? v1 : "", &a)) { snprintf(g_msg, sizeof g_msg, "bad value"); pthread_mutex_unlock(&g_mu); return -1; }
        if (mode == 1 && tr_parse_raw(t, v2 ? v2 : "", &b)) { snprintf(g_msg, sizeof g_msg, "bad range"); pthread_mutex_unlock(&g_mu); return -1; }
        if (mode == 1 && tr_cmp(t, a, b) > 0) { snprintf(g_msg, sizeof g_msg, "range ends are the wrong way round"); pthread_mutex_unlock(&g_mu); return -1; }
    }
    tr_ranges();
    size_t kept = 0;
    for (size_t i = 0; i < g_ncand; i++) {
        uint64_t cur = 0;
        if (tr_read(g_cand[i].addr, t->size, &cur)) continue;
        int keep;
        switch (mode) {
            case 0: keep = tr_equal(t, cur, a); break;
            case 1: keep = !tr_nan(t, cur) && tr_cmp(t, cur, a) >= 0 && tr_cmp(t, cur, b) <= 0; break;
            case 2: keep = cur != g_cand[i].last; break;
            case 3: keep = cur == g_cand[i].last; break;
            case 4: keep = tr_cmp(t, cur, g_cand[i].last) > 0; break;
            default: keep = tr_cmp(t, cur, g_cand[i].last) < 0; break;
        }
        if (!keep) continue;
        g_cand[kept].addr = g_cand[i].addr;
        g_cand[kept].last = cur;
        kept++;
    }
    g_ncand = kept;
    g_state = TR_DONE;
    snprintf(g_msg, sizeof g_msg, "%zu left", kept);
    pthread_mutex_unlock(&g_mu);
    return (int)kept;
}

__attribute__((visibility("default"))) size_t nxhost_trainer_rows(int page, int per_page, char *out, size_t cap) {
    pthread_mutex_lock(&g_mu);
    if (page < 0) page = 0;
    if (per_page < 1) per_page = 10;
    if (per_page > 50) per_page = 50;
    if (out && cap) out[0] = 0;
    tr_ranges();
    size_t len = 0, start = (size_t)page * (size_t)per_page;
    for (size_t i = start; i < g_ncand && i < start + (size_t)per_page; i++) {
        char name[64], value[64];
        uint64_t cur = 0;
        tr_name(g_cand[i].addr, name, sizeof name);
        if (g_type && !tr_read(g_cand[i].addr, g_type->size, &cur)) tr_fmt(g_type, cur, value, sizeof value);
        else snprintf(value, sizeof value, "?");
        int fi = tr_frozen_index(g_cand[i].addr);
        tr_append(out, cap, &len, "0x%llx\t%s\t%s\t%d\t%zu\t%s\n", (unsigned long long)g_cand[i].addr, name, value,
                  fi >= 0 && g_frozen[fi].on ? 1 : 0, i, fi >= 0 ? g_frozen[fi].note : "");
    }
    pthread_mutex_unlock(&g_mu);
    return len;
}

__attribute__((visibility("default"))) size_t nxhost_trainer_frozen(char *out, size_t cap) {
    pthread_mutex_lock(&g_mu);
    if (out && cap) out[0] = 0;
    tr_ranges();
    size_t len = 0;
    for (int i = 0; i < g_nfrozen; i++) {
        char name[64], value[64];
        uint64_t cur = 0;
        tr_name(g_frozen[i].addr, name, sizeof name);
        if (!tr_read(g_frozen[i].addr, g_types[g_frozen[i].type].size, &cur)) tr_fmt(&g_types[g_frozen[i].type], cur, value, sizeof value);
        else snprintf(value, sizeof value, "?");
        tr_append(out, cap, &len, "0x%llx\t%s\t%s\t%s\t%d\t%s\n", (unsigned long long)g_frozen[i].addr, name,
                  g_types[g_frozen[i].type].name, value, g_frozen[i].on ? 1 : 0, g_frozen[i].note);
    }
    pthread_mutex_unlock(&g_mu);
    return len;
}

__attribute__((visibility("default"))) int nxhost_trainer_write(const char *addr_text, const char *type_text, const char *value_text) {
    const tr_type *t = tr_type_find(type_text);
    if (!t) return -1;
    uint64_t addr = 0, value = 0;
    if (tr_parse_addr(addr_text, &addr) || tr_parse_raw(t, value_text, &value)) return -1;
    pthread_mutex_lock(&g_mu);
    tr_ranges();
    int ok = tr_write(addr, t->size, value) == 0;
    if (ok) {
        int fi = tr_frozen_index(addr);
        if (fi >= 0) { g_frozen[fi].type = (uint8_t)tr_type_index(t); g_frozen[fi].value = value; }
    }
    pthread_mutex_unlock(&g_mu);
    return ok ? 0 : -1;
}

__attribute__((visibility("default"))) int nxhost_trainer_freeze(const char *addr_text, const char *type_text, int on) {
    const tr_type *t = tr_type_find(type_text);
    if (!t) return -1;
    uint64_t addr = 0;
    if (tr_parse_addr(addr_text, &addr)) return -1;
    pthread_mutex_lock(&g_mu);
    tr_ranges();
    int fi = tr_frozen_index(addr);
    int ok = 0;
    if (on) {
        uint64_t cur = 0;
        if (tr_read(addr, t->size, &cur)) ok = -1;
        else {
            if (fi < 0) {
                if (g_nfrozen >= TR_MAX_FROZEN) { ok = -1; snprintf(g_msg, sizeof g_msg, "the frozen list is full"); }
                else { fi = g_nfrozen++; memset(&g_frozen[fi], 0, sizeof g_frozen[fi]); }
            }
            if (ok == 0) { tr_frozen *e = &g_frozen[fi]; e->addr = addr; e->type = (uint8_t)tr_type_index(t); e->value = cur; e->on = 1; }
        }
    } else if (fi >= 0) {
        g_frozen[fi].on = 0;   // unfreezing keeps the address and its note on the page
    }
    pthread_mutex_unlock(&g_mu);
    return ok;
}

__attribute__((visibility("default"))) int nxhost_trainer_add(const char *addr_text, const char *type_text, const char *value_text) {
    const tr_type *t = tr_type_find(type_text);
    if (!t) return -1;
    uint64_t addr = 0, value = 0;
    if (tr_parse_addr(addr_text, &addr)) return -1;
    char tmp[96]; const char *v = tr_trim(value_text ? value_text : "", tmp, sizeof tmp);
    int has = *v != 0;
    if (has && tr_parse_raw(t, v, &value)) return -1;
    pthread_mutex_lock(&g_mu);
    tr_ranges();
    int ok = 0;
    if (!tr_find(addr, t->size)) ok = -1;
    else if (has && tr_write(addr, t->size, value)) ok = -1;
    if (ok == 0) {
        if (!has && tr_read(addr, t->size, &value)) ok = -1;
    }
    if (ok == 0) {
        int fi = tr_frozen_index(addr);
        int was_on = fi >= 0 ? g_frozen[fi].on : 0;
        if (fi < 0) {
            if (g_nfrozen >= TR_MAX_FROZEN) { ok = -1; snprintf(g_msg, sizeof g_msg, "the frozen list is full"); }
            else { fi = g_nfrozen++; memset(&g_frozen[fi], 0, sizeof g_frozen[fi]); }
        }
        if (ok == 0) { tr_frozen *e = &g_frozen[fi]; e->addr = addr; e->type = (uint8_t)tr_type_index(t); e->value = value; e->on = (uint8_t)was_on; }
    }
    pthread_mutex_unlock(&g_mu);
    return ok;
}

__attribute__((visibility("default"))) int nxhost_trainer_note(const char *addr_text, const char *type_text, const char *note) {
    const tr_type *t = tr_type_find(type_text);
    if (!t) return -1;
    uint64_t addr = 0;
    if (tr_parse_addr(addr_text, &addr)) return -1;
    pthread_mutex_lock(&g_mu);
    tr_ranges();
    int fi = tr_frozen_index(addr);
    int ok = 0;
    if (fi < 0) {
        uint64_t cur = 0;
        if (g_nfrozen >= TR_MAX_FROZEN) { ok = -1; snprintf(g_msg, sizeof g_msg, "the frozen list is full"); }
        else if (tr_read(addr, t->size, &cur)) ok = -1;
        else {
            fi = g_nfrozen++;
            memset(&g_frozen[fi], 0, sizeof g_frozen[fi]);
            g_frozen[fi].addr = addr; g_frozen[fi].type = (uint8_t)tr_type_index(t); g_frozen[fi].value = cur; g_frozen[fi].on = 0;
        }
    }
    if (ok == 0) { g_frozen[fi].type = (uint8_t)tr_type_index(t); tr_note_copy(g_frozen[fi].note, note); }
    pthread_mutex_unlock(&g_mu);
    return ok;
}

__attribute__((visibility("default"))) void nxhost_trainer_clear_results(void) {
    pthread_mutex_lock(&g_mu);
    g_ncand = 0; g_scanned = 0; g_total = 0; g_state = TR_IDLE; g_msg[0] = 0;
    pthread_mutex_unlock(&g_mu);
}

__attribute__((visibility("default"))) void nxhost_trainer_unfreeze_all(void) {
    pthread_mutex_lock(&g_mu);
    for (int i = 0; i < g_nfrozen; i++) g_frozen[i].on = 0;   // the addresses stay on the page
    pthread_mutex_unlock(&g_mu);
}

// Every presented frame: a frozen address the game changed is written back. Data only; a stale heap address (the heap shrank) is skipped.
void pn_trainer_tick(void) {
    if (pthread_mutex_trylock(&g_mu)) return;
    if (!g_nfrozen) { pthread_mutex_unlock(&g_mu); return; }
    tr_ranges();
    for (int i = 0; i < g_nfrozen; i++) {
        tr_frozen *e = &g_frozen[i];
        if (!e->on) continue;
        const tr_type *t = &g_types[e->type];
        uint64_t cur = 0;
        if (tr_read(e->addr, t->size, &cur)) continue;
        if (cur != e->value) tr_write(e->addr, t->size, e->value);
    }
    pthread_mutex_unlock(&g_mu);
}