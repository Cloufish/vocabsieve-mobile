package app.vsmobile.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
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

    private fun asset(name: String) = ApplicationProvider.getApplicationContext<android.content.Context>().assets.open(name).bufferedReader().use { it.readText() }

    @Test fun namesTheAuthorsOfTheLibrariesDataAndFontsInTheApp() {
        rule.setContent { AboutScreen("1", asset("LICENSES-data.txt"), onOpen = {}) }
        for (name in listOf("AndroidX", "Měchura", "Literata", "Atkinson")) rule.onNodeWithText(name, substring = true).assertExists()
    }

    @Test fun saysTheLicenceAndShowsItsText() {
        rule.setContent { AboutScreen("1", "", onOpen = {}, licence = { asset("GPL-3.0.txt") }) }
        rule.onNodeWithText("GNU General Public License, version 3. It comes with no warranty", substring = true).assertExists()
        rule.onNodeWithTag("licence-text").assertDoesNotExist()
        rule.onNodeWithText("Read the licence").performScrollTo().performClick()
        rule.onNodeWithTag("licence-text").assertTextContains("TERMS AND CONDITIONS", substring = true)
    }

    @Test fun theAppCarriesTheSameLicenceAsTheRepository() {
        fun String.lf() = replace("\r\n", "\n")
        assertEquals(java.io.File("../../LICENSE").readText().lf(), asset("GPL-3.0.txt").lf())
    }

    /** CogNet is for non-commercial use only, which the GPL doesn't allow for: its lists must stay out of the app. */
    @Test fun noCognateListIsInTheApp() {
        assertEquals(emptyList<String>(), ApplicationProvider.getApplicationContext<android.content.Context>().assets.list("")!!.filter { "cognate" in it })
    }
}
