// PEANUTS: the in-game Trainer's engine (engine/peanuts/peanuts_trainer.c) on a Linux PC: the module and heap stand-ins below make a fake game's data
// region and heap; the source is included so its candidates and frozen list can be driven directly. What is checked: exact and range searches, the
// four refinements, the types (u32, f32), a write into data and the refusal of code, the key page and host memory, watching and freezing an address
// (the per-frame write-back and its release), the manual address forms, the rows and the status. Build: make -C engine/host/tests GAME=<id> peanuts-trainer.
#include <stdio.h>
#include <string.h>
#include "../../peanuts/peanuts_trainer.c"

static uint8_t g_main_buf[0x2000];
static uint8_t g_heap_buf[0x20000];
static module_t g_main;
static uint64_t g_heap_base;
static size_t g_heap_len;

module_t *g_mod = &g_main;
int g_nmod = 1;

void dm_guest_heap_range(uint64_t *base, size_t *open_len) { *base = g_heap_base; *open_len = g_heap_len; }
int dm_guest_heap_read(uint64_t addr, void *out, size_t len) {
    if (!g_heap_base || addr < g_heap_base || addr - g_heap_base + len > g_heap_len) return 1;
    memcpy(out, (void *)(uintptr_t)addr, len); return 0;
}
int dm_guest_heap_write(uint64_t addr, const void *src, size_t len) {
    if (!g_heap_base || addr < g_heap_base || addr - g_heap_base + len > g_heap_len) return 1;
    memcpy((void *)(uintptr_t)addr, src, len); return 0;
}
void dm_guest_write_prepare(void *addr, size_t len) { (void)addr; (void)len; }

static int g_fail;
#define CHECK(c, what) do { if (!(c)) { fprintf(stderr, "FAIL: %s (line %d)\n", what, __LINE__); g_fail++; } } while (0)

static uint64_t A(uint64_t off) { return (uint64_t)(uintptr_t)g_main_buf + off; }
static uint64_t H(uint64_t off) { return g_heap_base + off; }
static void put32(uint64_t a, uint32_t v) { memcpy((void *)(uintptr_t)a, &v, 4); }
static uint32_t get32(uint64_t a) { uint32_t v; memcpy(&v, (void *)(uintptr_t)a, 4); return v; }
static void putf(uint64_t a, float v) { memcpy((void *)(uintptr_t)a, &v, 4); }
static float getf(uint64_t a) { float v; memcpy(&v, (void *)(uintptr_t)a, 4); return v; }

static int scan(const char *type, int mode, const char *v1, const char *v2) {
    int run = nxhost_trainer_start(type, mode, v1, v2);
    if (run <= 0) return -1;
    while (nxhost_trainer_step(run) == 0) {}
    return run;
}

static int status_hits(void) {
    char b[512] = {0}; nxhost_trainer_status(b, sizeof b);
    int hits = -1;
    char *p = strchr(b, '\t');
    if (p && (p = strchr(p + 1, '\t')) && (p = strchr(p + 1, '\t'))) hits = atoi(p + 1);
    return hits;
}

static int rows_has(const char *needle) {
    char b[4096] = {0}; nxhost_trainer_rows(0, 50, b, sizeof b);
    return strstr(b, needle) != NULL;
}

static int frozen_has(const char *needle) {
    char b[4096] = {0}; nxhost_trainer_frozen(b, sizeof b);
    return strstr(b, needle) != NULL;
}

int main(void) {
    memset(g_main_buf, 0, sizeof g_main_buf);
    memset(g_heap_buf, 0, sizeof g_heap_buf);
    strcpy(g_main.name, "main");
    g_main.base = g_main_buf;
    g_main.size = sizeof g_main_buf;
    g_main.data_off = 0x200;
    g_main.key_page_off = 0x1800;
    g_main.loaded = 1;
    g_main.nro = 0;
    g_heap_base = (uint64_t)(uintptr_t)g_heap_buf;
    g_heap_len = sizeof g_heap_buf;

    // Exact search: the same value in main's data twice and once in the heap
    put32(A(0x200), 424242);
    put32(A(0x300), 424242);
    put32(H(0x100), 424242);
    put32(A(0x100), 424242);   // main's text: not searched
    CHECK(scan("u32", 0, "424242", "") > 0, "exact scan starts");
    CHECK(status_hits() == 3, "exact scan finds the three data and heap slots, not the text one");
    CHECK(rows_has("main+0x200") && rows_has("heap+0x100"), "rows name the address by its region");
    nxhost_trainer_clear_results();

    // Range search
    put32(A(0x400), 10);
    put32(A(0x404), 20);
    put32(A(0x408), 30);
    CHECK(scan("u32", 1, "15", "25") > 0, "range scan starts");
    CHECK(status_hits() == 1, "range keeps only 20");
    CHECK(rows_has("main+0x404"), "range row is the value between the ends");

    // Changed / unchanged / increased / decreased
    put32(A(0x600), 7);
    CHECK(scan("u32", 0, "7", "") > 0, "refine scan starts");
    put32(A(0x600), 8);
    CHECK(nxhost_trainer_refine(2, "", "") == 1, "changed keeps the one that moved");
    put32(A(0x600), 9);
    nxhost_trainer_refine(3, "", "");   // the value moved again since the changed pass's snapshot
    CHECK(status_hits() == 0, "unchanged after a change leaves none");
    put32(A(0x610), 5);
    CHECK(scan("u32", 0, "5", "") > 0, "increase scan starts");
    put32(A(0x610), 9);
    CHECK(nxhost_trainer_refine(4, "", "") == 1, "increased keeps the one that rose");
    CHECK(nxhost_trainer_refine(5, "", "") == 0, "decreased after a rise leaves none");

    // A write into data and the refusals: main's text, the key page, host memory, an invalid heap address
    put32(A(0x700), 1);
    CHECK(nxhost_trainer_write("main+0x700", "u32", "77") == 0 && get32(A(0x700)) == 77, "write into main's data");
    CHECK(nxhost_trainer_write("main+0x100", "u32", "1") == -1, "main's text is refused");
    CHECK(nxhost_trainer_write("main+0x1900", "u32", "1") == -1, "the key page is refused");
    CHECK(nxhost_trainer_write("heap+0x200", "u32", "88") == 0 && get32(H(0x200)) == 88, "write into the heap");
    CHECK(nxhost_trainer_write("heap+0x40000", "u32", "1") == -1, "an address outside the heap is refused");
    CHECK(nxhost_trainer_write("0x1234", "u32", "1") == -1, "the host's own memory is refused");

    // Watching and freezing
    put32(A(0x800), 100);
    CHECK(nxhost_trainer_add("main+0x800", "u32", "") == 0, "watch an address with its value now");
    CHECK(frozen_has("main+0x800") && frozen_has("0"), "the watched row is off");
    CHECK(nxhost_trainer_freeze("main+0x800", "u32", 1) == 0, "freeze the watched address");
    put32(A(0x800), 200);
    pn_trainer_tick();
    CHECK(get32(A(0x800)) == 100, "the frame writes the frozen value back");
    put32(A(0x800), 300);
    pn_trainer_tick();
    CHECK(get32(A(0x800)) == 100, "and again on the next frame");
    CHECK(nxhost_trainer_add("main+0x800", "u32", "") == 0, "re-adding the watched address updates it");
    put32(A(0x800), 250);
    pn_trainer_tick();
    CHECK(get32(A(0x800)) == 100, "and keeps its freeze");
    CHECK(nxhost_trainer_freeze("main+0x800", "u32", 0) == 0, "unfreeze");
    CHECK(frozen_has("main+0x800"), "an unfrozen address stays watched");
    put32(A(0x800), 400);
    pn_trainer_tick();
    CHECK(get32(A(0x800)) == 400, "an unfrozen value stays the game's");
    CHECK(nxhost_trainer_add("main+0x804", "u32", "55") == 0 && get32(A(0x804)) == 55, "add with a value writes it once");
    CHECK(nxhost_trainer_note("main+0x804", "u32", "health") == 0, "a watched address takes a note");
    CHECK(frozen_has("health"), "the watched rows carry the note");
    CHECK(nxhost_trainer_note("main+0x804", "u32", "") == 0, "and an empty note clears it");
    CHECK(!frozen_has("health"), "the note is gone");
    nxhost_trainer_unfreeze_all();
    CHECK(frozen_has("main+0x800"), "unfreeze all keeps the addresses");

    // Floats: exact with the type's tolerance, then a write
    putf(A(0x900), 12.5f);
    CHECK(scan("f32", 0, "12.5", "") > 0 && status_hits() == 1, "f32 exact search");
    CHECK(nxhost_trainer_write("main+0x900", "f32", "13.5") == 0 && getf(A(0x900)) == 13.5f, "f32 write");

    // Cancel keeps what it found; clear forgets it
    put32(A(0xA00), 987654);
    {
        int run = nxhost_trainer_start("u32", 0, "987654", "");
        CHECK(run > 0, "cancel scan starts");
        CHECK(nxhost_trainer_cancel(run) == 0, "cancel takes the run");
        CHECK(status_hits() == 0, "cancel before a step finds none");
        CHECK(nxhost_trainer_step(run) == 2, "a cancelled run is no longer stepped");
    }
    nxhost_trainer_clear_results();

    // A bad type or value is refused
    CHECK(nxhost_trainer_start("nope", 0, "1", "") == -1, "an unknown type is refused");
    CHECK(nxhost_trainer_start("u8", 0, "256", "") == -1, "a value wider than its type is refused");
    CHECK(nxhost_trainer_start("u32", 1, "20", "10") == -1, "a range the wrong way round is refused");

    if (g_fail) { fprintf(stderr, "%d FAILURES\n", g_fail); return 1; }
    printf("PASS: the trainer's search, refinements, writes, refusals, watched addresses and types\n");
    return 0;
}