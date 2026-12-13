package app.vsmobile.dict.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** A queued or running import. The head of [ImportManager.jobs] is the running one; the rest wait on the importer's mutex. */
data class ImportJob(val id: Long, val name: String, val count: Int = 0)

/**
 * Runs imports in the app scope, so they survive leaving the screen, and publishes the queue and the outcome
 * message as state. [DictionaryImporter] serialises them; its mutex is fair, so queue order is run order.
 */
class ImportManager(private val appScope: CoroutineScope, private val importer: DictionaryImporter) {
    private val nextId = AtomicLong(1)
    private val handles = ConcurrentHashMap<Long, Job>()
    private val _jobs = MutableStateFlow<List<ImportJob>>(emptyList())
    private val _message = MutableStateFlow<String?>(null)

    val jobs: StateFlow<List<ImportJob>> = _jobs.asStateFlow()

    /** Outcome of finished imports, kept until [clearMessage]; several outcomes are joined by newlines. */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun clearMessage() { _message.value = null }

    fun enqueue(name: String, parser: DictionaryParser, files: ImportFiles, replace: Boolean) {
        val id = nextId.getAndIncrement()
        _jobs.update { it + ImportJob(id, name) }
        val job = appScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = importer.import(name, parser, files, replace) { n ->
                    _jobs.update { list -> list.map { if (it.id == id) it.copy(count = n) else it } }
                }
                post(
                    when (result) {
                        is ImportResult.Success ->
                            "Imported \"${result.name}\" (${result.entryCount} entries)" +
                                result.notes.joinToString("") { " $it" }
                        is ImportResult.Failed -> "Import failed: ${result.message}"
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                post("Import failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                handles.remove(id)
                _jobs.update { list -> list.filter { it.id != id } }
            }
        }
        handles[id] = job
        job.start()
    }

    fun cancel(id: Long) { handles[id]?.cancel() }

    private fun post(text: String) { _message.update { old -> if (old == null) text else "$old\n$text" } }
}
