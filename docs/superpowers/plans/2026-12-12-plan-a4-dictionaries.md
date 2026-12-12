# Plan A4 — Local dictionaries and the Sources tab

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The user can import their local dictionaries in every format desktop VocabSieve accepts, plus Yomitan:
- StarDict
- simple JSON
- CSV/TSV
- Lingvo DSL
- MDict MDX

The dictionaries are indexed into Room, and each one becomes a lookup source under the name the user gives it. Group 1 (`duden`, `Vicon_Ger_to_Eng_Dictionary`, `Duden German Dictionary`, `German - English`) then shows real definitions instead of the Wiktionary fallback. A Sources settings screen orders the two dictionary groups, and a "Manage local resources" screen imports, lists and deletes dictionaries.

**Architecture:**
- **Room v3** adds:
  - `dictionaries`: one row per imported dictionary.
  - `dict_entries`: lowercased headword → display headword + definition HTML, indexed on `(dictId, key)`.
- **Parsing:** each format has a streaming parser in `dict/local/` that emits `DictEntry(headword, html)` into a shared `DictionaryImporter`. The importer batches inserts and marks the dictionary complete only at the end.
- **Lookup:** `LocalDictionarySource` implements A3's `DictionarySource`. `DictionaryRegistry` replaces A3's static source map, so imported dictionaries appear without a restart.
- **UI:** the Sources and Manage-local-resources screens join SettingsHome.

**Tech Stack:** Kotlin, Room 2.8 (migration 2→3), `java.util.zip` (gzip/dictzip, zip, zlib Inflater), kotlinx-serialization-json (JsonElement API, already a dependency), SAF `OpenMultipleDocuments`, Compose M3.

**Spec:** docs/superpowers/specs/2026-12-12-vocabsieve-mobile-design.md. The relevant parts:
- §7, General → "Manage local resources…", which fixes the formats and the import order.
- §7, Sources.
- §7.1, Sources values.
- §6.4, the Definition panels.

Carried items:
- docs/superpowers/plans/a3-deferred.md "Carried to A4", the dictionary items only.
- docs/superpowers/plans/a2-deferred.md "Carried to A4" (`rememberSaveable`).

## Milestone renumbering (controller ruling)

The spec's milestone 4, "all settings tabs", is split:
- **A4** is this plan: local dictionaries and the Sources tab.
- **A5** covers the other settings tabs: General, Processing, Network, Interface, Misc and Player additions. It also covers Forvo pronunciation and frequency lists.
- **A6** is tracking and word colouring, with the Tracking tab.

## Global Constraints

- Package `app.vsmobile`. minSdk 29, compileSdk 36.
- **No new dependencies.** Use `java.util.zip` for gzip, dictzip, zip and zlib. Write LZO and RIPEMD-128 by hand.
- **The release APK must stay ≤ 6.8 MB.** It is ~5.9 MB today, and no assets are added.
- **Room:** v2 shipped to the user's phone with A3, so add a real `Migration(2, 3)` with a migration test. Never use destructive fallback. Export the schema to `app/schemas/`.
- **Memory:** never read a whole dictionary file into memory. Parse StarDict `.dict(.dz)`, DSL and JSON as streams, decompress MDX blocks one at a time, and read Yomitan term banks one file at a time. Insert in batches of 500 entries per transaction. Dictionaries of 200 k entries and 300 MB of definitions must import on a phone.
- **Lookup key:** `headword.trim().lowercase(Locale.ROOT)`. The lookup term is keyed the same way. All entries with the same key are combined in file order into one `Definition(headword = <first display headword>, html = parts joined with "<hr>")`.
- **Definition HTML** must be safe for `AnnotatedString.fromHtml`. It goes through A3's sanitiser (`dict/WiktionarySource.kt` sanitize / `dict/HtmlText.kt`): no `<script>` or `<style>`, and no external fetches.
- **Names:** a dictionary's name is unique. It defaults to the StarDict `bookname`, the MDX `Title`, the DSL `#NAME`, the Yomitan `index.json` `title`, or the file's base name, and is editable in the import dialog. Re-importing under an existing name replaces that dictionary after asking `Replace "<name>"?`.
- **Source list:** the built-in source names stay `Wiktionary (English)` and `Google Translate`. Imported names must not collide with them; the import dialog refuses them.

## Review Focus

1. **Import interrupted** (app killed, cancelled, or a parse error halfway through).
   - No half-dictionary is ever used for lookups: rows with `complete = 0` are ignored.
   - On the next start, incomplete dictionaries and their entries are deleted.
   - A parse error shows `Import failed: <reason>` and leaves no rows behind. *(Tasks 1–2)*
2. **Big or odd files:**
   - a 64-bit-offset StarDict (`idxoffsetbits=64`)
   - a `.dict.dz` file
   - a DSL file in UTF-16LE with a BOM
   - a CSV file with a BOM and quoted fields containing commas and newlines
   - a JSON file over 100 MB, which must be parsed as a stream, not as one JsonElement

   *(Tasks 2–3)*
3. **MDX variants:** v1.2 and v2.0 headers, zlib and LZO blocks, `Encrypted="2"` key-info blocks, and UTF-8 or UTF-16 encodings. `@@@LINK=target` entries resolve to the target's definition. An unsupported variant fails with a clear message (`Unsupported MDX: <detail>`), not a crash. *(Task 4)*
4. **Group 1 names match imported dictionaries case-sensitively, exactly as desktop does.**
   - A Group 1 name that isn't imported stays NotInstalled.
   - A3's Wiktionary fallback notice shows only when every Group 1 name is NotInstalled.
   - Deleting a dictionary makes its name NotInstalled again immediately. *(Tasks 1, 5)*
5. **Two imports at once, or an import while a lookup runs.** Imports are serialised in one queue, and lookups keep working on complete dictionaries. *(Tasks 1, 5)*

---

### Task 1: Room v3, LocalDictionarySource, DictionaryRegistry, importer core

**Files:**
- Modify: `data/AppDatabase.kt` (v3, `MIGRATION_2_3`), `AppContainer.kt`, `dict/DictionaryLookup.kt`, `ui/mining/MiningFactory.kt` (if needed)
- Create:
  - `data/DictionaryEntity.kt`, holding `@Entity(tableName="dictionaries") DictionaryEntity(id: Long autogen, name: String unique index, format: String, entryCount: Int, importedAt: Long, complete: Boolean)` and `@Entity(tableName="dict_entries", indices=[Index("dictId","key")], foreignKeys = CASCADE on dictId) DictEntryEntity(id autogen, dictId: Long, key: String, headword: String, html: String)`
  - `data/DictDao.kt`
  - `dict/local/LocalDictionarySource.kt`
  - `dict/local/DictionaryRegistry.kt`
  - `dict/local/DictionaryImporter.kt`
- Test: `MigrationTest` (2→3), `DictDaoTest`, `LocalDictionarySourceTest`, `DictionaryImporterTest`, plus updates to `DictionaryLookupTest`

**Interfaces:**
- Produces:
  - `data class DictEntry(val headword: String, val html: String)`.
  - `interface DictionaryParser { val format: String; suspend fun parse(files: ImportFiles, emit: suspend (DictEntry) -> Unit): ParsedInfo }`.
    - `ImportFiles` is a map from lowercased file name to an opener `() -> InputStream`.
    - `ParsedInfo(suggestedName: String?)`.
    - Parsers throw `ImportException(message)` for bad input.
  - `class DictionaryImporter(db, dao)` with `suspend fun import(name: String, parser: DictionaryParser, files: ImportFiles, replace: Boolean, progress: (Int) -> Unit): ImportResult`. Its behaviour:
    - It inserts the `dictionaries` row with `complete=false`, then streams entries in batches of 500, each batch in its own transaction.
    - At the end it sets `complete=true` and `entryCount`. With `replace=true` it deletes the old dictionary of that name in the same final transaction.
    - On any exception other than cancellation it deletes the new row (cascade) and returns `ImportResult.Failed(message)`. Cancellation also deletes the row, under NonCancellable.
    - Imports run one at a time through a Mutex.
  - `suspend fun DictDao.cleanupIncomplete()`, called once at app start from AppContainer/VsApp.
  - `class LocalDictionarySource(name, dictId, dao) : DictionarySource`. Its `lookup(term)`:
    - returns Found with one combined Definition for the key, as described in Global Constraints;
    - returns NotFound when nothing matches.
  - `class DictionaryRegistry(builtIns: List<DictionarySource>, dao)` with `suspend fun sources(): Map<String, DictionarySource>`. It reads complete dictionaries through a Room Flow that is cached while observed, and adds one LocalDictionarySource per row. Built-ins win name clashes. It also exposes `val installed: Flow<List<DictionaryEntity>>`.
  - `DictionaryLookup` takes `suspend () -> Map<String, DictionarySource>` instead of a fixed map.
- [ ] **Step 1: Write the failing tests:**
  - **Migration 2→3:** a v2 database built from `2.json` keeps its notes and book_prefs rows, and the new tables exist.
  - **Importer, success:** importing 1 200 entries through a fake parser gives `entryCount` 1200, `complete` true, and the lookup finds `Haus` for the term `haus`.
  - **Importer, failure:** a parser that throws after 600 entries leaves no `dictionaries` or `dict_entries` rows, and the result is `Failed("…")`.
  - **Importer, replace:** `replace=true` keeps the old dictionary until the new one completes, then only the new one exists.
  - **Cleanup:** `cleanupIncomplete` deletes a `complete=false` row and its entries.
  - **Registry:** a Group 1 name present and complete gives Found. An incomplete one gives NotInstalled. After a delete the name gives NotInstalled.
  - **Combining entries:** two entries with key `bank` combine with `<hr>` in insertion order.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.** Wire `DictionaryRegistry` in AppContainer with the existing Wiktionary and Lingva sources as built-ins.
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(dict): Room v3 local dictionaries, registry and importer core`.

### Task 2: Parsers — StarDict, JSON, CSV/TSV

**Files:**
- Create: `dict/local/StarDictParser.kt`, `dict/local/JsonDictParser.kt`, `dict/local/CsvDictParser.kt`, `dict/local/TextHtml.kt` (shared plain-text → HTML: escape, then `\n` → `<br>`)
- Test: `StarDictParserTest`, `JsonDictParserTest`, `CsvDictParserTest`. Tests build tiny fixture files in code (byte arrays), not checked-in binaries.

**Interfaces:**
- Consumes: `DictionaryParser`, `DictEntry`, `ImportFiles`, `ImportException` (Task 1).
- Produces three parsers.
- **`StarDictParser`** (needs `.ifo` + `.idx` + `.dict` or `.dict.dz`, optional `.syn`):
  - **.ifo:** a text file starting `StarDict's dict ifo file`, then `key=value` lines. It reads `bookname`, `wordcount`, `idxoffsetbits` (32 default, or 64) and `sametypesequence`.
  - **.idx:** repeated `word\0` + offset (u32, or u64 when 64-bit) + size (u32), big-endian. A `.idx.gz` is also accepted.
  - **Reading definitions:** sort the idx entries by offset, then stream the `.dict` once, through GZIPInputStream for `.dz`, skipping forward. Never seek backwards and never load the whole file.
  - **Data types:**
    - With `sametypesequence`, the data is the concatenated fields of those types. The last field has no terminator or size.
    - Without it, each field is a type char followed by a `\0`-terminated string (lowercase types) or a u32 size + bytes (uppercase types).
    - Types `m`, `l`, `t`, `y` → TextHtml. `h`, `g` → used as HTML. `x` (XDXF) → map `<k>` → `<b>`, `<ex>` → `<i>`, `<abr>` → `<i>`, and strip the other tags.
    - Unknown or binary types (`W`, `P`, `r`, …) are skipped.
  - **.syn:** `synonym\0` + u32 index into the idx order. Each synonym emits an extra DictEntry with the synonym as headword and the target's HTML.
  - **Errors:** a missing `.ifo`, `.idx` or `.dict` throws `ImportException("StarDict needs .ifo, .idx and .dict(.dz) files")`.
- **`JsonDictParser`:**
  - It accepts a top-level object `{"headword": "definition", …}`, or an array of objects with `word|term|headword` and `definition|meaning|definitions`. String values are used as HTML when they contain `<`; otherwise they go through TextHtml. An array of strings is joined with `<br>`.
  - It streams with a hand-written incremental JSON tokenizer over a `Reader` (UTF-8, BOM skipped), so a 100 MB file is never one JsonElement. Each entry's value may be parsed with kotlinx JsonElement once it has been isolated.
- **`CsvDictParser`** (`.csv`, `.tsv`, `.txt`):
  - The delimiter is tab for `.tsv`. Otherwise it is detected from the first line: tab if present, else comma.
  - It follows RFC 4180 quoting: quoted fields may contain the delimiter, newlines and `""` escapes. A BOM is skipped.
  - Column 1 is the headword and column 2 the definition (through TextHtml). Extra columns are ignored, and rows with fewer than two columns are skipped.
- [ ] **Step 1: Write the failing tests:**
  - **StarDict, 32-bit:**
    - A 3-word dictionary with `sametypesequence=m` and a `.dict` gives 3 entries. `Haus` has its text, and `<` is escaped.
    - The same dictionary gzipped as `.dict.dz` gives the same entries.
  - **StarDict, 64-bit:** `idxoffsetbits=64` gives correct offsets.
  - **StarDict, no sametypesequence:** one `h` field and one `m` field are both rendered.
  - **StarDict, `.syn`:** a synonym `Häuser` points to `Haus` and gives an extra entry with Haus's HTML.
  - **StarDict, missing `.idx`:** gives the ImportException message.
  - **StarDict, idx order:** idx entries out of offset order are still read correctly.
  - **JSON:**
    - An object form and an array form both work.
    - An HTML value is kept as HTML, and a plain value is escaped.
    - A BOM is skipped.
    - A generated file of 50 000 entries parses with a heap well under its size. Assert the parser never builds the whole document: a test hook counts the JsonElement roots created, and the count must equal the number of entries.
  - **CSV:**
    - A quoted field containing `,` and `\n` gives one entry.
    - A BOM is skipped.
    - A TSV file is detected.
    - A one-column row is skipped.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(dict): StarDict, JSON and CSV/TSV importers`.

### Task 3: Parsers — Lingvo DSL, Yomitan

**Files:**
- Create: `dict/local/DslParser.kt`, `dict/local/YomitanParser.kt`
- Test: `DslParserTest`, `YomitanParserTest`

**Interfaces:**
- **`DslParser`** (`.dsl` or `.dsl.dz`):
  - **Encoding:** detect a UTF-16LE or UTF-16BE BOM, then a UTF-8 BOM. Without a BOM, assume UTF-16LE when every second byte of the first 200 bytes is 0; otherwise UTF-8.
  - **Header lines** start with `#` (`#NAME "…"`, `#INDEX_LANGUAGE`, …). `#NAME` is the suggested name.
  - **Cards:**
    - Lines that don't start with whitespace are headwords. Several consecutive headword lines share one card.
    - Lines that start with a tab or spaces are the card body.
    - `{…}` in a headword marks an unsorted part: remove the braces and keep the text. `\` escapes in headwords are unescaped.
  - **Body markup → HTML:**
    - `[b]` → `<b>`, `[i]` → `<i>`, `[u]` → `<u>`, `[sup]` / `[sub]` as HTML.
    - `[c]` and `[c color]` → `<font color>`, default `green`.
    - `[m1]`–`[m9]` → `<div style="margin-left:Nem">`.
    - `[trn]`, `[!trs]`, `[com]`, `[ex]` → `<i>` for ex and com; the others are dropped and their text kept.
    - `[p]` → `<i>`.
    - `[ref]x[/ref]` and `<<x>>` → `<u>x</u>`.
    - `[url]` → text.
    - `[s]…[/s]` (media) → removed.
    - `[lang …]` and `[*]` → dropped, text kept.
    - `{{comment}}` → removed.
    - `\[` and `\]` → literal brackets.
    - Each body line becomes its own line, joined with `<br>`. The text is escaped before the tags are applied.
  - **Subentries:** a line `@ subword` starts a sub-card until `@` alone. Emit it as its own entry.
- **`YomitanParser`** (`.zip`):
  - **Archive:** `index.json` gives `title` (the suggested name) and `format`/`version` 3. Then the `term_bank_*.json` files are read in name order, one file at a time.
  - **Rows:** each row is `[term, reading, defTags, rules, score, glossary[], sequence, termTags]`, and the headword is `term`.
  - **HTML:** when the reading is non-empty and differs from the term, emit `<i>reading</i><br>`. Glossary items each become an `<li>` inside `<ol>`:
    - a string → escaped;
    - `{type:"text", text}` → the text;
    - `{type:"structured-content", content}` → flattened recursively: strings escaped; a node with `tag` in `ul/ol/li/div/span/ruby/rt/table/tr/td/th/br/i/b` → that tag; other tags → children only; `img` → dropped;
    - `{type:"image"}` → dropped.
  - **Validation:** a zip without `index.json` throws `ImportException("Not a Yomitan dictionary (index.json missing)")`. `kanji_bank` and `term_meta_bank` files are ignored.
- [ ] **Step 1: Write the failing tests:**
  - **DSL:**
    - A UTF-16LE file with a BOM and two cards, the first with two headword lines, gives three entries. The markup becomes the expected HTML strings.
    - A UTF-8 file without a BOM works.
    - A `.dsl.dz` file works.
    - `{{x}}` is removed and `[s]a.wav[/s]` is removed.
    - The `#NAME` header gives `suggestedName`.
    - An `@` subentry is emitted.
  - **Yomitan:**
    - A zip with `index.json` and `term_bank_1.json` holding a string glossary and a structured-content glossary gives the expected HTML. The reading shows only when it differs from the term.
    - A missing `index.json` gives the message.
    - Two term banks are both read.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(dict): Lingvo DSL and Yomitan importers`.

### Task 4: Parser — MDict MDX

**Files:**
- Create: `dict/local/MdxParser.kt`, `dict/local/Lzo.kt` (LZO1X decompressor), `dict/local/Ripemd128.kt`
- Test: `MdxParserTest` (includes a small MDX writer in the test sources that produces v2.0 and v1.2 files, zlib and stored, with and without `Encrypted="2"`), `LzoTest`, `Ripemd128Test`

**Interfaces:**
- **`MdxParser`** (`.mdx`; a matching `.mdd` is accepted and ignored with a note in the result, see the ruling below). It follows the public MDict format, as in the readmdict reference:
  - **Header:** a u32 BE length, then a UTF-16LE XML header (`GeneratedByEngineVersion`, `Encrypted`, `Encoding`, `Title`), then an adler32 checksum.
  - **Versions:** a version ≥ 2.0 uses u64 numbers and a key-block-info header with a checksum. Version 1.2 uses u32 numbers.
  - **Encrypted & 2** means the key block info is encrypted. Decrypt it with RIPEMD-128 over `(info[4..8] + 0x95 0x36 0x00 0x00)`, then use the fast XOR/nibble-swap decrypt. Encrypted & 1, which needs a registration code, throws `ImportException("Unsupported MDX: encrypted with a registration key")`.
  - **Block compression:** each block starts with a type u32 LE: `0` stored, `1` LZO1X, `2` zlib. It is followed by adler32 and then the data.
  - **Key blocks:** these give (record offset, key text). The key encoding is UTF-16LE when `Encoding` is UTF-16, else UTF-8 / GBK / Big5 via `Charset.forName`, with an unsupported charset → ImportException.
  - **Record blocks:** decompress each block once. Slice each key's record from its offset to the next key's offset, and strip a trailing `\0`.
  - **Links:** records that start with `@@@LINK=` are links. After parsing, resolve each link to the target key's HTML, following at most 5 hops; an unresolved link is dropped.
  - **Memory:** links need a second pass. Collect only the link pairs (headword → target) in memory and resolve them through the DAO after the main pass. `DictionaryImporter` provides a hook, `parser.afterInsert(dictId, dao)`; add it with a default no-op.
  - **Styles:** HTML `<link rel=stylesheet>` and `<img>` are stripped by the sanitiser. That is acceptable, because text definitions are the goal.
- [ ] **Step 1: Write the failing tests:**
  - **RIPEMD-128:** the published vectors (`""` → `cdf26213a150dc3ecb610f18f6b38b46`, `"abc"` → `c14a12199c66e4ba84636b0f69144c77`).
  - **LZO:** decompressing a known LZO1X-1 stream, produced by a test-side compressor or a hard-coded vector, matches the input.
  - **MDX v2.0, zlib, unencrypted:** 3 entries, the Title as suggested name, and a UTF-8 headword `Straße`.
  - **MDX v2.0 with `Encrypted="2"`:** same result.
  - **MDX v1.2:** same result.
  - **MDX, links:** a `@@@LINK=Haus` entry for `Häuser` gives Haus's HTML under `Häuser`.
  - **MDX, registration-key encryption:** `Encrypted="1"` gives the "registration key" message.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(dict): MDict MDX importer with LZO and RIPEMD-128`.

**Ruling (controller):** `.mdd` media (audio and images) is accepted in the file picker but not imported in A4. The mining sheet renders text through `AnnotatedString.fromHtml`, which can't show images, and pronunciation audio comes from Forvo in A5. Cost if wrong: dictionary audio and images are unavailable until a later milestone.

### Task 5: Manage local resources screen, Sources tab, carried rememberSaveable

**Files:**
- Create: `ui/settings/LocalResourcesScreen.kt`, `ui/settings/LocalResourcesViewModel.kt`, `ui/settings/SourcesScreen.kt`, `dict/local/FormatDetect.kt`
- Modify: `ui/settings/SettingsHome.kt` (adds `Sources` and `Manage local resources` entries), `ui/AppNav.kt`, `ui/settings/AnkiSettingsScreen.kt` (rememberSaveable for the text fields; carried from A2)
- Test: `FormatDetectTest`, `LocalResourcesViewModelTest`, `SourcesScreenTest`

**Interfaces:**
- **`FormatDetect.detect(fileNames: List<String>): Detection`** groups the picked files by lowercased base name and returns one `ImportPlan(parser, files, suggestedName)` per dictionary:
  - `.ifo` → StarDict
  - `.mdx` → MDX
  - `.dsl` / `.dsl.dz` → DSL
  - `.json` → JSON
  - `.csv` / `.tsv` / `.txt` → CSV
  - `.zip` → Yomitan

  StarDict companions share a base name. For `.dict.dz` and `.idx.gz`, strip both extensions. Unknown files are listed as `Skipped: <name>`.
- **Manage local resources screen:**
  - **Import:** an `Import dictionary…` button (SAF `OpenMultipleDocuments`, MIME `*/*`).
  - **Import dialog:** one row per detected dictionary, with an editable name prefilled from `suggestedName`, else the base name. If the name already exists, ask `Replace "<name>"?`. The names `Wiktionary (English)` and `Google Translate` are refused with `That name is used by a built-in source`.
  - **Progress:** `Importing <name>… <n> entries`, with a Cancel button. Then a snackbar: `Imported "<name>" (<n> entries)` or `Import failed: <reason>`.
  - **Background imports:** imports run in `appScope` through `DictionaryImporter` and survive leaving the screen. The progress state is held in the registry or importer as a StateFlow.
  - **List:** each installed dictionary shows name, format and entry count, with a delete icon. Deleting asks `Delete "<name>"?` and removes it with cascade.
  - **Footer:** `Frequency lists and local audio come in a later update.`
- **Sources screen:**
  - **Group 1 and Group 2 lists:** each row has ↑ / ↓ buttons and a `Move to Group 1/2` action. There is no drag; that is a controller ruling to avoid a new dependency.
  - **Group 2 enable switch.**
  - **Available list:** built-ins plus installed dictionaries that are in neither group, each with `Add to Group 1` / `Add to Group 2`.
  - **Not installed:** names in a group that aren't installed show `(not installed)`.
  - **Saving:** changes save immediately through `MiningSettings.setGroup1/setGroup2/setGroup2Enabled`.
  - **Pronunciation sources:** a disabled row reads `Pronunciation sources: Forvo (coming in a later update)`. The lemmatization-policy row for pronunciation comes in A5 with Forvo.
- [ ] **Step 1: Write the failing tests:**
  - **FormatDetect:**
    - `[x.ifo, x.idx, x.dict.dz, x.syn, y.mdx, y.mdd, z.dsl.dz, a.csv, b.zip, c.pdf]` gives StarDict(x, 4 files), MDX(y), DSL(z), CSV(a) and Yomitan(b), and `c.pdf` is skipped.
    - A lone `x.idx` doesn't make a StarDict plan, and `x.idx` is listed as skipped.
  - **ViewModel:**
    - A built-in name is refused.
    - An existing name triggers replace confirmation.
    - A failed import shows the message.
  - **Sources:**
    - ↑ on the second Group 1 item swaps it with the first and saves.
    - Moving an item to Group 2 removes it from Group 1.
    - An uninstalled name shows `(not installed)`.
- [ ] **Step 2:** Run the tests. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4:** Run `./gradlew testDebugUnitTest assembleDebug assembleRelease`. Expected: PASS, APK ≤ 6.8 MB.
- [ ] **Step 5: Commit** `feat(settings): manage local dictionaries and Sources tab`.
