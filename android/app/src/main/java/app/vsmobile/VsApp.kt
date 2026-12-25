package app.vsmobile

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.vsmobile.data.cleanupIncomplete
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class VsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.appScope.launch {
            if (container.database.dictDao().cleanupIncomplete() > 0) {
                container.importManager.postMessage("An import was interrupted \u2014 please import it again")
            }
        }
        // Not only on a fresh connect: `connected` doesn't re-emit when the status was already CONNECTED.
        container.appScope.launch { container.statusMonitor.connected.collect { container.outbox.trySend() } }
        // The evening goal reminder: set again whenever its hour changes, and on every start (alarms are lost on update).
        container.appScope.launch {
            container.playerSettings.prefs.map { it.goalReminderHour }.distinctUntilChanged()
                .collect { app.vsmobile.stats.GoalReminderScheduler.schedule(this@VsApp, it) }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                container.statusMonitor.start()
                container.ankiTracker.start()
                container.outbox.trySend() // app start and every foreground; the first drain also resets stale SENDING rows
            }

            override fun onStop(owner: LifecycleOwner) {
                container.statusMonitor.stop()
                container.ankiTracker.stop()
            }
        })
    }
}
