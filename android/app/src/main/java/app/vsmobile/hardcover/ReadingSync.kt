package app.vsmobile.hardcover

/**
 * Puts each started library book on the user's "Currently Reading" shelf on Hardcover, once per book. A book already
 * read or being read there is left alone; one they only want to read moves to Currently Reading. A book Hardcover has no
 * match for, or a failed save, is tried again on the next run.
 */
class ReadingSync(
    private val hardcover: Hardcover,
    private val done: suspend () -> Set<String>,
    private val markDone: suspend (String) -> Unit,
) {
    suspend fun sync(started: List<Pair<String, BookRef>>) {
        val already = done()
        for ((bookId, ref) in started) {
            if (bookId in already) continue
            val book = hardcover.bookFor(bookId, ref, background = true) ?: continue
            try {
                val mine = hardcover.myBook(book.id, background = true)
                if (mine == null || mine.statusId == STATUS_WANT_TO_READ) hardcover.setStatus(book.id, STATUS_READING, mine, background = true)
                markDone(bookId)
            } catch (e: HardcoverException) {
                // Tried again next time.
            }
        }
    }
}
