# Plan A3: deferred minors, carried notes and rulings

These notes are collected from the A3 review ledger, taken just before its workspace was deleted.

## Carried to A4
- Local dictionary import, frequency lists and Forvo. All formats are in scope: StarDict, JSON, DSL, CSV, MDX/MDD and Yomitan. They live in the Sources / "Manage local resources" settings. Until then, Definition 1 falls back to Wiktionary and shows a notice.
- The Lingva URL becomes editable in settings. The default instance, lingva.lunar.icu, refused connections when A3 was tested.
- A media sweep. It removes:
  - orphaned outbox files, for example when the insert fails or the process dies between markSent and the delete;
  - files left behind by old FAILED rows the user abandons.
- A sparse frame-time index cache per chapter URI. Today every cut or nudge re-reads a long single-file book from its start.
- Free each mining ViewModel when its sheet closes. Today one is kept per opening until the player screen is left.
- The Status config check is not re-run when Anki's note type changes but the URL, deck, type and field settings stay the same. "Re-check" fixes it. Re-check the config on every reconnect.
- A Status-page action to force-send a FAILED "May already be in Anki" row.

## Deferred minors
- **Data:** `NoteStatus.valueOf` throws on an unknown stored value. Only a downgrade can trigger this.
- **Mp3Cutter:**
  - The strict guard doesn't check that the next header matches the version and sample rate.
  - The tail exemption is loose.
  - `ClipResult(0,0,0)` is a sentinel; callers check `bytes == 0`.
  - There are no MPEG-2.5 or ID3v2.4-footer tests.
  - The clip window passes duration `null`, so clamping relies on EOF only.
- **Lemmatizer:**
  - Loading the gzip has a ~16–25 MB heap peak; pre-size the buffer.
  - BuildLemmas has no argument check.
  - There are no quote-character tests.
  - A tapped non-verb ending in -en gets a self-lemma, which harmlessly returns NotFound.
  - `lemmasOf` is called twice per token.
  - The Wiktionary sanitizer is regex-based, so best-effort only.
  - An interjected comma clause no longer yields the particle verb ("Er fängt, wie gesagt, an." gives fangen, not anfangen).
- **Outbox:**
  - FAILED rows are retried on every foreground, which is noisy for permanent errors but idempotent.
  - The LAZY job would stick if `appScope` were cancelled; it never is.
  - The DeckNames comment wrongly says an unreachable result isn't cached.
  - No tests cover the deckNames Unreachable or other-error branches.
- **Mining sheet:**
  - An addNote in the milliseconds before the first recut starts would go without audio.
  - The deck dialog renders nothing until deckNames returns.
  - An empty Group 1 configuration shows "No dictionary configured" instead of the Wiktionary fallback.
  - The deck-save scope and ClipPreview have no automated tests.
  - One test is tied to lookup-call order.
  - Only the tapped word is bolded, not its separated particle.
- **Player:**
  - Available commands aren't refreshed when the headset pref toggles; this is an edge case on the last chapter.
  - The first token of a right-to-left drag is wrong; harmless.
  - The cover fallback and the chapter-by-name lookup are duplicated.
  - The first sheet per book waits on the embedded-cover read.
  - A failed cover write isn't cached as a miss.
  - Nothing tests that openBook sends the book-switch command.
  - `AnkiSettings.enabledNow` may now be unused.

## Rulings made while the user was away
1. Local dictionary import (all formats), frequency lists and Forvo moved to A4. Cost if wrong: Definition 1 uses Wiktionary until A4.
2. The user's Lingva instance stays the default although it refused connections. Cost if wrong: no translations until it's back or the URL is changed.
3. Clip and image files are deleted after a successful send, and the note row is kept. Cost if wrong: a note's audio can't be re-sent later.
4. Lemma data comes from michmech/lemmatization-lists (ODbL), as a ~1.15 MB gzip asset, instead of simplemma, which ships as a Python pickle. Cost if wrong: somewhat lower lemma coverage.
5. If Group 1 is all NotInstalled, the app falls back to Wiktionary (English) and shows a notice.
6. The headset "next" mapping is opt-in and off by default.
7. Translator sources (Lingva) never get separable candidates. The self-lemma fallback uses pronoun adjacency. Cost if wrong: Group 2 translates only the lemma.
8. A retried row is checked with canAddNotes first. A false result marks it FAILED with "May already be in Anki" instead of re-sending. Cost if wrong: a lost-reply note needs a manual check.
9. Deliberate duplicates ("Add anyway") skip that pre-check. A canAddNotes error other than Unreachable fails only that row. Cost if wrong: an intentional duplicate that lost its reply may be added twice.
10. The deck fallback happens at send time. The row keeps the chosen deck; if deckNames is reachable and lacks it, the note goes to the current global deck. Cost: one deckNames call per drain.
11. Messages shown while the mining sheet is open use a snackbar inside the sheet. Close messages use the app's snackbar.
12. A "Bookmarked" toast confirms the headset bookmark. Cost if wrong: a toast the user may find noisy.
13. A separable particle counts only when it is clause-final. With the lemma on, the Word field takes the Group 1 Found headword and falls back to the plain lemma. Cost if wrong: a particle verb whose particle isn't clause-final isn't suggested automatically.
14. A running sleep countdown survives a book switch; only the end-of-chapter flag resets. Cost if wrong: the user cancels the timer manually.
