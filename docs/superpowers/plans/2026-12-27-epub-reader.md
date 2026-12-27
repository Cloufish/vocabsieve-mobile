# EPUB reader implementation plan

> For agentic workers: executed inline (native) in the session that wrote it. Steps are checkboxes.

**Goal:** read `.epub` books from the library folders, with word lookup and mining, word colours, bookmarks, Find in book, and a Forvo warning.

**Spec:** `docs/superpowers/specs/2026-12-27-epub-reader-design.md`

## Global constraints
- No new dependencies: use `java.util.zip` and regexes over XHTML; HTML entities are decoded with `app.vsmobile.dict.htmlToPlain`.
- An e-book is a `Book` with `epubUri != null` and no audio chapters (`chapters` is empty). Its id is `"$rootUri/$relPath/$fileName"`, so it can never collide with a folder's audiobook id.
- Reader position reuses `BookState`: `chapterIndex` is the spine chapter and `positionMs` is the paragraph index. Bookmarks use the same encoding.
- Mining from the reader sets `MiningRequest.textOnly = true`: no clip is cut and the Audio section is hidden.
- Forvo warning text: "No Forvo key: cards from books get no pronunciation audio". It appears in the reader banner (dismissible, with a "Set up" button that opens Sources settings) and as a note in the sheet.

## Review focus
1. An EPUB with entities such as `&nbsp;`, nested inline tags, or empty spine items still gives clean paragraphs, with no empty chapters.
2. A DRM-protected or broken zip shows a message instead of crashing.
3. Tapping a word in a long paragraph mines only its sentence, with the right bold span.
4. Library rows, tabs and "Mark finished" work for books without chapters.
5. Reopening a book returns to the saved chapter and paragraph.

## Tasks
- [x] **1. Parser** (`epub/Epub.kt`, test `epub/EpubTest.kt`).
  - `parseEpub(bytes: ZipSource): EpubDoc`, where `EpubDoc(title, author, chapters: List<EpubChapter(title, paragraphs: List<String>)>, coverPath: String?)`.
  - `EpubException(message)` for DRM and broken files.
  - `readEpubCover(...)`.
  - Tests build small EPUBs in memory.
- [x] **2. Library** (`library/Library.kt`, `LibraryCache.kt`).
  - `Book.epubUri`. Each `.epub` file is a book, and counts as a folder member for collections.
  - Cache version 2.
  - Tests in `LibraryScanTest`.
- [x] **3. Sentences** (`epub/Sentences.kt`).
  - `sentenceAt(text, tokens, tokenIndex): Pair<IntRange, String>`.
  - `readerRequest(book, chapter, paragraph, tokenIndex, selection, mode)` returns a `MiningRequest`.
  - Tests.
- [x] **4. Mining text-only.**
  - `MiningRequest.textOnly`: no cut, no audio section, Forvo note.
  - Tests in `MiningViewModelTest` and `MiningSheetTest`.
- [x] **5. Reader UI.**
  - `ui/reader/ReaderViewModel.kt`, `ReaderScreen.kt` (paragraph list built on `CueWords`, title chapter menu, bookmarks, find, banner).
  - Route `reader/{bookId}`. The library opens e-books there and shows the e-book line and icon.
  - Tests: `ReaderViewModelTest`, `ReaderScreenTest`.
- [x] **6. Release.**
  - Version 0.12.0, full suite, emulator check with a sample EPUB, commit, merge, APK to Drive.
