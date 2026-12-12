# Plan A2 — AnkiConnect client and Status page

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The app talks to AnkiConnect Android, shows a Syncthing-style Status page (with a status dot in the app bar), and has a working Anki settings tab (deck, note type, field mapping, Sentence-audio field, and "Use default note type" through AnkiDroid's API).

**Architecture:** A small JSON-over-HTTP client (`anki/AnkiConnect.kt`) behind a `Transport` interface, so tests use a fake. A `StatusMonitor` polls `version` while the app is in the foreground and keeps 30 minutes of check history in memory. Anki settings live in DataStore next to the player settings. The configuration check is a pure function. The Status screen and the Anki settings screen are Compose screens reached from the app bar.

**Tech Stack:** Kotlin, Compose M3, DataStore Preferences, kotlinx-serialization-json (the `JsonElement` API only, no compiler plugin), `HttpURLConnection`, androidx.lifecycle:lifecycle-process (ProcessLifecycleOwner), the AnkiDroid API library (`com.ichi2.anki.api.AddContentApi`), JUnit 4, Robolectric.

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md (§5 constraints, §6.5 Status page, §6.6 default note type, §7 Anki tab, §7.1 Anki values)

## Global Constraints

- Package `app.vsmobile`. New code goes under `app/vsmobile/anki/`, `app/vsmobile/status/`, `app/vsmobile/settings/` and `app/vsmobile/ui/{status,settings}/`. minSdk 29, compileSdk/targetSdk 36. No library that needs compileSdk 37.
- Only these AnkiConnect actions may be called: `version`, `deckNames`, `deckNamesAndIds`, `modelNames`, `modelNamesAndIds`, `modelFieldNames`, `findNotes`, `guiBrowse`, `canAddNotes`, `addNote`, `updateNoteFields`, `storeMediaFile`, `notesInfo`, `multi`. Never `createModel`, `createDeck`, `findCards`, `cardsInfo`. Never rely on `canAddNotesWithErrorDetail`.
- A response body that isn't JSON (AnkiConnect Android returns the plain text `AnkiConnect v.6` for an unknown action) is an `AnkiError.Protocol`, never a crash.
- Every request body carries `"version": 6`. A response `{"result": …, "error": null}` is success, and a non-null `error` string is `AnkiError.Api(message)`. A bare JSON value with no `result`/`error` keys is accepted as the result (some AnkiConnect builds reply that way to `version`).
- Defaults (spec §7.1): enabled = true; API URL `http://127.0.0.1:8765`; deck `Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer`; tags `vocabsieve`; note type `vocabsieve-notes`; fields Sentence→`Sentence`, Word→`Word`, Definition→`Definition`, Definition#2→`Definition#2`, Pronunciation→disabled, Image→disabled, Sentence audio→disabled. "Disabled" is stored as an empty string.
- Polling: `version` every 5 s while the app process is in the foreground (ProcessLifecycleOwner STARTED). None in the background. History keeps the last 30 minutes of checks.
- AnkiConnect Android package: `com.kamwithk.ankiconnectandroid` (launcher `com.kamwithk.ankiconnectandroid.MainActivity`). AnkiDroid package: `com.ichi2.anki`. API permission: `com.ichi2.anki.permission.READ_WRITE_DATABASE`, requested at runtime before any AddContentApi call.
- The manifest gains `INTERNET`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `android:usesCleartextTraffic="true"` (the API URL is user-configurable plain HTTP, possibly a LAN host), and `<queries>` for both packages.
- Status colours: Connected green `#2E7D32`, Unreachable or error red `#C62828`, Unknown or checking grey `#9E9E9E`, configuration warning amber `#F9A825`.
- The release build is R8-minified. New reflection-based code needs keep rules, and nothing new may break `assembleRelease`.

## Review Focus

1. **AnkiConnect is not running** (connection refused or timeout): the client returns `AnkiError.Unreachable` within the 3 s connect timeout, the dot goes red, and nothing crashes or hangs the UI. *(tested in Task 1 and Task 3)*
2. **Non-JSON or odd responses** (`AnkiConnect v.6`, an empty body, HTML from a wrong port): these become `AnkiError.Protocol` with the first 80 characters of the body in the message. *(Task 1)*
3. **The user edits the API URL** (trailing slash, missing `http://`, a LAN IP): the URL is normalised (trimmed, `http://` added if no scheme, trailing `/` removed), and polling uses the new URL on the next tick without an app restart. *(Task 2 and Task 3)*
4. **The configured note type is missing a mapped field, or the deck doesn't exist yet:** the configuration check lists every problem by name (e.g. `Field "Definition#2" not in note type "vocabsieve-notes"`). Disabled (empty) mappings are not checked. *(Task 2)*
5. **AnkiDroid isn't installed, or the API permission is denied,** when the user presses "Use default note type": a clear message, no crash, and no partial note type. *(Task 5)*

---

### Task 1: AnkiConnect client

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (add `org.jetbrains.kotlinx:kotlinx-serialization-json` 1.9.x or the newest compatible with Kotlin 2.4; no serialization plugin)
- Modify: `app/src/main/AndroidManifest.xml` (INTERNET, usesCleartextTraffic)
- Create: `app/src/main/java/app/vsmobile/anki/Transport.kt`, `app/src/main/java/app/vsmobile/anki/AnkiConnect.kt`
- Test: `app/src/test/java/app/vsmobile/anki/AnkiConnectTest.kt`, `app/src/test/java/app/vsmobile/anki/HttpTransportTest.kt`

**Interfaces:**
- Produces:
  - `interface Transport { suspend fun post(url: String, body: String, timeoutMs: Int): String }`. It throws `java.io.IOException` on connection failure.
  - `class HttpTransport : Transport` uses HttpURLConnection on `Dispatchers.IO`, connect timeout 3000 ms, read timeout = `timeoutMs`, `Content-Type: application/json; charset=utf-8`, and reads the body as UTF-8. A non-2xx status still returns the body.
  - `sealed class AnkiError(message: String) : Exception(message)` with subclasses `Unreachable(cause: Throwable)`, `Protocol(bodyPreview: String)` and `Api(apiMessage: String)`.
  - `class AnkiConnect(private val transport: Transport, private val url: () -> String)`. Every method is `suspend` and returns `Result<T>`, with failures as `AnkiError`:
    - `version(): Result<Int>`
    - `deckNames(): Result<List<String>>`
    - `modelNames(): Result<List<String>>`
    - `modelFieldNames(model: String): Result<List<String>>`
    - `findNotes(query: String): Result<List<Long>>`
    - `notesInfo(ids: List<Long>): Result<List<NoteInfo>>`, where `data class NoteInfo(val noteId: Long, val fields: Map<String, String>)`
    - `canAddNotes(notes: List<NewNote>): Result<List<Boolean>>`
    - `addNote(note: NewNote): Result<Long>`
    - `storeMediaFile(filename: String, base64: String): Result<String>`
    - `guiBrowse(query: String): Result<Unit>`
  - `data class NewNote(val deck: String, val model: String, val fields: Map<String, String>, val tags: List<String>, val audio: List<MediaAttachment> = emptyList(), val picture: List<MediaAttachment> = emptyList(), val allowDuplicate: Boolean = false)` and `data class MediaAttachment(val filename: String, val base64: String, val fields: List<String>)`. `addNote` sends these as AnkiConnect's `note` object with `options.allowDuplicate`, plus `audio` and `picture` arrays of `{filename, data, fields}`.
  - Timeouts: 5000 ms for `version`, 15000 ms for queries, and 60000 ms for `addNote` and `storeMediaFile`.

- [ ] **Step 1: Write the failing tests** in `AnkiConnectTest.kt`, using a `FakeTransport(var reply: (String) -> String)` that records the last request body:
  - `versionParsesEnvelope`: reply `{"result":6,"error":null}` gives `version()` = `Result.success(6)`. The recorded request JSON has `"action":"version"` and `"version":6`.
  - `versionAcceptsBareValue`: reply `6` gives success(6).
  - `apiErrorIsTyped`: reply `{"result":null,"error":"model was not found: x"}` makes `modelFieldNames("x")` fail with `AnkiError.Api` whose message contains `model was not found`.
  - `plainTextIsProtocolError`: reply `AnkiConnect v.6` fails with `AnkiError.Protocol` whose message contains `AnkiConnect v.6`. Reply `""` also gives Protocol.
  - `ioExceptionIsUnreachable`: the transport throws `java.net.ConnectException` and the call fails with `AnkiError.Unreachable`.
  - `addNoteBuildsAnkiConnectShape`: `addNote(NewNote(deck="D", model="M", fields=mapOf("Sentence" to "Er <b>kommt</b>."), tags=listOf("vocabsieve","Testbuch"), audio=listOf(MediaAttachment("vs_1.mp3","AAAA", listOf("Sentence audio")))))` with reply `{"result":1700000000000,"error":null}` returns 1700000000000. The request has `params.note.deckName == "D"`, `params.note.modelName == "M"`, `params.note.fields.Sentence == "Er <b>kommt</b>."`, `params.note.tags == ["vocabsieve","Testbuch"]`, `params.note.options.allowDuplicate == false`, and `params.note.audio[0] == {"filename":"vs_1.mp3","data":"AAAA","fields":["Sentence audio"]}`.
  - `notesInfoParsesFields`: reply `{"result":[{"noteId":5,"fields":{"Word":{"value":"kommen","order":0}}}],"error":null}` gives `[NoteInfo(5, mapOf("Word" to "kommen"))]`.
  - `umlautsRoundTrip`: `deckNames()` with reply `{"result":["Übung::Straße"],"error":null}` gives `["Übung::Straße"]`.
- [ ] **Step 2:** Run `./gradlew testDebugUnitTest --tests "app.vsmobile.anki.*"`. Expected: compilation FAILS (no AnkiConnect).
- [ ] **Step 3: Implement** `Transport.kt` and `AnkiConnect.kt`. Build bodies with `buildJsonObject`, and parse with `Json.parseToJsonElement` inside a try that maps `SerializationException`/`IllegalArgumentException` to `Protocol`. Add the INTERNET permission and `android:usesCleartextTraffic="true"` to the manifest.
- [ ] **Step 4: Write `HttpTransportTest.kt`.** Start a `com.sun.net.httpserver.HttpServer` on port 0 that echoes the request body back with status 200. `HttpTransport().post("http://127.0.0.1:$port", "{\"a\":\"ä\"}", 5000)` returns `{"a":"ä"}`. A second test posts to a port with nothing listening (bind a ServerSocket, close it, reuse its port) and asserts it throws `IOException` within 4 s.
- [ ] **Step 5:** Run `./gradlew testDebugUnitTest assembleRelease`. Expected: all tests PASS and the release build succeeds.
- [ ] **Step 6: Commit** `feat(anki): AnkiConnect client with typed errors`.

### Task 2: Anki settings and the configuration check

**Files:**
- Create: `app/src/main/java/app/vsmobile/settings/AnkiSettings.kt`, `app/src/main/java/app/vsmobile/anki/ConfigCheck.kt`
- Modify: `app/src/main/java/app/vsmobile/AppContainer.kt` (add `ankiSettings`, `ankiConnect`; the same `settingsDataStore`)
- Test: `app/src/test/java/app/vsmobile/settings/AnkiSettingsTest.kt`, `app/src/test/java/app/vsmobile/anki/ConfigCheckTest.kt`

**Interfaces:**
- Consumes: `AnkiConnect` (Task 1).
- Produces:
  - `data class FieldMap(val sentence: String = "Sentence", val word: String = "Word", val definition: String = "Definition", val definition2: String = "Definition#2", val pronunciation: String = "", val image: String = "", val sentenceAudio: String = "")`, where `""` means disabled. It has `fun mapped(): List<Pair<String, String>>` returning (role label, field name) for the non-empty ones, with the role labels `Sentence`, `Word`, `Definition`, `Definition#2`, `Pronunciation`, `Image` and `Sentence audio`.
  - `data class AnkiPrefs(val enabled: Boolean = true, val apiUrl: String = "http://127.0.0.1:8765", val deck: String = "Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer", val tags: String = "vocabsieve", val noteType: String = "vocabsieve-notes", val fields: FieldMap = FieldMap())`
  - `class AnkiSettings(dataStore: DataStore<Preferences>)` with `val prefs: Flow<AnkiPrefs>` and the suspend setters `setEnabled`, `setApiUrl` (stores `normalizeApiUrl`), `setDeck`, `setTags`, `setNoteType` and `setFields(FieldMap)`. Keys are prefixed `anki_`.
  - `fun normalizeApiUrl(raw: String): String`
  - `sealed class ConfigIssue(val message: String)` with `DeckMissing(deck)` → `Deck "<deck>" not found in Anki`, `NoteTypeMissing(model)` → `Note type "<model>" not found in Anki`, and `FieldMissing(role, field, model)` → `Field "<field>" (<role>) not in note type "<model>"`
  - `suspend fun checkAnkiConfig(client: AnkiConnect, prefs: AnkiPrefs): Result<List<ConfigIssue>>`. It is a failure only if AnkiConnect itself fails. The note type's fields are fetched only when the note type exists. The pure core is `fun configIssues(decks: List<String>, models: List<String>, modelFields: List<String>?, prefs: AnkiPrefs): List<ConfigIssue>`.
  - `AnkiSettings.apiUrlNow(): String` reads a `@Volatile` cache that `fun track(scope: CoroutineScope)` keeps up to date by collecting `prefs`. It is the default URL until the first emission. `AppContainer` creates an app scope (`SupervisorJob() + Dispatchers.Default`), calls `ankiSettings.track(appScope)`, and sets `ankiConnect = AnkiConnect(HttpTransport(), ankiSettings::apiUrlNow)`. Tests build the client the same way.

- [ ] **Step 1: Write the failing tests:**
  - `normalizeApiUrl`: `" 127.0.0.1:8765/ "` gives `"http://127.0.0.1:8765"`. `"http://192.168.1.5:8765"` is unchanged. `"https://x:1/"` gives `"https://x:1"`. `""` gives `"http://127.0.0.1:8765"`.
  - `AnkiSettingsTest.defaultsMatchDesktop` (a Robolectric or temp-file DataStore via `PreferenceDataStoreFactory.create(scope) { tmpFile }`): the first emitted `AnkiPrefs` equals `AnkiPrefs()` with the exact §7.1 strings above. Then `setApiUrl("10.0.0.2:8765/")` makes the next emission's `apiUrl` `"http://10.0.0.2:8765"`, and `setFields(FieldMap(sentenceAudio = "Audio"))` round-trips.
  - `ConfigCheckTest`:
    - all present gives an empty list
    - deck absent gives `[DeckMissing]` with the exact message `Deck "Language Learning::German::GERMAN Sentence Mining::Books::Der Marsianer" not found in Anki`
    - note type absent gives `NoteTypeMissing`, with no field issues and `modelFields` null
    - fields `["Sentence","Word","Definition"]` give exactly one issue, `Field "Definition#2" (Definition#2) not in note type "vocabsieve-notes"`
    - `pronunciation = ""` is never reported
    - `sentenceAudio = "Audio"` missing is reported with the role `Sentence audio`
- [ ] **Step 2:** Run the tests. Expected: FAIL (unresolved references).
- [ ] **Step 3: Implement** AnkiSettings, normalizeApiUrl, the ConfigCheck functions and the AppContainer wiring.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(anki): Anki settings with desktop defaults and config check`.

### Task 3: StatusMonitor

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (add `androidx.lifecycle:lifecycle-process`, version.ref `lifecycle`)
- Create: `app/src/main/java/app/vsmobile/status/StatusMonitor.kt`, `app/src/main/java/app/vsmobile/status/CheckHistory.kt`
- Modify: `AppContainer.kt` (add `statusMonitor`), `VsApp.kt` (bind it to `ProcessLifecycleOwner`)
- Test: `app/src/test/java/app/vsmobile/status/StatusMonitorTest.kt`, `app/src/test/java/app/vsmobile/status/CheckHistoryTest.kt`

**Interfaces:**
- Consumes: `AnkiConnect`, `AnkiSettings`, `checkAnkiConfig` (Tasks 1–2).
- Produces:
  - `enum class Conn { UNKNOWN, CONNECTED, UNREACHABLE, ERROR }` (ERROR = it answered, but with a Protocol or Api error)
  - `data class Check(val atMs: Long, val conn: Conn, val latencyMs: Long?)`
  - `class CheckHistory(val windowMs: Long = 30 * 60_000L)`: `fun add(c: Check): CheckHistory` returns a new instance that drops checks older than `c.atMs - windowMs`; `val checks: List<Check>` is oldest first; `fun uptimeFraction(): Float` is the fraction CONNECTED, or 0f if empty.
  - `data class AnkiStatus(val conn: Conn = Conn.UNKNOWN, val apiUrl: String = "", val apiVersion: Int? = null, val latencyMs: Long? = null, val lastSeenMs: Long? = null, val lastError: String? = null, val history: CheckHistory = CheckHistory(), val configIssues: List<ConfigIssue>? = null, val configCheckedMs: Long? = null)`. `configIssues` null means not checked yet.
  - `class StatusMonitor(client: AnkiConnect, settings: AnkiSettings, scope: CoroutineScope, clock: () -> Long = System::currentTimeMillis, intervalMs: Long = 5000)` with:
    - `val status: StateFlow<AnkiStatus>`
    - `fun start()`, which is idempotent and begins the polling loop
    - `fun stop()`, which cancels the loop
    - `suspend fun checkNow()`, which runs one version check, plus a config check if connected
    - `suspend fun recheckConfig()`
  - The config check runs on the first CONNECTED check after start, on every transition into CONNECTED, and whenever the `AnkiPrefs` fields, deck or note type change. It does not run on every tick.
  - `val connected: Flow<Unit>` emits each time the connection goes from not-CONNECTED to CONNECTED. A3's outbox retries on this.
  - VsApp: `ProcessLifecycleOwner.get().lifecycle.addObserver(…)` calls `start()` on `onStart` and `stop()` on `onStop`.

- [ ] **Step 1: Write the failing tests** (runTest with a StandardTestDispatcher scope, a fake clock reading `testScheduler.currentTime`, a FakeTransport scripted per action, and a settings fake via a temp DataStore):
  - `CheckHistoryTest.dropsOlderThanWindow`: add checks at 0, 10 min, 31 min. The checks are those at 10 and 31 min. `uptimeFraction` with 3 CONNECTED of 4 is 0.75f.
  - `connectedUpdatesStatus`: version replies 6, `checkNow()` gives conn CONNECTED, apiVersion 6, a non-null `lastSeenMs` and a non-null latency.
  - `unreachableAfterConnected`: the transport throws ConnectException, so conn is UNREACHABLE, `lastSeenMs` keeps the earlier value, and `lastError` is non-null.
  - `protocolIsError`: reply `AnkiConnect v.6` to version gives conn ERROR.
  - `pollsEvery5sWhileStarted`: `start()`, `advanceTimeBy(15_001)`, version called 4 times (at 0, 5, 10 and 15 s); `stop()`, `advanceTimeBy(20_000)`, still 4.
  - `configCheckedOnConnectTransitionOnly`: deckNames call count is 1 after three CONNECTED ticks; it goes UNREACHABLE, then CONNECTED, and the count is 2. `connected` emitted twice.
  - `urlChangeTakesEffectNextTick`: `settings.setApiUrl("10.0.0.9:8765")`, advance 5 s, and the fake recorded the URL `http://10.0.0.9:8765`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Measure latency with `System.nanoTime` around `version()`. Map errors: Unreachable → UNREACHABLE; Protocol or Api → ERROR.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(status): StatusMonitor polling AnkiConnect with 30-min history`.

### Task 4: Status screen, app-bar dot and fix-it helpers

**Files:**
- Create: `app/src/main/java/app/vsmobile/ui/status/StatusScreen.kt`, `app/src/main/java/app/vsmobile/ui/status/StatusDot.kt`, `app/src/main/java/app/vsmobile/status/FixIt.kt`
- Modify: `app/src/main/java/app/vsmobile/ui/AppNav.kt` (route `status`; a `StatusDot` in the app-bar actions on every screen, which navigates to `status`), `AndroidManifest.xml` (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `<queries>` for `com.kamwithk.ankiconnectandroid` and `com.ichi2.anki`)
- Test: `app/src/test/java/app/vsmobile/ui/status/StatusScreenTest.kt` (Robolectric + compose ui-test), `app/src/test/java/app/vsmobile/status/TranscriptCountsTest.kt`

**Interfaces:**
- Consumes: `StatusMonitor.status` (Task 3), `LibraryRepository` books (A1: `Book.chapters`, each `Chapter.status: TranscriptStatus`; `LibraryRepository.books: StateFlow<List<Book>>`).
- Produces:
  - `@Composable fun StatusDot(conn: Conn, hasConfigIssues: Boolean, onClick: () -> Unit)`: a 12 dp circle using the Global Constraints colours (amber when CONNECTED but there are config issues), with contentDescription `Anki status: <Connected|Unreachable|Error|Checking>`.
  - `data class TranscriptCounts(val ready: Int, val missing: Int, val stale: Int)` and `fun transcriptCounts(books: List<Book>): TranscriptCounts`, which counts chapters.
  - `@Composable fun StatusScreen(status: AnkiStatus, counts: TranscriptCounts, onRetry: () -> Unit, onRecheckConfig: () -> Unit, fixIt: FixIt)`. It is a list of cards:
    1. **AnkiConnect:** a dot, then a state word (`Connected` / `Unreachable` / `Error` / `Checking…`), API URL, API version, latency `NN ms`, last seen (relative, e.g. `12 s ago`, `never`), the last error, and a history strip with one 4 dp bar per check (green, red or grey) over the 30-minute window, with the uptime percentage. A "Check now" button.
    2. **Anki configuration:** `All good: deck, note type and fields found` or one line per `ConfigIssue.message`; `Not checked yet` while null; a "Re-check" button.
    3. **Transcripts:** `N ready · N missing · N stale`.
    4. **Fix-it:** buttons `Open AnkiConnect Android`, `Battery optimisation: this app`, `Battery optimisation: AnkiConnect Android` and `Battery optimisation: AnkiDroid`. When UNREACHABLE, there is also a checklist: `Is AnkiConnect Android installed and its service started (open it and tap "Start service")?`, `Is AnkiDroid installed and opened at least once?`, `Is battery optimisation off for AnkiDroid and AnkiConnect Android?`, `Does the API URL in Anki settings match (default http://127.0.0.1:8765)?`
  - The Outbox, Last note and Tracking cards are added by A3/A5. They are not in this task.
  - `class FixIt(context: Context)` with:
    - `fun openAnkiConnect(): Boolean`, which uses the launch intent for the package and returns false (shown as "AnkiConnect Android is not installed") when it is missing
    - `fun batteryOptimisationForSelf()`, which uses `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` with `package:app.vsmobile`, falling back to `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`
    - `fun appDetails(pkg: String): Boolean`, which uses `ACTION_APPLICATION_DETAILS_SETTINGS` and returns false if the package is not installed
    - `fun isInstalled(pkg: String): Boolean`
  - The status screen collects with `collectAsStateWithLifecycle`.

- [ ] **Step 1: Write the failing tests:**
  - `transcriptCounts`: books with chapters READY, READY, MISSING, STALE across two books give `TranscriptCounts(2, 1, 1)`.
  - `StatusScreenTest.showsConnected`: status CONNECTED, apiVersion 6, latency 12, apiUrl `http://127.0.0.1:8765` shows the nodes `Connected`, `http://127.0.0.1:8765`, `12 ms` and the text `6` within the version row.
  - `showsConfigIssues`: `configIssues = [FieldMissing("Definition#2","Definition#2","vocabsieve-notes")]` shows that message's exact text.
  - `unreachableShowsChecklist`: conn UNREACHABLE shows text containing `Start service`. When CONNECTED, the checklist is absent.
  - `dotDescription`: `StatusDot(Conn.ERROR, false, {})` has contentDescription `Anki status: Error`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement** the screen, dot, FixIt, the manifest additions and the AppNav route. The app-bar dot appears on every route, including the player.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(status): Syncthing-style Status page with app-bar dot and fix-it helpers`.

### Task 5: Anki settings screen and "Use default note type"

**Files:**
- Modify: `gradle/libs.versions.toml`, `settings.gradle.kts` / `app/build.gradle.kts` (the AnkiDroid API dependency; see Step 0)
- Create: `app/src/main/java/app/vsmobile/anki/AnkiDroidModels.kt`, `app/src/main/java/app/vsmobile/ui/settings/AnkiSettingsScreen.kt`, `app/src/main/java/app/vsmobile/ui/settings/SettingsHome.kt`
- Modify: `AppNav.kt` (the app-bar "Settings" now opens the route `settings`, a list with `Player` → `settings/player` and `Anki` → `settings/anki`; A4 adds the other tabs to this list), `AndroidManifest.xml` (the READ_WRITE_DATABASE permission if the library doesn't merge it)
- Test: `app/src/test/java/app/vsmobile/anki/DefaultNoteTypeTest.kt`, `app/src/test/java/app/vsmobile/ui/settings/AnkiSettingsScreenTest.kt`

**Interfaces:**
- Consumes: `AnkiSettings`, `AnkiConnect` (deckNames, modelNames, modelFieldNames, guiBrowse), `StatusMonitor.recheckConfig()`.
- Produces:
  - `object DefaultNoteType` with:
    - `NAME = "vocabsieve-notes"`
    - `FIELDS = listOf("Sentence","Word","Definition","Definition#2","Pronunciation","Image","Sentence audio")`
    - `FRONT = "<div class=\"sentence\">{{Sentence}}</div>"` and `BACK = "{{FrontSide}}<hr id=answer><div class=\"word\">{{Word}}</div><div>{{Definition}}</div><div>{{Definition#2}}</div>{{Pronunciation}}{{Image}}{{Sentence audio}}"`
    - `CSS = ".card{font-family:sans-serif;font-size:20px;text-align:left}.sentence b{color:#1565C0}.word{font-size:24px;font-weight:bold}"`
    - `fun fieldMap(): FieldMap`, which maps every role to the same-named field (Pronunciation→`Pronunciation`, Image→`Image`, Sentence audio→`Sentence audio`)
  - `sealed class DefaultModelResult` with `Created(modelId: Long, deckCreated: Boolean)`, `AlreadyExists`, `AnkiDroidMissing`, `PermissionNeeded` and `Failed(message: String)`
  - `interface AnkiDroidGateway` with:
    - `fun isInstalled(): Boolean`
    - `fun hasPermission(): Boolean`
    - `fun modelNames(): Map<Long, String>?`
    - `fun deckNames(): Map<Long, String>?`
    - `fun addCustomModel(name: String, fields: List<String>, front: String, back: String, css: String): Long?`
    - `fun addDeck(name: String): Long?`
    The real implementation `AddContentApiGateway(context)` wraps `com.ichi2.anki.api.AddContentApi`.
  - `fun createDefaultNoteType(gw: AnkiDroidGateway, deck: String): DefaultModelResult`. The steps run in order: installed? → permission? → if NAME already exists, `AlreadyExists` → `addCustomModel` (null gives `Failed("AnkiDroid refused to create the note type")`) → if the deck is missing, `addDeck` → `Created`. On Created or AlreadyExists the screen sets `noteType = NAME` and `fields = DefaultNoteType.fieldMap()`, then calls `recheckConfig()`.
  - `AnkiSettingsScreen` shows:
    - a toggle for "Enable sending notes to Anki"
    - a text field for "AnkiConnect API", saved on focus loss or Done
    - the deck as an editable dropdown filled from `deckNames` (free text allowed)
    - "Default tags" as text
    - the note type as a dropdown from `modelNames`
    - a "Use default note type" button
    - seven field-mapping dropdowns (Sentence, Word, Definition, Definition#2, Pronunciation, Image, Sentence audio) listing `modelFieldNames(noteType)` plus `<disabled>`
    - "Preview in AnkiDroid" (`guiBrowse("deck:\"<deck>\"")`)
    When AnkiConnect is unreachable, the dropdowns show the stored values and a line `Can't reach AnkiConnect — lists unavailable`.
  - The runtime permission request uses `rememberLauncherForActivityResult(RequestPermission())` for `com.ichi2.anki.permission.READ_WRITE_DATABASE`. Grant → retry `createDefaultNoteType`. Denial → `AnkiDroid permission denied — can't create the note type`.

- [ ] **Step 0: Resolve the AnkiDroid API dependency.** Try Maven Central first (`com.ichi2.anki:api`, the newest version that resolves with compileSdk 36 and minSdk 29). Otherwise use JitPack `com.github.ankidroid:Anki-Android:api-v1.1.0` with `maven("https://jitpack.io")` in `settings.gradle.kts` `dependencyResolutionManagement`. Read the real `AddContentApi` signatures from the resolved jar's sources or bytecode (`addNewCustomModel(name, fields[], cards[], qfmt[], afmt[], css, did, sortf)` or whatever the version actually has) and adapt `AddContentApiGateway`. If neither resolves, implement the gateway against the `FlashCardsContract` content provider directly (authority `com.ichi2.anki.flashcards`) and record that in the report.
- [ ] **Step 1: Write the failing tests** (`DefaultNoteTypeTest` with a FakeGateway):
  - not installed gives `AnkiDroidMissing`, with no add calls
  - no permission gives `PermissionNeeded`
  - the existing model `vocabsieve-notes` gives `AlreadyExists`, with no add calls
  - `addCustomModel` returning 42 with the deck missing gives `Created(42, deckCreated=true)`, and the fake recorded fields == `DefaultNoteType.FIELDS` and name `vocabsieve-notes`
  - `addCustomModel` returning null gives `Failed`, and `addDeck` is not called
  - `fieldMap()` has `sentenceAudio == "Sentence audio"` and `image == "Image"`
  `AnkiSettingsScreenTest`:
  - with a fake client that is unreachable, the stored deck string is shown, plus the text `Can't reach AnkiConnect — lists unavailable`
  - with fields `["Sentence","Word"]`, the Definition#2 dropdown offers `<disabled>`
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement** the gateway, the screen, SettingsHome and the routes. Add R8 keep rules only if the API library needs them; verify with `assembleRelease`.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(anki): Anki settings screen and default note type via AnkiDroid API`.
