package app.vsmobile.ui.player

import app.vsmobile.lang.TokenizerMode
import app.vsmobile.transcript.tokenize
import org.junit.Assert.assertEquals
import org.junit.Test

class LinePiecesTest {
    /** The pieces as text: words in brackets with their glued punctuation, gaps as they are. */
    private fun shape(text: String, mode: TokenizerMode = TokenizerMode.SPACED): String {
        val tokens = tokenize(text, mode)
        return layoutPieces(tokens).joinToString("|") { p ->
            when (p) {
                is LinePiece.Word -> "[${p.before}${tokens[p.tokenIndex].text}${p.after}]"
                is LinePiece.Gap -> p.text
            }
        }
    }

    @Test fun punctuationTravelsWithTheWordItTouches() {
        assertEquals("[Haus.]| |[„Wohin]| |[gehst]| |[du?“,]| |[fragte]| |[er.]", shape("Haus. „Wohin gehst du?“, fragte er."))
    }

    @Test fun aLineStartingWithAQuoteGluesItToTheFirstWord() {
        assertEquals("[„Wer]| |[bist]| |[du?“]", shape("„Wer bist du?“"))
    }

    @Test fun aDashBetweenSpacesStaysAGap() {
        assertEquals("[Er]| – |[sie]", shape("Er – sie"))
    }

    @Test fun cjkPunctuationStaysWithTheCharacterBeforeIt() {
        assertEquals("[我]|[好。]", shape("我好。", TokenizerMode.CJK))
    }

    @Test fun thePiecesTogetherAreTheWholeText() {
        val text = "  (Hallo), sagte sie… „Ja!“  "
        val tokens = tokenize(text)
        val joined = layoutPieces(tokens).joinToString("") { p ->
            when (p) {
                is LinePiece.Word -> p.before + tokens[p.tokenIndex].text + p.after
                is LinePiece.Gap -> p.text
            }
        }
        assertEquals(text, joined)
    }
}
