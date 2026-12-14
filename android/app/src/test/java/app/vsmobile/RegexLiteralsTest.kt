package app.vsmobile

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android's ICU regex engine rejects an unescaped `{` or `}` that is not a quantifier (the JVM accepts it), and a
 * bad pattern only fails on the phone. This scans the main sources for regex literals with such a brace. It checks
 * literals passed straight to Regex(...), toRegex() and Pattern.compile(...) only.
 */
class RegexLiteralsTest {
    private val call = Regex("""(?:Regex|Pattern\.compile)\(\s*("{3}.*?"{3}|"(?:[^"\\]++|\\.)*+")|("{3}.*?"{3}|"(?:[^"\\]++|\\.)*+")\.toRegex\(""", RegexOption.DOT_MATCHES_ALL)

    private fun literalBody(lit: String): String =
        if (lit.startsWith("\"\"\"")) lit.removeSurrounding("\"\"\"") else
            Regex("""\\(.)""").replace(lit.removeSurrounding("\"")) { m -> if (m.groupValues[1] in "\\\"$") m.groupValues[1] else "" }

    /** The problem in [p] (as the regex engine sees it), or null. */
    internal fun problem(p: String): String? {
        var i = 0
        var inClass = false
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\\' -> {
                    val n = p.getOrNull(i + 1)
                    i += 2
                    if (n != null && n in "pPxNk" && p.getOrNull(i) == '{') i = p.indexOf('}', i).let { if (it < 0) p.length else it + 1 }
                    continue
                }
                inClass -> if (c == ']') inClass = false
                c == '[' -> inClass = true
                c == '{' -> {
                    val q = Regex("""\{\d+(,\d*)?}""").matchAt(p, i) ?: return "unescaped { at $i in $p"
                    i += q.value.length
                    continue
                }
                c == '}' -> return "unescaped } at $i in $p"
            }
            i++
        }
        return null
    }

    @Test fun theCheckFindsTheBug() {
        assertTrue(problem("""\{\{c(.*?)}}""") != null)
        assertTrue(problem("""\{\{c(.*?)\}\}""") == null)
        assertTrue(problem("""a{2,3}\p{L}+[{}]\x{41}""") == null)
        assertTrue(problem("""{{""") != null)
    }

    @Test fun noMainSourceHasAnIcuUnsafeBrace() {
        val root = File("src/main/java")
        assertTrue("run from the module directory: ${root.absolutePath}", root.isDirectory)
        val bad = root.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            call.findAll(f.readText()).mapNotNull { m ->
                val lit = m.groupValues[1].ifEmpty { m.groupValues[2] }
                if (lit.contains("\${")) return@mapNotNull null // a string template: not a plain literal, skipped
                problem(literalBody(lit))?.let { "${f.name}: $it" }
            }
        }.toList()
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }
}
