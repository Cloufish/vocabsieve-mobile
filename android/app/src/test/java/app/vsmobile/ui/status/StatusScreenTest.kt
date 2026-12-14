package app.vsmobile.ui.status

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import app.vsmobile.data.AnkiRefresh
import app.vsmobile.tracking.TrackerState
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.anki.AnkiProblem
import app.vsmobile.anki.ConfigIssue
import app.vsmobile.settings.AnkiConnection
import app.vsmobile.status.AnkiStatus
import app.vsmobile.status.Conn
import app.vsmobile.status.FixIt
import app.vsmobile.status.TranscriptCounts
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class StatusScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun show(status: AnkiStatus) = rule.setContent {
        StatusScreen(status, TranscriptCounts(2, 1, 1), onRetry = {}, onRecheckConfig = {}, fixIt = FixIt(ApplicationProvider.getApplicationContext()))
    }

    @Test fun showsConnected() {
        show(AnkiStatus(conn = Conn.CONNECTED, connection = AnkiConnection.ANKICONNECT, apiVersion = 6, latencyMs = 12, apiUrl = "http://127.0.0.1:8765"))
        rule.onNodeWithText("Connected").assertExists()
        rule.onNodeWithText("http://127.0.0.1:8765").assertExists()
        rule.onNodeWithText("12 ms").assertExists()
        rule.onNode(hasText("6") and hasAnyAncestor(hasTestTag("version-row"))).assertExists()
        rule.onNodeWithText("2 ready · 1 missing · 1 stale").assertExists()
    }

    @Test fun noHistoryShowsDashNotZeroPercent() {
        show(AnkiStatus())
        rule.onNodeWithText("— uptime (last 30 min)").assertExists()
        rule.onAllNodesWithText("0% uptime (last 30 min)").assertCountEquals(0)
    }

    @Test fun showsConfigIssues() {
        val issue = ConfigIssue.FieldMissing("Definition#2", "Definition#2", "vocabsieve-notes")
        show(AnkiStatus(conn = Conn.CONNECTED, configIssues = listOf(issue)))
        rule.onNodeWithText(issue.message).assertExists()
    }

    @Test fun showsConfigError() {
        show(AnkiStatus(conn = Conn.CONNECTED, configError = "boom"))
        rule.onNodeWithText("Couldn't check configuration: boom").assertExists()
    }

    @Test fun unreachableShowsChecklist() {
        show(AnkiStatus(conn = Conn.UNREACHABLE, connection = AnkiConnection.ANKICONNECT))
        rule.onNode(hasText("Start service", substring = true)).assertExists()
    }

    @Test fun connectedHasNoChecklist() {
        show(AnkiStatus(conn = Conn.CONNECTED))
        rule.onAllNodesWithText("Start service", substring = true).assertCountEquals(0)
    }

    @Test fun directConnectionNeverMentionsAnkiConnect() {
        show(AnkiStatus(conn = Conn.UNREACHABLE))
        rule.onAllNodesWithText("AnkiConnect", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("API URL").assertCountEquals(0)
        rule.onNodeWithText("Open AnkiDroid once", substring = true).assertExists()
    }

    @Test fun noAccessOffersToAllowIt() {
        var asked = 0
        rule.setContent {
            StatusScreen(
                AnkiStatus(conn = Conn.UNREACHABLE, problem = AnkiProblem.NO_ACCESS), TranscriptCounts(0, 0, 0), onRetry = {}, onRecheckConfig = {},
                fixIt = FixIt(ApplicationProvider.getApplicationContext()), onAllowAccess = { asked++ },
            )
        }
        rule.onNodeWithText("Allow access to AnkiDroid").performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test fun showsOutboxAndLastNote() {
        rule.setContent {
            StatusScreen(
                AnkiStatus(conn = Conn.CONNECTED), TranscriptCounts(0, 0, 0), onRetry = {}, onRecheckConfig = {},
                fixIt = FixIt(ApplicationProvider.getApplicationContext()),
                outbox = OutboxSummary(queued = 1, failed = 1, latestError = "model was not found"),
                lastNote = LastNote("kommen", System.currentTimeMillis(), 42),
            )
        }
        rule.onNodeWithText("1 queued · 1 failed").assertExists()
        rule.onNodeWithText("model was not found").assertExists()
        rule.onNodeWithText("Retry now").assertExists()
        rule.onNode(hasText("kommen", substring = true)).assertExists()
        rule.onNodeWithText("Open in AnkiDroid").assertExists()
    }

    @Test fun noNotesYet() {
        show(AnkiStatus(conn = Conn.CONNECTED))
        rule.onNodeWithText("0 queued · 0 failed").assertExists()
        rule.onNodeWithText("No notes sent yet").assertExists()
    }

    @Test fun disabledShowsKeptLocally() {
        show(AnkiStatus(conn = Conn.DISABLED))
        rule.onNodeWithText("Disabled — notes are kept locally").assertExists()
    }

    @Test fun retryAndOpenCallbacksFire() {
        var retried = 0
        var opened = 0L
        rule.setContent {
            StatusScreen(
                AnkiStatus(conn = Conn.CONNECTED), TranscriptCounts(0, 0, 0), onRetry = {}, onRecheckConfig = {},
                fixIt = FixIt(ApplicationProvider.getApplicationContext()),
                lastNote = LastNote("kommen", System.currentTimeMillis(), 42),
                onRetryOutbox = { retried++ }, onOpenInAnki = { opened = it },
            )
        }
        rule.onNodeWithText("Retry now").performScrollTo().performClick()
        rule.onNodeWithText("Open in AnkiDroid").performScrollTo().performClick()
        assertEquals(1, retried)
        assertEquals(42L, opened)
    }

    @Test fun dotDescription() {
        rule.setContent { StatusDot(Conn.ERROR, false, {}) }
        rule.onNodeWithContentDescription("Anki status: Error").assertExists()
    }

    private fun showTracking(refresh: AnkiRefresh?, tracker: TrackerState = TrackerState(), onRefresh: () -> Unit = {}) = rule.setContent {
        StatusScreen(
            AnkiStatus(conn = Conn.CONNECTED), TranscriptCounts(0, 0, 0), onRetry = {}, onRecheckConfig = {},
            fixIt = FixIt(ApplicationProvider.getApplicationContext()),
            refresh = refresh, tracker = tracker, onRefreshTracking = onRefresh,
        )
    }

    @Test fun trackingCardShowsCountsAndAge() {
        showTracking(AnkiRefresh("1", System.currentTimeMillis() - 3 * 60_000, 6410, 837, "s", 12))
        rule.onNodeWithText("Tracking data").performScrollTo().assertExists()
        rule.onNodeWithText("6410 mature · 837 young · 12 new notes").performScrollTo().assertExists()
        rule.onNodeWithText("3 min ago").performScrollTo().assertExists()
    }

    @Test fun trackingCardNeverRefreshed() {
        showTracking(null)
        rule.onNodeWithText("Not refreshed yet").performScrollTo().assertExists()
    }

    @Test fun trackingCardShowsTheErrorAndRefreshes() {
        var n = 0
        showTracking(null, TrackerState(error = "Anki stopped answering"), onRefresh = { n++ })
        rule.onNodeWithText("Anki stopped answering").performScrollTo().assertExists()
        rule.onNodeWithText("Refresh now").performScrollTo().performClick()
        assertEquals(1, n)
    }

    @Test fun trackingButtonIsDisabledWhileRefreshing() {
        showTracking(null, TrackerState(refreshing = true))
        rule.onNodeWithText("Refreshing…").performScrollTo().assertIsNotEnabled()
        rule.onAllNodesWithText("Refresh now").assertCountEquals(0)
    }

    @Test fun trackingCardShowsWhyItCantRefresh() {
        showTracking(null, TrackerState(unavailable = "Anki is not connected"))
        rule.onNodeWithText("Anki is not connected").performScrollTo().assertExists()
    }
}
