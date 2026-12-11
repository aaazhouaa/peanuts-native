// collection_test: one file holding a base, its update and their add-ons (a "collection" XCI), and a meta NCA of it that cannot be read.
// The probe (nx_container_titles_lenient) must find the base and every readable title; the writer's strict nx_container_titles must still refuse the
// file, so a title an import was asked for never goes missing quietly. No game data: the fixture's dumps and made-up keys (nsp_fixture.h).
#define _GNU_SOURCE
#include "nximport.h"
#include "nx_internal.h"
#include "nsp_fixture.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static int fails, checks;
#define CHECK(c, ...) do { checks++; if (!(c)) { fails++; printf("  FAIL "); } else printf("  ok   "); printf(__VA_ARGS__); printf("\n"); fflush(stdout); } while (0)

static const uint64_t TID = 0x0100C0110000E000ull;
static char dir[500];

static uint32_t r32(const uint8_t *p) { uint32_t v; memcpy(&v, p, 4); return v; }
static uint64_t r64(const uint8_t *p) { uint64_t v; memcpy(&v, p, 8); return v; }
static uint8_t *slurp(const char *p, size_t *n) {
    FILE *f = fopen(p, "rb"); if (!f) return NULL;
    fseek(f, 0, SEEK_END); long l = ftell(f); fseek(f, 0, SEEK_SET);
    uint8_t *b = malloc((size_t)l + 1); if (!b || fread(b, 1, (size_t)l, f) != (size_t)l) { free(b); fclose(f); return NULL; }
    fclose(f); *n = (size_t)l; return b;
}

// ---- every file of an NSP's PFS0 or a card's secure HFS0, as entries of one HFS0. The bytes stay in keep[] (the entries point into them)
typedef struct Ents { FxEnt *e; int n, cap; } Ents;
static void add(Ents *o, const char *name, const uint8_t *p, size_t n) {
    if (o->n == o->cap) { o->cap = o->cap ? o->cap * 2 : 16; o->e = realloc(o->e, sizeof *o->e * (size_t)o->cap); if (!o->e) abort(); }
    snprintf(o->e[o->n].name, sizeof o->e[o->n].name, "%s", name); o->e[o->n].p = p; o->e[o->n].n = n; o->n++;
}
static void collect(const char *path, Ents *o, FxBuf *keep, int *nkeep) {
    size_t len; uint8_t *b = slurp(path, &len); if (!b) abort();
    const uint8_t *fs = b; size_t fslen = len;
    if (len > 0x200 && !memcmp(b + 0x100, "HEAD", 4)) {   // a card: the root HFS0's "secure" partition
        uint64_t root = r64(b + 0x130); uint32_t rn = r32(b + root + 4), rss = r32(b + root + 8);
        uint64_t rdata = root + 0x10 + 0x40ull * rn + rss;
        for (uint32_t i = 0; i < rn; i++) {
            const uint8_t *e = b + root + 0x10 + 0x40ull * i;
            if (strcmp((const char *)b + root + 0x10 + 0x40ull * rn + r32(e + 0x10), "secure")) continue;
            fs = b + rdata + r64(e); fslen = (size_t)r64(e + 8); break;
        }
        if (fs == b) abort();
    }
    int hfs = !memcmp(fs, "HFS0", 4), pfs = !memcmp(fs, "PFS0", 4);
    if (!hfs && !pfs) abort();
    size_t es = hfs ? 0x40 : 0x18;
    uint32_t n = r32(fs + 4), ss = r32(fs + 8);
    uint64_t data = 0x10 + es * n + ss;
    if (data > fslen) abort();
    for (uint32_t i = 0; i < n; i++) {
        const uint8_t *e = fs + 0x10 + es * i;
        uint64_t off = r64(e), size = r64(e + 8);
        const char *name = (const char *)fs + 0x10 + es * n + r32(e + 0x10);
        if ((uint64_t)data + off + size > fslen) abort();
        add(o, name, fs + data + off, (size_t)size);
    }
    keep[(*nkeep)++] = (FxBuf){ b, len, len };
}

// A card: the header ("HEAD" @0x100, the root HFS0's offset @0x130) and a root with one "secure" partition
static void card(const char *path, const FxEnt *e, int n) {
    FxBuf file = {0}, secure = {0}; uint8_t ch[0x400] = {0}; FxEnt se;
    fx_fs0(e, n, 1, &secure);
    memcpy(ch + 0x100, "HEAD", 4); fx_w64(ch + 0x130, 0x400); fx_put(&file, ch, sizeof ch);
    strcpy(se.name, "secure"); se.p = secure.p; se.n = secure.n; fx_fs0(&se, 1, 1, &file);
    fx_write(path, file.p, file.n); free(secure.p); free(file.p);
}

int main(void) {
    const char *td = getenv("TMPDIR"); char keys[600], path[700], cmd[700]; FxKeys k; FxGame g; FxAddon d[3];
    snprintf(dir, sizeof dir, "%s/collection_test-XXXXXX", td && *td ? td : "/tmp");
    if (!mkdtemp(dir)) { perror(dir); return 2; }
    snprintf(keys, sizeof keys, "%s/prod.keys", dir); fx_keys_make(&k, keys);
    if (nximport_keys(keys)) { printf("the fixture's keys do not load: %s\n", nximport_last_error()); return 2; }
    fx_game(&k, dir, "collection", TID, 0, 1, &g);
    for (int i = 0; i < 3; i++) { char tag[32]; snprintf(tag, sizeof tag, "dlc-%d", i + 1); fx_addon(&k, dir, tag, TID, i + 1, 1, 3, &d[i]); }

    Ents all = {0}; FxBuf keep[16]; int nkeep = 0;
    collect(g.base, &all, keep, &nkeep); collect(g.upd, &all, keep, &nkeep);
    for (int i = 0; i < 3; i++) collect(d[i].path, &all, keep, &nkeep);

    printf("1 one card holding a base, its update and three add-ons\n");
    snprintf(path, sizeof path, "%s/collection.xci", dir); card(path, all.e, all.n);
    { NxImportInfo *info = calloc((size_t)all.n, sizeof *info); int n = 0;
      CHECK(!nximport_probe(path, info, all.n, &n) && n == 5, "the probe lists all five titles (%d, %s)", n, nximport_last_error());
      int base = 0; for (int i = 0; i < n; i++) base += info[i].kind == 0 && !strcmp(info[i].title_id, "0100c0110000e000");
      CHECK(base == 1, "the base is among them");
      free(info); }

    printf("2 one meta NCA of the card cannot be read\n");
    { Ents bad = {0}; uint8_t *j = fx_bytes(0x500);
      add(&bad, "0123456789abcdef0123456789abcdef.cnmt.nca", j, 0x500);   // too small for an NCA, as a title whose keys are absent does not read
      for (int i = 0; i < all.n; i++) add(&bad, all.e[i].name, all.e[i].p, all.e[i].n);
      snprintf(path, sizeof path, "%s/partial.xci", dir); card(path, bad.e, bad.n);
      { NxImportInfo *info = calloc((size_t)bad.n, sizeof *info); int n = 0;
        CHECK(!nximport_probe(path, info, bad.n, &n) && n == 5, "the probe still lists the five readable titles (%d, %s)", n, nximport_last_error());
        int base = 0; for (int i = 0; i < n; i++) base += info[i].kind == 0 && !strcmp(info[i].title_id, "0100c0110000e000");
        CHECK(base == 1, "the base is among them, though the unreadable meta came first");
        free(info); }
      { NxContainer c; NxTitle *ts = NULL; int n = 0;
        CHECK(!nx_container_open(&c, path) && nx_container_titles(&c, &ts, &n) && n == 0, "the writer's strict read refuses the same card (%s)", nximport_last_error());
        free(ts); nx_container_close(&c); }
      free(bad.e); free(j); }

    for (int i = 0; i < nkeep; i++) free(keep[i].p);
    free(all.e);
    snprintf(cmd, sizeof cmd, "rm -rf '%s'", dir); if (system(cmd)) {}
    printf("%s: %d checks, %d failed\n", fails ? "FAIL" : "PASS", checks, fails);
    return fails != 0;
}
