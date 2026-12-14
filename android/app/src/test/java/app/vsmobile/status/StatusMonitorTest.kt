package app.vsmobile.status

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.anki.AnkiClient
import app.vsmobile.anki.AnkiConnect
import app.vsmobile.anki.AnkiError
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.anki.Transport
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.settings.AnkiSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.net.ConnectException

private class ScriptedTransport : Transport {
    val calls = mutableListOf<String>()
    val urls = mutableListOf<String>()
    val replies = mutableMapOf<String, () -> String>()
    override suspend fun post(url: String, body: String, timeoutMs: Int): String {
        val action = Json.parseToJsonElement(body).jsonObject["action"]!!.jsonPrimitive.content
        calls += action
        urls += url
        return (replies[action] ?: error("no reply for $action"))()
    }
    fun count(action: String) = calls.count { it == action }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StatusMonitorTest {
    private val files = mutableListOf<File>()

    @After fun tearDown() { files.forEach { it.delete() } }

    private class Rig(val t: ScriptedTransport, val client: AnkiClient, val settings: AnkiSettings, val monitor: StatusMonitor)

    private fun TestScope.rig(): Rig {
        val file = File.createTempFile("mon", ".preferences_pb").also { it.delete(); files += it }
        val dsScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val settings = AnkiSettings(PreferenceDataStoreFactory.create(scope = dsScope, produceFile = { file }))
        settings.track(backgroundScope)
        val t = ScriptedTransport().apply {
            replies["version"] = { """{"result":6,"error":null}""" }
            replies["deckNames"] = { """{"result":["d"],"error":null}""" }
            replies["modelNames"] = { """{"result":["m"],"error":null}""" }
            replies["modelFieldNames"] = { """{"result":["Sentence"],"error":null}""" }
        }
        val client = AnkiConnect(t, settings::apiUrlNow)
        val monitor = StatusMonitor(client, settings, backgroundScope, { currentTime })
        return Rig(t, client, settings, monitor)
    }

    @Test fun connectedUpdatesStatus() = runTest {
        val r = rig()
        r.monitor.checkNow()
        val s = r.monitor.status.value
        assertEquals(Conn.CONNECTED, s.conn)
        assertEquals(6, s.apiVersion)
        assertNotNull(s.lastSeenMs)
        assertNotNull(s.latencyMs)
    }

    @Test fun unreachableAfterConnected() = runTest {
        val r = rig()
        r.monitor.checkNow()
        advanceTimeBy(1000)
        val seen = r.monitor.status.value.lastSeenMs
        r.t.replies["version"] = { throw ConnectException("refused") }
        r.monitor.checkNow()
        val s = r.monitor.status.value
        assertEquals(Conn.UNREACHABLE, s.conn)
        assertEquals(seen, s.lastSeenMs)
        assertNotNull(s.lastError)
        assertNull(s.latencyMs)
    }

    @Test fun protocolIsError() = runTest {
        val r = rig()
        r.t.replies["version"] = { "AnkiConnect v.6" }
        r.monitor.checkNow()
        assertEquals(Conn.ERROR, r.monitor.status.value.conn)
    }

    @Test fun pollsEvery5sWhileStarted() = runTest {
        val r = rig()
        r.monitor.start()
        r.monitor.start()
        advanceTimeBy(15_001)
        assertEquals(4, r.t.count("version"))
        r.monitor.stop()
        advanceTimeBy(20_000)
        assertEquals(4, r.t.count("version"))
    }

    @Test fun configCheckedOnConnectTransitionOnly() = runTest {
        val r = rig()
        var emitted = 0
        backgroundScope.launch { r.monitor.connected.collect { emitted++ } }
        runCurrent()
        r.monitor.start()
        advanceTimeBy(10_001) // three connected ticks
        assertEquals(3, r.t.count("version"))
        assertEquals(1, r.t.count("deckNames"))
        assertNotNull(r.monitor.status.value.configIssues)
        r.t.replies["version"] = { throw ConnectException("refused") }
        advanceTimeBy(5_000)
        assertEquals(Conn.UNREACHABLE, r.monitor.status.value.conn)
        r.t.replies["version"] = { """{"result":6,"error":null}""" }
        advanceTimeBy(5_000)
        assertEquals(Conn.CONNECTED, r.monitor.status.value.conn)
        assertEquals(2, r.t.count("deckNames"))
        assertEquals(2, emitted)
    }

    @Test fun deckChangeRechecksConfig() = runTest {
        val r = rig()
        r.monitor.start()
        advanceTimeBy(1)
        assertEquals(1, r.t.count("deckNames"))
        r.settings.setDeck("other")
        advanceTimeBy(1)
        assertEquals(2, r.t.count("deckNames"))
    }

    @Test fun urlChangeTakesEffectNextTick() = runTest {
        val r = rig()
        r.monitor.start()
        advanceTimeBy(1)
        r.settings.setApiUrl("10.0.0.9:8765")
        advanceTimeBy(5_000)
        assertEquals("http://10.0.0.9:8765", r.t.urls.last())
        assertEquals("http://10.0.0.9:8765", r.monitor.status.value.apiUrl)
    }

    @Test fun disabledStopsPollingAndResumesWhenReenabled() = runTest {
        val r = rig()
        r.settings.setEnabled(false)
        r.monitor.start()
        advanceTimeBy(15_001)
        assertEquals(Conn.DISABLED, r.monitor.status.value.conn)
        assertEquals(0, r.t.count("version"))
        r.monitor.checkNow() // "Check now" while disabled is a no-op
        assertEquals(0, r.t.count("version"))
        r.settings.setEnabled(true)
        advanceTimeBy(1)
        assertEquals(1, r.t.count("version"))
        assertEquals(Conn.CONNECTED, r.monitor.status.value.conn)
        advanceTimeBy(5_000)
        assertEquals(2, r.t.count("version"))
        r.settings.setEnabled(false)
        advanceTimeBy(1)
        assertEquals(Conn.DISABLED, r.monitor.status.value.conn)
        advanceTimeBy(20_000)
        assertEquals(2, r.t.count("version"))
    }

    @Test fun urlChangeRechecksConfigAgainstTheNewUrl() = runTest {
        val r = rig()
        r.monitor.start()
        advanceTimeBy(1)
        r.settings.setApiUrl("10.0.0.9:8765")
        advanceTimeBy(1)
        val lastDeck = r.t.calls.indexOfLast { it == "deckNames" }
        assertEquals(2, r.t.count("deckNames"))
        assertEquals("http://10.0.0.9:8765", r.t.urls[lastDeck])
    }

    @Test fun customUrlStoredBeforeStartIsFirstRequest() = runTest {
        val r = rig()
        r.settings.setApiUrl("10.0.0.5:8765")
        r.monitor.start()
        advanceTimeBy(1)
        assertEquals("http://10.0.0.5:8765", r.t.urls.first())
    }

    @Test fun persistentConfigFailureIsReportedNotRetriedEveryTick() = runTest {
        val r = rig()
        r.t.replies["deckNames"] = { """{"result":null,"error":"collection is not available"}""" }
        r.monitor.start()
        advanceTimeBy(10_001)
        assertEquals(3, r.t.count("version"))
        assertEquals(1, r.t.count("deckNames"))
        assertNotNull(r.monitor.status.value.configError)
    }

    @Test fun nonIoTransportExceptionIsUnreachableAndLoopContinues() = runTest {
        val r = rig()
        r.monitor.start()
        advanceTimeBy(1)
        r.t.replies["version"] = { throw IllegalStateException("boom") }
        advanceTimeBy(5_000)
        assertEquals(Conn.UNREACHABLE, r.monitor.status.value.conn)
        assertNotNull(r.monitor.status.value.lastError)
        r.t.replies["version"] = { """{"result":6,"error":null}""" }
        advanceTimeBy(5_000)
        assertEquals(Conn.CONNECTED, r.monitor.status.value.conn)
    }

    @Test fun startAfterStopResumesPolling() = runTest {
        val r = rig()
        r.monitor.start()
        advanceTimeBy(1)
        r.monitor.stop()
        advanceTimeBy(20_000)
        assertEquals(1, r.t.count("version"))
        r.monitor.start()
        advanceTimeBy(5_001)
        assertEquals(3, r.t.count("version"))
    }

    @Test fun switchingTheConnectionForgetsTheOldChecks() = runTest {
        val r = rig()
        r.settings.setConnection(AnkiConnection.ANKICONNECT)
        r.monitor.start()
        advanceTimeBy(1)
        assertEquals(AnkiConnection.ANKICONNECT, r.monitor.status.value.connection)
        r.t.replies["version"] = { throw ConnectException("refused") }
        r.settings.setConnection(AnkiConnection.ANKIDROID)
        advanceTimeBy(1)
        val s = r.monitor.status.value
        assertEquals(AnkiConnection.ANKIDROID, s.connection)
        assertEquals(Conn.UNREACHABLE, s.conn)
        assertEquals(1, s.history.checks.size)
        assertNull(s.lastSeenMs)
        assertNull(s.configIssues)
    }

    @Test fun theProblemIsShownAndClearedOnceSolved() = runTest {
        val r = rig()
        var allowed = false
        val client = object : AnkiClient by r.client {
            override suspend fun version() = if (allowed) r.client.version() else Result.failure(AnkiError.Unreachable(ConnectException("no access"), AnkiProblem.NO_ACCESS))
        }
        val monitor = StatusMonitor(client, r.settings, backgroundScope, { currentTime })
        monitor.checkNow()
        assertEquals(AnkiProblem.NO_ACCESS, monitor.status.value.problem)
        allowed = true
        monitor.checkNow()
        assertNull(monitor.status.value.problem)
        assertEquals(Conn.CONNECTED, monitor.status.value.conn)
    }
}
