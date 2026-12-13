# Plan A5: Profiles and languages

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The user keeps one profile per language. Each profile has its own library folders, dictionary groups (picked from one shared pool), Anki deck, note type, fields and tags, translate direction, and web lookup. Profiles are switched from the Library. Language support:
- German: as today.
- French, Spanish, Italian, Russian: lemma data downloaded on demand.
- Japanese and Chinese: tap-to-longest-word, plus Japanese deinflection.
- Any other language: exact-word lookup.

**Architecture:**
- **Settings storage.** All settings stay in the single Preferences DataStore. Per-profile keys are stored as `p_<profileId>_<key>`.
- **Profile store.** `settings/Profiles.kt` holds the profile list and the active id, in the same DataStore. Every settings class resolves the active id from the same `Preferences` snapshot, so a switch is atomic.
- **Legacy mode and migration.** While no profile list exists (an install from before A5), reads use the old unprefixed keys. A startup migration then creates profile "German" (`id = "1"`, `lang = "de"`) and copies those keys into `p_1_…`. It never deletes the old keys.
- **Language behaviour.** `lang/Language.kt` holds per-language behaviour: lemmatizer source, separable verbs, tokenizer mode, Wiktionary section and the web-lookup default.

**Tech Stack:** Kotlin, Compose M3, DataStore Preferences, Room (no schema change), `java.util.zip`, and the existing `HttpURLConnection` helpers.

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md, plus the user's approved profile design from 2026-12-13, which these settled points restate:
- **Per profile:** library folders, Group 1/Group 2 order, lemma policy, translate-to language, web lookup pattern, Anki deck, note type, fields and tags.
- **Shared:** the AnkiConnect URL and enabled switch, all player settings (skip, speed, auto-pause, download covers, headset), the imported dictionary pool, and per-book deck overrides (book ids differ between profiles anyway).
- **Languages:** de (built in, with separable verbs); fr/es/it/ru (lemmas downloaded); ja/zh (no spaces, so tap-to-longest-word); others basic.

## Global Constraints
- minSdk 29. Use no API newer than 29 and add no new dependencies. The release APK must stay ≤ 6.8 MB.
- Never delete or rename existing DataStore keys or Room data. Migration only copies.
- A profile switch must never mix settings: a read returns either all of profile A's values or all of profile B's.
- Language data downloads come from `https://raw.githubusercontent.com/michmech/lemmatization-lists/master/lemmatization-<code>.txt`. That data is ODbL; credit it in `assets/LICENSES-data.txt`. No personal data is sent, and the User-Agent is `VocabSieveMobile/0.5`.
- Defaults for a new profile:
  - name = the language's English name; language chosen by the user.
  - Group 1 = `["Wiktionary (English)"]`, Group 2 = `["Google Translate"]`, group2Enabled = true.
  - deck = `""` (the Status page reports it as a config issue), tags = `vocabsieve`, note type = `vocabsieve-notes`.
  - fields = the FieldMap defaults; translate-to = `en`.
  - web lookup = `https://en.wiktionary.org/wiki/@@@@#<English language name>`.
  - library roots empty.

## Review Focus
1. **Upgrade from A4.** All of the user's current settings (roots, groups, deck, fields, tags, lemma policy, Lingva URL, web pattern) appear unchanged in profile "German". This holds before and after the migration has run, with no flash of defaults and no rescan of empty roots.
2. **Switching while something runs.** A switch while the outbox drains, a lookup runs or a book plays must not break anything:
   - Queued notes keep their deck.
   - The status page config check re-runs for the new deck and note type.
   - The player keeps playing the open book.
3. **Deleting a profile:**
   - The last profile can't be deleted.
   - Deleting the active profile switches to another one first.
   - The deleted profile's `p_<id>_` keys are removed.
4. **A language pack download that fails or is cut off** leaves no half pack. The profile still works without lemmas, and offers a retry.
5. **Japanese and Chinese text with no spaces.**
   - Tapping selects the longest dictionary match from that character, capped at 12 characters.
   - With no dictionary match, a tap selects one character.
   - The mining sheet gets that span as its selection.

---

### Task 1: Profile store, per-profile settings, migration

**Files:**
- Create: `settings/Profiles.kt`.
- Modify: `settings/AnkiSettings.kt`, `settings/MiningSettings.kt`, `settings/PlayerSettings.kt` (library roots only), `AppContainer.kt`, `VsApp.kt`.
- Test: `ProfilesTest.kt`, plus updates to the existing settings tests.

**Interfaces:**
- `data class Profile(val id: String, val name: String, val lang: String, val translateTo: String = "en")`.
- `class ProfileStore(dataStore)`:
  - `val profiles: Flow<List<Profile>>` and `val active: Flow<Profile>`.
  - `suspend fun create(name: String, lang: String): Profile`. It writes the new-profile defaults and returns the profile; it does not switch.
  - `suspend fun update(p: Profile)`, `suspend fun switchTo(id: String)`, `suspend fun delete(id: String)`.
  - `suspend fun migrateIfNeeded()`: idempotent, one `edit`.
- Storage:
  - The list is stored as JSON under `profiles_json` (kotlinx JsonElement API). The active id is under `active_profile`.
  - Ids are increasing integers as strings.
- `internal fun profileKey(id: String?, name: String): String`. It returns `name` when `id == null` (legacy mode) and `"p_${id}_$name"` otherwise.
- `fun activeId(p: Preferences): String?` returns null when `profiles_json` is absent.
- Per-profile keys:
  - AnkiSettings: `anki_deck`, `anki_tags`, `anki_note_type`, `anki_field_*`.
  - MiningSettings: every key.
  - PlayerSettings: `library_roots`.
- Shared keys: everything else (`anki_enabled`, `anki_api_url`, the other player keys).
- Setters resolve the id inside the same `edit` block.
- [ ] **Step 1: Write the failing tests:**
  - **Legacy mode:** with old unprefixed values and no profiles list, `AnkiSettings.prefs.first().deck` equals the old deck.
  - **Migration:**
    - `migrateIfNeeded()` creates `[Profile("1","German","de")]`, sets it active, copies every per-profile key, keeps the originals, and reads back identical prefs.
    - A second run changes nothing.
  - **New profile:** `create("Français","fr")` followed by `switchTo` gives the new-profile defaults: group1 = `[Wiktionary (English)]`, an empty deck, empty roots, and the web pattern `…#French`.
  - **Switching back:** switching back to "1" restores the German values exactly.
  - **Profile-scoped setters:** `setDeck` while profile 2 is active doesn't change profile 1.
  - **Delete:** deleting the active profile switches to the first remaining one and removes its `p_2_` keys. Deleting the last profile throws `IllegalStateException`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - **Migration hook:** call `migrateIfNeeded()` in `VsApp` before StatusMonitor, Outbox, Library and anything else that reads settings. Await it in a blocking-free way: AppContainer exposes `val ready: Deferred<Unit>`, and readers that start work at launch (Library rescan, StatusMonitor start, outbox drain) await it.
  - **Startup race:** legacy mode already returns correct values, so awaiting `ready` only protects writes.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(profiles): per-profile settings with migration of the current setup`.

### Task 2: Language behaviour per profile

**Files:**
- Create: `lang/Language.kt`.
- Modify: `dict/WiktionarySource.kt`, `dict/LingvaSource.kt`, `dict/DictionaryLookup.kt`, `ui/mining/MiningFactory.kt` / `MiningViewModel.kt`, `AppContainer.kt`.
- Test: `LanguageTest.kt`, plus updates to the existing lookup tests.

**Interfaces:**
- `data class LanguageInfo(val code: String, val englishName: String, val hasSeparableVerbs: Boolean, val tokenizer: TokenizerMode, val lemmaSource: LemmaSource)`.
  - `enum TokenizerMode { SPACED, CJK }`.
  - `sealed LemmaSource { Bundled(asset), Downloadable(code), None }`.
- `fun languageInfo(code: String): LanguageInfo`:

  | Code | Separable verbs | Tokenizer | Lemma source |
  |---|---|---|---|
  | de | yes | SPACED | `Bundled("lemmas-de.bin")` |
  | fr, es, it, ru | no | SPACED | `Downloadable(code)` |
  | ja, zh | no | CJK | None |
  | anything else | no | SPACED | None |

  The English name comes from `Locale(code).getDisplayLanguage(Locale.ENGLISH)`, falling back to the code.
- `val SUPPORTED_LANGUAGES` lists de, fr, es, it, ru, ja, zh first, then the other languages Lingva supports (an ISO 639-1 list in code). It feeds the language picker.
- Lemmatizers: `class LemmatizerRegistry(context, packs: LanguagePacks)` with `suspend fun forLanguage(code): Lemmatizer?`.
  - German comes from the asset.
  - Downloadable languages come from the pack file when installed (Task 3), otherwise null.
  - Lemmatizers are cached per code.
- Lookup:
  - `DictionaryLookup.lookupGroup` takes the profile's `LanguageInfo` and lemmatizer.
  - Separable verbs run only when `hasSeparableVerbs`.
  - With no lemmatizer, the forms are the word only.
- Remote sources:
  - Wiktionary reads the section key `lang`.
  - Lingva translates from `lang` to `translateTo`.
  - Both take these values per call from the active profile, not from construction.
- [ ] **Step 1: Write the failing tests:**
  - `languageInfo("fr")` is Downloadable without separable verbs.
  - `languageInfo("ja").tokenizer` is CJK.
  - `languageInfo("pt").englishName` is "Portuguese".
  - A French profile's lookup never calls SeparableVerbs, and with no pack the forms are `[word]`.
  - Wiktionary for a French profile reads the `fr` section.
  - Lingva builds `/api/v1/fr/en/…`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(lang): per-profile language behaviour`.

### Task 3: Downloadable lemma packs (fr, es, it, ru)

**Files:**
- Create: `lang/LanguagePacks.kt`.
- Modify: `assets/LICENSES-data.txt`, `AppContainer.kt`.
- Test: `LanguagePacksTest.kt`.

**Interfaces:**
- `class LanguagePacks(filesDir, http: PackHttp = UrlPackHttp())`. Its members:
  - `fun installed(code): Boolean`
  - `fun file(code): File`, which is `filesDir/lang/lemmas-<code>.bin`
  - `suspend fun download(code, progress: (Long) -> Unit): Result<Unit>`
  - `suspend fun delete(code)`
  - `val state: StateFlow<Map<String, PackState>>`, where `PackState` is one of `NotInstalled`, `Downloading(bytes)`, `Installed` or `Failed(msg)`
- `download` does the following in order:
  1. Streams the michmech text file (`lemma<TAB>form` per line).
  2. Lowercases with `Locale.ROOT`.
  3. Builds the same binary format as `tools/BuildLemmas.java`. Sorting ~1M pairs needs care: sort in chunks to temporary files and merge them, or sort a compact array of offsets into one byte buffer when the file is ≤ 40 MB. Pick one and document it.
  4. Writes to `lemmas-<code>.bin.tmp`, then renames it.
  5. On any failure, deletes the temporary file.
- `Lemmatizer` gains a constructor from `() -> InputStream` over a file. It already takes `load`.
- [ ] **Step 1: Write the failing tests** with a fake `PackHttp` serving a small text:
  - After `download("fr")`, `installed("fr")` is true and the lemmatizer returns `aller` for `vais`.
  - A stream that throws halfway leaves no `.bin` or `.tmp` file, and the state is `Failed`.
  - The built file matches what `BuildLemmas` produces for the same input, byte for byte.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(lang): downloadable lemma packs`.

### Task 4: CJK tap-to-longest-word and Japanese deinflection

**Files:**
- Create: `lang/Cjk.kt`, `lang/JapaneseDeinflect.kt`.
- Modify: `transcript/Tokens.kt` (tokenize by mode), `ui/player/TranscriptView.kt` and `PlayerViewModel.kt` (a tap in CJK mode builds the selection span), `data/DictDao.kt` (add `suspend fun hasKey(dictIds: List<Long>, key: String): Boolean`).
- Test: `CjkTest.kt`, `JapaneseDeinflectTest.kt`.

**Interfaces:**
- `fun tokenize(text, mode)`:
  - SPACED keeps today's behaviour.
  - CJK makes every Han, Kana or Hangul character its own word token. Runs of Latin letters and digits stay one token, and punctuation is non-word.
- `suspend fun longestMatch(text: String, start: Int, exists: suspend (String) -> Boolean, deinflect: (String) -> List<String> = { listOf(it) }, maxLen: Int = 12): Int`:
  - It returns the end index of the longest substring `text[start, end)` for which `exists(candidate)` is true for the substring itself or for any of its deinflected forms.
  - It returns `start + 1` when nothing matches.
  - `exists` asks the profile's Group 1 and Group 2 local dictionaries via `hasKey`.
- `fun deinflectJapanese(word: String): List<String>` is a rule table, with the original word first. It covers:
  - godan and ichidan verb endings: た/て/ない/ます/ました/ません/たい/れる/られる/せる/させる/ば/よう/う
  - い-adjective endings: かった/くない/くて/く/さ
  - する/くる irregulars

  It returns the distinct candidates.
- In CJK mode a tap selects `[tap, longestMatch)` within the cue. It opens the mining sheet with that selection and with `useLemma` off. The Word field gets the matched dictionary form when deinflection was used.
- [ ] **Step 1: Write the failing tests:**
  - For `"我喜欢学习中文"` with dictionary keys {喜欢, 学习, 中文, 学}, a tap on 学 gives 学习 and a tap on 中 gives 中文. With no match it gives one character.
  - `deinflectJapanese("食べた")` contains 食べる. `"行かない"` contains 行く. `"高かった"` contains 高い. `"しました"` contains する.
  - For `"昨日りんごを食べました"` with dictionary keys {食べる, りんご}, a tap on 食 gives the span `食べました`, and the word is 食べる.
  - The CJK tokenizer makes `"日本語abc"` into tokens 日, 本, 語, abc.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(lang): CJK word selection and Japanese deinflection`.

### Task 5: Profile switcher and profile management UI

**Files:**
- Create: `ui/profiles/ProfilesScreen.kt`, `ui/profiles/ProfileEditDialog.kt`.
- Modify:
  - `ui/AppNav.kt`: the app bar title becomes the profile switcher on the library screen.
  - `ui/settings/SettingsHome.kt`: add a `Profiles` entry.
  - `ui/library/LibraryViewModel.kt`: rescan when the active profile changes.
  - `ui/settings/SourcesScreen.kt`: show which profile is being edited.
- Test: `ProfilesScreenTest.kt`.

**Interfaces:**
- **Library app bar title.** It shows `"<profile name> ▾"`. Tapping it opens a dropdown with:
  - each profile, with a check on the active one; tapping one switches;
  - `+ New profile…`;
  - `Manage profiles`.
- **Profiles screen.** It lists each profile as name · language, with Edit and Delete. Delete asks `Delete profile "<name>"? Its settings are removed; your books, notes and dictionaries stay.` and is disabled for the last profile.
- **New/Edit profile dialog:**
  - Fields: name, language (a searchable list from `SUPPORTED_LANGUAGES`), translate-to (default English).
  - For a Downloadable language without an installed pack, the dialog shows `Download <Language> word forms (~N MB)`, with progress and Retry on failure.
  - For ja/zh it notes `Import a <Japanese|Chinese> dictionary (e.g. JMdict / CC-CEDICT) in Manage local resources to select words`.
- **Switching side effects.** After a switch, the library rescans, the status monitor's config check re-runs (it already watches the settings flow), and open screens recompose from the new prefs.
- [ ] **Step 1: Write the failing tests:**
  - The dropdown lists the profiles, and tapping one calls `switchTo`.
  - Delete is disabled with one profile.
  - Creating a profile in French shows the download row.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expected: PASS, with the APK ≤ 6.8 MB.
- [ ] **Step 5: Commit** `feat(profiles): profile switcher and management`.
