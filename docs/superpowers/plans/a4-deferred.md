# Plan A4: deferred items, carried notes and rulings

These were collected from the A4 review ledger when its workspace was deleted.

## Carried to A5
- **VACUUM can overlap an import.** Deleting a dictionary while an import is running starts a VACUUM that the importer's lock doesn't serialize. Run it under the importer mutex, or defer it while the import queue isn't empty.
- **Check real dictionaries on the phone.** Import the user's own duden and Vicon files and note the import time, peak heap and database size. The MDX `Encrypted="2"` path and link resolution have never run on a real file.
- **Smaller items:**
  - The A3 `lintDebug` error `WrongConstant` at `PlaybackService` `SessionResult(RESULT_ERROR_NOT_SUPPORTED)` still fails lint.
  - `cleanupIncomplete` runs asynchronously at startup. An import started in the first milliseconds could be deleted, and the user would wrongly be told it was interrupted.

## Deferred minors
- **Importer:**
  - The Mutex test doesn't prove that imports are serialized.
  - The `\u0000` temporary name.
  - The importer batch isn't capped by size: 500 entries of up to 1 Mi chars each. OOM is now handled gracefully.
  - Truncating an entry at 1 Mi chars can split a surrogate pair or a tag. Also, 1 Mi chars can exceed a 2 MiB CursorWindow when stored as UTF-8.
  - A cancel during the VACUUM after a replace can lose the success message. The data is already committed.
- **StarDict:**
  - Records that point backwards in the file are skipped silently, with no count.
  - No tests cover a dictzip FEXTRA header, a missing `.ifo` or `.dict`, or the forward-only read.
- **CSV:** files with CR-only line endings merge their rows.
- **DSL:**
  - The colour regex is rebuilt for every tag.
  - Optional headword parts such as `abandon(ed)` aren't expanded.
  - A DSL file without a BOM that is UTF-16BE or Windows-1251 isn't detected.
- **Yomitan:** there's no test for the bank-size cap.
- **MDX:**
  - LZO accepts trailing bytes after the end-of-stream marker.
  - Untested LZO paths: a first byte above 17 with t < 4, and the extended M3/M4 lengths.
  - `offsetOrder` handles non-ascending offsets.
  - `MdxLinkTest` lives inside `MdxParserTest.kt`.
  - StyleSheet backtick substitution isn't supported.
  - `afterInsert` runs one query per hop and reports no progress.
- **UI:**
  - The "Group 1 expects" hint also shows on rows that were already prefilled.
  - The Sources loading guard and `rememberSaveable` have no direct tests.
  - The double-tap test depends on timing.
  - Delete is a text button, not an icon.

## Rulings made while the user was away
1. **Milestone 4 split.** A4 is local dictionaries and the Sources tab. A5 is the remaining settings tabs, Forvo and frequency lists. A6 is tracking and colouring. Cost if wrong: the other tabs arrive one milestone later.
2. **Sources order uses ↑/↓ and move buttons instead of drag.** Cost: slightly clunkier reordering.
3. **`.mdd` media is accepted but not imported.** Cost: dictionary audio and images are missing.
4. **Lookups ignore case.** Entries with the same key are combined: each in its own block, joined with `<hr>`. Cost: "Essen" and "essen" are shown together.
5. **The registry reads the installed list on each lookup.** Cost: a few ms per lookup.
6. **DSL output skips the HTML sanitiser.** A review confirmed it only emits escaped text and a fixed tag set. Cost: an injection path if that ever changes.
7. **Yomitan term banks are read in archive order,** with at most two passes over the zip. Cost: duplicate headwords across banks may merge in a different order.
8. **VACUUM runs after every delete or replace** so storage is actually freed. Cost: a few seconds of "Freeing space…".
9. **A file or peeked name matching a not-installed Group name** (ignoring case) is prefilled with that exact Group name. Cost: the dictionary gets the group name instead of its own title. The name is editable.
10. **The delete-time VACUUM/import overlap is parked for A5.** Room has one writer, so VACUUM runs between import batches. Cost: a delete during a large import pauses that import.
