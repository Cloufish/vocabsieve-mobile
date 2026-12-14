# VocabSieve Mobile — Design

Date: 2026-12-12
Status: Revision 2 (2026-12-12), awaiting approval. The user dropped the PC transcriber: transcripts are `.srt` files the user produces with their own tool, and the phone app only reads them. (A Syncthing status check was added, then dropped by the user: the app doesn't talk to Syncthing.)

## 1. Intent

The user learns German mainly by **listening** to audiobooks and podcasts, and reads only occasionally. They already use desktop VocabSieve (v0.12.5) for sentence mining. They want an Android equivalent built around audio: listen to a book, follow a live transcript, tap an unknown word, and send a sentence card to Anki on the same phone.

Their current listening app (Smart AudioBook Player) doesn't let them see or highlight words. That's why this app is also the player.

Their setup today:
- Audiobooks and podcasts are local **.mp3** files, synced to the phone with **Syncthing**.
- They make an **`X.srt` transcript for each `X.mp3` with their own tool** on their PC, and it syncs next to the mp3. **Each subtitle cue is roughly one whole sentence** (user's answer). This project doesn't build any transcription.
- Syncthing runs on the phone too (Syncthing for Android or Syncthing-Fork).
- Anki on the phone is AnkiDroid, reached **directly** through its content provider since 0.9 (§6.7). AnkiConnect (Android or desktop) stays as an option: Google Play Protect removes AnkiConnect Android from phones.
- Their desktop VocabSieve configuration (the main window plus 8 config tabs) is transcribed in §7.1. Those values are the app's defaults.
- The app is distributed as a **personal, sideloaded APK**, not through Google Play *(designer's call)*, so Play policy restrictions don't apply.

## 2. Goals

1. **Player** for local mp3 audiobooks and podcasts in the user's Syncthing folders.
2. **Live transcript from `X.srt`** that scrolls in sync with playback, with the current sentence highlighted and every word tappable.
3. **Mining:** tap a word to see its lemma, dictionary lookups (two groups), frequency and pronunciation. Then add an Anki note with the **full sentence**, the word, definitions, and an **audio clip of that sentence cut from the mp3**.
4. **Anki integration** (AnkiDroid directly, or AnkiConnect) for decks, note types, fields, adding notes, media, and tracking queries.
5. **Status page** in the style of Syncthing that shows live connection health to **AnkiConnect**.
6. **Every setting in the 8 desktop configuration tabs** (General, Sources, Processing, Anki, Network, Tracking, Interface, Misc). The ones that make no sense on a phone are adapted (§7).

## 3. Non-goals (for now)

- The desktop menus **Reader, Import, Track, Analyze and Statistics**. The user explicitly doesn't need them yet. The tracking *settings* are still in scope because they feed word colouring (§6.4).
- **Any transcription:** not on the phone, not in the cloud, and no PC tool. The user makes the `.srt` files themselves. (A PC transcriber was partly built on branch `feat/pc-transcriber` before the user dropped it. It stays unmerged.)
- Word-level highlighting. SRT has only cue-level timing, so the app highlights the current sentence, not the current word.
- Clipboard monitoring, the web reader, and reading ebooks or web pages.
- iOS.
- DRM or streaming sources (Audible, Spotify).

## 4. Anti-goals

These would count as failure even if the app technically works:
- **Broken sentences on cards.** The Sentence field must hold one complete sentence, and the audio clip must match it. A card with half a sentence or a misaligned clip is worse than no card.
- **A player worse than Smart AudioBook Player at basic listening.** Losing your place, no speed control, or playback stopping when the screen locks would make the user go back to their old player.
- **Notes lost silently.** If Anki is unreachable, the note is queued and the Status page says so. It is never dropped.

## 5. Constraints

- **Android 10+ (minSdk 29)**, native **Kotlin + Jetpack Compose** *(builder's call, recorded here)*. Media sessions, a foreground playback service, audio cutting, and file access all need native APIs.
- **Supported AnkiConnect Android actions** (checked in its source, `AnkiAPIRouting.java`): `version`, `deckNames`, `deckNamesAndIds`, `modelNames`, `modelNamesAndIds`, `modelFieldNames`, `findNotes`, `guiBrowse`, `canAddNotes`, `canAddNotesWithErrorDetail`, `addNote`, `updateNoteFields`, `storeMediaFile`, `notesInfo`, `multi`.
  - **Not supported:** `createModel`, `createDeck`, `findCards`, `cardsInfo`. Unknown actions return the plain text `AnkiConnect v.6`, not a JSON error, so the client must handle that.
  - Media is accepted only as `data` (base64) or `url`, not as a `path`. Clips are sent as base64 `data`.
  - `canAddNotesWithErrorDetail` always reports a duplicate, so don't rely on it.
  - `findNotes` queries containing quotes fail unless AnkiDroid uses the new backend.
  - It runs on port 8765 as a foreground service. The user must turn off battery optimisation for AnkiDroid and for AnkiConnect Android, and the Status page should help them do that (§6.5).
- **Files arrive through Syncthing** at a user-chosen folder. Use the Storage Access Framework (a persisted tree URI) for the library root. `.srt` files show up next to the mp3s, possibly later than the mp3.

## 6. Design

### 6.1 Reading `.srt` transcripts

- **Pairing:** for each `X.mp3`, the app looks for `X.srt` in the same folder. The match is case-insensitive on the extension, and the base name must match exactly (umlauts, spaces and brackets included).
- **Parsing** must be tolerant:
  - UTF-8 with or without a BOM. Fall back to Windows-1252 if the file isn't valid UTF-8.
  - CRLF or LF line endings.
  - Cue numbers missing or out of order.
  - `,` or `.` as the millisecond separator.
  - Multi-line cue text, joined with a space.
  - Basic tags (`<i>`, `<b>`, `{\an8}`) stripped.
  - Blank or malformed cues skipped. A file that fails to parse shows "transcript unreadable" and still plays.
- **Each cue is one sentence** (the user's tool produces sentence-level cues). The app uses each cue as one sentence: `start`, `end` and `text`. It doesn't join or re-split cues. If a cue has no sentence-final punctuation *(designer's call)*, the mining sheet shows a small "may be part of a sentence" hint, but the cue is still minable.
- **Stale detection:** a transcript is "stale" when the `.srt` is older than its `.mp3` (by mtime). The library shows the badge, and the transcript still loads.
- **Lemmas** come from the phone's lemmatizer (§7, Lemmatization). For **separable verbs** *(designer's call)*: when the tapped word is a verb form and the sentence also contains a separable particle (`an, auf, aus, ab, bei, ein, fest, fort, her, hin, los, mit, nach, vor, weg, weiter, zu, zurück, zusammen`, and so on), the app first tries looking up `particle + lemma` (e.g. *anfangen*). It falls back to the plain lemma if no dictionary has that headword. Tapping the particle does the same in reverse.
- **"Mine this moment" without a transcript:** cards get the `vs-unverified` tag and a "check the sentence" warning.

### 6.2 Player

- **Library:** the user picks one or more root folders. Each subfolder is a **book**, and the mp3s inside are its chapters, sorted naturally by filename. Podcasts are the same: one folder per show, one file per episode. Each item shows a transcript badge: ready (`.srt` found), missing, or stale.
- **Per-book state:** current file and position (saved every few seconds and on pause), playback speed, bookmarks, and finished/unfinished.
- **Controls:** play/pause, skip back and forward (default 15 s, configurable), previous and next sentence, speed 0.5×–3× with pitch kept, a sleep timer, and **auto-pause after mining** (on by default).
- **Background playback:** a Media3/ExoPlayer service with a media session, so it works with the lock screen, Bluetooth headset buttons, and audio focus. A headset or notification action can **"Mine current sentence"**, which bookmarks the sentence so the user can mine it later in the app.
- **Cover art** comes from embedded ID3 artwork, or `cover.jpg`/`folder.jpg` in the folder.

### 6.3 Transcript view

```
┌─────────────────────────────┐
│ Der Marsianer · Kap. 3   ⚙ ◉│  ◉ = Anki status dot
│ …und dann bemerkte ich, dass│
│ ▌der Sauerstoffgenerator    │  ← current sentence
│ ▌nicht mehr funktionierte.  │
│ Ich hatte vielleicht noch…  │
│  ◀◀15  ◀|  ▶ 1.2×  |▶ 15▶▶  │
└─────────────────────────────┘
```
- It auto-scrolls to keep the current sentence in view. If the user scrolls manually, auto-follow pauses until they tap "follow".
- Tapping a sentence's leading area seeks to it.
- **Tapping a word** opens the mining sheet for that word and sentence, and pauses playback if auto-pause is on.
- **Long-press and drag** selects several adjacent words for phrases or idioms. Separable verbs are handled by the particle lookup (§6.1), so they don't need this. The selection becomes the lookup term, the way desktop "Single word lookups" off allows multi-word lookups.
- Desktop shortcuts map to the phone like this: Ctrl+D (lookup with lemmatization) is a tap. Shift+Ctrl+D (without lemmatization) is a toggle in the mining sheet.
- **Word colouring** from tracking scores (§6.4): unknown, learning and known. Words in the user's known languages that look like cognates use the cognate threshold.
- **No transcript yet:** the player still works, and the view shows "No transcript (X.srt not found)" plus a manual "Mine this moment" option. That option records a clip of the last N seconds with an empty sentence for the user to type.

### 6.4 Mining sheet and note creation

This is the phone version of the desktop main window:
- **Sentence** field. It's editable and pre-filled with the whole sentence. The word is bolded if "Bold selected word" is on, and the first letter is capitalised if the Misc option is on.
- **Word** field (the lemma, editable) and a **Word frequency** display (stars or a number, per the Interface setting).
- **Definition 1** and **Definition 2** panels. Each shows its dictionary group's results with `<` / `>` to page between sources (`n/N`). They're editable if "Allow directly editing definition fields" is on. Display mode and postprocessing come from the per-dictionary Processing settings.
- **Audio:** a sentence clip preview with play and ±0.5 s trim handles. There's also a pronunciation row from the enabled pronunciation sources (Forvo).
- **Image:** none. Notes carry no pictures; the user dropped this in 0.9. The `Image` field of the default note type stays empty.
- **Tags** field, pre-filled with the default tags. The book title is appended as a tag *(builder's call)*.
- Buttons: **Add note**, **View last note** (opens it in AnkiDroid via `guiBrowse`), and a clear (🗑) button.

**Audio clip:** cut from the mp3 using the sentence's `[start, end]` timestamps, plus configurable padding (default 0.25 s each side). Cutting on mp3 frame boundaries without re-encoding is acceptable. It's saved as mp3 and sent as base64 `data` in `addNote`'s `audio` array, with the configured Sentence-audio field. **This needs a new setting, "Field name for Sentence audio"**, because the desktop has no such field. If no field is mapped, the clip is appended to the Sentence field as `[sound:…]` *(builder's call)*.

**Note creation:**
- Fields are mapped per the Anki tab.
- Duplicate check via `canAddNotes`. A duplicate gets a warning but can still be added.
- If AnkiConnect is unreachable, the note and its media go into a **persistent local outbox**, which is retried automatically when the Status page sees AnkiConnect come back.
- Every note is also stored in a local database, because the desktop's "If disabled, notes are only stored in a local database" behaviour is kept. The "Enable sending notes to Anki" toggle controls whether notes are sent.

**Word tracking (feeds colouring):** a local word-score table with the desktop scoring model.
- `seen` points come from sentences played past.
- `lookup` points are capped at 1 per day.
- Mature and young Anki target-word and context points come from `findNotes` with the user's queries (`prop:ivl>=14`, `prop:ivl<14 is:review`) followed by `notesInfo`. The configured "Match Fields" decide which field holds the word and which holds the context.
- These are refreshed according to "Known data lifetime".
- A word is "known" at ≥ the known threshold (≥ the cognate threshold for cognates). This is only colouring. There's no Track/Analyze/Statistics UI.
- In the default "Anki cards" mode (changed in 0.9.1): mature is normal text, young **or new** is amber, and only words in no Anki note are blue. New means matched by the third query (`deck:*`) and by neither of the others. It gives no score points, but in Score mode it makes a word "learning". A note sent from the app counts at once, without waiting for the next refresh.

### 6.5 Status page

A dedicated screen, styled after Syncthing's: a list of cards with coloured state dots, and a persistent status dot in the app bar.

- **AnkiConnect:** Connected / Unreachable / Error. It shows the API URL, API version, round-trip latency, and the time it was last seen. It polls `version` every 5 s while the app is in the foreground, and every 60 s or not at all in the background *(builder's call)*. It shows a history line of the last ~30 minutes of checks, so dropouts are visible.
- **Anki configuration check:**
  - the deck exists, from `deckNames`
  - the note type exists, from `modelNames`
  - every mapped field exists, from `modelFieldNames`
  - Each failure shows exactly what's wrong.
- **Outbox:** the number of queued notes, the last error, and a "Retry now" button.
- **Last note added:** the time, the word, and a link to it in AnkiDroid.
- **Tracking data:** the matched mature and young note counts and when they were last refreshed.
- **Transcripts:** how many library mp3s have an `.srt`, how many are missing one, and how many are stale.
- **Fix-it helpers:** a button that opens AnkiConnect Android, a battery-optimisation shortcut for this app and for AnkiConnect Android, and a short checklist when unreachable ("Is the AnkiConnect Android service started?").

### 6.6 "Use default note type" button

AnkiConnect Android can't `createModel`. So this button creates `vocabsieve-notes` through **AnkiDroid's own API** (`com.ichi2.anki.api.AddContentApi`, permission `com.ichi2.anki.permission.READ_WRITE_DATABASE`). It has the fields Sentence, Word, Definition, Definition#2, Pronunciation, Image and Sentence audio, plus a sensible card template. The deck is created the same way if it's missing. Until 0.8 adding notes, queries and media went through AnkiConnect Android; see §6.7 for what replaced it.

### 6.7 Connection to Anki (0.9)

Settings → Anki → Connection: **AnkiDroid** (default) or **AnkiConnect** (with its URL). Both sit behind `AnkiClient`; `SwitchingAnkiClient` picks one per call, and work of several steps (an outbox drain, a word-colour refresh) keeps one client with `pinned()`. An install that never chose keeps AnkiConnect only if its URL is another computer.

`AnkiDroidClient` uses AnkiDroid's content provider (permission `com.ichi2.anki.permission.READ_WRITE_DATABASE`), checked against AnkiDroid 2.25.3:
- No service and no battery setting: Android starts AnkiDroid when it is asked, also after a force-stop.
- **A null cursor means "no match" or "AnkiDroid failed"** (errors that can't be parcelled are swallowed). `findNotes` therefore probes the collection before it reports "nothing found"; an empty answer would erase the word colours.
- New cards land in the note type's default deck and are then moved. Once the note is inserted it counts as added: a failed move is tried again and then only logged, because an error would make the outbox add the note a second time. Filtered decks are refused before anything is added.
- Reads give up after 30 s (`version` after 10 s), and while AnkiDroid is still busy with such a call, new ones fail at once. Adding a note has no limit, since it could still succeed after we gave up.
- A note that stops AnkiDroid each time is marked failed after 5 tries, so it doesn't block the queue.
- A note whose first field starts with the same text and goes on with audio or a picture counts as a duplicate, although Anki's checksum differs.
- Media goes through a FileProvider with a one-file grant. AnkiDroid adds a random suffix to the name and derives the extension from the type (`.ogg` becomes `.oga`), so the returned name goes into the field.
- The card browser opens through `anki://x-callback-url/browser?search=`; it keeps the deck last used in the browser, which the link can't change.
- Missing app, missing access and an unopened collection are told apart (`AnkiProblem`), each with its own button on the Status page. Notes wait in the outbox meanwhile.

## 7. Settings (all desktop tabs, adapted for mobile)

Defaults are the user's current desktop values.

| Tab | Setting | Mobile behaviour |
|---|---|---|
| General | Target language (German) | Drives the lemmatizer, frequency list and Forvo language |
| | Bold selected word ✔ | As desktop |
| | Forvo audio format (ogg) | As desktop, with the "mp3 for iOS" hint |
| | Frequency list (disabled) | Bundled or imported frequency lists |
| | Lemmatize before looking up frequency ✔ | As desktop |
| | Google translate: To (English) | As desktop |
| | Web lookup preset (English Wiktionary) + Custom URL pattern (`@@@@` = word) | Opens in an in-app browser tab from the mining sheet |
| | Manage local resources… | Import, list and delete dictionaries, frequency lists, and local audio. **All dictionary formats desktop VocabSieve accepts are required** (the user's answer was "all kinds"): StarDict (`.ifo/.idx/.dict[.dz]`, `.syn`), MDict (`.mdx` + `.mdd` media), Lingvo DSL (`.dsl` / `.dsl.dz`), simple JSON (headword→definition), and CSV/TSV. Yomitan `.zip` is an addition beyond desktop. Imported dictionaries are indexed into a local database on import *(builder's call)*, so lookups don't re-parse files. Suggested order within milestone 4 *(designer's call)*: StarDict and JSON, then DSL and CSV, then MDX/MDD (the heaviest), then Yomitan. A Migaku `conjugations.json` (per language, 0.9.2) adds suffix rules: when no imported dictionary of a group knows the word, the possible base forms are looked up in the imported ones. The rules guess wrongly too often ("ab" → "eben") to be used for word colours or as lemmas. |
| Sources | Dictionary Group 1 / Group 2 (enable toggle) | Drag to reorder between groups. Available: Wiktionary (English), Google Translate, and imported local dictionaries |
| | Lemmatization policy for pronunciation | As desktop |
| | Enabled / available pronunciation sources | Forvo (plus local audio if imported) |
| Processing | Edit word preprocessing rules | As desktop |
| | Per-dictionary: lemmatization policy, display mode, skip top N lines, collapse newlines | As desktop |
| | Attempt to clean up HTML | Shown and marked "not implemented", as on desktop |
| Anki | Enable sending notes to Anki ✔ | As desktop, plus the local DB (§6.4) |
| | AnkiConnect API (`http://127.0.0.1:8765`) | As desktop |
| | Deck name, Default tags, Note type | Dropdowns filled from AnkiConnect |
| | Use default note type button | Via the AnkiDroid API (§6.6) |
| | Field mapping: Sentence, Word, Definition, Definition#2, Pronunciation | As desktop, from `modelFieldNames` |
| | **New:** Field name for Sentence audio | Needed for clips |
| Network | Check for updates | Checks GitHub releases *(builder's call on the source)* |
| | Web reader enable, host, port | **Dropped.** There's no web reader on the phone |
| | Google Translate API (`https://lingva.lunar.icu`) | As desktop (Lingva instance) |
| Tracking | Mature and young queries, plus Preview (match counts) | As desktop. "Preview in Anki Browser" uses `guiBrowse` |
| | Match Fields | As desktop |
| | Known languages, data lifetime, thresholds, all scores | As desktop. Used for colouring |
| Interface | Theme (auto) | auto / light / dark / system (Material You) |
| | Minimum window width | **Dropped** |
| | Accent color | As desktop |
| | Allow directly editing definition fields ✔ | As desktop |
| | Frequency display mode (Stars) | As desktop |
| | Text scale | As desktop, applies to the transcript and the mining sheet |
| Misc | Capitalize first letter of sentence | As desktop |
| | Image format, Image quality | **Dropped** in 0.9: no pictures on notes |
| | Reset settings / Delete all user data | As desktop, with confirmation |
| **New: Player** | Library folders, skip interval, auto-pause on mining, clip padding, default speed | Mobile-only |

**Deck per book** *(designer's call)*: the desktop deck name is book-specific (`…::Books::Der Marsianer`). So the Anki tab keeps a global deck, and each book can override it from its book menu. The app suggests `…::Books::<folder name>`, which falls back to the global deck if the suggested deck doesn't exist.

### 7.1 The user's current desktop values (from screenshots)

- **General:**
  - Target language German, Bold selected word ✔, Forvo format ogg.
  - Frequency list `<disabled>`, Lemmatize before frequency ✔.
  - Google translate To English, Web lookup preset English Wiktionary, custom URL pattern `https://en.wiktionary.org/wiki/@@@@#German`.
- **Sources:**
  - Dictionary Group 1, in order: `duden`, `Vicon_Ger_to_Eng_Dictionary`, `Duden German Dictionary`, `German - English`.
  - Dictionary Group 2 enabled: `Google Translate`.
  - Available sources also include `Wiktionary (English)`.
  - Pronunciation: lemmatization policy "Lemma first, then original". Enabled sources: none. Available: Forvo.
- **Processing:** for Wiktionary (English): lemmatization "Lemma first, then original", display mode Markdown-HTML, skip top 0 lines, collapse newlines 0, clean-up HTML off. The per-dictionary settings for the other dictionaries and the word preprocessing rules aren't visible; use the same defaults.
- **Anki:**
  - Enabled ✔, API `http://127.0.0.1:8765`.
  - Deck `Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer`, default tags `vocabsieve`, note type `vocabsieve-notes`.
  - Fields: Sentence→`Sentence`, Word→`Word`, Definition→`Definition`, Definition#2→`Definition#2`, Pronunciation→disabled.
- **Network:**
  - Check for updates ✔.
  - The web reader was enabled on desktop at 127.0.0.1:39285; it's dropped on mobile.
  - Google Translate API `https://lingva.lunar.icu`.
- **Tracking:**
  - Mature query `prop:ivl>=14` (6410 notes matched on desktop). Young query `prop:ivl<14 is:review` (837 notes).
  - Match Fields weren't visible: default them to the Word field for the target word and the Sentence field for context.
  - Known languages `en`, known data lifetime 1800 s, known threshold 100, cognate threshold 25.
  - Scores: seen 8, lookup 15 (max 1/day), mature target 70, mature context 30, young target 40, young context 20.
- **Interface:** theme auto, accent default, allow editing definitions ✔, frequency display Stars, text scale at the default midpoint.
- **Misc:** capitalize first letter off.

**Lemmatization** is done on the phone *(builder's call on the method)*. A lemma lookup table per language, such as the simplemma or Wiktionary-derived data, is the expected approach.

## 8. Approaches considered

How the app gets the sentence and the audio:
- **A. Companion to Smart AudioBook Player.** Read the playing file and position via media sessions, then cut the clip from the same mp3. This keeps the user's player but gives no transcript view. **Rejected:** the user needs to see and highlight words, and Smart AudioBook Player can't show that.
- **B. Built-in player (chosen).** Full control of the audio and the transcript. The cost is rebuilding solid player basics (§4).
- **C. Capturing another app's playback.** A recording prompt every session, it depends on the player allowing capture, and the audio is worse. Dropped.

When the text appears:
- **Live transcript (chosen)** or on demand (transcribe only the last ~15 s when mining). The user wants to follow along with their eyes.

Speech-to-text engine:
- On the phone, cloud API, or PC + Syncthing were considered. **Revision 2:** the user makes `.srt` files with their own tool, so the app does no transcription.

## 9. Left to the builder

- Project structure, architecture, DI, and database choice (Room is expected).
- Parser implementation details for each dictionary format (the formats themselves are fixed in §7).
- The lemmatizer's data source.
- The card template for the default note type.
- Visual design within Material 3, keeping desktop concepts recognisable.

## 10. Suggested build order

1. Android project, library, SRT parsing and player with the live transcript.
2. AnkiConnect client and the Status page.
3. Mining sheet with local dictionaries, Lingva and Wiktionary, Forvo, clip cutting, and the outbox.
4. All settings tabs.
5. Tracking-based word colouring.
