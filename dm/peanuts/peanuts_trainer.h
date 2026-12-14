// PEANUTS: the in-game Trainer (the game menu's own page, opened from its Trainer row under Quick menu): find a value in the running game's memory, narrow it,
// write it and keep it frozen. The engine reads and writes only the game's own data: main's and the other modules' data and bss, and the opened
// guest heap (dm/host/dm.h: module_t's data_off / key_page_off, dm_guest_heap_range). Code, read-only data and the host's own memory are never
// reached. Every entry point is exported for the launcher (libnxhost.map nxhost_*; android/app/src/main/cpp/nxlaunch.c's Native class).
#pragma once
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// 1 when this build has the trainer (the launcher's Native.trainerAvailable)
__attribute__((visibility("default"))) int nxhost_trainer_available(void);

// "state\tscanned\ttotal\thits\trun\tmessage": state idle, scanning, done, cancelled or error. Returns the length of the whole line.
__attribute__((visibility("default"))) size_t nxhost_trainer_status(char *out, size_t cap);

// A new search: type is u8, u16, u32, u64, s8, s16, s32, s64, f32 or f64; mode 0 = exact (v1), 1 = range (v1..v2). The run id (1..),
// or -1 when the type or a value cannot be read.
__attribute__((visibility("default"))) int nxhost_trainer_start(const char *type, int mode, const char *v1, const char *v2);

// One slice of the running scan: 0 running, 1 done, 2 another run (or none) is the current one. The caller steps on a worker thread.
__attribute__((visibility("default"))) int nxhost_trainer_step(int run);

// Stops run (its candidates so far stay): 0, or -1 when it is not the run scanning now.
__attribute__((visibility("default"))) int nxhost_trainer_cancel(int run);

// Narrows the current candidates. mode 0 exact, 1 range, 2 changed, 3 unchanged, 4 increased, 5 decreased. The candidates left, or -1.
__attribute__((visibility("default"))) int nxhost_trainer_refine(int mode, const char *v1, const char *v2);

// A page of candidates: "0x<addr>\t<main|heap|module>+0x<off>\t<value>\t<frozen 0|1>\t<index>\t<note>", one a line. Returns the whole text's length.
__attribute__((visibility("default"))) size_t nxhost_trainer_rows(int page, int per_page, char *out, size_t cap);

// The watched addresses: "0x<addr>\t<name>\t<type>\t<value>\t<frozen 0|1>\t<note>", one a line. Returns the whole text's length.
__attribute__((visibility("default"))) size_t nxhost_trainer_frozen(char *out, size_t cap);

// Sets or clears a watched address's note (UTF-8, tabs and line breaks become spaces). An address not watched yet is watched now (off). 0 or -1.
__attribute__((visibility("default"))) int nxhost_trainer_note(const char *addr, const char *type, const char *note);

// Writes one value (type: the width it is written with; an address from a row or "<module>+0x<off>"). 0 or -1.
__attribute__((visibility("default"))) int nxhost_trainer_write(const char *addr, const char *type, const char *value);

// Freezes (on 1: the value there now, written after every presented frame) or unfreezes (0: the address and its note stay) a watched address. 0 or -1.
__attribute__((visibility("default"))) int nxhost_trainer_freeze(const char *addr, const char *type, int on);

// Watches an address without freezing it yet; an empty value takes the value there now. Re-adding one updates it. 0 or -1.
__attribute__((visibility("default"))) int nxhost_trainer_add(const char *addr, const char *type, const char *value);

__attribute__((visibility("default"))) void nxhost_trainer_clear_results(void);
__attribute__((visibility("default"))) void nxhost_trainer_unfreeze_all(void);

// Per presented frame (dm/peanuts/peanuts.c peanuts_tick): the frozen addresses written back where the game changed them.
void pn_trainer_tick(void);

#ifdef __cplusplus
}
#endif