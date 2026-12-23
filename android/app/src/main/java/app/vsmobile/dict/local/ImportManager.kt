package app.vsmobile.dict.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/** A queued or running import; [running] is true once the manager's consumer has picked it up. */
data class ImportJob(val id: Long, val name: String, val count: Int = 0, val running: Boolean = false)

/**
 * Runs imports in the app scope, so they survive leaving the screen, and publishes the queue and the outcome
 * message as state. One consumer coroutine takes queued imports strictly in enqueue order, one at a time.
 */
class ImportManager(private val appScope: CoroutineScope, private val importer: DictionaryImporter) {
    private class Pending(val id: Long, val name: String, val parser: DictionaryParser, val files: ImportFiles, val replace: Boolean, val lang: String? = null) {
        var cancelled = false
        var handle: Job? = null
    }

    /** Space-freeing after deletes and replaces; [DbCompactor.busy] tells the UI. */
    val compactor: DbCompactor get() = importer.compactor

    private val lock = Any()
    private val nextId = AtomicLong(1)
    private val pending = HashMap<Long, Pending>()
    private val queue = Channel<Pending>(Channel.UNLIMITED)
    private val _jobs = MutableStateFlow<List<ImportJob>>(emptyList())
    private val _message = MutableStateFlow<String?>(null)

    val jobs: StateFlow<List<ImportJob>> = _jobs.asStateFlow()

    /** Outcome of finished imports, kept until cleared; several outcomes are joined by newlines. */
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        appScope.launch { for (p in queue) run(p) }
    }

    /** Clears the message only if it still is [shown], so an outcome posted since is not lost. */
    fun clearMessage(shown: String) { _message.compareAndSet(shown, null) }

    fun enqueue(name: String, parser: DictionaryParser, files: ImportFiles, replace: Boolean, lang: String? = null) {
        val p = Pending(nextId.getAndIncrement(), name, parser, files, replace, lang)
        synchronized(lock) {
            pending[p.id] = p
            _jobs.update { it + ImportJob(p.id, name) }
        }
        queue.trySend(p)
    }

    /** Cancels a running import (it cleans up after itself) or drops a queued one without running it. */
    fun cancel(id: Long) {
        synchronized(lock) {
            val p = pending[id] ?: return
            p.cancelled = true
            val h = p.handle
            if (h != null) h.cancel() else { pending.remove(id); drop(id) }
        }
    }

    private fun drop(id: Long) { _jobs.update { list -> list.filter { it.id != id } } }

    private suspend fun run(p: Pending) {
        val job = appScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = withContext(Dispatchers.IO) { importer.import(p.name, p.parser, p.files, p.replace, p.lang) { n ->
                    _jobs.update { list -> list.map { if (it.id == p.id) it.copy(count = n) else it } }
                } }
                post(
                    when (result) {
                        is ImportResult.Success -> "Imported \"${result.name}\" (${result.entryCount} entries)" + result.notes.joinToString("") { " $it" }
                        is ImportResult.Failed -> "Import failed: ${result.message}"
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                post("Import failed: ${e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName}")
            }
        }
        synchronized(lock) {
            if (p.cancelled) return
            p.handle = job
            _jobs.update { list -> list.map { if (it.id == p.id) it.copy(running = true) else it } }
        }
        job.start()
        job.join()
        synchronized(lock) { pending.remove(p.id); drop(p.id) }
    }

    /** Posts a message through the same path as import outcomes (e.g. one found at app start). */
    fun postMessage(text: String) = post(text)

    private fun post(text: String) { _message.update { old -> if (old == null) text else "$old\n$text" } }
}
