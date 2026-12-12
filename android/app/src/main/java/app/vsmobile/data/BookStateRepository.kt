package app.vsmobile.data

import kotlinx.coroutines.flow.Flow

class BookStateRepository(
    db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val states = db.bookStateDao()
    private val bookmarks = db.bookmarkDao()

    suspend fun load(bookId: String): BookState? = states.get(bookId)

    suspend fun savePosition(bookId: String, chapterIndex: Int, positionMs: Long, speed: Float) {
        val finished = states.get(bookId)?.finished ?: false
        states.upsert(BookState(bookId, chapterIndex, positionMs, speed, finished, clock()))
    }

    suspend fun setFinished(bookId: String, finished: Boolean) {
        val old = states.get(bookId)
            ?: BookState(bookId, 0, 0L, 1.0f, finished, clock())
        states.upsert(old.copy(finished = finished, updatedAt = clock()))
    }

    fun bookmarks(bookId: String): Flow<List<Bookmark>> = bookmarks.observe(bookId)

    suspend fun addBookmark(bookId: String, chapterIndex: Int, positionMs: Long, cueText: String?) {
        bookmarks.insert(Bookmark(bookId = bookId, chapterIndex = chapterIndex, positionMs = positionMs, cueText = cueText, createdAt = clock()))
    }

    suspend fun deleteBookmark(id: Long) = bookmarks.delete(id)
}
