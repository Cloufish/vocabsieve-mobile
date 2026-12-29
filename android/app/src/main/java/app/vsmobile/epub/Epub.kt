package app.vsmobile.epub

import app.vsmobile.dict.htmlToPlain
import app.vsmobile.lang.joinLines
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.zip.ZipInputStream

/** One chapter of an e-book: its spine file's title and its text as paragraphs. */
data class EpubChapter(val title: String, val paragraphs: List<String>)

/** What the reader needs from an EPUB: no images, styles or layout. [coverPath] is the cover image's path in the zip. */
data class EpubDoc(val title: String?, val author: String?, val chapters: List<EpubChapter>, val coverPath: String?)

/** The book can't be read: protected by DRM, or not a usable EPUB. The message is for the user. */
class EpubException(message: String) : Exception(message)

private val TEXT_EXTENSIONS = listOf(".xml", ".opf", ".ncx", ".xhtml", ".html", ".htm", ".xht")

/**
 * The entries of the zip in [input] that [keep] wants, by path; others are skipped without being held in memory.
 * A broken zip gives [EpubException].
 */
internal fun readZip(input: InputStream, keep: (String) -> Boolean): Map<String, ByteArray> {
    val out = HashMap<String, ByteArray>()
    try {
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                // Zips made by some Windows tools separate folders with backslashes.
                val name = e.name.replace('\\', '/')
                if (!e.isDirectory && keep(name)) out[name] = zip.readBytes()
            }
        }
    } catch (e: java.io.IOException) {
        throw EpubException("This file isn't a readable EPUB (${e.message ?: "damaged zip"})")
    } catch (e: IllegalArgumentException) {
        throw EpubException("This file isn't a readable EPUB (${e.message ?: "damaged zip"})")
    }
    return out
}

/** Reads the book from a fresh stream of the .epub file. */
fun parseEpub(open: () -> InputStream): EpubDoc {
    val files = open().use { readZip(it) { name -> TEXT_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) } } }
    return parseEpubFiles(files)
}

/** The cover image's bytes, or null when the book names none (or it can't be read). */
fun readEpubCover(open: () -> InputStream, doc: EpubDoc): ByteArray? {
    val path = doc.coverPath ?: return null
    return try {
        open().use { readZip(it) { name -> name == path } }[path]
    } catch (e: EpubException) {
        null
    }
}

/** The cover image's bytes, reading only the package file and the image: cheap enough for a library row. */
fun readEpubCover(open: () -> InputStream): ByteArray? = try {
    val files = open().use { readZip(it) { n -> n == "META-INF/container.xml" || n.endsWith(".opf", ignoreCase = true) } }
    packageOf(files).coverPath?.let { path -> open().use { readZip(it) { n -> n == path } }[path] }
} catch (e: EpubException) {
    null
} catch (e: java.io.IOException) {
    null
}

/** An e-book's own title and author, as its package file gives them, and the ISBNs among its identifiers (13 digits each). */
data class EpubInfo(val title: String?, val author: String?, val isbns: List<String> = emptyList())

/** The title and author, reading only the package file: cheap enough for a library row. Null when it can't be read. */
fun readEpubInfo(open: () -> InputStream): EpubInfo? = try {
    val files = open().use { readZip(it) { n -> n == "META-INF/container.xml" || n.endsWith(".opf", ignoreCase = true) } }
    val opf = packageOf(files).opf
    EpubInfo(dcText(opf, "title"), dcText(opf, "creator"), dcTexts(opf, "identifier").mapNotNull(::isbn13).distinct())
} catch (e: EpubException) {
    null
} catch (e: java.io.IOException) {
    null
}

private val FULL_PATH = Regex("""full-path\s*=\s*["']([^"']+)["']""")
private val ITEM = Regex("""<(?:\w+:)?item\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
private val ITEMREF = Regex("""<(?:\w+:)?itemref\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
private val ATTR = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
private val META_COVER = Regex("""<(?:\w+:)?meta\b[^>]*name\s*=\s*["']cover["'][^>]*>""", RegexOption.IGNORE_CASE)
private val CIPHER_URI = Regex("""<(?:\w+:)?CipherReference\b[^>]*URI\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

private fun attrs(s: String): Map<String, String> =
    ATTR.findAll(s).associate { it.groupValues[1].lowercase().substringAfter(':') to (it.groups[2]?.value ?: it.groups[3]?.value ?: "") }

private fun dcText(opf: String, name: String): String? =
    Regex("""<dc:$name\b[^>]*>(.*?)</dc:$name>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(opf)?.groupValues?.get(1)?.let { htmlToPlain(it).replace('\n', ' ').trim() }?.takeIf { it.isNotEmpty() }

private fun dcTexts(opf: String, name: String): List<String> =
    Regex("""<dc:$name\b[^>]*>(.*?)</dc:$name>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .findAll(opf).map { htmlToPlain(it.groupValues[1]).replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.toList()

/** [href] (relative to [base], a directory path ending in "/" or empty) as a zip path, without its #fragment. */
internal fun resolvePath(base: String, href: String): String {
    val decoded = try { URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8") } catch (e: Exception) { href.substringBefore('#') }
    val parts = ArrayList<String>()
    for (p in (base + decoded).split('/')) {
        when (p) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts += p
        }
    }
    return parts.joinToString("/")
}

private fun dirOf(path: String) = if ('/' in path) path.substringBeforeLast('/') + "/" else ""

/** Text of an XML/XHTML file in the encoding its declaration names (UTF-8 otherwise). */
internal fun decodeText(bytes: ByteArray): String {
    val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
    val name = Regex("""encoding\s*=\s*["']([\w.-]+)["']""").find(head)?.groupValues?.get(1)
    val cs = name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
    return String(bytes, cs).removePrefix("\uFEFF")
}

private data class Item(val id: String, val path: String, val type: String, val props: String)

/** The package file's text, its manifest, the spine in reading order and the cover image's path. */
private data class Package(val opf: String, val items: List<Item>, val spine: List<Item>, val coverPath: String?)

private fun packageOf(files: Map<String, ByteArray>): Package {
    val container = files["META-INF/container.xml"]?.let(::decodeText) ?: throw EpubException("This file isn't a readable EPUB (no container.xml)")
    val opfPath = FULL_PATH.find(container)?.groupValues?.get(1)?.let { resolvePath("", it) }
        ?: throw EpubException("This file isn't a readable EPUB (no package file)")
    val opf = files[opfPath]?.let(::decodeText) ?: throw EpubException("This file isn't a readable EPUB (package file missing)")
    val base = dirOf(opfPath)
    val items = ITEM.findAll(opf).mapNotNull { m ->
        val a = attrs(m.groupValues[1])
        val id = a["id"] ?: return@mapNotNull null
        val href = a["href"] ?: return@mapNotNull null
        Item(id, resolvePath(base, href), a["media-type"].orEmpty(), a["properties"].orEmpty())
    }.toList()
    val byId = items.associateBy { it.id }
    val spine = ITEMREF.findAll(opf).mapNotNull { m -> attrs(m.groupValues[1])["idref"]?.let(byId::get) }.toList()
    val coverPath = items.firstOrNull { "cover-image" in it.props.split(' ') }?.path
        ?: META_COVER.find(opf)?.let { attrs(it.value)["content"] }?.let(byId::get)?.path
        ?: items.firstOrNull { it.type.startsWith("image/") && it.id.contains("cover", ignoreCase = true) }?.path
    return Package(opf, items, spine, coverPath)
}

internal fun parseEpubFiles(files: Map<String, ByteArray>): EpubDoc {
    files["META-INF/encryption.xml"]?.let { enc ->
        // Obfuscated fonts are fine; encrypted text is DRM.
        if (CIPHER_URI.findAll(decodeText(enc)).any { m -> TEXT_EXTENSIONS.any { m.groupValues[1].endsWith(it, ignoreCase = true) } }) {
            throw EpubException("This book is protected (DRM) and can't be opened")
        }
    }
    val (opf, items, spine, coverPath) = packageOf(files)
    if (spine.isEmpty()) throw EpubException("This EPUB has no chapters")

    val tocTitles = tocTitles(items.firstOrNull { "nav" in it.props.split(' ') }?.path, items.firstOrNull { it.type == "application/x-dtbncx+xml" }?.path, files)

    val chapters = spine.mapNotNull { item ->
        val bytes = files[item.path] ?: return@mapNotNull null
        val html = decodeText(bytes)
        val paragraphs = paragraphsOf(html)
        if (paragraphs.isEmpty()) return@mapNotNull null
        val title = tocTitles[item.path] ?: firstHeading(html) ?: paragraphs.first().take(40)
        EpubChapter(title, paragraphs)
    }
    if (chapters.isEmpty()) throw EpubException("This EPUB has no text")
    return EpubDoc(dcText(opf, "title"), dcText(opf, "creator"), chapters, coverPath)
}

private val NAV_LINK = Regex("""<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val NAV_POINT = Regex("""<navPoint\b.*?<text>(.*?)</text>.*?<content\b[^>]*src\s*=\s*["']([^"']+)["']""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

/** Spine path → title from the EPUB 3 nav document, else the EPUB 2 NCX. The first entry for a file wins. */
private fun tocTitles(navPath: String?, ncxPath: String?, files: Map<String, ByteArray>): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    fun put(path: String, raw: String) {
        val t = htmlToPlain(raw).replace('\n', ' ').trim()
        if (t.isNotEmpty()) out.putIfAbsent(path, t)
    }
    navPath?.let { p -> files[p]?.let(::decodeText) }?.let { nav ->
        val toc = Regex("""<nav\b[^>]*toc[^>]*>(.*?)</nav>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(nav)?.groupValues?.get(1) ?: nav
        NAV_LINK.findAll(toc).forEach { put(resolvePath(dirOf(navPath), it.groupValues[1]), it.groupValues[2]) }
    }
    if (out.isEmpty()) ncxPath?.let { p -> files[p]?.let(::decodeText) }?.let { ncx ->
        NAV_POINT.findAll(ncx).forEach { put(resolvePath(dirOf(ncxPath), it.groupValues[2]), it.groupValues[1]) }
    }
    return out
}

private val HEAD_SCRIPT_STYLE = Regex("""<(head|script|style|svg)\b.*?</\1\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val BLOCK = Regex("""<\s*/?\s*(p|div|h[1-6]|li|blockquote|tr|td|th|section|article|aside|header|footer|br|hr|dd|dt|pre|figcaption|table|ul|ol)\b[^>]*>""", RegexOption.IGNORE_CASE)
private val HEADING = Regex("""<h[1-6]\b[^>]*>(.*?)</h[1-6]\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val SPACES = Regex("\\s+")

/** The reading printed small above Japanese characters (and its brackets): a second copy of the word in plain text. */
private val RUBY_READING = Regex("""<(rt|rp|rtc)\b[^>]*>.*?</\1\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

/** The text of an XHTML file as paragraphs: each block element is one; inline tags are dropped, entities decoded. */
internal fun paragraphsOf(html: String): List<String> {
    val body = RUBY_READING.replace(HEAD_SCRIPT_STYLE.replace(html, " "), "")
    return BLOCK.replace(body, "\u0000").split('\u0000')
        .map { plainText(it) }
        .filter { p -> p.any { it.isLetterOrDigit() } }
}

/** Tags inside a sentence. They go before the file's lines are joined, which looks at the letters on both sides of a line's end. */
private val INLINE_TAG = Regex("""</?(ruby|rb|span|a|b|i|em|strong|small|u)\b[^>]*>""", RegexOption.IGNORE_CASE)

private fun plainText(html: String): String =
    Normalizer.normalize(htmlToPlain(joinLines(INLINE_TAG.replace(html, "").lines())).replace(SPACES, " ").trim(), Normalizer.Form.NFC)

private fun firstHeading(html: String): String? =
    HEADING.find(RUBY_READING.replace(html, ""))?.groupValues?.get(1)?.let { plainText(it) }?.takeIf { it.isNotEmpty() }
