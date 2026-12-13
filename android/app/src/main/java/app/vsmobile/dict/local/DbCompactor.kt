package app.vsmobile.dict.local

import app.vsmobile.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Gives deleted dictionaries' pages back to the file system: SQLite never shrinks the file on its own.
 * [exec] runs the statement; it must not be inside a transaction.
 */
class DbCompactor(private val exec: (String) -> Unit) {
    constructor(db: AppDatabase) : this({ sql -> db.openHelper.writableDatabase.execSQL(sql) })

    private val running = java.util.concurrent.atomic.AtomicInteger()
    private val _busy = MutableStateFlow(false)

    /** True while a VACUUM is running. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** VACUUM off the main thread; a failure (e.g. a full disk) only leaves the file as large as it was. */
    suspend fun vacuum() {
        withContext(NonCancellable + Dispatchers.IO) {
            running.incrementAndGet(); _busy.value = true
            try { exec("VACUUM") } catch (e: Exception) { /* space just isn't freed */ }
            finally { if (running.decrementAndGet() == 0) _busy.value = false }
        }
    }
}
