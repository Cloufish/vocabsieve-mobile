# Plan A7: Word tracking, transcript colouring, the Tracking tab

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Words in the transcript are coloured by how well the user knows them, using desktop VocabSieve's scoring model fed by listening, lookups and the user's Anki notes.

**Architecture:**
- **Evidence** lives in Room v6. Seen counts and lookups are stored per language. Anki counts are stored per profile and replaced as a whole on each refresh.
- **Keys.** One function, `WordKeys.key`, turns any text word into the lemma it is counted under. Every writer and the colouring use it.
- **Pure core.** Scoring, cue-finished detection and note counting are pure and unit tested. `PlaybackService`, `MiningViewModel`, `AnkiTracker` and the screens only wire them up.

**Tech Stack:** Kotlin, Compose M3, DataStore Preferences, Room (KSP, migration 5→6). No new dependencies.

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md, §6.3, §6.4, §6.5, §7 and §7.1. The desktop reference is v0.12.5 (`record.py`, `tools.compute_word_score`, `config/tracking_tab.py`, `config/fieldmatcher.py`). Where this plan departs from them, the rulings below are binding.

### Rulings made while planning (2026-12-14)
1. **Cognates use the desktop's own data (CogNet), bundled,** not a spelling guess. Tables for de, fr, es, it and ru only. Cost: about 1.6 MB, and the data is CC BY-NC-SA 4.0, so the app may not be sold while it ships.
2. **APK limit is 13 MB** (was 12), to fit that data. This follows the user's 2026-12-13 preference for embedding over downloading.
3. **A sentence gives "seen" points once, ever.** Desktop also counts each text once. Replaying a sentence adds nothing. Cost if wrong: re-listening doesn't raise scores.
4. **A sentence counts as heard** when playback runs through its end and the same uninterrupted run started no later than its midpoint. Seeking over it doesn't count. This works with the screen off, because the playback service does it.
5. **Three states.** Known: score ≥ threshold. Learning: below it, with at least one lookup or Anki record. Unknown: everything else, including words only heard. Otherwise one listen would turn every word "learning".
6. **The Anki Word field is lemmatized like text.** Desktop assumes it already is. Phrases (containing whitespace) are dropped, as on desktop.
7. **No tracking or colouring for Japanese and Chinese.** The transcript has no word segmentation for them; one character is one token. The Tracking tab says so.
8. **No colours until there is Anki data,** when Anki is enabled: before the first successful refresh every word would look unknown. With Anki disabled, colours use local evidence only.
9. **Colours refresh** on opening a chapter, after an Anki refresh, after a lookup and after a Tracking setting changes. They don't change on every heard sentence.
10. **An extra switch, "Colour words in the transcript"** (default on). Desktop has no transcript, so it has no such switch.
11. **Lookups are recorded** for a tapped single word when the sheet opens, and for the final word when a note is added. Half-typed words are not recorded.
12. **All Tracking settings are per profile.** Seen and lookups are per language; Anki counts are per profile.
13. **Colours come from Anki's card statistics by default** (user request, 2026-12-14). A setting, "Colour words by", offers "Anki cards" (default) and "Score"; rulings 5 and 8 describe Score. In Anki cards mode:
   - A word with its own note: mature note → KNOWN, young note → LEARNING; mature wins if it has both.
   - A word without its own note takes the state of the notes whose sentences contain it, by the same rule. Otherwise "und" and "ist" would look unknown.
   - No mature or young note at all (new cards included) → UNKNOWN.
   - Heard sentences, lookups, scores, thresholds and cognates are ignored. No colours until the first successful refresh; later, the stored data is used even if Anki is off.

## Global Constraints
- minSdk 29, compileSdk 36. Add no new dependencies. The release APK must stay ≤ 13 MB.
- Never delete or rename existing DataStore keys or Room data. Room goes to version 6 with `MIGRATION_5_6`; commit the exported `schemas/…/6.json`.
- Defaults, verbatim from the user's desktop:
  - mature query `prop:ivl>=14`, young query `prop:ivl<14 is:review`
  - known languages `en`, known data lifetime `1800` seconds, known threshold `100`, cognate threshold `25`
  - scores: seen `8`, lookup `15`, mature target `70`, mature context `30`, young target `40`, young context `20`
- Ranges, as on desktop: lifetime 0–1000000, thresholds 1–1000, scores 0–1000.
- Young notes exclude every note that is also mature.
- Tracking must never interrupt playback, mining or sending notes: every tracking failure is caught and logged (rethrow `CancellationException`).
- Tracking reads Anki and never changes it. The only actions it uses are `findNotes`, `notesInfo`, `modelNames`, `modelFieldNames` and `guiBrowse`.
- Nothing new goes to the internet.
- Every `@Composable` text on a coloured word must reach 4.5:1 contrast against the theme surface, light and dark.
- Build and test: `cd android && export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" && ./gradlew testDebugUnitTest assembleDebug assembleRelease`. On AccessDenied or "Unable to delete": `./gradlew --stop && rm -rf app/build`. Never run two Gradle builds at once. Known flakes, which pass on a rerun: `AnkiSettingsTest.defaultsMatchDesktop`, `SourcesScreenTest` (DataStore rename).
- Commit trailer: `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Never push.

## Review Focus
1. Anki stops answering halfway through a refresh → the previous counts stay whole and the error is shown (Task 3).
2. The user switches profile or edits a query during a refresh → results are never stored under the wrong profile or marked fresh for the new query (Task 3).
3. Skipping ahead, or a 3× speed run over very short sentences → skipped ones aren't counted, all played ones are (Task 2).
4. Listening with the screen off and the app never opened since boot → sentences still count (Task 2).
5. A long chapter (3,000 sentences) → scrolling and playback stay smooth; keys are computed off the main thread and nothing is recomputed per sentence (Task 5).

---

### Task 1: Tracking data, scores and settings

**Files:**
- Create: `tracking/WordScore.kt`, `tracking/WordKeys.kt`, `tracking/Cognates.kt`, `tracking/TrackingStore.kt`, `data/TrackingEntities.kt`, `data/TrackingDao.kt`, `settings/TrackingSettings.kt` (all under `android/app/src/main/java/app/vsmobile/`)
- Create: `android/tools/BuildCognates.java`, `android/app/src/main/assets/cognates-{de,fr,es,it,ru}.bin`
- Modify: `data/AppDatabase.kt`, `AppContainer.kt`, `assets/LICENSES-data.txt`
- Test: `tracking/WordScoreTest.kt`, `tracking/WordKeysTest.kt`, `tracking/CognatesTest.kt`, `tracking/TrackingStoreTest.kt`, `settings/TrackingSettingsTest.kt`, `data/MigrationTest.kt`

**Interfaces — Consumes:** `Lemmatizer(load).lemmas(word)`, `LemmatizerRegistry.forLanguage`, `languageInfo`, `elisionRest`, `normalizeWord`, `profileKey`/`activeId`/`existingOrActiveId` (as `MiningSettings` uses them).

**Interfaces — Produces:**
```kotlin
// tracking/WordScore.kt
data class WordRecord(val seen: Int = 0, val lookups: Int = 0, val matureTgt: Int = 0, val matureCtx: Int = 0, val youngTgt: Int = 0, val youngCtx: Int = 0)
data class ScoreWeights(val seen: Int = 8, val lookup: Int = 15, val matureTgt: Int = 70, val matureCtx: Int = 30, val youngTgt: Int = 40, val youngCtx: Int = 20)
enum class WordState { UNKNOWN, LEARNING, KNOWN }
fun wordScore(r: WordRecord, w: ScoreWeights): Long
fun wordState(r: WordRecord?, w: ScoreWeights, threshold: Int): WordState

// tracking/WordKeys.kt
class WordKeys(val language: LanguageInfo, private val lemmatizer: Lemmatizer?) {
    /** The lowercased lemma [word] is counted under; null when it is not a countable word. */
    suspend fun key(word: String): String?
    /** Keys of every word in [text], repeats included. */
    suspend fun keys(text: String): List<String>
}

// tracking/Cognates.kt
class Cognates(openAsset: (String) -> InputStream) {
    suspend fun isCognate(lang: String, key: String, knownLangs: List<String>): Boolean
}

// settings/TrackingSettings.kt
data class TrackingPrefs(val colours: Boolean = true, val matureQuery: String = "prop:ivl>=14", val youngQuery: String = "prop:ivl<14 is:review",
    val knownLangs: List<String> = listOf("en"), val lifetimeSeconds: Int = 1800, val threshold: Int = 100, val cognateThreshold: Int = 25,
    val weights: ScoreWeights = ScoreWeights(), val fields: Map<String, FieldMatch> = emptyMap())
/** null = not chosen (use the default for the note type's fields); "" = ignore. */
data class FieldMatch(val word: String? = null, val context: String? = null)
class TrackingSettings(dataStore) {
    val prefs: Flow<TrackingPrefs>                       // the active profile's
    suspend fun update(change: (TrackingPrefs) -> TrackingPrefs)   // clamps to the ranges, atomic
}

// tracking/TrackingStore.kt
class TrackingStore(db: AppDatabase, today: () -> Long /* local epoch day */) {
    val version: StateFlow<Int>                           // bumped by recordLookup (when new) and replaceAnki, not by recordSeen
    suspend fun recordSeen(lang: String, bookId: String, chapter: String, startMs: Long, keys: List<String>): Boolean  // false if already counted
    suspend fun recordLookup(lang: String, key: String)
    suspend fun records(lang: String, profileId: String): Map<String, WordRecord>
    suspend fun replaceAnki(refresh: AnkiRefresh, counts: Map<String, WordRecord>)
    fun observeRefresh(profileId: String): Flow<AnkiRefresh?>
    suspend fun refresh(profileId: String): AnkiRefresh?
    suspend fun deleteOtherProfiles(keep: Set<String>)
}
```
Container members: `trackingSettings`, `trackingStore`, `cognates`, and `suspend fun wordKeysFor(lang: String): WordKeys`.

Room v6 entities:
- `seen_words(lang, lemma, count)`, key (lang, lemma)
- `seen_cues(lang, bookId, chapter, startMs)`, all four the key
- `lookups(lang, lemma, day)`, all three the key
- `anki_words(profileId, lemma, matureTgt, matureCtx, youngTgt, youngCtx)`, key (profileId, lemma)
- `anki_refresh(profileId, refreshedAt, matureNotes, youngNotes, source)`, key profileId. This is `AnkiRefresh`; `source` is the settings fingerprint from Task 3.

- [ ] **Step 1: Write the failing tests** with at least these assertions:
```kotlin
// WordScoreTest
assertEquals(8*2 + 15 + 70 + 30*3, wordScore(WordRecord(seen=2, lookups=1, matureTgt=1, matureCtx=3), ScoreWeights()).toInt())
assertEquals(UNKNOWN, wordState(null, ScoreWeights(), 100))
assertEquals(UNKNOWN, wordState(WordRecord(seen = 12), ScoreWeights(), 100))   // 96, only heard
assertEquals(KNOWN, wordState(WordRecord(seen = 13), ScoreWeights(), 100))     // 104
assertEquals(LEARNING, wordState(WordRecord(lookups = 1), ScoreWeights(), 100))
assertEquals(KNOWN, wordState(WordRecord(youngTgt = 1), ScoreWeights(), 25))   // cognate threshold
assertEquals(UNKNOWN, wordState(WordRecord(), ScoreWeights(0,0,0,0,0,0), 100))
// WordKeysTest (real bundled German table)
assertEquals("haus", keys.key("Häuser,")); assertEquals(keys.key("Haus"), keys.key("Häuser"))
assertNull(keys.key("2024")); assertNull(keys.key("—"))
// French: key("l'arbre") == key("arbre"); a language without a table: key("Dom") == "dom"
// CognatesTest (real assets)
assertTrue(c.isCognate("de", "tragisch", listOf("en"))); assertFalse(c.isCognate("de", "tragisch", listOf("ja")))
assertTrue(c.isCognate("de", "haus", listOf("en"))); assertFalse(c.isCognate("pl", "dom", listOf("en")))  // no table: never throws
// TrackingStoreTest (in-memory Room)
// recordSeen twice with the same cue → true, then false, and counts unchanged; "und" twice in one cue → seen 2
// recordLookup twice on one day → lookups 1; on the next day → 2
// replaceAnki replaces, not adds; another profile's rows are untouched; a lemma missing from the new counts is gone
// records() merges seen + lookups of the language with that profile's Anki counts
// TrackingSettingsTest: defaults equal the Global Constraints; per-profile isolation; threshold 0 → 1, lifetime -5 → 0; corrupt stored fields JSON → emptyMap()
// MigrationTest: a v5 database with a note and a frequency list opens at 6 with both intact and the five new tables empty
```
- [ ] **Step 2: Run them; expect compilation failures.**
- [ ] **Step 3: Implement.**
  - `key`: `normalizeWord`, then `elisionRest` if it applies, then the lemma choice; lowercase with `Locale.ROOT`. Return null if the result has no letter or contains whitespace. Lemma choice: the word itself if the table lists exactly that word as a lemma; else, for a capitalised word, its lowercase form if that is listed as a lemma; else the first lemma; else the word. (The table drops identity pairs, so without this "Haus" would become "hausen".)
  - `keys`: tokenize with `TokenizerMode.SPACED`, word tokens only.
  - `BuildCognates.java` reads the decompressed `cognates.json` (JSON: language → word → list of language codes) and writes the same format as `BuildLemmas.java` (`form TAB code|code`, forms lowercased and sorted as unsigned UTF-8 bytes, gzip level 9). Keep only codes in `SUPPORTED_LANGUAGES` without the language itself; skip words that have none left, contain TAB/LF, or have no letter. `Cognates` reads it through the existing `Lemmatizer` class. The data is already at `C:/Users/Bartek/AppData/Local/Temp/claude/s/431954312902/scratchpad/desk/cognates.json` (95 MB; never commit it).
  - Settings key names: `mining_track_colours`, `mining_track_mature_query`, `mining_track_young_query`, `mining_track_known_langs`, `mining_track_lifetime`, `mining_track_threshold`, `mining_track_cognate_threshold`, `mining_track_w_seen`, `mining_track_w_lookup`, `mining_track_w_mature_tgt`, `mining_track_w_mature_ctx`, `mining_track_w_young_tgt`, `mining_track_w_young_ctx`, `mining_track_fields`.
  - Credit CogNet v2.0 (Batsuren, Bella, Giunchiglia; CC BY-NC-SA 4.0; https://github.com/kbatsuren/CogNet, processed by FreeLanguageTools/CogNet-processing) in `LICENSES-data.txt`, and state that the derived files carry the same licence.
- [ ] **Step 4: Run the full unit tests and build the release APK.** Expect all green and the APK ≤ 13 MB. Put the size in the report.
- [ ] **Step 5: Commit** — `feat(tracking): word scores, evidence tables, cognates and settings`

---

### Task 2: Record heard sentences and lookups

**Files:**
- Create: `tracking/HeardCues.kt`, `tracking/SeenRecorder.kt`, `transcript/ReadTranscript.kt`
- Modify: `playback/PlaybackService.kt`, `ui/player/PlayerViewModel.kt` (use the shared reader), `ui/mining/MiningViewModel.kt`, `ui/mining/MiningFactory.kt`, `AppContainer.kt`
- Test: `tracking/HeardCuesTest.kt`, `tracking/SeenRecorderTest.kt`, `ui/mining/MiningViewModelTest.kt`

**Interfaces — Consumes:** Task 1's `TrackingStore.recordSeen/recordLookup`, `WordKeys`, `container.wordKeysFor(lang)`; `Cue(startMs, endMs, text)`, `parseSrt`, `LibraryRepository.ensureLoaded()/books`, `bookIdFromMediaId`.

**Interfaces — Produces:**
```kotlin
// tracking/HeardCues.kt — pure, one instance per chapter
class HeardCues {
    /** Cues may arrive after playback started; positions before that are still credited. */
    fun setCues(cues: List<Cue>): List<Cue>
    /** A new position while playing at [speed]; returns the cues finished since the last call. */
    fun onPlaying(positionMs: Long, speed: Float, elapsedMs: Long): List<Cue>
    /** Pause: the run continues if playback resumes at about the same position. */
    fun onStopped(positionMs: Long): List<Cue>
    fun onSeek(toMs: Long)
    /** The chapter played to its natural end. */
    fun onChapterEnd(): List<Cue>
}
// transcript/ReadTranscript.kt
suspend fun readTranscript(resolver: ContentResolver, uri: String): List<Cue>?   // null = unreadable, logged
// MiningDeps gains
val recordLookup: suspend (profile: MiningProfile, word: String) -> Unit = { _, _ -> }
```

- [ ] **Step 1: Write the failing tests:**
```kotlin
// HeardCuesTest; cues A 0–2000, B 2000–3000, C 3000–3400, D 10000–12000
// playing 0→1000→2000→3000 reports A then B, each once
// start at 1500 (after A's midpoint) → A not reported, B reported; start at 900 → A reported
// 3x speed, 1 s ticks: 0→3000→6000 reports A, B, C
// onSeek(9900) from 2500 → B, C not reported; then D is reported after 12000
// a backwards or too-large jump without onSeek (more than speed*elapsed + 1500 ms) is treated as a seek
// setCues after positions 0→2500 → returns A
// pause at 1000, resume at 1000 → A still reported when its end is passed
// onChapterEnd at 11500 with D ending at 12000 → D reported; onChapterEnd right after seeking to 11500 → D not reported
// SeenRecorderTest (fake store and cue source): counts under the profile language at chapter load; a ja profile records nothing;
//   a missing or unreadable transcript records nothing and loading is not retried every tick; a store exception does not escape
// MiningViewModelTest: opening on "Häuser" records it once; a multi-word selection and an empty one record nothing;
//   Add after changing the word records the new word too; a throwing recordLookup changes nothing in the sheet
```
- [ ] **Step 2: Run them; expect failures.**
- [ ] **Step 3: Implement.**
  - `SeenRecorder` owns the current `HeardCues`, loads the cues on a chapter change and writes to the store in its own coroutine, so `tick()` never waits on it. It gets the chapter by name from the book in `libraryRepository` after `ensureLoaded()`.
  - The service calls it from the 1 s `tick()`, `onIsPlayingChanged`, `onPositionDiscontinuity` (SEEK reasons → `onSeek`; AUTO_TRANSITION → `onChapterEnd`, then the new chapter) and `STATE_ENDED`. Use `SystemClock.elapsedRealtime()` for elapsed time.
  - Pending writes on `onDestroy` go to `container.appScope`.
  - `recordLookup` runs in `appScope`, so closing the sheet at once still records it.
- [ ] **Step 4: Run the full unit tests.** Expect all green.
- [ ] **Step 5: Commit** — `feat(tracking): count heard sentences and lookups`

---

### Task 3: Anki word data and the Status card

**Files:**
- Create: `tracking/NoteCounts.kt`, `tracking/AnkiTracker.kt`
- Modify: `anki/AnkiConnect.kt`, `AppContainer.kt`, `VsApp.kt`, `ui/status/StatusScreen.kt`, `ui/AppNav.kt`
- Test: `anki/AnkiConnectTest.kt`, `tracking/NoteCountsTest.kt`, `tracking/AnkiTrackerTest.kt`, `ui/status/StatusScreenTest.kt`

**Interfaces — Consumes:** Task 1's store, settings, `WordKeys`; `StatusMonitor.status`, `ProfileStore.active`, `AnkiSettings.prefs.enabled`, `htmlToPlain`.

**Interfaces — Produces:**
```kotlin
data class NoteInfo(val noteId: Long, val fields: Map<String, String>, val modelName: String = "")
// tracking/NoteCounts.kt
fun matchFor(model: String, fieldNames: Set<String>, chosen: Map<String, FieldMatch>): FieldMatch  // resolved: "" = ignore
suspend fun addNotes(into: MutableMap<String, WordRecord>, notes: List<NoteInfo>, mature: Boolean, chosen: Map<String, FieldMatch>, keys: WordKeys)
// tracking/AnkiTracker.kt
data class TrackerState(val refreshing: Boolean = false, val error: String? = null)
class AnkiTracker(…) {
    val state: StateFlow<TrackerState>
    fun start(); fun stop()                      // with the app lifecycle, like StatusMonitor
    suspend fun refreshNow(): Result<AnkiRefresh>
    suspend fun count(query: String, excluding: String? = null): Result<Int>
}
```

- [ ] **Step 1: Write the failing tests:**
```kotlin
// AnkiConnectTest: notesInfo with [{}, {note}] → only the real note; modelName parsed; a note without modelName → ""
// NoteCountsTest
// default fields: Word, else Term; Sentence, else Context, else Example; a chosen "" ignores; a chosen field the note lacks → ignored, no throw
// word "Haus", sentence "Das <b>Haus</b> und die Häuser" → haus tgt 1, ctx 0 (target excluded from context); und ctx 1
// "und … und" in one sentence → ctx 1; two notes → ctx 2; "Vorder<br>grund" does not join words; "[sound:x.mp3]" gives no key; "ins Haus gehen" as word → dropped
// AnkiTrackerTest (fake transport)
// young excludes mature; 450 ids → notesInfo calls of 200, 200, 50
// second chunk fails → stored data unchanged, state.error set, refreshing false
// profile switched mid-refresh → stored under the starting profile only; query changed mid-refresh → stored source is the old one, so the next loop refreshes again
// not stale → no calls; older than the lifetime → refreshes; changed queries or fields → refreshes at once
// Anki disabled, not CONNECTED, or a ja profile → no calls; refreshNow explains why in its failure
// StatusScreenTest: "6410 mature · 837 young notes" and "3 min ago"; never refreshed → "Not refreshed yet"; an error is shown; the button reads "Refreshing…" and is disabled while refreshing
```
- [ ] **Step 2: Run them; expect failures.**
- [ ] **Step 3: Implement.**
  - The loop runs while the app is in the foreground. It checks on connect, when the Tracking settings or the profile change (debounced 2 s), and every 60 s. Stale means: no stored refresh, older than the lifetime, or a different `source`. After a failure wait at least 60 s before the next automatic try.
  - `source` is a string of the language, both queries and the field choices. Scores and thresholds are not in it, since they don't need new Anki data.
  - Collect all counts in memory, then call `replaceAnki` once. One refresh at a time (mutex). Run on `Dispatchers.Default`. Call `deleteOtherProfiles` after a successful refresh.
  - Replace tags with spaces before splitting context, and drop `[sound:…]`, `{{c1::x::hint}}` → `x`.
  - Card title "Tracking data", between "Last note" and "Transcripts", with a "Refresh now" button.
- [ ] **Step 4: Run the full unit tests.** Expect all green.
- [ ] **Step 5: Commit** — `feat(tracking): word data from Anki and the Status card`

---

### Task 4: Tracking tab

**Files:**
- Create: `ui/settings/TrackingScreen.kt`, `ui/settings/MatchFieldsDialog.kt`
- Modify: `ui/settings/SettingsHome.kt` ("Tracking" between "Network" and "Interface"), `ui/AppNav.kt`, `ui/settings/SourcesScreen.kt`
- Test: `ui/settings/TrackingScreenTest.kt`, `ui/settings/SourcesScreenTest.kt`

**Interfaces — Consumes:** `TrackingSettings`, `AnkiTracker.count`, `AnkiConnect.modelNames/modelFieldNames/guiBrowse`, `matchFor`, the `GeneralScreen`/`NetworkScreen` layout and profile-name header.

Content, top to bottom:
1. "Colour words in the transcript" switch, with a legend showing the three states in their colours (Task 5 supplies the colours; until then, text only).
   Below it, "Colour words by": "Anki cards" (default) or "Score" (ruling 13). This task adds it to `TrackingPrefs` as `colourBy: ColourBy = ColourBy.ANKI` (`enum class ColourBy { ANKI, SCORE }`, key `mining_track_colour_by`; an unknown stored value reads as ANKI). In Anki mode the legend reads "Mature", "Young", "Not in Anki"; in Score mode "Known", "Learning", "Unknown". In Anki mode the "Word scoring" section notes that only "Known data lifetime" affects the colours.
2. "Anki tracking": mature query, its count, "Preview in Anki Browser"; the same for young. Help text: "Mature notes are left out of the young count. Add deck:… to a query to limit it to one language's deck."
3. "Match fields": opens the dialog. One row per note type with a Word field and a Context field, each offering "Ignore" and that type's fields, preset by `matchFor`.
4. "Word scoring": known languages (commas), known data lifetime (seconds), known threshold, known threshold for cognates, and the six scores, labelled as on desktop ("Score: lookup (max 1 per day)").

- [ ] **Step 1: Write the failing tests:**
  - `colourBy` defaults to ANKI, is saved per profile, and changes the legend.
  - Defaults are shown; a typed query is saved when the field loses focus, not per keystroke; leaving the screen while a field still has focus saves it too.
  - A non-number or out-of-range value shows an error ("1–1000") and is not saved.
  - Known languages "en, PL ,," is saved as `[en, pl]`; an unknown code "xx" shows "Unknown language code: xx".
  - The counts read "Matched 6410 notes". With Anki off or unreachable they read "Anki is not connected", and Preview is disabled.
  - Choosing a field in the dialog saves it for that note type only; note types that fail to load their fields don't hide the others.
  - A ja or zh profile shows "Word tracking isn't available for Japanese" (language name filled in).
  - Sources: tapping the label of a pronunciation source toggles it, and the row is one accessible checkbox.
- [ ] **Step 2: Run them; expect failures.**
- [ ] **Step 3: Implement.** For Sources, make the whole row `toggleable(role = Role.Checkbox)` with the checkbox's own `onCheckedChange = null`.
- [ ] **Step 4: Run the full unit tests.** Expect all green.
- [ ] **Step 5: Commit** — `feat(tracking): Tracking settings tab`

---

### Task 5: Word colours in the transcript

**Files:**
- Create: `tracking/WordStates.kt`, `ui/theme/WordColors.kt`
- Modify: `ui/player/PlayerViewModel.kt`, `ui/player/TranscriptView.kt`, `ui/player/PlayerScreen.kt`, `ui/settings/TrackingScreen.kt` (legend colours), `AppContainer.kt`, `android/app/build.gradle.kts` (versionName `0.7.0`, versionCode + 1), and the three `VocabSieveMobile/0.6` User-Agent strings plus `DictionarySource.USER_AGENT` → one shared constant `VocabSieveMobile/0.7`
- Test: `tracking/WordStatesTest.kt`, `ui/theme/WordColorsTest.kt`, `ui/player/TranscriptViewTest.kt`

**Interfaces — Consumes:** everything Task 1 and 3 produce; `AnkiSettings.prefs.enabled`.

**Interfaces — Produces:**
```kotlin
// tracking/WordStates.kt
/** Word as it appears in the transcript → state; words without a key are absent. Null: don't colour. */
class WordStates(…) { fun forCues(cues: List<Cue>): Flow<Map<String, WordState>?> }
fun ankiState(r: WordRecord?): WordState
// ui/theme/WordColors.kt
fun wordColor(state: WordState?, dark: Boolean, normal: Color): Color   // KNOWN and null → normal
// TranscriptView gains: wordStates: Map<String, WordState>? = null
```

- [ ] **Step 1: Write the failing tests:**
  - `ankiState(WordRecord?)`: own mature note → KNOWN; own young note → LEARNING even with mature context; both → KNOWN; context only, mature → KNOWN, young → LEARNING; only seen or looked up, or null → UNKNOWN.
  - Anki mode: null before the first refresh; stored data still colours with Anki disabled; thresholds, scores and cognates change nothing. Switching `colourBy` emits again. The bullets below on thresholds, cognates and Anki being disabled apply to Score mode.
  - `WordStates`: emits null when colours are off, for a ja profile, and when Anki is enabled but never refreshed; non-null with Anki disabled.
  - It emits again after `trackingStore.version` changes and after a threshold change, without computing the keys again; it does not emit after `recordSeen`.
  - A cognate ("tragisch", known languages `en`) with score 30 is KNOWN, and with known languages empty it is LEARNING or UNKNOWN by its record.
  - `WordColors`: unknown and learning reach 4.5:1 against `surface` in the light and the dark theme, and differ from each other and from `onSurface`.
  - `TranscriptView`: a word's `stateDescription` is "unknown", "learning" or "known" when states are given and absent when null. Tap and long-press selection work as before.
- [ ] **Step 2: Run them; expect failures.**
- [ ] **Step 3: Implement.**
  - Cache word → key per transcript, on `Dispatchers.Default`.
  - Expose `wordStates: StateFlow<Map<String, WordState>?>` from the ViewModel with `WhileSubscribed(5_000)`, switching with the transcript.
  - Unknown: light `#0B57D0`, dark `#A8C7FA`. Learning: light `#8A4B00`, dark `#FFB870`. If one fails the contrast test for some accent surface, adjust that colour, not the test.
- [ ] **Step 4: Run** `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expect all green and the APK ≤ 13 MB.
- [ ] **Step 5: Commit** — `feat(player): colour transcript words by how well they are known`
