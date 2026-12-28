package app.vsmobile.library

interface FileNode {
    val name: String
    val uri: String
    val isDirectory: Boolean
    val lastModified: Long
    fun children(): List<FileNode>
}

enum class TranscriptStatus { READY, MISSING, STALE }

data class Chapter(val name: String, val mp3Uri: String, val srtUri: String?, val status: TranscriptStatus)

data class CollectionRef(val id: String, val name: String, val coverUri: String?)

data class Book(
    val id: String,
    val title: String,
    val chapters: List<Chapter>,
    val coverUri: String?,
    /** The folder this book shares with at least one other book; null when it is in no collection. */
    val collection: CollectionRef? = null,
    /** An e-book: this .epub file (and [chapters] is empty). Null for an audiobook. */
    val epubUri: String? = null,
) {
    val isEbook: Boolean get() = epubUri != null
}

private val coverNames = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png")

private fun coverOf(files: List<FileNode>): FileNode? = coverNames.firstNotNullOfOrNull { wanted ->
    files.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
}

/**
 * Each folder that directly contains mp3s is a book, and so is each .epub file. Hidden folders (".x") are never scanned.
 * When [keepGoing] turns false the scan stops at the next folder and returns what it has; the caller throws that away.
 */
fun scanLibrary(roots: List<FileNode>, keepGoing: () -> Boolean = { true }): List<Book> {
    val books = mutableListOf<Book>()
    for (root in roots) scanDirectory(root, root.uri, root.name, "", books, keepGoing)
    return books.sortedWith(compareBy(naturalOrder) { it.title })
}

/** Returns the index in [out] of this folder's own book, or -1 if it is no book (or unreadable). */
private fun scanDirectory(dir: FileNode, rootUri: String, title: String, relPath: String, out: MutableList<Book>, keepGoing: () -> Boolean = { true }): Int {
    if (!keepGoing()) return -1
    val children = try {
        dir.children()
    } catch (e: Exception) {
        return -1 // unreadable (e.g. revoked permission): skip this directory only
    }
    val files = children.filter { !it.isDirectory && !it.name.startsWith(".") } // AppleDouble "._x.mp3" etc.
    val mp3s = files.filter { it.name.endsWith(".mp3", ignoreCase = true) }
    var own = -1
    if (mp3s.isNotEmpty()) {
        val srts = HashMap<String, FileNode>()
        for (f in files) {
            if (f.name.endsWith(".srt", ignoreCase = true)) srts.putIfAbsent(f.name.dropLast(4), f)
        }
        val chapters = mp3s
            .map { mp3 ->
                val base = mp3.name.dropLast(4)
                val srt = srts[base]
                val status = when {
                    srt == null -> TranscriptStatus.MISSING
                    srt.lastModified < mp3.lastModified -> TranscriptStatus.STALE
                    else -> TranscriptStatus.READY
                }
                Chapter(base, mp3.uri, srt?.uri, status)
            }
            .sortedWith(compareBy(naturalOrder) { it.name })
        own = out.size
        out += Book("$rootUri/$relPath", title, chapters, coverOf(files)?.uri)
    }
    // Each .epub is an e-book of its own; together with this folder's audiobook and the subfolders' books they make this
    // folder a collection.
    val childBooks = ArrayList<Int>()
    for (f in files.filter { it.name.endsWith(".epub", ignoreCase = true) }.sortedWith(compareBy(naturalOrder) { it.name })) {
        childBooks += out.size
        out += Book(if (relPath.isEmpty()) "$rootUri/${f.name}" else "$rootUri/$relPath/${f.name}", f.name.dropLast(5), emptyList(), null, epubUri = f.uri)
    }
    if (own >= 0 && childBooks.isNotEmpty()) childBooks.add(0, own)
    if (mp3s.isEmpty() && relPath.isNotEmpty() && childBooks.isEmpty()) discBook(children, files, rootUri, title, relPath)?.let { out += it; return out.lastIndex }
    for (sub in children) {
        if (!sub.isDirectory || sub.name.startsWith(".")) continue
        val idx = scanDirectory(sub, rootUri, sub.name, if (relPath.isEmpty()) sub.name else "$relPath/${sub.name}", out, keepGoing)
        if (idx >= 0) childBooks += idx
    }
    if (relPath.isNotEmpty() && childBooks.size >= 2) {
        val ref = CollectionRef("$rootUri/$relPath", title, coverOf(files)?.uri)
        for (i in childBooks) out[i] = out[i].copy(collection = ref)
        // The audiobook is in this folder's collection now, not a book the parent folder's collection could take.
        if (own in childBooks) return -1
    }
    return own
}

/** "CD1", "CD 2", "Disc 03", "Disk-4": one disc of a book split across folders. ("Teil 1" or "Part 2" are often whole books, so not those.) */
private val DISC_FOLDER = Regex("""(?i)(?:cd|disc|disk)\s*[-_.]?\s*(\d+)""")

/**
 * A folder whose only subfolders are discs (CD1, CD2, …), each holding just mp3s, is one book: the discs' chapters
 * in disc order, named "CD1 – 01 Kapitel" so equal track names stay apart. Null when the folder isn't like that.
 */
private fun discBook(children: List<FileNode>, files: List<FileNode>, rootUri: String, title: String, relPath: String): Book? {
    val subs = children.filter { it.isDirectory && !it.name.startsWith(".") }
    if (subs.size < 2 || !subs.all { DISC_FOLDER.matches(it.name.trim()) }) return null
    val discs = ArrayList<Pair<String, Book>>()
    // By disc number: "CD 2" must come after "CD1".
    for (sub in subs.sortedBy { DISC_FOLDER.matchEntire(it.name.trim())!!.groupValues[1].toLongOrNull() ?: Long.MAX_VALUE }) {
        val found = ArrayList<Book>()
        val idx = scanDirectory(sub, rootUri, sub.name, if (relPath.isEmpty()) sub.name else "$relPath/${sub.name}", found)
        // A disc with folders of its own is something else: leave the whole folder to the normal scan.
        if (idx != 0 || found.size != 1) return null
        discs += sub.name.trim() to found[0]
    }
    val chapters = discs.flatMap { (disc, book) -> book.chapters.map { it.copy(name = "$disc \u2013 ${it.name}") } }
    val cover = coverOf(files)?.uri ?: discs.firstNotNullOfOrNull { it.second.coverUri }
    return Book("$rootUri/$relPath", title, chapters, cover)
}
