# Plan A1 — deferred minors and carried gaps

Collected from the A1 review ledger when its workspace was deleted. Later plans pick these up when they touch the area.

## Carried to A3 (plan gaps found in the final review)
- Long-press multi-word selection in the transcript.
- Headset "mine current sentence" mapping.
- Embedded ID3 cover art as a library cover fallback.
- "Mine this moment" for chapters without a transcript.

## Deferred minors
- SRT: the cp1252 test doesn't pin 1252 vs Latin-1 (use 0x93/0x85); the BOM is stripped after decoding (strip the bytes first); two cues without a blank line merge.
- Tokens: surrogate-pair letters; no 1500 ms boundary test.
- Library: catch(Exception) is too broad and silent; X.srt and X.SRT both present → listing-order dependent; a throwing scanLibrary leaves the spinner up; the settings-screen picker doesn't rescan; `replacing` is not cleared on picker cancel.
- Room: no migration policy yet (schema v1 was edited in place before release; any change from now on needs a real migration).
- Playback: the exported service gives custom commands to any controller; the sleep countdown runs while paused; double save at ENDED; resume loss scales with speed; the end-of-chapter flag carries over when opening another book; a rescan re-emitting a changed Book at STATE_ENDED restarts the book.
- Player UI: the whole PlayerScreen recomposes every 200 ms; the first auto-scroll lands before layout; no VM tests for chapter reload or bookmark text.
