# A7b: Collections and Favourites Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Books that share a folder appear as one collection in the Library, and favourite books are listed first.

**Architecture:** The scanner notes each book's parent folder. A pure function turns books, favourites, tab and search into the list of rows to show. Favourites live in their own Room table. The Library screen draws the rows and shows an opened collection in place.

**Tech Stack:** Kotlin, Compose M3, Room, JUnit4 + Robolectric.

**Spec:** `docs/superpowers/plans/roadmap.md`, "Requirements recorded for A7b".

## Global Constraints

- Room goes from version 6 to 7 by a migration; no existing table changes. Book ids stay exactly as they are, or saved positions are lost.
- No new dependencies, no new permissions. minSdk 29. Release APK under 13 MB. versionName `0.8.0`, versionCode 3; `USER_AGENT` follows the version ("VocabSieveMobile/0.8").
- The scan does no extra folder queries: it uses only the children lists it already reads.
- UI text in plain, short English: "Add to favourites", "Remove from favourites", "Favourites", "3 books · 1 finished".
- State is never shown by colour alone; every icon button has a content description; touch targets are at least 48 dp.

## Rulings

1. A collection is a folder with at least two books as direct subfolders. The library folder itself never counts. A folder that only holds collections isn't one. The books' count ignores tabs and search.
2. A book folder whose mp3s are split into "CD1", "CD2" subfolders becomes a collection of those parts. The files can't tell this case from a series.
3. Collections group books on the All tab only. New, Started and Finished list books directly, each with its collection's name as a small line, so the book in progress is one tap away.
4. On every tab, favourites come first. On All, a favourite from a collection shows at the top and again inside its collection; any other favourite shows once.
5. A search lists collections whose name matches (All tab only), then every matching book directly. A book matches when the title and collection name together contain every search word.
6. Tab counts count books, as today.
7. The collection cover is the folder's own cover image if there is one, otherwise the cover of its first book.
8. An opened collection shows all of its books, favourites first, without tabs. It closes with Back, on a profile switch, when a search opens, and when a rescan leaves no such collection.
9. Long-pressing a collection selects its books. While selecting, tapping a collection selects all of its books, or clears them if all are selected. "Select all" covers the books in the current list, including those in collections.

## Review Focus

- Two library folders that each hold a folder named "Serie": two separate collections (the id holds the root).
- A collection that loses a book on rescan while it is open: the screen goes back to the list, no crash.
- A favourite whose folder is missing (SD card out, profile switched): the mark stays and works again later.
- The same book listed twice on All (favourite + matching book in search): no duplicate list keys, which crash a LazyColumn.
- A fast double tap on the star: ends in the state the user last saw asked for, never a duplicate-row error.

---

### Task 1: Collections in the scan, favourites in the database, and the row list

**Files:**
- Modify: `library/Library.kt`, `data/AppDatabase.kt`, `data/BookStateRepository.kt`, where the migrations are registered, the exported schema `7.json`
- Create: `data/Favourite.kt` (entity + DAO), `library/LibraryRows.kt`
- Test: `library/LibraryScannerTest.kt`, `library/LibraryRowsTest.kt`, `data/MigrationTest.kt`, `data/BookStateRepositoryTest.kt`

**Interfaces — produces:**

```kotlin
data class CollectionRef(val id: String, val name: String, val coverUri: String?)
data class Book(/* existing fields */ val collection: CollectionRef? = null)   // null when the book is in no collection

@Entity(tableName = "favourites") data class Favourite(@PrimaryKey val bookId: String, val addedAt: Long)
// BookStateRepository
fun favouriteIds(): Flow<Set<String>>
suspend fun setFavourite(bookIds: Collection<String>, favourite: Boolean)   // one transaction; repeats are harmless

// library/LibraryRows.kt — pure
data class BookCollection(val id: String, val name: String, val coverUri: String?, val books: List<Book>)
sealed interface LibraryRow { val key: String
    data class BookItem(val book: Book, val favourite: Boolean, val showCollection: Boolean) : LibraryRow   // key "book:<id>"
    data class CollectionItem(val collection: BookCollection) : LibraryRow }                               // key "collection:<id>"
fun collectionsOf(books: List<Book>): List<BookCollection>
/** [shown] = books after tab and search; [grouped] = All tab without a search; [matching] = collections to list by name. */
fun libraryRows(shown: List<Book>, favourites: Set<String>, grouped: Boolean, matching: List<BookCollection> = emptyList()): List<LibraryRow>
fun collectionBooks(c: BookCollection, favourites: Set<String>): List<Book>   // favourites first, natural order within each group
```

- [ ] **Step 1: failing scanner tests.** Root/`Die Tribute von Panem`/{`Band 1`,`Band 2`,`Band 10`} → all three have a ref named "Die Tribute von Panem", id `<rootUri>/Die Tribute von Panem`. A folder with one book → null. Books directly in the root → null. `Autor/Serie/{A,B}` → "Serie", and "Autor" is no collection. Two roots with the same folder name → two ids. `cover.jpg` in the collection folder → `coverUri` set. All existing ids unchanged.
- [ ] **Step 2: failing row tests.** Order on All: favourites (natural order), then single books and collections together in natural order of title/name. A favourite single book isn't repeated. A favourite in a collection shows on top and the collection keeps it. Not grouped: favourites first, then the rest, `showCollection` true where the book has one. All keys unique, including with `matching`. `collectionBooks` puts a favourite "Band 10" before "Band 1", "Band 2".
- [ ] **Step 3: failing database tests.** Migration 6→7 keeps a `book_state` and a `seen_words` row and adds an empty `favourites`. `setFavourite` add twice, remove twice, several at once; the flow emits the new set.
- [ ] **Step 4: implement**, then run `./gradlew testDebugUnitTest`. All pass.
- [ ] **Step 5: commit** `feat(library): collections from folders and stored favourites`.

### Task 2: The Library screen

**Files:**
- Modify: `ui/library/LibraryViewModel.kt`, `ui/library/LibraryScreen.kt`, `ui/settings/MiscScreen.kt` (the Delete dialog also names favourites), `app/build.gradle.kts` (version), `docs/superpowers/plans/roadmap.md`
- Create: `res/drawable/ic_star.xml`, `ic_star_outline.xml`, `ic_folder.xml` (24 dp vectors, drawn like the existing ones)
- Test: `ui/library/LibraryScreenTest.kt` (new, Compose + Robolectric), `ui/library/LibraryViewModelTest.kt` (new), `ui/library/LibraryScreenHelpersTest.kt`

**Interfaces — consumes** everything Task 1 produces. **Produces** on `LibraryViewModel`:

```kotlin
val favourites: StateFlow<Set<String>>
val openCollection: StateFlow<BookCollection?>      // derived from the books, so a rescan updates or closes it
fun openCollection(id: String); fun closeCollection()
fun setFavourite(bookId: String, favourite: Boolean)
fun favouriteSelected(favourite: Boolean)           // then leaves selection mode
fun toggleCollection(c: BookCollection)             // ruling 9
```

`searchBooks` matches the title together with the collection name; add `searchCollections(collections, query)` on the same folding.

- [ ] **Step 1: failing view-model tests.** Open a collection, rescan with one book left → `openCollection` is null. Profile switch and opening the search close it. `toggleCollection` adds all, then removes all, and completes a partial selection. `favouriteSelected` writes and clears the selection.
- [ ] **Step 2: failing search tests.** "panem" finds the collection and its books; "panem 2" finds only "Band 2"; accents and case are ignored as today.
- [ ] **Step 3: failing screen tests.** A collection row shows its name and "3 books · 1 finished"; tapping it shows its books and a header with a Back button and the name; system Back returns to the list. The star's description switches between "Add to favourites" and "Remove from favourites" and the book moves to the top. On Started, a book from a collection is listed directly with the collection's name. Selection mode shows both favourites actions and hides the stars.
- [ ] **Step 4: implement.**
  - Collection row: same layout as a book row, cover with a small folder badge, name, then the count line. No duration probing for it.
  - Book row: the star button is at the top right; filled when favourite.
  - A "Favourites" heading stands above the favourites when there are any, and "All books" above the rest (heading semantics).
  - Main list and opened collection keep separate scroll positions; returning lands where the user was.
  - Order of Back: selection, search, collection, leave.
- [ ] **Step 5: full build** `./gradlew testDebugUnitTest assembleDebug assembleRelease`. All pass, release APK under 13 MB.
- [ ] **Step 6: commit** `feat(library): show collections and favourites`.

## After the tasks (controller)

Emulator check: upgrade from 0.7.0 keeps positions and word data; a "Die Tribute von Panem" folder with three books, search, favourites, multi-select, Back order, rotation, dark theme, large font. Then whole-branch review, one fix wave, `a7b-deferred.md`, APK copy as `VocabSieveMobile-0.8.0-A7b.apk`.
