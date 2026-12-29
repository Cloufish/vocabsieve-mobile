package app.vsmobile.hardcover

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate

/**
 * The Hardcover shelf a library book belongs on: [STATUS_WANT_TO_READ] (not started), [STATUS_READING],
 * [STATUS_PAUSED] (left alone for a long time) or [STATUS_READ], with the day it was started or finished when known.
 */
class ShelfItem(val bookId: String, val ref: BookRef, val status: Int, val date: LocalDate? = null)

/**
 * Keeps the user's Hardcover shelves in step with the library, once per book and shelf. It never takes a book back:
 * Want to Read only for a book on no shelf, Currently Reading from none, Want to Read or Paused, Paused only from
 * Currently Reading, Read from anything but Read and Did Not Finish. A book Hardcover has no match for, or a failed save,
 * is tried again on the next run.
 */
class ShelfSync(
    private val hardcover: Hardcover,
    private val synced: suspend () -> Map<String, Int>,
    private val markSynced: suspend (String, Int) -> Unit,
    private val today: () -> LocalDate = LocalDate::now,
) {
    suspend fun sync(items: List<ShelfItem>) {
        val already = synced()
        for (item in items) {
            if (already[item.bookId] == item.status) continue
            val book = hardcover.bookFor(item.bookId, item.ref, background = true) ?: continue
            try {
                val mine = hardcover.myBook(book.id, background = true)
                if (moves(mine?.statusId, item.status)) {
                    hardcover.setStatus(book.id, item.status, mine, background = true, audio = item.ref.info == null)
                    val date = item.date
                    val field = when (item.status) {
                        STATUS_READING -> "started_at"
                        STATUS_READ -> "finished_at"
                        else -> null
                    }
                    if (field != null && date != null && date < today()) hardcover.setReadDate(book.id, field, date, background = true)
                }
                markSynced(item.bookId, item.status)
            } catch (e: HardcoverException) {
                // Tried again next time.
            }
        }
    }

    private fun moves(current: Int?, wanted: Int): Boolean = when (wanted) {
        STATUS_WANT_TO_READ -> current == null
        STATUS_READING -> current == null || current == STATUS_WANT_TO_READ || current == STATUS_PAUSED
        STATUS_PAUSED -> current == STATUS_READING
        STATUS_READ -> current != STATUS_READ && current != STATUS_DNF
        else -> false
    }
}

/** Sets [field] (started_at or finished_at) of the newest read of Hardcover book [bookId] to [date]. */
suspend fun Hardcover.setReadDate(bookId: Long, field: String, date: LocalDate, background: Boolean = false) {
    val query = "query { me { user_books(where: {book_id: {_eq: $bookId}}) { user_book_reads(order_by: {id: desc}, limit: 1) { id } } } }"
    val me = ask(query, background)["me"] as? JsonArray
    val entry = ((me?.firstOrNull() as? JsonObject)?.get("user_books") as? JsonArray)?.firstOrNull() as? JsonObject ?: return
    val read = (entry["user_book_reads"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
    val id = read.str("id")?.toLongOrNull() ?: return
    val result = ask("mutation { update_user_book_read(id: $id, object: {$field: \"$date\"}) { id error } }", background)["update_user_book_read"] as? JsonObject
        ?: throw HardcoverException("Hardcover didn't save it")
    result.str("error")?.takeIf { it.isNotBlank() }?.let { throw HardcoverException("Hardcover: $it") }
}
