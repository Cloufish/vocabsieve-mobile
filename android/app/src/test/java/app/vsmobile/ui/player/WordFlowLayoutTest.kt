package app.vsmobile.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WordFlowLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun inARowAsTallAsItsTallestChildTheFlowGivesTheHeightOfItsLines() {
        // Each transcript line sits in such a row, beside its time strip.
        rule.setContent {
            Row(Modifier.width(200.dp).height(IntrinsicSize.Min)) {
                Box(Modifier.width(10.dp).fillMaxHeight().testTag("strip"))
                WordFlow(Modifier.weight(1f).testTag("flow")) {
                    repeat(30) { i ->
                        Text("wort$i")
                        Text(" ", Modifier.spaceRun())
                    }
                }
            }
        }
        val strip = rule.onNodeWithTag("strip").getBoundsInRoot()
        val flow = rule.onNodeWithTag("flow").getBoundsInRoot()
        assertTrue(flow.bottom > flow.top)
        assertEquals((flow.bottom - flow.top).value, (strip.bottom - strip.top).value, 1f)
    }
}
