package app.vsmobile.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class BookStateRepository(
    db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val states = db.bookStateDao()
    private val bookmarks = db.bookmarkDao()
    private val favourites = db.favouriteDao()

    suspend fun load(bookId: String): BookState? = states.get(bookId)

    suspend fun savePosition(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, speed: Float) =
        states.savePosition(bookId, chapterIndex, chapterName, positionMs, speed, clock())

    suspend fun setFinished(bookId: String, finished: Boolean) =
        states.setFinished(bookId, finished, clock())

    suspend fun markFinished(bookId: String, finished: Boolean, firstChapterName: String) =
        states.markFinished(bookId, finished, firstChapterName, clock())

    fun allStates(): Flow<Map<String, BookState>> = states.observeAll().map { list -> list.associateBy { it.bookId } }

    fun finishedIds(): Flow<Set<String>> = states.observeFinishedIds().map { it.toSet() }

    fun favouriteIds(): Flow<Set<String>> = favourites.observeIds().map { it.toSet() }

    suspend fun setFavourite(bookIds: Collection<String>, favourite: Boolean) = favourites.set(bookIds, favourite, clock())

    fun bookmarks(bookId: String): Flow<List<Bookmark>> = bookmarks.observe(bookId)

    suspend fun addBookmark(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, cueText: String?) {
        bookmarks.insert(Bookmark(bookId = bookId, chapterIndex = chapterIndex, chapterName = chapterName, positionMs = positionMs, cueText = cueText, createdAt = clock()))
    }

    suspend fun deleteBookmark(id: Long) = bookmarks.delete(id)
}
