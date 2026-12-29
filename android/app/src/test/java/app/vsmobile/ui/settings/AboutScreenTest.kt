package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AboutScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun opensThePrivacyPolicyTheSourceAndVocabSieve() {
        val opened = mutableListOf<String>()
        rule.setContent { AboutScreen("1.2.3", "", onOpen = { opened += it }) }
        rule.onNodeWithText("VocabSieve Mobile 1.2.3").assertExists()
        for (label in listOf("Privacy policy", "Source code", "VocabSieve on GitHub")) rule.onNodeWithText(label).performScrollTo().performClick()
        assertEquals(listOf(PRIVACY_POLICY_URL, SOURCE_CODE_URL, VOCABSIEVE_URL), opened)
    }

    @Test fun namesTheAuthorsOfTheDataAndFontsInTheApp() {
        val notices = ApplicationProvider.getApplicationContext<android.content.Context>().assets.open("LICENSES-data.txt").bufferedReader().use { it.readText() }
        rule.setContent { AboutScreen("1", notices, onOpen = {}) }
        for (name in listOf("Měchura", "Literata", "Atkinson")) rule.onNodeWithText(name, substring = true).assertExists()
    }
}
