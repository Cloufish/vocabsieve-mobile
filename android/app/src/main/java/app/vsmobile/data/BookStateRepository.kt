package app.vsmobile.data

import kotlinx.coroutines.flow.Flow

class BookStateRepository(
    db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val states = db.bookStateDao()
    private val bookmarks = db.bookmarkDao()

    suspend fun load(bookId: String): BookState? = states.get(bookId)

    suspend fun savePosition(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, speed: Float) =
        states.savePosition(bookId, chapterIndex, chapterName, positionMs, speed, clock())

    suspend fun setFinished(bookId: String, finished: Boolean) =
        states.setFinished(bookId, finished, clock())

    fun bookmarks(bookId: String): Flow<List<Bookmark>> = bookmarks.observe(bookId)

    suspend fun addBookmark(bookId: String, chapterIndex: Int, chapterName: String, positionMs: Long, cueText: String?) {
        bookmarks.insert(Bookmark(bookId = bookId, chapterIndex = chapterIndex, chapterName = chapterName, positionMs = positionMs, cueText = cueText, createdAt = clock()))
    }

    suspend fun deleteBookmark(id: Long) = bookmarks.delete(id)
}
