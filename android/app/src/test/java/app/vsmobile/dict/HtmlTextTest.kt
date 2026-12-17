package app.vsmobile.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTextTest {
    @Test fun stripsTagsAndKeepsText() {
        val s = htmlToPlain("<i>Verb</i><ol><li>to <a href='x'>walk</a></li></ol>")
        assertTrue(s, s.contains("Verb"))
        assertTrue(s, s.contains("to walk"))
    }

    @Test fun brAndEntities() {
        assertEquals("a & b\nc <d> \"e\" é", htmlToPlain("a &amp; b<br>c &lt;d&gt; &quot;e&quot; &#233;"))
    }

    @Test fun scriptAndStyleContentsAreRemoved() {
        assertEquals("a b", htmlToPlain("a <script>alert('x')</script><style>p{}</style>b").replace("  ", " "))
    }

    @Test fun hrIsALineBreak() {
        assertEquals("a\nb", htmlToPlain("a<hr>b"))
        assertEquals("one\ntwo", htmlToPlain("<div>one</div><hr><div>two</div>"))
    }

    @Test fun latin1LetterEntitiesAreDecoded() {
        assertEquals("Häuser Köln Müller Straße", htmlToPlain("H&auml;user K&ouml;ln M&uuml;ller Stra&szlig;e"))
        assertEquals("ÄÖÜ", htmlToPlain("&Auml;&Ouml;&Uuml;"))
        assertEquals("café à là Ça été garçon", htmlToPlain("caf&eacute; &agrave; l&agrave; &Ccedil;a &eacute;t&eacute; gar&ccedil;on"))
        assertEquals("señor niño ñ", htmlToPlain("se&ntilde;or ni&ntilde;o &ntilde;"))
        assertEquals("è ò ì ù É", htmlToPlain("&egrave; &ograve; &igrave; &ugrave; &Eacute;"))
    }

    @Test fun unknownEntitiesStayAsTheyWere() {
        assertEquals("&bogus; &amp", htmlToPlain("&bogus; &amp"))
    }

    @Test fun ligatureCapitalsAreDecoded() {
        assertEquals("Æsop Œuvre œil þorn Ÿ", htmlToPlain("&AElig;sop &OElig;uvre &oelig;il &thorn;orn &Yuml;"))
    }
}
