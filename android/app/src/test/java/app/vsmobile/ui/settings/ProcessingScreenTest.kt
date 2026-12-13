package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.dict.DictProcessing
import app.vsmobile.dict.PreprocessRule
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.ProcessingSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProcessingScreenTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var processing: ProcessingSettings
    private lateinit var mining: MiningSettings

    @Before fun setUp() {
        file = File.createTempFile("procscreen", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        processing = ProcessingSettings(ds)
        mining = MiningSettings(ds)
        runBlocking { mining.setGroup1(listOf("A")); mining.setGroup2(listOf("Google Translate")) }
    }

    @After fun tearDown() { file.delete() }

    private fun show() {
        rule.setContent { ProcessingScreen(processing, mining, flowOf(listOf("A", "Extra")), BUILT_IN_NAMES) }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("processing-loading").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun sourceNamesAreGroup1ThenGroup2ThenTheRest() {
        assertEquals(
            listOf("A", "G", "Extra", "Wiktionary (English)", "Google Translate"),
            processingSourceNames(listOf("A"), listOf("G"), listOf("A", "Extra"), BUILT_IN_NAMES),
        )
    }

    @Test fun addingAndTypingARuleSavesIt() {
        show()
        rule.onNodeWithTag("rule-add").performClick()
        rule.onNodeWithTag("rule-error-0").assertExists() // empty pattern is flagged
        rule.onNodeWithTag("rule-pattern-0").performTextInput("[!?]$")
        rule.waitUntil(5_000) { runBlocking { processing.rules.first() } == listOf(PreprocessRule("[!?]$", "")) }
        rule.onAllNodesWithTag("rule-error-0").fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test fun invalidRegexShowsAnError() {
        show()
        rule.onNodeWithTag("rule-add").performClick()
        rule.onNodeWithTag("rule-pattern-0").performTextInput("(")
        rule.onNodeWithTag("rule-error-0").assertExists()
    }

    @Test fun dialogSavesPerSourceProcessing() {
        show()
        rule.onNodeWithTag("proc-row-A").performScrollTo().performClick()
        rule.onNodeWithTag("proc-skip").performTextReplacement("2")
        rule.onNodeWithTag("proc-save").performClick()
        rule.waitUntil(5_000) { runBlocking { processing.processing.first() }["A"] != null }
        assertEquals(DictProcessing(skipTop = 2), runBlocking { processing.processing.first() }["A"])
    }
}
