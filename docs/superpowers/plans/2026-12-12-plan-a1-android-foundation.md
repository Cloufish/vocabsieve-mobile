# Plan A1 — Android Foundation: Library, SRT Transcript, Player

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An installable Android app that:
- lists the user's Syncthing audiobook and podcast folders as books with `.srt` badges
- plays the mp3 chapters in a background Media3 player that resumes where you left off
- shows the `.srt` transcript scrolling in sync, with the current sentence highlighted
- opens a placeholder sheet when you tap a word (the real mining sheet comes in plan A3)

**Architecture:** A single `app` module, organised by feature package. Logic that can be tested on the JVM (the SRT parser, the transcript index, the tokenizer, natural sorting, the library scanner, the follow-mode and sleep-timer state) is plain Kotlin with no Android types, unit-tested with JUnit. Android edges are thin adapters:
- SAF file access behind a `FileNode` interface
- Room for per-book state
- DataStore for settings
- a Media3 `MediaSessionService`
- Compose UI

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer and session, Room, DataStore Preferences, androidx DocumentFile, Coroutines/Flow, JUnit 4, Robolectric (for the Room, DataStore and Compose JVM tests), and Gradle with a version catalog.

**Spec:** `docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md`, revision 2. This plan implements §5 (constraints that apply here), §6.1, §6.2, §6.3 (except word colouring), and the Player row of §7.

**This is plan A1 of 5** (spec §10):
1. **A1, this plan:** foundation, library, SRT transcript, player.
2. A2: AnkiConnect client and the Status page.
3. A3: mining sheet, dictionaries in all formats, clip cutting, outbox.
4. A4: all settings tabs.
5. A5: tracking-based word colouring.

Each later plan is written when the previous one ships. The `onWordTapped` hook and `WordTap` type defined here are what A3 plugs into.

## Global Constraints

- `minSdk 29`, `targetSdk 36`, `compileSdk 36`. Kotlin + Compose only, no XML layouts.
- Application id and package: `app.vsmobile`. App name: "VocabSieve Mobile".
- JDK: Android Studio's bundled JBR at `C:\Program Files\Android\Android Studio\jbr` (set `JAVA_HOME` to it). Android SDK: `C:\Users\Bartek\AppData\Local\Android\Sdk` (in `local.properties`, which is git-ignored).
- The project lives in `android/` at the repo root. Gradle commands run from `android/` with `./gradlew`.
- **Pairing:** `X.mp3` ↔ `X.srt` in the same folder. The base name must match exactly. The extension match is case-insensitive.
- **Each SRT cue is one sentence.** Never join or re-split cues. A cue without sentence-final punctuation (`. ! ? …`, optionally followed by closing quotes or brackets) is flagged `maybePartial`.
- **Stale** means the `.srt`'s lastModified is older than the `.mp3`'s. Stale transcripts still load.
- **Library:** each folder that directly contains mp3s is a book. The book title is the folder name. Chapters are that folder's mp3s in natural filename order. Hidden folders (name starting with `.`, e.g. `.stversions`, `.stfolder`) are never scanned.
- **Player defaults:** skip interval 15 s, speed 1.0 (range 0.5–3.0 in 0.1 steps, pitch preserved), auto-pause after a word tap ON. Position is saved every 5 s while playing, and on pause, stop, chapter change, and service destroy.
- **Transcript view:** auto-follow keeps the current cue visible. A manual scroll pauses follow until the user taps "Follow". Tapping a cue's leading area seeks to its start. Tapping a word emits `WordTap`.
- Never write into the user's library folders. SAF access is read-only (`ACTION_OPEN_DOCUMENT_TREE` with a persisted read permission).
- Commit trailer: a blank line, then `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. **Real-world SRT files.** A UTF-8 BOM, Windows-1252 umlauts, CRLF, `.` instead of `,` in timestamps, missing cue numbers, `<i>` tags, and a trailing blank cue all have to parse. A hopeless file gives `Unreadable` and the chapter still plays. Tests in Task 2.
2. **Syncthing's `.stversions` folder** holds old mp3 copies. They must never appear as books. Test in Task 4.
3. **Natural chapter order** ("Kapitel 2" before "Kapitel 10", and "01 - Intro" before "02"). Test in Task 4.
4. **Playback position between cues, before the first cue, or past the last cue, plus an empty transcript.** The highlight stays on the last started cue, or shows none before the first. There must be no crash and no index error. Test in Task 3.
5. **The app being killed while playing.** On the next open the book resumes within 5 s of where it was. Test the saver's cadence and its on-pause save in Task 7, and the restore in Task 6.

---

### Task 1: Android project skeleton

**Files:**
- Create: `android/settings.gradle.kts`, `android/build.gradle.kts`, `android/gradle.properties`, `android/gradle/libs.versions.toml`, `android/gradlew`, `android/gradlew.bat`, `android/gradle/wrapper/*`, `android/app/build.gradle.kts`, `android/app/src/main/AndroidManifest.xml`, `android/app/src/main/java/app/vsmobile/MainActivity.kt`, `android/app/src/main/java/app/vsmobile/ui/theme/Theme.kt`, `android/app/src/test/java/app/vsmobile/SmokeTest.kt`
- Modify: `.gitignore` (add `android/.gradle/`, `android/**/build/`, `android/local.properties`, `android/.idea/`, `android/.kotlin/`)

**Interfaces:**
- Produces: a buildable `app` module with Compose, Material 3 and a dynamic-colour theme (`VsTheme { }`), plus the dependencies later tasks need, declared in the catalog: Media3 (exoplayer, session), Room (runtime, ktx, compiler via KSP), DataStore Preferences, DocumentFile, lifecycle-viewmodel-compose, navigation-compose, coroutines, JUnit 4, Robolectric, androidx.test core, compose ui-test-junit4, and kotlinx-coroutines-test.

- [ ] **Step 1:** Create branch `feat/android-foundation` from `main`. Pick the newest **stable** AGP, Kotlin and Gradle versions that work together with compileSdk 36 and the JBR at the path above. Generate the wrapper by reusing a Gradle distribution under `~/.gradle/wrapper/dists` if one fits, or let the wrapper download it. Write `local.properties` with `sdk.dir`.
- [ ] **Step 2:** Write `SmokeTest` (`assertEquals(4, 2 + 2)`) and a `MainActivity` that shows `Text("VocabSieve Mobile")` inside `VsTheme`.
- [ ] **Step 3:** Run `./gradlew testDebugUnitTest assembleDebug` from `android/`. Expected: BUILD SUCCESSFUL, and `app/build/outputs/apk/debug/app-debug.apk` exists.
- [ ] **Step 4:** Commit with `chore(android): project skeleton with Compose, Media3, Room, DataStore`.

---

### Task 2: SRT parser

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/transcript/Srt.kt`, `android/app/src/test/java/app/vsmobile/transcript/SrtTest.kt`

**Interfaces:**
- Produces:
  - `data class Cue(val startMs: Long, val endMs: Long, val text: String, val maybePartial: Boolean)`
  - `sealed interface SrtResult { data class Parsed(val cues: List<Cue>) : SrtResult; data object Unreadable : SrtResult }`
  - `fun parseSrt(bytes: ByteArray): SrtResult`
  - `fun decodeText(bytes: ByteArray): String`. It strips the UTF-8 BOM, and uses strict UTF-8 with a fallback to windows-1252 on malformed input.

**Rules:**
- Split into blocks on blank lines (after normalising CRLF and CR to LF).
- A block's timing line matches `HH:MM:SS[,.]mmm --> HH:MM:SS[,.]mmm`, with 1–2 digit hours allowed and optional trailing position text ignored. The optional numeric index line before it is ignored.
- The text lines are joined with a single space. Tags are stripped: `<…>` and `{\…}`. Whitespace collapses, and the text is trimmed.
- Blocks with no timing line, empty text, or `end < start` are skipped.
- Cues are sorted by `startMs`.
- The result is `Unreadable` if no valid cue was found and the input was non-empty. An empty input gives `Parsed(emptyList())`.
- `maybePartial = !text.trimEnd('"', '”', '“', '»', '«', '’', '\'', ')', ']').let { it.endsWith('.') || it.endsWith('!') || it.endsWith('?') || it.endsWith('…') }`

- [ ] **Step 1: Write the failing tests**
```kotlin
@Test fun parsesBasicCrlfFile() {
  val r = parseSrt("1\r\n00:00:01,000 --> 00:00:02,500\r\nIch bin.\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nDu auch!\r\n".toByteArray())
  assertEquals(listOf(Cue(1000, 2500, "Ich bin.", false), Cue(3000, 4000, "Du auch!", false)), (r as SrtResult.Parsed).cues)
}
@Test fun stripsBomAndAcceptsDotMillisAndNoIndex() {
  val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "00:00:01.200 --> 00:00:02.000\nÜber.\n".toByteArray()
  assertEquals(Cue(1200, 2000, "Über.", false), (parseSrt(bytes) as SrtResult.Parsed).cues.single())
}
@Test fun fallsBackToWindows1252() {
  val bytes = "1\n00:00:01,000 --> 00:00:02,000\nGrüße.\n".toByteArray(Charsets.ISO_8859_1)   // ü = 0xFC, not valid UTF-8
  assertEquals("Grüße.", (parseSrt(bytes) as SrtResult.Parsed).cues.single().text)
}
@Test fun joinsMultilineStripsTagsAndFlagsPartial() {
  val c = (parseSrt("1\n00:00:01,000 --> 00:00:02,000\n<i>und dann</i>\n{\\an8}ging er\n".toByteArray()) as SrtResult.Parsed).cues.single()
  assertEquals("und dann ging er", c.text); assertTrue(c.maybePartial)
}
@Test fun closingQuoteAfterPeriodIsNotPartial() { /* text »Ja.« → maybePartial false */ }
@Test fun skipsBrokenBlocksAndSortsByStart() { /* a block without a timing line, an empty-text block, end<start, and out-of-order cues → only the valid cues, sorted */ }
@Test fun garbageIsUnreadableAndEmptyIsEmpty() {
  assertEquals(SrtResult.Unreadable, parseSrt("hello world".toByteArray()))
  assertEquals(SrtResult.Parsed(emptyList()), parseSrt(ByteArray(0)))
}
@Test fun hoursAboveNineAndLongFiles() { /* "10:00:00,001 --> 10:00:01,000" → startMs 36_000_001 */ }
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.transcript.SrtTest"`. Expected: FAIL (unresolved reference).
- [ ] **Step 3:** Implement `Srt.kt`. Use `Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)` for the strict attempt.
- [ ] **Step 4:** Run the tests. Expected: 8 passed.
- [ ] **Step 5:** Commit with `feat(transcript): tolerant SRT parser`.

---

### Task 3: Transcript index and word tokenizer

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/transcript/Transcript.kt`, `android/app/src/main/java/app/vsmobile/transcript/Tokens.kt`, `android/app/src/test/java/app/vsmobile/transcript/TranscriptTest.kt`, `android/app/src/test/java/app/vsmobile/transcript/TokensTest.kt`

**Interfaces:**
- Consumes: `Cue` (Task 2)
- Produces:
  - `class Transcript(val cues: List<Cue>)` with:
    - `fun indexAt(positionMs: Long): Int`, which returns the index of the last cue with `startMs <= positionMs`, or `-1` (binary search)
    - `fun previousStart(positionMs: Long): Long?`, which gives the start of the current cue if more than 1500 ms have passed since it began, otherwise the previous cue's start
    - `fun nextStart(positionMs: Long): Long?`
  - `data class Token(val text: String, val start: Int, val end: Int, val isWord: Boolean)`
  - `fun tokenize(text: String): List<Token>`. Words are maximal runs of letters, digits, `-` or `'` that contain at least one letter or digit. Everything else becomes non-word tokens, and the tokens together cover the whole string.
  - `data class WordTap(val chapterIndex: Int, val cueIndex: Int, val cue: Cue, val tokenIndex: Int, val word: String)` (used by Task 8 and plan A3)

- [ ] **Step 1: Write the failing tests**
```kotlin
val t = Transcript(listOf(Cue(1000, 2000, "A.", false), Cue(3000, 4000, "B.", false), Cue(6000, 7000, "C.", false)))
@Test fun indexAtCoversGapsAndEdges() {
  assertEquals(-1, t.indexAt(999)); assertEquals(0, t.indexAt(1000)); assertEquals(0, t.indexAt(2500))   // gap → stays on last started
  assertEquals(2, t.indexAt(99_999)); assertEquals(-1, Transcript(emptyList()).indexAt(5000))
}
@Test fun previousAndNextStart() {
  assertEquals(3000L, t.previousStart(4600))   // >1.5 s into cue 1 → restart cue 1
  assertEquals(1000L, t.previousStart(3500))   // <1.5 s → previous cue
  assertEquals(6000L, t.nextStart(3500)); assertNull(t.nextStart(6500)); assertEquals(1000L, t.nextStart(0))
  assertNull(Transcript(emptyList()).nextStart(0))
}
@Test fun tokenizeGermanSentence() {
  val toks = tokenize("»Er fängt's an, z.B. 3-mal…«")
  assertEquals(listOf("Er", "fängt's", "an", "z", "B", "3-mal"), toks.filter { it.isWord }.map { it.text })
  assertEquals("»Er fängt's an, z.B. 3-mal…«", toks.joinToString("") { it.text })
}
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.transcript.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement both files.
- [ ] **Step 4:** Run the tests. Expected: they pass, along with SrtTest.
- [ ] **Step 5:** Commit with `feat(transcript): cue index, sentence navigation and tokenizer`.

---

### Task 4: Natural order and library scanner

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/library/NaturalOrder.kt`, `android/app/src/main/java/app/vsmobile/library/Library.kt`, `android/app/src/test/java/app/vsmobile/library/NaturalOrderTest.kt`, `android/app/src/test/java/app/vsmobile/library/LibraryScannerTest.kt`

**Interfaces:**
- Produces:
  - `val naturalOrder: Comparator<String>`. It is case-insensitive, and digit runs compare numerically (leading zeros are ignored; ties fall back to the raw string).
  - `interface FileNode { val name: String; val uri: String; val isDirectory: Boolean; val lastModified: Long; fun children(): List<FileNode> }`
  - `enum class TranscriptStatus { READY, MISSING, STALE }`
  - `data class Chapter(val name: String, val mp3Uri: String, val srtUri: String?, val status: TranscriptStatus)`, where `name` is the mp3 name without the extension
  - `data class Book(val id: String, val title: String, val chapters: List<Chapter>, val coverUri: String?)`. The `id` is the root's uri plus `"/"` plus the relative folder path, which is stable across scans.
  - `fun scanLibrary(roots: List<FileNode>): List<Book>`. Books are sorted by `naturalOrder` on the title. `coverUri` is the first of `cover.jpg`, `cover.png`, `folder.jpg` or `folder.png` found case-insensitively, or null (embedded art is read later by the player).

- [ ] **Step 1: Write the failing tests** with an in-memory `FakeNode(name, children = …, lastModified = …)`:
```kotlin
@Test fun naturalOrderSortsNumbersNumerically() {
  assertEquals(listOf("01 - Intro", "02 - Start", "Kapitel 2", "Kapitel 10", "kapitel 11"),
    listOf("Kapitel 10", "kapitel 11", "02 - Start", "Kapitel 2", "01 - Intro").sortedWith(naturalOrder))
}
@Test fun eachFolderWithMp3sIsABookInNaturalOrder() { /* root/Der Marsianer/{Kapitel 10.mp3, Kapitel 2.mp3} → one book "Der Marsianer", chapters [Kapitel 2, Kapitel 10] */ }
@Test fun nestedFoldersAndRootLevelMp3s() { /* root/Podcasts/Show A/ep1.mp3 → book "Show A"; root/loose.mp3 → book titled by the root name */ }
@Test fun hiddenFoldersAreNeverScanned() { /* root/.stversions/Der Marsianer/Kapitel 1~2024.mp3 and root/.stfolder/ → no books from them */ }
@Test fun srtPairingStatusAndCaseInsensitiveExtension() {
  // "Kapitel 1.mp3"(t=100) + "Kapitel 1.SRT"(t=200) → READY; "Kapitel 2.mp3"(t=300) + "Kapitel 2.srt"(t=100) → STALE;
  // "Kapitel 3.mp3" alone → MISSING; "Kapitel 4.srt" with no mp3 → ignored; "kapitel 1.srt" (different case base) does NOT pair with "Kapitel 1.mp3"
}
@Test fun coverDetection() { /* Folder.JPG → coverUri set */ }
@Test fun nonMp3FilesIgnored() { /* .m4b, .txt, .vsieve.json → not chapters */ }
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.library.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement both files. Recursion is depth-first, and each directory's `children()` is called exactly once.
- [ ] **Step 4:** Run the tests. Expected: they pass.
- [ ] **Step 5:** Commit with `feat(library): natural order and folder-to-book scanner`.

---

### Task 5: Library folders (SAF), settings store, and the library screen

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/library/SafFileNode.kt`, `android/app/src/main/java/app/vsmobile/settings/PlayerSettings.kt`, `android/app/src/main/java/app/vsmobile/library/LibraryRepository.kt`, `android/app/src/main/java/app/vsmobile/ui/library/LibraryScreen.kt`, `android/app/src/main/java/app/vsmobile/ui/library/LibraryViewModel.kt`, `android/app/src/main/java/app/vsmobile/ui/settings/PlayerSettingsScreen.kt`, `android/app/src/main/java/app/vsmobile/ui/AppNav.kt`, `android/app/src/test/java/app/vsmobile/settings/PlayerSettingsTest.kt`
- Modify: `MainActivity.kt` (host `AppNav`)

**Interfaces:**
- Consumes: `FileNode`, `scanLibrary`, `Book` (Task 4)
- Produces:
  - `class SafFileNode(context: Context, treeUri: Uri, documentId: String, …) : FileNode`. It uses a single `DocumentsContract` children query per directory (columns: id, display name, mime type, last modified). Don't use `DocumentFile.listFiles()` per file, which is too slow on big libraries.
  - `data class PlayerPrefs(val libraryRoots: List<String>, val skipSeconds: Int = 15, val defaultSpeed: Float = 1.0f, val autoPauseOnTap: Boolean = true)`
  - `class PlayerSettings(dataStore: DataStore<Preferences>)` with `val prefs: Flow<PlayerPrefs>`, `suspend fun addRoot(uri: String)`, `suspend fun removeRoot(uri: String)`, `suspend fun setSkipSeconds(s: Int)`, `suspend fun setDefaultSpeed(x: Float)` and `suspend fun setAutoPause(b: Boolean)`. Speed is clamped to 0.5–3.0, and skip to 5–60.
  - `class LibraryRepository(context, settings)` with `val books: StateFlow<List<Book>>` and `suspend fun rescan()`. The scan runs on `Dispatchers.IO`, at app start, after root changes, and on pull-to-refresh.
  - Navigation routes: `library`, `player/{bookId}` (Task 8 fills it in), `settings/player`.
- UI:
  - The library screen is a list of books, each with a cover thumbnail (or initials), the title, the chapter count, and an `.srt` summary such as "12/14 transcripts, 1 stale".
  - It has an empty state with an "Add library folder" button (`OpenDocumentTree` + `takePersistableUriPermission(READ)`), plus pull-to-refresh.
  - The player settings screen has the roots list (add/remove), skip seconds, default speed and auto-pause.

- [ ] **Step 1: Write the failing tests** (Robolectric, with DataStore in a temp file):
```kotlin
@Test fun defaultsMatchSpec() = runTest { assertEquals(PlayerPrefs(emptyList(), 15, 1.0f, true), settings.prefs.first()) }
@Test fun rootsAddRemoveAndDeduplicate() = runTest { /* add A, add A, add B, remove A → [B] */ }
@Test fun clamping() = runTest { /* setDefaultSpeed(5f) → 3.0f; setSkipSeconds(1) → 5 */ }
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.settings.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement the settings, SafFileNode, the repository and the screens.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: tests pass, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit with `feat(library): SAF library folders, player settings and library screen`.

---

### Task 6: Per-book state and bookmarks (Room)

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/data/AppDatabase.kt`, `android/app/src/main/java/app/vsmobile/data/BookStateDao.kt`, `android/app/src/main/java/app/vsmobile/data/BookmarkDao.kt`, `android/app/src/main/java/app/vsmobile/data/BookStateRepository.kt`, `android/app/src/test/java/app/vsmobile/data/BookStateRepositoryTest.kt`

**Interfaces:**
- Produces:
  - `@Entity data class BookState(@PrimaryKey val bookId: String, val chapterIndex: Int, val positionMs: Long, val speed: Float, val finished: Boolean, val updatedAt: Long)`
  - `@Entity data class Bookmark(@PrimaryKey(autoGenerate = true) val id: Long = 0, val bookId: String, val chapterIndex: Int, val positionMs: Long, val cueText: String?, val createdAt: Long)`
  - `class BookStateRepository(db: AppDatabase, clock: () -> Long = System::currentTimeMillis)` with:
    - `suspend fun load(bookId: String): BookState?`
    - `suspend fun savePosition(bookId: String, chapterIndex: Int, positionMs: Long, speed: Float)`, an upsert that keeps `finished`
    - `suspend fun setFinished(bookId: String, finished: Boolean)`
    - `fun bookmarks(bookId: String): Flow<List<Bookmark>>`, newest first
    - `suspend fun addBookmark(bookId: String, chapterIndex: Int, positionMs: Long, cueText: String?)`
    - `suspend fun deleteBookmark(id: Long)`
  - The database name is `vsmobile.db` at version 1. Export the schema to `android/app/schemas/`.

- [ ] **Step 1: Write the failing tests** (Robolectric, in-memory Room):
```kotlin
@Test fun saveThenLoadRestoresPosition() = runTest { repo.savePosition("b", 3, 61_000, 1.2f); assertEquals(BookState("b", 3, 61_000, 1.2f, false, NOW), repo.load("b")) }
@Test fun savePositionKeepsFinishedFlag() = runTest { /* setFinished(true) then savePosition → finished still true */ }
@Test fun unknownBookIsNull() = runTest { assertNull(repo.load("nope")) }
@Test fun bookmarksNewestFirstAndDelete() = runTest { /* add two with clock 1 and 2 → [2,1]; delete → [1] */ }
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.data.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement Room, using KSP for the compiler.
- [ ] **Step 4:** Run the tests. Expected: they pass.
- [ ] **Step 5:** Commit with `feat(data): per-book playback state and bookmarks in Room`.

---

### Task 7: Playback service, position saver and sleep timer

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/playback/PlaybackService.kt`, `android/app/src/main/java/app/vsmobile/playback/PositionSaver.kt`, `android/app/src/main/java/app/vsmobile/playback/SleepTimer.kt`, `android/app/src/main/java/app/vsmobile/playback/PlayerConnection.kt`, `android/app/src/test/java/app/vsmobile/playback/PositionSaverTest.kt`, `android/app/src/test/java/app/vsmobile/playback/SleepTimerTest.kt`
- Modify: `AndroidManifest.xml` (the service with `foregroundServiceType="mediaPlayback"`, the `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `POST_NOTIFICATIONS` permissions, and the MediaSessionService intent filter)

**Interfaces:**
- Consumes: `Book`, `Chapter` (Task 4), `BookStateRepository` (Task 6), `PlayerSettings` (Task 5)
- Produces:
  - `class PositionSaver(intervalMs: Long = 5_000, clock: () -> Long, save: suspend (chapterIndex: Int, positionMs: Long) -> Unit)` with:
    - `suspend fun onTick(isPlaying: Boolean, chapterIndex: Int, positionMs: Long)`, which saves when playing and at least `intervalMs` has passed since the last save
    - `suspend fun onPauseOrStop(chapterIndex: Int, positionMs: Long)`, which always saves
    - `suspend fun onChapterChanged(newIndex: Int)`, which saves position 0 for the new chapter
  - `class SleepTimer(clock: () -> Long)` with `fun start(durationMs: Long)`, `fun extend(ms: Long)`, `fun cancel()`, `fun remainingMs(): Long?` and `fun isExpired(): Boolean`. The UI presets are 5, 10, 15, 30 and 60 minutes, plus "end of chapter", which is a flag the service handles.
  - `PlaybackService : MediaSessionService`:
    - It hosts one ExoPlayer with audio focus and becoming-noisy handling enabled, and a `MediaSession`.
    - The playlist is the book's chapters, as `MediaItem`s with `mediaId = "$bookId#$index"`, the URI being the SAF mp3 uri, and the title being the chapter name.
    - Speed comes from `PlaybackParameters(speed)`, with pitch kept by default.
    - A 1 s ticker calls `PositionSaver.onTick` and checks the sleep timer, pausing when it expires.
    - A custom session command `ACTION_BOOKMARK_SENTENCE` (also shown as a notification button) stores a `Bookmark` at the current position. `cueText` is null here; Task 8 fills it in when the transcript is loaded.
  - `class PlayerConnection(context)`, the UI-side wrapper around a `MediaController`. It has:
    - `val state: StateFlow<PlayerUiState>`, where `PlayerUiState(bookId: String?, chapterIndex: Int, positionMs: Long, durationMs: Long, isPlaying: Boolean, speed: Float, sleepRemainingMs: Long?)`, polled every 200 ms while the UI is visible
    - `fun openBook(book: Book)`, which restores the saved chapter, position and speed, or else chapter 0 at 0 ms with the default speed
    - `fun playPause()`, `fun seekTo(ms: Long)`, `fun skip(deltaMs: Long)`, `fun setSpeed(x: Float)`, `fun seekChapter(index: Int)`, `fun setSleep(durationMs: Long?)`, `fun setSleepEndOfChapter()` and `fun bookmark()`

- [ ] **Step 1: Write the failing tests**
```kotlin
@Test fun savesEvery5sOnlyWhilePlaying() = runTest {
  // clock 0: onTick(true,0,0) → save; clock 4_000: onTick(true,0,4_000) → no save; clock 5_000 → save; clock 20_000 onTick(false,…) → no save
}
@Test fun pauseAlwaysSavesAndChapterChangeSavesZero() = runTest { /* onPauseOrStop(2, 7_000) → save(2,7_000); onChapterChanged(3) → save(3,0) */ }
@Test fun sleepTimerCountsDownExtendsAndCancels() {
  // start(10_000) at t=0 → remaining at t=4_000 is 6_000; extend(5_000) → 11_000; at t=15_001 isExpired; cancel → remaining null, not expired
}
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.playback.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement the saver and timer, then the service and connection.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: the tests pass and the build succeeds.
- [ ] **Step 5:** Commit with `feat(playback): Media3 service with resume, speed, sleep timer and bookmarks`.

---

### Task 8: Player screen with the live transcript

**Files:**
- Create: `android/app/src/main/java/app/vsmobile/ui/player/PlayerScreen.kt`, `android/app/src/main/java/app/vsmobile/ui/player/PlayerViewModel.kt`, `android/app/src/main/java/app/vsmobile/ui/player/TranscriptView.kt`, `android/app/src/main/java/app/vsmobile/ui/player/FollowState.kt`, `android/app/src/main/java/app/vsmobile/ui/player/WordTapSheet.kt`, `android/app/src/test/java/app/vsmobile/ui/player/FollowStateTest.kt`, `android/app/src/test/java/app/vsmobile/ui/player/TranscriptViewTest.kt`
- Modify: `AppNav.kt` (the `player/{bookId}` route), `LibraryScreen.kt` (tapping a book navigates there)

**Interfaces:**
- Consumes:
  - `PlayerConnection`, `PlayerUiState` (Task 7)
  - `parseSrt`, `SrtResult`, `Transcript`, `tokenize`, `WordTap` (Tasks 2–3)
  - `LibraryRepository` (Task 5)
  - `PlayerSettings.prefs.autoPauseOnTap`
- Produces:
  - `class FollowState` with `val following: Boolean`, `fun onUserScroll()` (sets following to false), `fun onFollowTapped()` (sets it to true) and `fun onCueChanged(): Boolean` (returns whether to auto-scroll, which is `following`)
  - `@Composable fun TranscriptView(cues: List<Cue>, currentIndex: Int, follow: FollowState, onSeekToCue: (Int) -> Unit, onWordTap: (cueIndex: Int, tokenIndex: Int, word: String) -> Unit, modifier: Modifier = Modifier)`. Each cue is a row with:
    - a leading tappable timestamp area, which seeks
    - its text rendered from `tokenize`, where each word is clickable (an annotated string or a FlowRow of tokens; builder's call)
    - the current cue highlighted with a coloured left bar and emphasised text
    - a "Follow" FAB shown when `!follow.following`
  - The `PlayerViewModel` does the following:
    - loads the chapter's transcript (reading the `srtUri` bytes via the ContentResolver on IO)
    - exposes `TranscriptUi = Loading | Missing | Unreadable | Ready(cues, stale: Boolean)`
    - maps the position to `currentIndex` with `Transcript.indexAt`
    - provides prev/next sentence via `previousStart`/`nextStart`
    - on a word tap, pauses if `autoPauseOnTap` and emits a `WordTap`
  - `WordTapSheet(tap: WordTap, onDismiss)` is a placeholder bottom sheet. It shows the sentence with the word in bold and the text "Mining arrives in plan A3".
  - The player screen layout:
    - top: the book title and chapter name, plus a chapter picker
    - middle: the transcript, or a status message ("No transcript (X.srt not found)", "Transcript unreadable", or a "Transcript older than audio" chip above the transcript)
    - bottom: a seek bar, then the controls ⏮ chapter, ◀◀ skip, ◀| previous sentence, ▶/⏸, |▶ next sentence, skip ▶▶ and ⏭ chapter, plus speed and sleep-timer buttons and a bookmark button
  - The bookmark from this screen passes the current cue text.

- [ ] **Step 1: Write the failing tests**
```kotlin
@Test fun followPausesOnScrollAndResumesOnTap() { val f = FollowState(); assertTrue(f.onCueChanged()); f.onUserScroll(); assertFalse(f.onCueChanged()); f.onFollowTapped(); assertTrue(f.onCueChanged()) }
// TranscriptViewTest (Robolectric + createComposeRule):
@Test fun tappingAWordReportsCueTokenAndWord() { /* cues ["Ich bin.", "Er fängt an."]; click node with text "fängt" → onWordTap(1, <index of "fängt" in tokenize>, "fängt") */ }
@Test fun tappingTimestampSeeksToCue() { /* click the timestamp of cue 1 → onSeekToCue(1) */ }
@Test fun followButtonOnlyWhenNotFollowing() { /* FollowState after onUserScroll → "Follow" visible; default → not present */ }
```
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.ui.player.*"`. Expected: FAIL.
- [ ] **Step 3:** Implement the player screen, view model, transcript view, follow state and sheet. Make words findable in tests: give each clickable word a `testTag("word-$cueIndex-$tokenIndex")` and text semantics, or the equivalent.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: all tests pass, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit with `feat(player): player screen with synced SRT transcript and word taps`.
