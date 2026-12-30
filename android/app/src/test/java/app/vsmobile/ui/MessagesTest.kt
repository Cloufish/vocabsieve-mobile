package app.vsmobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MessagesTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aMessageStaysAboveThePlayersControls() {
        rule.setContent {
            val state = remember { SnackbarHostState() }
            var controls by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) { state.showSnackbar("Added to Anki") }
            Scaffold(snackbarHost = { Messages(state, controls) }) { p ->
                Column(Modifier.fillMaxSize().padding(p)) {
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.fillMaxWidth().height(120.dp).onSizeChanged { controls = it.height }.testTag("controls"))
                }
            }
        }
        rule.waitForIdle()
        val message = rule.onNodeWithText("Added to Anki").getUnclippedBoundsInRoot()
        val controls = rule.onNodeWithTag("controls").getUnclippedBoundsInRoot()
        assertTrue("message ends at ${message.bottom}, controls begin at ${controls.top}", message.bottom <= controls.top)
    }
}
