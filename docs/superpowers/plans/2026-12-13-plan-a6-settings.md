# Plan A6: Remaining settings tabs, pronunciation, frequency lists

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every desktop settings tab except Tracking (A7) exists on the phone and does something:
- **General.** Bold word, frequency list, lemmatize before frequency, web lookup preset, pronunciation format.
- **Processing.** Word preprocessing rules and per-dictionary display processing.
- **Network.** The Lingva URL.
- **Interface.** Theme, accent, text scale, editable definitions, frequency display.
- **Misc.** Capitalize, image format and quality, reset settings, delete all user data.
- **Player additions.** Clip padding.

The mining sheet also gains word frequency (stars or rank) and a pronunciation row whose audio goes onto the note.

**Architecture:**
- **Settings storage.** Settings stay in the single Preferences DataStore.
  - Per-profile settings use names starting with `mining_`. `isPerProfileKey` already makes those per profile.
  - App-wide settings use `ui_`, `dict_proc_` or `pron_` names, and stay unprefixed.
- **Pure helpers.** Each new behaviour is a pure function with unit tests, for example `processDefinition`, `applyPreprocessing`, `stars` and `parseFrequencyList`. The ViewModels and screens only wire them up.
- **Frequency data.** Frequency lists live in Room (v5, two new tables). They are imported from a file or downloaded per language.
- **Pronunciation.** Pronunciation sources follow the `DictionarySource` pattern, as `PronunciationSource`. The selected audio file goes into the note like the sentence clip does.

**Tech Stack:** Kotlin, Compose M3, DataStore Preferences, Room (KSP, migration 4→5), and the existing `HttpGet`/`HttpURLConnection` helpers. No new dependencies.

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md, §6.4 and §7, including the user's desktop values in §7.1. Where this plan departs from the spec, the controller's rulings are recorded below, and they are binding.

### Rulings made while planning (2026-12-13)
1. **Forvo is used through its official API, with the user's own key.**
   - forvo.com answers scripted page requests with 403 (bot protection), so the desktop's page-scraping approach is not used.
   - Without a key, Forvo shows "Needs an API key".
   - Cost if wrong: Forvo needs a paid key.
2. **Wiktionary audio is added as a free pronunciation source.** It uses the Wikimedia Commons files linked from the en.wiktionary page, through the public MediaWiki API. Cost: one extra source.
3. **"Check for updates" is dropped.** The app has no release channel; APKs are copied by hand. Cost: one setting missing until a release channel exists.
4. **Per-dictionary lemmatization policy has a "Default" option.** It means "use the Sources tab policy", which is today's behaviour, and it is the default value.
5. **Frequency stars** come from the rank:
   - rank ≤ 1 500 → 5 stars
   - rank ≤ 5 000 → 4
   - rank ≤ 15 000 → 3
   - rank ≤ 30 000 → 2
   - rank ≤ 60 000 → 1
   - otherwise 0
   - not in the list → no display
6. **Downloadable frequency lists** come from hermitdave/FrequencyWords, 2018, `<code>_50k.txt`. That data is CC-BY-SA-4.0; credit it in `assets/LICENSES-data.txt`. Language `zh` uses `zh_cn`. A 404 shows "No list to download for this language; import one".
7. **What Reset settings keeps and clears.**
   - It keeps: profiles (`profiles_json`, `active_profile`, `next_profile_id`), every profile's library folders, the Forvo key, the dictionaries, the frequency lists, notes, bookmarks and positions.
   - It clears every other DataStore key.
8. **Delete all user data** calls `ActivityManager.clearApplicationUserData()`, which closes the app. It never touches the audiobook files or Anki.
9. **Which settings are per profile and which are shared.**
   - Per profile: frequency list choice, lemmatize before frequency, preprocessing rules, enabled pronunciation sources, pronunciation policy, Forvo format, image format, clip padding, plus everything already per profile.
   - Shared: theme, accent, Material You, text scale, frequency display mode, per-dictionary processing (the pool is shared), and the Forvo API key.

## Global Constraints
- minSdk 29, compileSdk 36. Add no new dependencies. The release APK must stay ≤ 12 MB (raised from 6.8 MB on 2026-12-13, when the user asked for the fr/es/it/ru word-form data to be built in: about +5 MB).
- Never delete or rename existing DataStore keys or Room data, except through the user-confirmed Reset or Delete actions in Task 2. Room goes to version 5 with `MIGRATION_4_5`. Commit the exported `schemas/…/5.json`.
- Network calls send only the looked-up word, language code and, for Forvo, the user's key. The User-Agent is `VocabSieveMobile/0.6`. Use the existing `SOURCE_TIMEOUT_MS`.
- Defaults (the user's desktop values):
  - bold ✔, capitalize off, image format `jpg`, image quality −1 (platform default, which becomes 90)
  - allow editing definitions ✔, theme auto, accent default, text scale 1.0, frequency display Stars
  - frequency list none, lemmatize before frequency ✔, Forvo format `ogg`
  - pronunciation sources enabled: none; pronunciation policy "Lemma first, then original"
  - per-dictionary processing: policy Default, display mode Markdown-HTML, skip top 0, collapse newlines 0, clean HTML off
  - clip padding 250 ms
- Every new screen is reachable from Settings. The Settings list order is: Profiles, General, Sources, Processing, Anki, Network, Interface, Misc, Player, Manage local resources.
- Build and test with `cd android && ./gradlew testDebugUnitTest assembleDebug` (JAVA_HOME = Android Studio's `jbr`). Never run two Gradle builds at once.

## Review Focus
1. **Text scale reaches only the transcript and the mining sheet.** Other screens, such as Library and Settings, keep the system font size.
2. **A broken preprocessing rule** (an invalid regex, or a rule that turns the word into an empty string) never breaks a lookup. The rule is skipped, and the editor marks it invalid.
3. **A frequency import of a strange file:**
   - a UTF-8 BOM, CRLF line endings, blank lines, `word<TAB>count`, `word count` or CSV
   - duplicate words, which keep the first (best) rank
   - an empty or binary file, which fails cleanly with no list row left behind
4. **Pronunciation failures stay inside the pronunciation row.** No network, a bad Forvo key (an HTTP 4xx or an error JSON) or a download failure must not block Add note. The note is then added without pronunciation.
5. **Switching profile** changes the frequency list, preprocessing rules and pronunciation settings in the next mining sheet. Theme and text scale don't change.

---

### Task 1: Interface tab (theme, accent, text scale, definitions, frequency display)

**Files:**
- Create:
  - `settings/InterfaceSettings.kt`
  - `ui/settings/InterfaceScreen.kt`
- Modify:
  - `ui/theme/Theme.kt`
  - `MainActivity.kt`
  - `AppContainer.kt`
  - `ui/AppNav.kt`
  - `ui/settings/SettingsHome.kt`
  - `ui/player/TranscriptView.kt` or `PlayerScreen.kt` (wherever the transcript is composed)
  - `ui/mining/MiningSheet.kt`
- Test:
  - `InterfaceSettingsTest.kt`
  - `ThemeTest.kt` (Robolectric, for the accent → colour scheme mapping)

**Interfaces:**
- `enum class ThemeMode { AUTO, LIGHT, DARK }`
- `enum class FreqDisplay { STARS, RANK }`
- `enum class Accent(val label: String, val seed: Long)`, with entries `DEFAULT(0xFF3F4F86)`, `TEAL`, `GREEN`, `ORANGE`, `RED`, `PURPLE`.
- `data class InterfacePrefs(theme = AUTO, dynamicColor = true, accent = DEFAULT, textScale = 1.0f, freqDisplay = STARS)`
- `class InterfaceSettings(dataStore)`, with `prefs: Flow<InterfacePrefs>` and one setter per field. Keys: `ui_theme`, `ui_dynamic_color`, `ui_accent`, `ui_text_scale`, `ui_freq_display`.
  - `textScale` is clamped to 0.8–1.6 on write.
- `VsTheme(prefs: InterfacePrefs, content)`:
  - `dynamicColor` applies on API 31+ only.
  - Otherwise the scheme is built from the accent: a light and a dark M3 scheme with the seed as `primary`, and suitable `onPrimary`, `primaryContainer` and `onPrimaryContainer` for each.
- `@Composable fun ScaledText(scale: Float, content)`: provides `LocalDensity` with `fontScale * scale`. Wrap only the transcript list and the mining sheet content in it.
- The Interface screen also hosts the existing `allowEditDefinitions` toggle (`MiningSettings.setAllowEditDefinitions`).
- Produces `InterfacePrefs.freqDisplay`, which Task 4 reads.

- [ ] **Step 1: Write failing tests.**
  - Defaults equal the values in Global Constraints.
  - `setTextScale(3f)` stores 1.6.
  - An unknown stored enum name reads as the default.
  - In Robolectric, the light scheme for `Accent.TEAL` with `dynamicColor = false` has `primary == Color(TEAL.seed)`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - Settings screen controls:
    - Theme: three radio rows.
    - Material You: a switch. It is disabled with the note "Android 12+" on older versions.
    - Accent: swatches, enabled only while Material You is off.
    - Text scale: a slider with steps of 0.1 and a sample sentence.
    - Allow editing definitions: a switch.
    - Frequency display: a Stars / Rank segmented control.
  - `MainActivity` collects `InterfacePrefs`, using the initial value `InterfacePrefs()`, and passes it to `VsTheme`.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(settings): Interface tab`.

### Task 2: General, Network and Misc tabs, clip padding, image format

**Files:**
- Create:
  - `ui/settings/GeneralScreen.kt`
  - `ui/settings/NetworkScreen.kt`
  - `ui/settings/MiscScreen.kt`
  - `settings/ResetSettings.kt`
- Modify:
  - `settings/MiningSettings.kt` (add `imageFormat`)
  - `ui/settings/PlayerSettingsScreen.kt` (clip padding)
  - `ui/mining/MiningViewModel.kt` and the `prepareCover` implementation (image format)
  - `ui/AppNav.kt`
  - `ui/settings/SettingsHome.kt`
- Test:
  - `ResetSettingsTest.kt`
  - `WebLookupPresetTest.kt`
  - `ImageFormatTest.kt` (Robolectric)

**Interfaces:**
- `MiningPrefs.imageFormat: String = "jpg"`, one of `jpg`, `png` or `webp`. Key `mining_image_format`.
- `prepareCover(coverUri, format, quality)`:
  - It returns a file with the matching extension: `.jpg`, `.png` or `.webp`.
  - The quality is ignored for png.
  - webp uses `WEBP_LOSSY` on API 30+ and `WEBP` below.
- `enum class WebPreset(val label: String)`, with `fun pattern(lang: LanguageInfo): String?`:
  - `ENGLISH_WIKTIONARY` → `https://en.wiktionary.org/wiki/@@@@#<englishName>`
  - `NATIVE_WIKTIONARY` → `https://<code>.wiktionary.org/wiki/@@@@`
  - `GOOGLE` → `https://www.google.com/search?q=@@@@`
  - `GOOGLE_IMAGES` → `https://www.google.com/search?tbm=isch&q=@@@@`
  - `CUSTOM` → null
- `fun presetOf(pattern: String, lang: LanguageInfo): WebPreset` returns `CUSTOM` when the pattern matches no preset.
- `suspend fun resetSettings(dataStore)` removes every key except the ones kept in Ruling 7. Kept names:
  - `profiles_json`, `active_profile`, `next_profile_id`
  - `library_roots`, and any `p_<id>_library_roots`
  - `pron_forvo_key`
- **General screen.**
  - Target language: read-only, "German (change in Profiles)", with a link to Profiles.
  - Bold selected word.
  - Translate to: read-only from the profile.
  - Web lookup: a preset dropdown plus a custom pattern field. `@@@@` stands for the word; a custom pattern without `@@@@` shows an error and isn't saved.
  - Tasks 4 and 5 add their rows here.
- **Network screen.**
  - Lingva URL (`setLingvaUrl`).
  - A "Test" button that calls `LingvaSource` with the word "Haus" and shows "Works" or the failure reason.
- **Misc screen.**
  - Capitalize first letter.
  - Image format.
  - Image quality: "Default" or 1–100.
  - Reset settings: a confirm dialog.
  - Delete all user data: a confirm dialog where the user must type `DELETE`, then `clearApplicationUserData()`.
- **Player screen.** Clip padding as a slider, 0–1000 ms in 50 ms steps (`setClipPaddingMs`).

- [ ] **Step 1: Write failing tests.**
  - `resetSettings` on a store holding `mining_bold_word`, `p_1_mining_group1`, `p_2_library_roots`, `profiles_json`, `ui_theme` and `pron_forvo_key` keeps exactly `p_2_library_roots`, `profiles_json` and `pron_forvo_key`.
  - `presetOf` round-trips every preset for `de`, and `presetOf("https://x/@@@@", de)` is `CUSTOM`.
  - `prepareCover` with `png` returns a `.png` that `BitmapFactory` decodes.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(settings): General, Network and Misc tabs`.

### Task 3: Processing tab (preprocessing rules, per-dictionary display processing)

**Files:**
- Create:
  - `dict/DefinitionProcessing.kt`
  - `dict/Preprocessing.kt`
  - `settings/ProcessingSettings.kt`
  - `ui/settings/ProcessingScreen.kt`
- Modify:
  - `dict/DictionaryLookup.kt` (per-source policy)
  - `ui/mining/MiningViewModel.kt` (apply rules and processing)
  - `ui/AppNav.kt`
  - `ui/settings/SettingsHome.kt`
- Test:
  - `DefinitionProcessingTest.kt`
  - `PreprocessingTest.kt`
  - `ProcessingSettingsTest.kt`
  - An update to `DictionaryLookupTest.kt`

**Interfaces:**
- `enum class DisplayMode { RAW, PLAINTEXT, MARKDOWN, MARKDOWN_HTML, HTML }`
- `data class DictProcessing(policy: LemmaPolicy? = null, mode = MARKDOWN_HTML, skipTop = 0, collapseNewlines = 0, cleanHtml = false)`. A `policy` of null means Default.
- `fun processDefinition(html: String, p: DictProcessing): String`. It returns HTML for `HtmlText`, applying these steps in this order:
  1. Split into lines on `<br>` (any form) and `\n`.
  2. Drop the first `skipTop` non-blank lines.
  3. If `collapseNewlines > 0`, shrink every run of more than `collapseNewlines` consecutive line breaks to exactly `collapseNewlines`.
  4. Apply the mode:
     - `HTML`: as is.
     - `MARKDOWN_HTML`: render the minimal Markdown below and keep the existing tags.
     - `MARKDOWN`: escape the tags first, then render the Markdown.
     - `PLAINTEXT`: strip the tags and decode the entities.
     - `RAW`: escape everything (`escapeHtml`).
  5. Join with `<br>`.
- Minimal Markdown: `**b**` → `<b>`, `*i*` and `_i_` → `<i>`, a line starting `# `…`### ` → `<b>`, and a line starting `- ` or `* ` → `• `. `cleanHtml` is stored but has no effect; the UI labels it "Not implemented", as on desktop.
- `data class PreprocessRule(val pattern: String, val replacement: String)`
- `fun applyPreprocessing(word: String, rules: List<PreprocessRule>): String` applies the rules in order with `Regex(pattern).replace`. A rule whose regex doesn't compile, or whose result is blank, is skipped.
- `fun ruleError(rule): String?` returns null when the rule is valid.
- `class ProcessingSettings(dataStore)` holds:
  - `processing: Flow<Map<String, DictProcessing>>`, a shared JSON object in key `dict_proc_json`, keyed by source name.
  - `suspend fun set(name, DictProcessing)`
  - `rules: Flow<List<PreprocessRule>>`, per profile, JSON in key `mining_preprocess_rules`.
  - `suspend fun setRules(list)`
- `DictionaryLookup.lookupGroup` gains `policyFor: (String) -> LemmaPolicy`, which defaults to `{ policy }`. Each source uses its own policy when building its form terms.
- `MiningViewModel`:
  - Applies `applyPreprocessing` to the tapped word before lemmatizing and looking up. The word field shows the preprocessed word.
  - Renders each `Found` definition through `processDefinition` with that source's settings, falling back to `DictProcessing()`.
  - The edited text and the note fields use the processed HTML.
- **Processing screen.**
  - "Word preprocessing rules": a list. Each row has pattern and replacement fields, a delete button and an error line. There is an Add button.
  - Then a list of every source: group 1, then group 2, then the other imported dictionaries and built-ins. Tapping a row opens a dialog with the policy (Default, Lemma first, Original first, Lemma only, Original only — use the existing `LemmaPolicy` entries and labels), the mode, skip top, collapse newlines and the disabled clean-HTML switch.

- [ ] **Step 1: Write failing tests.**
  - `processDefinition("a<br>b<br>c", skipTop = 1)` → `"b<br>c"`.
  - `"a\n\n\n\nb"` with `collapseNewlines = 1` → `"a<br>b"`.
  - PLAINTEXT of `"<i>x</i> &amp; y"` → `"x &amp; y"`. The entity is decoded, then re-escaped for HTML output.
  - RAW of `"<b>x</b>"` contains `&lt;b&gt;`.
  - MARKDOWN_HTML of `"**der** Hund"` → `"<b>der</b> Hund"`.
  - `applyPreprocessing("Häuser!", [("[!?.]$", "")])` → `"Häuser"`.
  - An invalid rule `("(", "")` is skipped.
  - A rule producing `""` is skipped.
  - `ProcessingSettings` round-trip.
  - A rules change is per profile: switching profile reads the other list.
  - `lookupGroup` with `policyFor` giving `ORIGINAL_ONLY` for source A and `LEMMA_ONLY` for source B queries A with the word and B with the lemma.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(settings): Processing tab`.

### Task 4: Frequency lists

**Files:**
- Create:
  - `data/FreqDao.kt`
  - `data/FreqEntities.kt`
  - `freq/FrequencyLists.kt` (parse, import, download, rank)
  - `freq/Stars.kt`
- Modify:
  - `data/AppDatabase.kt` (v5, `MIGRATION_4_5`)
  - `settings/MiningSettings.kt` (`freqList`, `lemmatizeFreq`)
  - `ui/settings/LocalResourcesScreen.kt` and `LocalResourcesViewModel.kt` (a Frequency lists section)
  - `ui/settings/GeneralScreen.kt` (picker and toggle)
  - `ui/mining/MiningViewModel.kt` and `MiningSheet.kt` (display)
  - `assets/LICENSES-data.txt`
  - `AppContainer.kt`
- Test:
  - `FrequencyListsTest.kt`
  - `StarsTest.kt`
  - `MigrationTest.kt` (4→5)

**Interfaces:**
- Room tables:
  - `freq_lists(id INTEGER PK autoincrement, name TEXT UNIQUE NOT NULL, lang TEXT NOT NULL, words INTEGER NOT NULL)`
  - `freq_words(listId INTEGER NOT NULL, word TEXT NOT NULL, rank INTEGER NOT NULL, PRIMARY KEY(listId, word))`, with a foreign key to `freq_lists` on delete cascade.
  - `word` is lowercased with `Locale.ROOT`.
- `fun parseFrequencyList(lines: Sequence<String>): Sequence<String>`:
  - It yields unique words in rank order.
  - It strips a BOM and trims each line.
  - It skips blank lines and lines starting with `#`.
  - The word is the first field, split on TAB, `,`, `;` or a space.
  - A first field that is all digits with a word as the second field (`rank word` files) takes the second field.
  - It lowercases with `Locale.ROOT` and drops repeats.
- `class FrequencyLists(db, filesDir, http: HttpGet)` provides:
  - `suspend fun import(name, lang, open: () -> InputStream): Result<Int>`. It inserts in batches of 5 000 inside one transaction. Zero words, or more than 10% of lines containing U+0000 or U+FFFD, gives the failure "Not a frequency list" and leaves no rows behind.
  - `suspend fun download(lang): Result<Int>`, which names the list `"<English name> (FrequencyWords)"` (Ruling 6).
  - `suspend fun delete(id)`
  - `fun lists(): Flow<List<FreqList>>`
  - `suspend fun rank(listName, word, lemmas: List<String>, lemmatizeFirst: Boolean): Int?`. It returns the best (lowest) rank of the lemmas when `lemmatizeFirst` is set and any lemma is ranked, else the rank of the word itself.
- `fun stars(rank: Int): Int` follows Ruling 5.
- `MiningPrefs` gains `freqList: String? = null` (key `mining_freq_list`, an empty string meaning none) and `lemmatizeFreq: Boolean = true` (key `mining_lemmatize_freq`).
- **Mining sheet.** Next to the Word field, show `★★★☆☆`, or `#1234` in RANK mode (`InterfacePrefs.freqDisplay`). Show nothing when no list is chosen or the word isn't ranked. The rank is recomputed when the word field changes.
- **General screen.** A "Frequency list" dropdown, offering None plus the lists, and the "Lemmatize before looking up frequency" switch.
- **Local resources.**
  - A "Frequency lists" section, replacing the "come in a later update" text.
  - An Import button (SAF, any text file); the list is named after the file.
  - "Download for <language>", which uses the active profile's language.
  - Each list shows its word count and a delete button.
  - Credit: "Lists from FrequencyWords by Hermit Dave (CC BY-SA 4.0)".

- [ ] **Step 1: Write failing tests.**
  - The parser handles BOM, CRLF and `word count` input; `["﻿ich 5\r", "", "Ich 3", "das 2"]` → `["ich", "das"]`.
  - A `rank word` file is read as words.
  - Importing an empty stream fails and leaves `freq_lists` empty.
  - Importing three words gives ranks 1–3.
  - `rank("L", "häuser", ["haus"], true)` returns the rank of `haus`. With `false`, it returns the rank of `häuser`, or null.
  - `stars` at 1, 1500, 1501, 60000, 60001 → 5, 5, 4, 1, 0.
  - `download` with a fake `HttpGet` serving 404 fails with the "No list to download" message.
  - Migration 4→5 keeps existing notes and creates the empty tables.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** The download URL is `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/<code>/<code>_50k.txt`, where code `zh` becomes `zh_cn`. Stream it through `parseFrequencyList`; don't hold the whole file as one string.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(freq): frequency lists`.

### Task 5: Pronunciation (Forvo API, Wiktionary audio)

**Files:**
- Create:
  - `pron/PronunciationSource.kt`
  - `pron/ForvoSource.kt`
  - `pron/WiktionaryAudioSource.kt`
  - `pron/PronunciationLookup.kt`
- Modify:
  - `settings/MiningSettings.kt` (enabled sources, policy, format)
  - a new shared key `pron_forvo_key`
  - `mining/NoteDraft.kt`
  - `mining/NoteBuilder.kt`
  - `mining/Outbox.kt`, plus the note entity or columns if the clip path is persisted there
  - `ui/mining/MiningViewModel.kt`
  - `ui/mining/MiningSheet.kt`
  - `ui/settings/SourcesScreen.kt`
  - `ui/settings/GeneralScreen.kt`
  - `AppContainer.kt`
- Test:
  - `ForvoSourceTest.kt`
  - `WiktionaryAudioSourceTest.kt`
  - `PronunciationLookupTest.kt`
  - `NoteBuilderTest.kt` updates
  - an Outbox test update

**Interfaces:**
- `data class Pronunciation(val source: String, val label: String, val url: String, val ext: String)`. `label` is, for example, "Forvo · user (Germany)" or "Wiktionary · De-Haus2".
- `interface PronunciationSource { val name: String; suspend fun lookup(term: String, lang: String): PronResult }`
- `sealed PronResult`, with `Found(list)`, `NotFound` and `Unavailable(reason, network)`.
- **`ForvoSource(key: () -> String, format: () -> String, http)`.**
  - The URL is `https://apifree.forvo.com/key/<key>/format/json/action/word-pronunciations/word/<urlencoded term>/language/<lang>`.
  - For each item in `items`, it takes `pathogg` or `pathmp3` according to the format, falling back to the other one.
  - The label uses `username` and `country`.
  - An empty key → `Unavailable("Needs an API key")`.
  - An HTTP 4xx, or a body that is a JSON array or has no `items` (Forvo errors) → `Unavailable` with the body's message, up to 120 characters.
- **`WiktionaryAudioSource(http)`.**
  - The URL is `https://en.wiktionary.org/w/api.php?action=query&format=json&titles=<urlencoded term>&generator=images&gimlimit=50&prop=imageinfo&iiprop=url`.
  - It keeps files whose name ends in `.ogg`, `.oga`, `.mp3`, `.wav` or `.flac`, and that also match the language: `File:<Code>-…`, case-insensitive (for example `De-Haus.ogg`, `De-at-Haus.ogg`), or the Lingua Libre form `LL-Q… (<iso639-3>)-…`.
  - Use iso639-3 for de=deu, fr=fra, es=spa, it=ita, ru=rus, ja=jpn, zh=cmn, pl=pol, en=eng. Other languages are matched by the 2-letter prefix only.
  - The URL is `imageinfo[0].url` with the query string removed.
  - Results are sorted by file name.
- **`PronunciationLookup`.**
  - `suspend fun lookup(enabled: List<String>, word, lemmas, policy): List<Pronunciation>` tries the forms in `lookupForms(word, lemmas, policy)` order, per source, and stops at the first form that finds something.
  - Results are concatenated in the enabled-source order.
  - A source that fails gives a status string instead.
- **Per-profile settings.**
  - `mining_pron_sources` (default none), with names `"Forvo"` and `"Wiktionary audio"`.
  - `mining_pron_policy` (default `LEMMA_FIRST`).
  - `mining_forvo_format` (`ogg`/`mp3`, default `ogg`).
- **Shared setting:** `pron_forvo_key`.
- **Sources screen.** It replaces "coming in a later update" with:
  - a "Pronunciation" section with a checkbox for each source, in order
  - the pronunciation lemmatization policy
  - the Forvo API key field, a password field with a show toggle and the helper text "Get a key at api.forvo.com"
- **General screen.** "Forvo audio format", ogg or mp3, with the hint "mp3 plays on iOS".
- **Mining sheet.**
  - A "Pronunciation" row appears when any source is enabled.
  - It shows a chip per result. Tapping a chip plays it, through the existing preview player or a `MediaPlayer` on the URL.
  - Exactly one chip is selected; the first is selected by default, and "None" is also a choice.
  - It shows status text for failures.
- **Add note.**
  - The selected file is downloaded to `cacheDir/pron/<sha1(url)>.<ext>` and set as `NoteDraft.pronunciationFile: File?`.
  - A download failure → add the note without it and show the message "Pronunciation not attached: <reason>".
- **`NoteBuilder`.**
  - When `pronunciationFile` is set and the Pronunciation field is mapped, it adds an `audio` entry with `filename = "vs-pron-<sha1>.<ext>"` and `fields = [pronunciation field]`.
  - If the field isn't mapped, the pronunciation is not attached.
- **Outbox.** It persists and later sends `pronunciationFile` the same way as `clipFile`. Check how `clipFile` survives a restart and mirror it, including any Room column. If a column is needed, add it in the same `MIGRATION_4_5` from Task 4, because Task 4 lands first.

- [ ] **Step 1: Write failing tests.** Use a fake `HttpGet` with canned bodies.
  - Forvo with format `ogg` picks `pathogg`; with `mp3` it picks `pathmp3`.
  - An empty key → `Unavailable("Needs an API key")`.
  - A 400 response with body `["Limit/day reached."]` → `Unavailable` containing "Limit".
  - Wiktionary: a body with `File:De-Haus.ogg`, `File:Fr-maison.ogg`, `File:LL-Q188 (deu)-X-Haus.wav` and `File:Casa.JPG`, looked up with `de`, gives exactly the two German files, with the URL query stripped.
  - `PronunciationLookup` with policy `LEMMA_FIRST` queries the lemma first and stops at the first `Found`.
  - `NoteBuilder` with a pronunciation file and the field mapped to `Pronunciation` has two audio entries, clip and pronunciation, with the right fields. With the field unmapped, it has only the clip.
  - The outbox round-trip keeps `pronunciationFile`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(pron): Forvo and Wiktionary pronunciation`.

### Task 6: Built-in word-form data for French, Spanish, Italian and Russian (user request, 2026-12-13; runs right after Task 1)

The user asked for the fr/es/it/ru lemma data to ship inside the app instead of being downloaded. This supersedes A5 ruling 1.

**Files:**
- Create:
  - `assets/lemmas-fr.bin`, `lemmas-es.bin`, `lemmas-it.bin`, `lemmas-ru.bin`. These are already built with `tools/BuildLemmas.java` from michmech `lemmatization-<code>.txt`; the controller supplies them.
- Modify:
  - `lang/Language.kt`: fr, es, it, ru use `LemmaSource.Bundled("lemmas-<code>.bin")`.
  - `assets/LICENSES-data.txt`: credit the four bundled files like German, and drop the "Downloadable language packs" paragraph.
  - `AppContainer.kt`
  - `ui/profiles/ProfileEditDialog.kt` (and `ProfilesScreen.kt` if it passes pack state)
  - `tools/BuildLemmas.java` (doc comment only)
- Delete:
  - `lang/LanguagePacks.kt` and its test
  - `LemmaSource.Downloadable` and the `packFile` parameter of `LemmatizerRegistry`
  - the download UI and pack state in the profile dialog

**Interfaces:**
- `LemmatizerRegistry(openAsset)`. `invalidate` may go if nothing else needs it.
- At startup, delete the leftover `filesDir/lang/` directory (packs downloaded by 0.5.0) once, in the background, ignoring errors.

- [ ] **Step 1: Update the tests.**
  - `LanguageTest`: fr/es/it/ru are `Bundled("lemmas-<code>.bin")`.
  - The registry serves French from `openAsset("lemmas-fr.bin")`.
  - Remove the pack-install tests.
  - An instrumentation-free check: a Robolectric test that opens each real asset through the app's `AssetManager` and gets `aller` for `vais`, `ser` for `soy`, `essere` for `sono` and `быть` for `был`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`, and report the release APK size. Expected: PASS, APK ≤ 12 MB.
- [ ] **Step 5: Commit** `feat(lang): bundle fr/es/it/ru word forms`.
