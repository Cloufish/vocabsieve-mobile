package app.vsmobile.hardcover

/** A started library book and how far into it the user is, in whole [percent]. */
class ProgressItem(val bookId: String, val ref: BookRef, val percent: Int, val audio: Boolean)

/**
 * Copies how far the user is into each started book to its read on Hardcover. Each whole percent is sent once per book,
 * and only forward: progress made on Hardcover (or elsewhere) that is further along is left alone. Books Hardcover
 * doesn't have on the Currently Reading shelf are skipped; a failed save is tried again on the next run.
 */
class ProgressSync(
    private val hardcover: Hardcover,
    private val sent: suspend () -> Map<String, Int>,
    private val markSent: suspend (String, Int) -> Unit,
) {
    suspend fun sync(items: List<ProgressItem>) {
        val already = sent()
        for (item in items) {
            if (item.percent < 1 || already[item.bookId] == item.percent) continue
            val book = hardcover.bookFor(item.bookId, item.ref, background = true) ?: continue
            try {
                val read = hardcover.readInProgress(book.id, background = true)
                if (read != null && (read.percent ?: 0.0) < item.percent) hardcover.setProgress(read, item.percent, item.audio, background = true)
                markSent(item.bookId, item.percent)
            } catch (e: HardcoverException) {
                // Tried again next time.
            }
        }
    }
}
