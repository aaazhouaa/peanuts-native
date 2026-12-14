# The in-game Trainer

The Trainer finds a value in the running game's own memory, narrows the candidates, writes one and keeps addresses frozen. It is opened from the
game menu's **Trainer** row, under **Quick menu**: the game menu slides out, the Trainer page slides in from the left beside the game, as wide as the
menu it came from, and the game keeps running and stays visible. This page is the engine's reference (`dm/peanuts/peanuts_trainer.c`); the page itself is `android/app/src/main/java/dev/nxnative/android/TrainerPanel.java`.

## What it searches

Only the game's writable data:

- `main`'s data and bss, from the loader's `data_off` to `key_page_off` (the host's key page and patch areas are after it and never reached).
- The other loaded, non-NRO modules' data and bss, the same way.
- The opened guest heap (`dm_guest_heap_range`: the span `svcSetHeapSize` has mapped).

It never scans or writes main's text, read-only data, another module's code or key page, the alias region's GPU pools, thread stacks, or the host's own
memory. Code writes remain the cheat engine's job (`peanuts-docs/reference/cheats.md`, `dm/host/hle_cheats.c`).

A search reads a value at every slot aligned to its type (1, 2, 4 or 8 bytes) and compares it, so an unaligned value is not found. The heap is taken as
it is when the search starts: memory the game maps later is found by a new search.

## Types and searches

`u8`, `u16`, `u32`, `u64`, `s8`, `s16`, `s32`, `s64`, `f32`, `f64`. The type chip beside the title opens the list; the common ones come first: u32, s32, f32,
u64 and s64, then f64, u16, s16, u8 and s8. Integer values compare in their own width and order; a float compares with a
relative tolerance (`1e-4` for `f32`, `1e-9` for `f64`, with a small absolute floor), so 12.5 typed by the player finds a 12.500001 stored by the game.

- **First search**: one exact value, typed in the value field.
- **Search again**: after the first search the button reads **Search again** and searches for the value in the **Value after the change** field, over the
  candidates found so far: change the value in the game, type the new value there, and tap the button to keep the addresses that now hold it.
- **Narrow**: the four buttons keep the candidates whose value changed, stayed, increased or decreased since the previous search. Every kept
  candidate stores its current value as the next comparison's reference, as a real trainer does.
- **Clear**, beside Search, forgets the candidates and empties both fields: the next search starts from the first value again.

Limits: at most 200,000 candidates (a first search stops there and says so: narrow the value or refine), and the result list shows the first 50 in
the scroll. The search is stepped from the launcher's worker thread, about 8 MiB a call, so the game and the UI keep running; **Stop** keeps what was found,
**Clear** forgets the candidates and both fields, and closing the page cancels a search still running. The candidates found so far stay for the next opening.

## Writing and freezing

A write is one value of the shown type at a data address. The host writes the heap through `dm_guest_heap_write` (under the map lock, so a concurrent
`SetHeapSize` cannot remove the span under the copy) and a module's data through `dm_guest_write_prepare` and a copy. A write into code, read-only data
or the key page is refused; a heap address the heap has since lost is refused. A written address is also watched (off unless it was already watched),
so it shows on the address table. A frozen address has a lock before it; clicking a row opens one dialog at the screen's left edge, as wide as the
side menu, with its value, its address, its note and its **Freeze** switch at the bottom left. Unfreezing keeps the address and its note in the table;
**Unfreeze all** unfreezes every address and keeps them all there. Notes are kept for this run only, like the addresses themselves.

## The address table

The **Address table** chip at the header's right, or a left swipe on the search page, opens the address table in the same panel: every
address written, frozen or added, with its value and its note; a frozen one has a lock before it. Clicking a row opens the same dialog as a result row
(value, address, note, **Freeze** at the bottom left). **Add address** and **Unfreeze all** are at its top. A right swipe or Back returns to the search
page; Home or a tap beside the panel closes the Trainer. The header reads **Address table** there, and the type and Address table chips are hidden.

The watched list keeps up to 128 addresses. Adding one reads its value now (or writes the value the player gives); its **Freeze** switch turns the write
back on. A frozen address is read and, when the game changed it, written back after every presented frame (`peanuts_tick` calls `pn_trainer_tick`), with
a trylock so a long search step never holds the present thread. A value the game recomputes every frame can show through for a frame; multi-byte writes
are not atomic against a running game, as in any trainer. An address whose heap span has gone is skipped until it is valid again. Unfreezing keeps the
address and its note in the table.

## Addresses

Rows are named by their region (`main+0x…`, `heap+0x…`, `<module>+0x…`). The page's **Add address** and the write dialog take an absolute hex address,
`main+0x…`, `heap+0x…` or `<module>+0x…`; the type comes from the page's type choice (a result's row keeps the type its search used).

## Differences, and what is not here

- No pointer scan or multi-level pointer chains, no scripts, no memory snapshots. A pointer cheat remains the cheat engine's job.
- No code writes: the Trainer is data only; a code patch is a `.txt` cheat or a mod.
- No persistent list: candidates and watched addresses live for this run. Nothing is written to a game file, a save, the SD card or the app's storage.
- No alias-region or stack search in this version: some games keep objects in `MapPhysicalMemory` memory, and those are not found here. `peanuts-docs/reference/memory.md`
  describes that region.
- The value list is the engine's own (200,000 candidates, 128 watched addresses), not Atmosphère's `dmnt:cht` interface.

## Where the code is

- `dm/peanuts/peanuts_trainer.c` / `.h`: the engine and its `nxhost_trainer_*` exports; `dm/peanuts/peanuts.c` calls `pn_trainer_tick` once per shown frame.
- `android/app/src/main/cpp/nxlaunch.c`, `android/app/src/main/java/dev/nxnative/android/Native.java`: JNI.
- `android/app/src/main/java/dev/nxnative/android/TrainerPanel.java`, `TrainerScan.java`: the page and its scan worker.
- `android/app/src/main/java/dev/nxnative/android/InGamePanel.java`: the game menu's row and the keys while the page is up.
- Tests: `dm/host/tests/t_trainer.c` (the engine over fake modules and heap), `dm/tools/tests/test_android_trainer.py` (the wiring).