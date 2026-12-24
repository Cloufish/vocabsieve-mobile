package app.vsmobile.ui.settings

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.vsmobile.settings.MiningSettings
import app.vsmobile.settings.PlayerSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GoalWebhookFieldTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var file: File
    private lateinit var settings: PlayerSettings
    private lateinit var mining: MiningSettings
    private val tested = mutableListOf<String>()

    @Before fun setUp() {
        file = File.createTempFile("goal-webhook", ".preferences_pb").also { it.delete() }
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        settings = PlayerSettings(ds)
        mining = MiningSettings(ds)
    }

    @After fun tearDown() { file.delete() }

    @Test fun savesTheAddressAndSendsATest() {
        rule.setContent {
            PlayerSettingsScreen(settings, mining, onMessage = {}, onTestWebhook = { u -> tested += u; "n8n.example answered 200" })
        }
        rule.onNodeWithTag("goal-webhook-test").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("goal-webhook").performScrollTo().performTextReplacement("https://n8n.example/webhook/goal")
        rule.waitForIdle()
        val saved = runBlocking { withTimeout(5_000) { settings.prefs.first { it.goalWebhookUrl.isNotEmpty() } } }
        assertEquals("https://n8n.example/webhook/goal", saved.goalWebhookUrl)
        rule.onNodeWithText("Set a daily goal first").assertExists()
        rule.onNodeWithTag("goal-webhook-test").performClick()
        rule.onNodeWithText("n8n.example answered 200").assertExists()
        assertEquals(listOf("https://n8n.example/webhook/goal"), tested)
    }
}
