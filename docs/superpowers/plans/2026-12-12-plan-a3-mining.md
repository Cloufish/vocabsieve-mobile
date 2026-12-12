# Plan A3 — Mining: sheet, lookups, clip cutting, outbox

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tapping a word opens a mining sheet with the lemma, Wiktionary and Google Translate (Lingva) lookups in two dictionary groups, the full sentence, and an audio clip of that sentence cut from the mp3. **Add note** sends it to Anki through AnkiConnect, or queues it in a persistent outbox when Anki is unreachable. The plan also adds multi-word selection, bookmarks you can mine later, "Mine this moment" when there is no transcript, a headset mapping option, and embedded cover art.

**Architecture:**
- **Pure units:**
  - `mining/Mp3Cutter` cuts frames out of a byte stream with no re-encoding.
  - `lang/Lemmatizer` reads a compact asset built from michmech's lemma list.
  - `lang/SeparableVerbs` produces lookup candidates.
  - `dict/*` sources sit behind one `DictionarySource` interface, with `dict/DictionaryLookup` applying groups and the lemma policy.
  - `mining/NoteDraft` → `mining/NoteBuilder` turns a draft into an AnkiConnect `NewNote`.
- **Persistence:** Room v2 adds a `notes` table, which is the local note database and the outbox, plus a per-book deck override.
- **Sending:** `mining/Outbox` sends pending notes on several triggers.
- **UI:** `ui/mining/MiningSheet` replaces A1's `WordTapSheet`.

**Tech Stack:** Kotlin, Compose M3, Room 2.8 (with a migration 1→2), DataStore, Media3 ExoPlayer (clip preview), `MediaMetadataRetriever` (embedded cover), and the A2 `AnkiConnect` client with `kotlinx-serialization-json` (JsonElement only).

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md (§4 anti-goals, §6.1 lemmas and separable verbs, §6.2 headset mine and cover art, §6.3 multi-word and "Mine this moment", §6.4 the whole section, §6.5 Outbox and Last-note cards, §7 deck per book, §7.1 values). Carried items: docs/superpowers/plans/a1-deferred.md "Carried to A3" and docs/superpowers/plans/a2-deferred.md "Carried to A3".

## Global Constraints

- Package `app.vsmobile`. minSdk 29, compileSdk 36. Don't add any library that requires compileSdk 37.
- **The release APK must stay at or below 6.8 MB.** It is uploaded through a connector with a ~7 MB limit. Today it is 4.7 MB. Measure with `assembleRelease` in every task that adds assets.
- **Room:** schema v1 shipped to the user's phone, so v2 needs a real `Migration(1, 2)` with a migration test. Never use destructive fallback. Export the schema to `app/schemas/`.
- **AnkiConnect:** only the actions A2 allowed (`addNote`, `canAddNotes`, `guiBrowse`, `storeMediaFile` and the others). Audio goes as base64 `data` in `addNote`'s `audio` array, and an image goes in its `picture` array. Don't use `canAddNotesWithErrorDetail`.
- **Defaults** (spec §7.1):
  - Bold selected word: on. Capitalize first letter: off.
  - Clip padding: 250 ms each side.
  - Group 1, in order: `duden`, `Vicon_Ger_to_Eng_Dictionary`, `Duden German Dictionary`, `German - English`. These are local dictionaries imported in A4; in A3 they are "not installed". Group 2: `Google Translate`. The available list also includes `Wiktionary (English)`.
  - Lemma policy for dictionaries: "Lemma first, then original".
  - Lingva URL: `https://lingva.lunar.icu`. Target language: German (`de`). Translate to: English (`en`).
  - Wiktionary URL pattern for the web lookup: `https://en.wiktionary.org/wiki/@@@@#German`.
  - Tags: `vocabsieve`, plus the book title as a tag, with spaces replaced by `_`.
- **Anti-goals (spec §4):**
  - The Sentence field is the whole cue text. Never truncate it.
  - The clip covers `[cue.start − padding, cue.end + padding]`, clamped to `[0, chapter duration]`.
  - A note is never dropped silently. If sending fails, it stays in the outbox with its error, and the Status page shows it.
- **Separable particles:** `ab, an, auf, aus, bei, ein, fest, fort, her, hin, los, mit, nach, vor, weg, weiter, zu, zurück, zusammen, heim, hoch, um, dar, durch, über, unter, wieder, empor, entgegen, entlang, voran, voraus, vorbei, vorüber`.
- The lemma data comes from michmech/lemmatization-lists `lemmatization-de.txt` (ODbL 1.0, one `lemma<TAB>token` pair per line). Credit it in `app/src/main/assets/LICENSES-data.txt`.
- **Network calls:**
  - Wiktionary: `https://en.wiktionary.org/api/rest_v1/page/definition/{word}`. Take the JSON top-level key for the target language (`de`), read the entries' `partOfSpeech` and `definitions[].definition`, where the definition is HTML.
  - Lingva: `{lingvaUrl}/api/v1/{source}/{target}/{urlencoded query}`. A response `{"translation": "..."}` is success; `{"error": "..."}` is a failure.
  - Use a 10 s timeout. Send `User-Agent: VocabSieveMobile/0.3`. Never put personal data in requests.
  - A failed source shows `<Source> unavailable: <short reason>` in its panel. It never crashes the sheet.

## Review Focus

1. **The mp3 has an ID3v2 tag, a Xing/Info VBR header frame, or is VBR.** The cutter skips the ID3 tag and the Xing frame, cuts on frame boundaries using each frame's own duration, and produces a file that starts on a frame sync. *(Task 2)*
2. **Anki is unreachable when the user presses Add note, the app is killed, and then Anki comes back.** The note survives in Room. It is sent on the next app start or foreground, or on the `connected` event, exactly once (no duplicate on concurrent triggers). The Status page shows the outbox count. *(Task 5)*
3. **A word that isn't in the lemma table, a capitalised noun, or a word with punctuation like `„Haus“,`.** Lookup normalises the word (strips surrounding punctuation and quotes and tries the lowercase form) and falls back to the original. Each source is tried with the lemma first, then the original. *(Tasks 3–4)*
4. **A separable verb split across the sentence, e.g. "Er fängt morgen an."** Tapping `fängt` yields the candidates `anfangen`, then `fangen`. Tapping `an` yields `anfangen`. *(Task 3)*
5. **A duplicate note, or Anki answers with an API error on `addNote`.** `canAddNotes` false shows `Possible duplicate — add anyway?`. An API error keeps the note in the outbox as FAILED with that error, shown on the Status page with "Retry now". *(Task 5)*

---

### Task 1: Room v2 — notes table, deck override, migration

**Files:**
- Modify: `app/src/main/java/app/vsmobile/data/AppDatabase.kt` (version 2, `MIGRATION_1_2`), `app/src/main/java/app/vsmobile/AppContainer.kt` (`.addMigrations(MIGRATION_1_2)`)
- Create: `app/src/main/java/app/vsmobile/data/NoteEntity.kt`, `app/src/main/java/app/vsmobile/data/NoteDao.kt`, `app/src/main/java/app/vsmobile/data/BookPrefsDao.kt`
- Test: `app/src/test/java/app/vsmobile/data/MigrationTest.kt` (Robolectric + `MigrationTestHelper` or a manual SQLite v1 file opened with v2), `app/src/test/java/app/vsmobile/data/NoteDaoTest.kt`

**Interfaces:**
- Produces:
  - `enum class NoteStatus { PENDING, SENDING, SENT, FAILED, LOCAL_ONLY }`. LOCAL_ONLY means sending to Anki was disabled when the note was added.
  - `@Entity(tableName = "notes") data class NoteEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val createdAt: Long, val bookId: String?, val word: String, val sentence: String, val deck: String, val model: String, val fieldsJson: String, val tagsJson: String, val audioPath: String?, val audioFilename: String?, val audioFieldsJson: String, val imagePath: String?, val imageFilename: String?, val imageFieldsJson: String, val allowDuplicate: Boolean, val status: NoteStatus, val ankiNoteId: Long?, val lastError: String?, val attempts: Int = 0, val updatedAt: Long)`. The `*Json` columns are JSON strings: a map for fields, string lists for the rest. Status is stored as its name via a `TypeConverter`.
  - `@Entity(tableName = "book_prefs") data class BookPrefs(@PrimaryKey val bookId: String, val deckOverride: String?)`.
  - `NoteDao`:
    - `insert(n): Long`
    - `get(id): NoteEntity?`
    - `observeCounts(): Flow<Map<NoteStatus, Int>>` (or a `@Query` returning rows that the DAO maps)
    - `observeLastSent(): Flow<NoteEntity?>`
    - `pendingIds(): List<Long>`, returning PENDING and FAILED ordered by id
    - `claim(id, now): Int`, an `UPDATE … SET status='SENDING' WHERE id=:id AND status IN ('PENDING','FAILED')` that returns the changed-row count
    - `markSent(id, ankiNoteId, now)`, `markFailed(id, error, now)`, `resetSending(now)` (SENDING → PENDING at app start), `observeLatestError(): Flow<String?>`
  - `BookPrefsDao` with `get(bookId)`, `observe(bookId)` and `upsert`.
  - `MIGRATION_1_2` creates both tables with exactly the SQL that Room's exported 2.json expects.

- [ ] **Step 1: Write the failing tests.**
  - `MigrationTest.v1DataSurvives`: create a v1 database with one BookState row `("b", 1, "02 Kapitel", 12345, 1.2f, false, 1)` and one Bookmark. Migrate to v2 with `MIGRATION_1_2` and validate. Both rows are intact, and `notes` and `book_prefs` exist and are empty.
  - `NoteDaoTest`:
    - `insert`, then `get`, round-trips every field.
    - `claim` on a PENDING row returns 1 and a second `claim` returns 0, so concurrent triggers can't double-send.
    - `resetSending` turns SENDING back into PENDING.
    - `pendingIds` excludes SENT and LOCAL_ONLY.
    - The counts flow emits `{PENDING=1, FAILED=1}` after the matching inserts.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Bump the version to 2, export the schema, and register the migration in AppContainer.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS, with `app/schemas/app.vsmobile.data.AppDatabase/2.json` present.
- [ ] **Step 5: Commit** `feat(data): Room v2 with notes outbox and per-book deck override`.

### Task 2: Mp3 sentence-clip cutter

**Files:**
- Create: `app/src/main/java/app/vsmobile/mining/Mp3Cutter.kt`
- Test: `app/src/test/java/app/vsmobile/mining/Mp3CutterTest.kt`

**Interfaces:**
- Produces:
  - `data class Mp3Frame(val offset: Long, val size: Int, val durationUs: Long)`.
  - `fun scanFrames(input: InputStream): List<Mp3Frame>`. It skips an ID3v2 tag (the `ID3` header plus its syncsafe size, plus the footer if the flag is set). It accepts MPEG-1/2/2.5 Layer III headers and computes the frame size from bitrate, sample rate and padding, with a duration of 1152 samples (MPEG-1) or 576 (MPEG-2/2.5) divided by the sample rate. On a bad sync it resyncs by scanning forward byte by byte. It skips the first frame if that frame contains `Xing` or `Info` at the side-information offset, or `VBRI` at offset 36.
  - `fun cutClip(open: () -> InputStream, startMs: Long, endMs: Long, out: OutputStream): ClipResult`. It writes the frames whose time range overlaps `[startMs, endMs]` (the frame start lies before `endMs` and the frame end lies after `startMs`). It writes no ID3 tag and no Xing frame. It returns `data class ClipResult(val actualStartMs: Long, val actualEndMs: Long, val bytes: Long)`. Times accumulate from the frame durations. `open` is called once to scan and once to copy, so the whole file is never held in memory; stream through it.
  - `fun clipWindow(cueStartMs: Long, cueEndMs: Long, paddingMs: Long, durationMs: Long?, trimStartMs: Long = 0, trimEndMs: Long = 0): Pair<Long, Long>`. The window is `[cueStart − padding + trimStart, cueEnd + padding + trimEnd]`, clamped to `[0, duration ?: ∞]`, with start < end guaranteed. Trim values are ± multiples of 500 ms coming from the UI.
- Test fixtures are built in code from synthetic frames. A header `FF FB 90 64` is MPEG-1 L3 at 128 kbps and 44.1 kHz with no padding, giving 417-byte frames of 26.122 ms. A test can also build a Xing first frame and an ID3v2 prefix.

- [ ] **Step 1: Write the failing tests:**
  - `scanCountsFrames`: 100 synthetic frames give 100 frames, each with size 417 and a duration within 1 µs of 26122.
  - `skipsId3v2`: a 10-byte header with syncsafe size 1000, then 1000 junk bytes, then 10 frames. The first frame's offset is 1010.
  - `skipsXingFrame`: frame 0 has `Xing` at offset 36 (MPEG-1 stereo side information is 32 bytes, plus the 4-byte header), followed by 10 normal frames. Result: 10 frames.
  - `resyncsAfterGarbage`: 5 frames, 7 garbage bytes, 5 frames. Result: 10 frames.
  - `cutSelectsOverlappingFrames`: 200 frames (≈5.22 s) cut to `[1000, 2000]` ms. The output length is a multiple of 417. The output starts with `FF FB`. `actualStartMs ≤ 1000`, `actualEndMs ≥ 2000`, and each bound is within 27 ms of the request.
  - `clipWindowClamps`: `clipWindow(100, 900, 250, 1000)` is `(0, 1000)`. `clipWindow(5000, 7000, 250, null, trimStartMs = 500, trimEndMs = -500)` is `(5250, 6750)`.
  - `mpeg2Frame`: a header `FF F3 …` (MPEG-2 L3) at 22.05 kHz gives a duration of 576/22050 s.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement** with buffered streams, reading headers with lookahead.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(mining): frame-accurate mp3 clip cutter`.

### Task 3: German lemmatizer and separable-verb candidates

**Files:**
- Create: `tools/BuildLemmas.java`. This is a single-file Java program run with the JBR: `java tools/BuildLemmas.java <lemmatization-de.txt> app/src/main/assets/lemmas-de.bin`. Commit both the tool and its output. The raw input is downloaded once by the implementer and not committed.
- Create: `app/src/main/assets/lemmas-de.bin`, `app/src/main/assets/LICENSES-data.txt`, `app/src/main/java/app/vsmobile/lang/Lemmatizer.kt`, `app/src/main/java/app/vsmobile/lang/SeparableVerbs.kt`, `app/src/main/java/app/vsmobile/lang/WordNormalize.kt`
- Test: `app/src/test/java/app/vsmobile/lang/LemmatizerTest.kt`, `SeparableVerbsTest.kt`, `WordNormalizeTest.kt`

**Interfaces:**
- Produces:
  - **Asset format** (the implementer may choose another, documented in the tool):
    - The file is gzip-compressed, read with `GZIPInputStream`.
    - It contains `form<TAB>lemma` lines sorted by form, keeping only pairs where `form != lemma`.
    - Forms are lowercase; lemmas keep their case, since nouns are capitalised.
    - A form with several lemmas keeps them all, `|`-separated, in source order.
    - The asset is at most 1.6 MB. Check the APK budget in the Global Constraints.
  - `class Lemmatizer(private val load: () -> InputStream)`:
    - `suspend fun lemmas(word: String): List<String>`. It lazily loads the asset once on `Dispatchers.IO` into a `HashMap<String, Array<String>>` (or a sorted array with binary search, if memory measured on the device JVM is above about 40 MB).
    - It returns the lemmas for the lowercased word. If none are found, it returns an empty list.
    - `fun isLoaded(): Boolean`.
  - `object SeparableVerbs` with `PARTICLES: Set<String>` (the Global Constraints list).
  - `SeparableVerbs.candidates(tapped: String, sentenceTokens: List<String>, lemmasOf: suspend (String) -> List<String>): List<String>`:
    - **Tapped word is a particle:** for each other token whose lemmas include a verb-looking lemma (one ending in `en`, `ern` or `eln`), it adds `particle + lemma`, ordered by token distance.
    - **Otherwise:** for each verb-looking lemma L of the tapped word, and each particle P present in the sentence as a separate token after the tapped word, it adds `P + L` first, then L itself.
    - Duplicates are removed and the order is kept.
  - `fun normalizeWord(raw: String): String` strips leading and trailing characters that aren't letters or digits (quotes `„“”‚‘'"«»`, punctuation, dashes). Hyphens inside the word are kept.
  - `fun lookupForms(word: String, lemmas: List<String>, policy: LemmaPolicy): List<String>`, with `enum class LemmaPolicy { LEMMA_FIRST, ORIGINAL_FIRST, LEMMA_ONLY, ORIGINAL_ONLY }`. LEMMA_FIRST gives lemmas, then the original, then the lowercase original if it differs, deduplicated.

- [ ] **Step 1: Write the failing tests** against the real asset. Robolectric gives asset access, or the test can read the file from `src/main/assets`:
  - `lemmas("läuft")` contains `laufen`. `lemmas("Häuser")` contains `Haus`. `lemmas("ging")` contains `gehen`. `lemmas("xyzzy")` is empty.
  - `normalizeWord("„Haus“,")` is `Haus`. `normalizeWord("z.B.")` is `z.B`. `normalizeWord("E-Mail")` is `E-Mail`.
  - With `lemmasOf = { mapOf("fängt" to listOf("fangen")).getOrDefault(it, emptyList()) }`:
    - `candidates("fängt", ["Er","fängt","morgen","an"], …)` is `["anfangen", "fangen"]`.
    - `candidates("an", ["Er","fängt","morgen","an"], …)` is `["anfangen"]`.
    - `candidates("fängt", ["Er","fängt","an"])` has `anfangen` first.
    - `candidates("geht", ["Er","geht"], { listOf("gehen") })` is `["gehen"]`.
  - `lookupForms("Häuser", ["Haus"], LEMMA_FIRST)` is `["Haus", "Häuser", "häuser"]`.
  - An asset size test asserts the asset is at most 1_700_000 bytes.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Download `https://raw.githubusercontent.com/michmech/lemmatization-lists/master/lemmatization-de.txt` once into the scratch area (not the repo). Build the asset with the tool and write the ODbL credit: "German lemma data: lemmatization-lists by Michal Boleslav Měchura, Open Database License (ODbL) v1.0, https://github.com/michmech/lemmatization-lists".
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleRelease` and report the release APK size. Expected: PASS, with the APK at most 6.8 MB.
- [ ] **Step 5: Commit** `feat(lang): German lemmatizer asset and separable-verb candidates`.

### Task 4: Dictionary sources, groups and mining prefs

**Files:**
- Create: `app/src/main/java/app/vsmobile/dict/DictionarySource.kt`, `dict/WiktionarySource.kt`, `dict/LingvaSource.kt`, `dict/DictionaryLookup.kt`, `dict/HtmlText.kt`, `settings/MiningSettings.kt`
- Modify: `AppContainer.kt`
- Test: `app/src/test/java/app/vsmobile/dict/WiktionarySourceTest.kt`, `LingvaSourceTest.kt`, `DictionaryLookupTest.kt`, `app/src/test/java/app/vsmobile/settings/MiningSettingsTest.kt`

**Interfaces:**
- Consumes: `Transport`-like HTTP. Add `interface HttpGet { suspend fun get(url: String, timeoutMs: Int): HttpResponse }` with `data class HttpResponse(val code: Int, val body: String)`, implemented on `HttpURLConnection`, plus `Lemmatizer`, `lookupForms` and `LemmaPolicy` from Task 3.
- Produces:
  - `data class Definition(val headword: String, val html: String)`.
  - `sealed class LookupResult` with:
    - `Found(source: String, definitions: List<Definition>)`
    - `NotFound(source: String)`
    - `Unavailable(source: String, reason: String)`
    - `NotInstalled(source: String)`, for a local dictionary name that A4 hasn't imported yet
  - `interface DictionarySource { val name: String; suspend fun lookup(term: String): LookupResult }`.
  - `WiktionarySource(http, targetLang = "de")` has name `Wiktionary (English)`:
    - It GETs the REST endpoint with the term URL-encoded (spaces become `_`).
    - On 404 it returns NotFound.
    - On 200 it picks the `de` array. A missing `de` key is NotFound.
    - Each entry becomes `Definition(term, "<i>{partOfSpeech}</i><ol><li>{definition}</li>…</ol>")`, joined, with the definitions' HTML kept.
    - IO and parse errors become Unavailable.
  - `LingvaSource(http, baseUrl: () -> String, from = "de", to = "en")` has name `Google Translate`. It GETs `{base}/api/v1/de/en/{URLEncoder(term).replace("+","%20")}`. `translation` gives `Found(listOf(Definition(term, escapeHtml(translation))))`, `error` gives Unavailable, and IO errors give Unavailable.
  - `fun htmlToPlain(html: String): String`, used for card text when the display mode is plain. It handles tags, entities and `<br>` → `\n`.
  - `class DictionaryLookup(sources: Map<String, DictionarySource>, lemmatizer: Lemmatizer)`:
    - `suspend fun lookupGroup(names: List<String>, word: String, sentenceTokens: List<String>, policy: LemmaPolicy, useLemma: Boolean = true): List<LookupResult>`
    - It returns one result per configured name, in group order. An unknown name gives `NotInstalled`.
    - For each source it tries the candidate terms in order and stops at the first `Found`. The terms are the separable candidates (Task 3), then `lookupForms`. With `useLemma = false` the only term is the normalized original word.
    - Sources in a group run concurrently (`async`).
  - `fun firstFoundIndex(results: List<LookupResult>): Int`, which the sheet's `<`/`>` paging starts from.
  - `data class MiningPrefs`:
    - `group1: List<String> = listOf("duden","Vicon_Ger_to_Eng_Dictionary","Duden German Dictionary","German - English")`, `group2: List<String> = listOf("Google Translate")`, `group2Enabled: Boolean = true`
    - `lemmaPolicy: LemmaPolicy = LEMMA_FIRST`
    - `lingvaUrl: String = "https://lingva.lunar.icu"`
    - `boldWord: Boolean = true`, `capitalizeFirst: Boolean = false`
    - `clipPaddingMs: Int = 250`, `lastNSeconds: Int = 10` (for "Mine this moment")
    - `headsetNextMines: Boolean = false`
    - `webLookupPattern: String = "https://en.wiktionary.org/wiki/@@@@#German"`
    - `allowEditDefinitions: Boolean = true`
    - `imageQuality: Int = -1`
  - `class MiningSettings(dataStore)` exposes `prefs: Flow<MiningPrefs>` and a setter per field. Keys are prefixed `mining_` and lists are stored newline-joined. A4 builds the UI.
  - **Group 1 fallback:** when every Group 1 name is `NotInstalled`, the sheet shows `No Group 1 dictionary installed yet (import local dictionaries in Settings) — showing Wiktionary (English)` and uses `listOf("Wiktionary (English)")`. This ruling applies until A4 adds import.

- [ ] **Step 1: Write the failing tests** with a fake `HttpGet`:
  - Wiktionary: the 200 body fixture (a trimmed real `laufen` response with `de` → Verb → 2 definitions) gives Found with HTML containing `<i>Verb</i>` and `walk`. A 404 gives NotFound. A body with only `en` gives NotFound. An IOException gives `Unavailable` with a non-empty reason. A term containing a space requests `…/definition/zu_Hause`.
  - Lingva: `{"translation":"to run"}` gives Found with the html `to run`. `{"error":"x"}` gives Unavailable. The URL for `zu Hause` is `https://lingva.lunar.icu/api/v1/de/en/zu%20Hause`.
  - DictionaryLookup:
    - A group `["duden","Wiktionary (English)"]` gives `[NotInstalled("duden"), Found(...)]`.
    - With a lemmatizer returning `laufen` for `läuft`, a fake source that finds only `laufen` gives Found, and the fake recorded the terms `["laufen"]`. Lemma-first stops at the first hit.
    - With `useLemma = false`, the recorded terms are `["läuft"]`.
    - `firstFoundIndex([NotInstalled, NotFound, Found])` is 2.
  - MiningSettings: the first emission equals `MiningPrefs()`, and changing group1 round-trips.
  - `htmlToPlain("<i>Verb</i><ol><li>to <a href='x'>walk</a></li></ol>")` contains `Verb` and `to walk`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement** and wire `miningSettings`, `lemmatizer` and `dictionaryLookup` into AppContainer.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(dict): Wiktionary and Lingva sources, dictionary groups, mining prefs`.

### Task 5: Note builder and outbox sender

**Files:**
- Create: `app/src/main/java/app/vsmobile/mining/NoteDraft.kt`, `mining/NoteBuilder.kt`, `mining/Outbox.kt`
- Modify:
  - `status/StatusMonitor.kt`: carried items. `enabled = false` gives a new `Conn.DISABLED` (grey, no polling). The config recheck must use the URL from the prefs change it reacts to, not `apiUrlNow`. Pass it into the client call, or await the cache matching it.
  - `ui/status/StatusDot.kt`, `ui/status/StatusScreen.kt`: the Outbox and Last-note cards, and the DISABLED state `Disabled — notes are kept locally`.
  - `AppContainer.kt`, `VsApp.kt`: outbox triggers.
- Test: `app/src/test/java/app/vsmobile/mining/NoteBuilderTest.kt`, `OutboxTest.kt`, plus updates to StatusMonitorTest and StatusScreenTest

**Interfaces:**
- Consumes: `AnkiConnect.addNote`/`canAddNotes`/`guiBrowse` (A2), `AnkiPrefs`/`FieldMap` (A2), `NoteDao`/`BookPrefsDao` (Task 1), `MiningPrefs` (Task 4), and `StatusMonitor.connected` (A2).
- Produces:
  - `data class NoteDraft(val bookId: String?, val bookTitle: String?, val sentence: String, val word: String, val definition1: String, val definition2: String, val pronunciationHtml: String = "", val clipFile: File?, val imageFile: File?, val tags: List<String>, val unverified: Boolean = false)`.
  - `object NoteBuilder`:
    - `fun formatSentence(sentence: String, selection: String, bold: Boolean, capitalize: Boolean): String`. It bolds the first case-insensitive occurrence of `selection` on word boundaries as `<b>…</b>` and capitalises the first letter if asked. If `selection` isn't found, it leaves the sentence unchanged.
    - `fun bookTag(title: String): String` replaces whitespace runs with `_`.
    - `fun build(draft: NoteDraft, anki: AnkiPrefs, deck: String, audioFilename: String?, imageFilename: String?, audioBase64: String?, imageBase64: String?): NewNote`:
      - It maps fields through `FieldMap`: sentence→sentence, word→word, definition→definition1, definition2→definition2, pronunciation→pronunciationHtml, image→"". It skips empty (disabled) mappings.
      - Audio goes to `MediaAttachment(audioFilename, b64, listOf(fields.sentenceAudio))` when `sentenceAudio` is mapped. Otherwise it goes to the Sentence field: the attachment's fields list is `[fields.sentence]`, which makes AnkiConnect append `[sound:…]`.
      - The image attachment is added only when `fields.image` is mapped.
      - Tags are the draft tags, plus `vs-unverified` if `unverified`.
  - `fun resolveDeck(global: String, override: String?): String` returns `override ?: global`.
  - `fun suggestedBookDeck(global: String, bookFolder: String): String` replaces the last `::` segment of `global` with `bookFolder`. If `global` has no `::`, it returns `"$global::$bookFolder"`.
  - `class Outbox(dao: NoteDao, client: AnkiConnect, files: File /* filesDir/outbox */, clock: () -> Long, scope: CoroutineScope, ankiEnabled: () -> Boolean)`:
    - `suspend fun enqueue(draft, anki, deck, allowDuplicate): Long`:
      - It copies the clip and image into `files/<id>-…` and stores the note row: `PENDING`, or `LOCAL_ONLY` if Anki is disabled.
      - Audio is named `vsm_<createdAt>.mp3` and the image `vsm_<createdAt>.jpg`.
      - It then calls `trySend()`.
    - `suspend fun checkDuplicate(note: NewNote): Boolean?` uses `canAddNotes`. False means a duplicate, and null means unknown or unreachable.
    - `fun trySend()` launches a single-flight drain in `scope`, guarded by a `Mutex`. For each `pendingIds()` row it calls `claim`, builds the `NewNote` (reading the files as base64), and calls `addNote`. Then:
      - Success → `markSent`, and the audio and image files are deleted.
      - `AnkiError.Unreachable` → reset the row to PENDING and stop the drain.
      - `AnkiError.Api`/`Protocol` → `markFailed` with the message and continue.
    - `suspend fun retryNow()` calls `trySend()` and waits for it.
    - Triggers:
      - `StatusMonitor.connected`
      - `VsApp` foreground (ProcessLifecycleOwner `onStart`), plus `dao.resetSending` once at app start
      - after `enqueue`
      - the Status page's "Retry now"
  - `StatusMonitor`: `Conn.DISABLED` when `AnkiPrefs.enabled` is false. Polling stops while disabled and resumes when it is re-enabled.
  - Status page cards:
    - **Outbox:** `N queued · N failed`, the latest error, and a `Retry now` button.
    - **Last note added:** relative time, the word, and an `Open in AnkiDroid` button that calls `guiBrowse("nid:<ankiNoteId>")`. If there is none, it shows `No notes sent yet`.

- [ ] **Step 1: Write the failing tests:**
  - NoteBuilder:
    - `formatSentence("er kommt heute.", "kommt", true, true)` is `Er <b>kommt</b> heute.`
    - `formatSentence("Das Haus, das Häuser hat", "Häuser", true, false)` bolds only `Häuser`.
    - The selection `fängt … an` (multi-word) bolds the exact substring if present.
    - `build`: with the default FieldMap (sentenceAudio "") the audio fields are `["Sentence"]`. With sentenceAudio `"Audio"` they are `["Audio"]`. With image unmapped there is no picture. `unverified` adds the `vs-unverified` tag.
    - `suggestedBookDeck("Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer", "Testbuch")` ends `…::Books::Testbuch`.
  - Outbox (Robolectric in-memory Room, a fake transport and a temp dir):
    - `enqueueSendsWhenReachable`: the row ends SENT, ankiNoteId is set, and the clip file is deleted.
    - `unreachableKeepsPending`: the row stays PENDING and the clip file is kept. After the transport recovers, `retryNow()` gives SENT.
    - `apiErrorMarksFailedAndContinues`: two notes, the first returns an Api error. Result: FAILED with the message, and the second is SENT.
    - `concurrentTriggersSendOnce`: three concurrent `trySend()` calls cause exactly one `addNote` call per note.
    - `disabledStoresLocalOnly`: with `ankiEnabled` false, the row is LOCAL_ONLY and no request is made.
    - `survivesRestart`: a row left SENDING followed by `resetSending` and `trySend` gives SENT.
  - StatusMonitor: with `enabled = false`, the state is DISABLED and no version calls happen over 15 s. Re-enabling resumes polling.
  - StatusScreen: the Outbox card shows `1 queued · 1 failed` and the error text. The Last-note card shows the word.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(mining): note builder and persistent outbox`.

### Task 6: Mining sheet

**Files:**
- Create: `app/src/main/java/app/vsmobile/ui/mining/MiningSheet.kt`, `ui/mining/MiningViewModel.kt`, `ui/mining/ClipPreview.kt`
- Modify: `ui/player/PlayerScreen.kt` and `ui/player/PlayerViewModel.kt` (open MiningSheet instead of WordTapSheet; delete `WordTapSheet.kt`), and the player's book menu (`Deck for this book…`)
- Test: `app/src/test/java/app/vsmobile/ui/mining/MiningViewModelTest.kt`, `MiningSheetTest.kt`

**Interfaces:**
- Consumes: `WordTap` (A1: chapterIndex, cueIndex, cue, tokenIndex, word), `Book`/`Chapter` (A1), `cutClip`/`clipWindow` (Task 2), `DictionaryLookup`/`MiningPrefs` (Task 4), `Outbox`/`NoteBuilder`/`resolveDeck`/`suggestedBookDeck` (Task 5), `BookPrefsDao` (Task 1), `AnkiSettings` (A2), `PlayerConnection.pause()` (A1).
- Produces:
  - `data class MiningRequest(val book: Book, val chapterIndex: Int, val sentence: String, val cueStartMs: Long, val cueEndMs: Long, val selection: String, val sentenceTokens: List<String>, val maybePartial: Boolean, val unverified: Boolean = false)`. The player builds it from a `WordTap`, a multi-word selection, a bookmark, or "Mine this moment".
  - `class MiningViewModel` has a state with:
    - sentence (editable), word (editable, prefilled with the first lemma candidate), `useLemma` toggle (default true; toggling re-runs the lookup)
    - group1/group2 results and the current index in each, definition texts (editable when `allowEditDefinitions`)
    - clip state (`trimStartMs`, `trimEndMs`, `file`, `actualRange`), image choice (`Cover`/`None`), tags text
    - the deck shown and `duplicateWarning`
  - Actions: `addNote(force: Boolean = false)`, `viewLastNote()`, `clear()`, `nudgeStart(±500)`, `nudgeEnd(±500)`, `playClip()`.
  - **The sheet** shows, top to bottom:
    1. The sentence field, with the selection shown bold in a preview line, and the hint `May be part of a sentence` when `maybePartial`.
    2. The word field, a `Lemma` switch, and `Web lookup` (it opens `webLookupPattern` with `@@@@` replaced by the URL-encoded word, through a `CustomTabs`-free `ACTION_VIEW`).
    3. The Definition 1 panel: `‹` `n/N · <source>` `›`, then the rendered definition (`AnnotatedString.fromHtml`), editable as text. NotInstalled/NotFound/Unavailable show their text.
    4. The Definition 2 panel, hidden if `group2Enabled` is false.
    5. Audio: `▶ Play`, the start `−0.5s`/`+0.5s` controls, the end `−0.5s`/`+0.5s` controls, and the clip range `m:ss.s–m:ss.s`.
    6. Image: `Cover` / `None`, with Cover disabled when the book has no cover.
    7. Tags.
    8. The deck line `Deck: <deck>` (tapping it opens the per-book override dialog).
    9. Buttons: `Add note`, `View last note`, and `🗑` (clear).
  - **Add note** builds the `NoteDraft`:
    - Sentence uses `NoteBuilder.formatSentence`. Word comes from the field. The definitions are the shown texts as HTML; edited text is escaped and newlines become `<br>`.
    - The clip is the currently cut file. The image is the cover file, copied to cache as jpg at the configured quality (−1 → 90).
    - Tags are the tag text split on spaces, plus `bookTag(title)`.
  - If `canAddNotes` reports a duplicate, the sheet shows `Possible duplicate — add anyway?` with `Add anyway`, which calls `addNote(force = true)` → `allowDuplicate = true`.
  - On success it shows the snackbar `Added "<word>"` or `Queued "<word>" — Anki unreachable`, then closes the sheet.
  - Opening the sheet pauses playback when `PlayerPrefs.autoPauseOnTap`. This behaviour is already in A1; keep it.
  - **Per-book deck dialog:** a text field prefilled with `deckOverride ?: suggestedBookDeck(global, book.title)`, a dropdown of `deckNames`, and the buttons `Use for this book`, `Use global deck` and `Cancel`. If the chosen deck isn't in `deckNames` while Anki is reachable, it shows `Deck not found in Anki — using global deck until it exists` and stores the override anyway. `resolveDeck` falls back to global at send time only if `deckNames` is reachable and lacks the deck.
  - The clip is cut on `Dispatchers.IO` through `contentResolver.openInputStream(chapter.mp3Uri)` into `cacheDir/clips/current.mp3`, and re-cut on each nudge. `ClipPreview` plays the file with a separate short-lived ExoPlayer released on dispose.

- [ ] **Step 1: Write the failing tests** with fakes for lookup, outbox, cutter and settings:
  - `MiningViewModelTest`:
    - The initial word is the first lemma (`läuft` → `laufen`). Toggling `useLemma` to false sets the word to `läuft` and re-runs the lookup with the original only.
    - `nudgeStart(-500)` re-cuts with `trimStartMs = -500`.
    - `addNote` passes the draft to the outbox with the sentence `Er <b>läuft</b> schnell.` (bold on) and the tags `["vocabsieve","Testbuch"]`.
    - A duplicate gives `duplicateWarning == true` and no enqueue. Then `addNote(force = true)` enqueues with `allowDuplicate = true`.
    - The Group 1 all-NotInstalled fallback shows the fallback notice and uses Wiktionary.
  - `MiningSheetTest`:
    - It shows `May be part of a sentence` when `maybePartial`.
    - `‹ ›` pages `1/2 · Wiktionary (English)` to `2/2 · …`.
    - The Definition 2 panel is absent when `group2Enabled` is false.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Remove `WordTapSheet.kt`.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expected: PASS, with the APK at most 6.8 MB.
- [ ] **Step 5: Commit** `feat(mining): mining sheet with lookups, clip preview and per-book deck`.

### Task 7: Selection, bookmarks, "Mine this moment", headset, embedded cover

**Files:**
- Modify: `ui/player/TranscriptView.kt` (long-press drag selection), `ui/player/PlayerScreen.kt` (Bookmarks sheet; "Mine this moment" button when there's no transcript), `playback/PlaybackService.kt` (headset "next" mapping), `library/Library.kt` and `library/LibraryRepository.kt` (embedded cover fallback), `ui/settings/PlayerSettingsScreen.kt` (`Headset "next" button mines the current sentence` switch, and the "Mine this moment" length 5–60 s)
- Create: `app/src/main/java/app/vsmobile/library/EmbeddedCover.kt`, `app/src/main/java/app/vsmobile/transcript/Selection.kt`
- Test: `app/src/test/java/app/vsmobile/transcript/SelectionTest.kt`, `app/src/test/java/app/vsmobile/library/EmbeddedCoverTest.kt`, and an update to the existing library tests

**Interfaces:**
- Produces:
  - `data class WordSpan(val cueIndex: Int, val fromToken: Int, val toToken: Int)`.
  - `fun selectionText(tokens: List<Token>, cueText: String, span: WordSpan): String` returns the exact substring of `cueText` from the first selected word's start to the last word's end, so the inner punctuation and spaces are kept. A selection is always within one cue; dragging past the cue clamps at its edge.
  - **TranscriptView:**
    - Long-press on a word starts a selection, and dragging extends it over adjacent words. The selected words get a highlight background.
    - Releasing opens the mining sheet with a `MiningRequest` whose `selection` is the selection text and whose word field is prefilled with it. A multi-word selection has no lemma, so `useLemma` defaults to off for selections of two or more words.
    - A single tap keeps A1's behaviour.
  - **Bookmarks sheet:** the player overflow gets a `Bookmarks` item listing `cueText ?: "(no transcript) m:ss"` with chapter name and time.
    - Tapping a bookmark finds the cue containing `positionMs` in that chapter's transcript (`indexAt`). It opens the mining sheet with that cue, the selection empty, and the word field empty.
    - If there's no cue, it opens the sheet as "Mine this moment" at that position.
    - Swipe or the delete icon removes the bookmark.
  - **"Mine this moment":** when the current chapter has no transcript, the transcript area shows `No transcript (<name>.srt not found)` and a `Mine this moment` button. The request is:
    - sentence `""`
    - cue range `[pos − lastNSeconds·1000, pos]`
    - `unverified = true`, which gives the tag `vs-unverified` and the sheet warning `Check the sentence — no transcript for this moment`
    - Add note is disabled while the sentence field is blank.
  - **Headset:** when `MiningPrefs.headsetNextMines` is true, `PlaybackService` maps a media-button `KEYCODE_MEDIA_NEXT` (and the session's `seekToNext` from a Bluetooth remote) to the existing bookmark-sentence command instead of skipping. Otherwise behaviour is unchanged. Use `MediaSession.Callback.onMediaButtonEvent` or the Media3 player-command override.
  - **`EmbeddedCover`:** `suspend fun embeddedCover(context, mp3Uri: Uri, cacheDir: File, key: String): File?` uses `MediaMetadataRetriever.getEmbeddedPicture()` on the first chapter, writes `cacheDir/covers/<sha1(key)>.img`, returns it, and caches misses in memory. `LibraryRepository` uses it as a fallback when `Book.coverUri` is null. Keep the scan fast by resolving covers lazily per book in the UI (for example a `produceState` in the library row), not inside `scanLibrary`.
- Carried A1 minor: the end-of-chapter sleep flag carries over to the next opened book. Reset it in `PlayerConnection.openBook`.

- [ ] **Step 1: Write the failing tests:**
  - `selectionText` on cue `Er fängt, so scheint's, morgen an.` with tokens 1..4 gives `fängt, so scheint's, morgen`. A single token gives the word.
  - `EmbeddedCoverTest` (Robolectric with a ShadowMediaMetadataRetriever, or with the retriever behind an interface `CoverReader` and a fake): bytes are written to the cache file. A miss returns null and doesn't call the reader again for the same key.
  - A `PlayerConnection` or SleepTimer test: after opening another book, end-of-chapter sleep is off.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(player): multi-word selection, bookmarks mining, mine-this-moment, headset mine, embedded covers`.
