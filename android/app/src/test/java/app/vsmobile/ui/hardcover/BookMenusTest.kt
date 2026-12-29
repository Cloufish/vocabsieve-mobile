package app.vsmobile.ui.hardcover

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.vsmobile.ui.player.PlayerBarMenu
import app.vsmobile.ui.player.PlayerSheets
import app.vsmobile.ui.reader.ReaderBarMenu
import app.vsmobile.ui.reader.ReaderSheets
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookMenusTest {
    @get:Rule val rule = createComposeRule()

    @Test fun thePlayerMenuOpensWhatHardcoverKnows() {
        val sheets = PlayerSheets()
        rule.setContent { PlayerBarMenu(sheets, canRate = true) }
        rule.onNodeWithContentDescription("Book menu").performClick()
        rule.onNodeWithText("About this book\u2026").performClick()
        assertTrue(sheets.about)
    }

    @Test fun theReaderMenuOpensWhatHardcoverKnows() {
        val sheets = ReaderSheets()
        rule.setContent { ReaderBarMenu(sheets, onAddBookmark = {}, canRate = true) }
        rule.onNodeWithContentDescription("Book menu").performClick()
        rule.onNodeWithText("About this book\u2026").performClick()
        assertTrue(sheets.about)
    }

    @Test fun withoutHardcoverTheMenusDontOfferIt() {
        rule.setContent { PlayerBarMenu(PlayerSheets()) }
        rule.onNodeWithContentDescription("Book menu").performClick()
        rule.onNodeWithText("About this book\u2026").assertDoesNotExist()
    }
}
