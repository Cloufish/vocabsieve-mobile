package app.vsmobile.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TimingDialogTest {
    @get:Rule val rule = createComposeRule()

    @Test fun stepsAndResets() {
        var offset by mutableLongStateOf(0L)
        rule.setContent { TimingDialog(offset, onChange = { offset = it }, onDismiss = {}) }
        rule.onNodeWithTag("timing-value").assertTextEquals("In time with the audio")
        rule.onNodeWithTag("timing-reset").assertIsNotEnabled()
        rule.onNodeWithTag("timing-later-big").performClick()
        rule.onNodeWithTag("timing-earlier").performClick()
        rule.onNodeWithTag("timing-value").assertTextEquals("0.4 s later")
        assertEquals(400L, offset)
        rule.onNodeWithTag("timing-reset").performClick()
        assertEquals(0L, offset)
        rule.onNodeWithTag("timing-earlier-big").performClick()
        rule.onNodeWithTag("timing-value").assertTextEquals("0.5 s earlier")
    }
}
