package app.vsmobile.ui

import androidx.compose.ui.test.junit4.ComposeTestRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Waits until [flow] gives a value that [accept]s. It is read on another thread: a runBlocking read inside waitUntil holds
 * up the main thread, and a DataStore write started by the screen may need that thread to finish, so both wait for ever.
 */
fun <T> ComposeTestRule.waitForValue(flow: Flow<T>, accept: (T) -> Boolean) {
    val scope = CoroutineScope(Dispatchers.IO)
    try {
        val seen = scope.async { flow.first { accept(it) } }
        waitUntil(5_000) { seen.isCompleted }
    } finally {
        scope.cancel()
    }
}
