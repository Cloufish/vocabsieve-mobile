package app.vsmobile.dict

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefinitionProcessingTest {
    @Test fun skipTopDropsFirstNonBlankLines() {
        assertEquals("b<br>c", processDefinition("a<br>b<br>c", DictProcessing(skipTop = 1, mode = DisplayMode.HTML)))
        assertEquals("c", processDefinition("a<br><br>b<br>c", DictProcessing(skipTop = 2, mode = DisplayMode.HTML)))
    }

    @Test fun collapseShrinksRunsOfBreaks() {
        assertEquals("a<br>b", processDefinition("a\n\n\n\nb", DictProcessing(collapseNewlines = 1)))
        assertEquals("a<br><br>b", processDefinition("a<br><br><br><br>b", DictProcessing(collapseNewlines = 2)))
        assertEquals("a<br>b", processDefinition("a<br>b", DictProcessing(collapseNewlines = 2)))
    }

    @Test fun plainTextDecodesThenReEscapes() {
        assertEquals("x &amp; y", processDefinition("<i>x</i> &amp; y", DictProcessing(mode = DisplayMode.PLAINTEXT)))
    }

    @Test fun rawEscapesTags() {
        assertTrue(processDefinition("<b>x</b>", DictProcessing(mode = DisplayMode.RAW)).contains("&lt;b&gt;"))
    }

    @Test fun markdownHtmlKeepsTagsAndRendersMarkdown() {
        assertEquals("<b>der</b> Hund", processDefinition("**der** Hund", DictProcessing()))
        assertEquals("<i>a</i> <i>b</i> <u>c</u>", processDefinition("*a* _b_ <u>c</u>", DictProcessing()))
        assertEquals("<b>Title</b><br>• one<br>• two", processDefinition("## Title<br>- one<br>* two", DictProcessing()))
    }

    @Test fun markdownLeavesEtymologyAsterisksAndTagAttributesAlone() {
        val ety = "from Proto-Germanic *hundaz, from *ḱwṓ"
        assertEquals(ety, processDefinition(ety, DictProcessing()))
        val a = "<a href=\"x*y*z\">a</a>"
        assertEquals(a, processDefinition(a, DictProcessing()))
        assertEquals("snake_case_name stays", processDefinition("snake_case_name stays", DictProcessing()))
    }

    @Test fun defaultsKeepPrettyPrintedHtmlUntouched() {
        val ul = "<ul>\n<li>a</li>\n</ul>"
        assertEquals(ul, processDefinition(ul, DictProcessing()))
        assertEquals(ul, processDefinition(ul, DictProcessing(mode = DisplayMode.HTML)))
        assertEquals("a<br>b", processDefinition("a\nb", DictProcessing(mode = DisplayMode.PLAINTEXT)))
        assertEquals("a<br>b", processDefinition("a\nb", DictProcessing(mode = DisplayMode.RAW)))
    }

    @Test fun markdownModeEscapesTagsFirst() {
        assertEquals("&lt;u&gt;<b>c</b>&lt;/u&gt;", processDefinition("<u>**c**</u>", DictProcessing(mode = DisplayMode.MARKDOWN)))
    }

    @Test fun htmlModeIsAsIs() {
        assertEquals("<u>**c**</u>", processDefinition("<u>**c**</u>", DictProcessing(mode = DisplayMode.HTML)))
    }
}
