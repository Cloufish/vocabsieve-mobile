package app.vsmobile.dict.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatDetectTest {
    @Test fun groupsPickedFilesIntoOnePlanPerDictionary() {
        val d = FormatDetect.detect(
            listOf("x.ifo", "x.idx", "x.dict.dz", "x.syn", "y.mdx", "y.mdd", "z.dsl.dz", "a.csv", "b.zip", "c.pdf"),
        )
        val byFormat = d.plans.associateBy { it.format }
        assertEquals(setOf("stardict", "mdx", "dsl", "csv", "yomitan"), byFormat.keys)
        assertEquals(listOf("x.ifo", "x.idx", "x.dict.dz", "x.syn"), byFormat.getValue("stardict").files)
        assertEquals("x", byFormat.getValue("stardict").suggestedName)
        assertEquals(listOf("y.mdx", "y.mdd"), byFormat.getValue("mdx").files)
        assertEquals("y", byFormat.getValue("mdx").suggestedName)
        assertEquals("z", byFormat.getValue("dsl").suggestedName)
        assertEquals(listOf("c.pdf"), d.skipped)
    }

    @Test fun loneIdxIsSkippedNotAStarDict() {
        val d = FormatDetect.detect(listOf("x.idx"))
        assertTrue(d.plans.isEmpty())
        assertEquals(listOf("x.idx"), d.skipped)
    }

    @Test fun gzippedIndexSharesTheBaseName() {
        val d = FormatDetect.detect(listOf("My Dict.ifo", "My Dict.idx.gz", "My Dict.dict"))
        assertEquals(1, d.plans.size)
        assertEquals(3, d.plans.single().files.size)
        assertEquals("My Dict", d.plans.single().suggestedName)
    }

    @Test fun matchingIsCaseInsensitiveAndEachPlanGetsAFreshParser() {
        val d = FormatDetect.detect(listOf("A.JSON"))
        val plan = d.plans.single()
        assertEquals("json", plan.format)
        assertTrue(plan.newParser() !== plan.newParser())
    }
}
