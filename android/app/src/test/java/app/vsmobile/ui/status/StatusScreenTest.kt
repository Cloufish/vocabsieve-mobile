package app.vsmobile.ui.status

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import app.vsmobile.anki.ConfigIssue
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
        show(AnkiStatus(conn = Conn.CONNECTED, apiVersion = 6, latencyMs = 12, apiUrl = "http://127.0.0.1:8765"))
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
        show(AnkiStatus(conn = Conn.UNREACHABLE))
        rule.onNode(hasText("Start service", substring = true)).assertExists()
    }

    @Test fun connectedHasNoChecklist() {
        show(AnkiStatus(conn = Conn.CONNECTED))
        rule.onAllNodesWithText("Start service", substring = true).assertCountEquals(0)
    }

    @Test fun dotDescription() {
        rule.setContent { StatusDot(Conn.ERROR, false, {}) }
        rule.onNodeWithContentDescription("Anki status: Error").assertExists()
    }
}
