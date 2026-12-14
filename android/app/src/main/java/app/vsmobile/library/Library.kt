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
)

private val coverNames = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png")

private fun coverOf(files: List<FileNode>): FileNode? = coverNames.firstNotNullOfOrNull { wanted ->
    files.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
}

/** Each folder that directly contains mp3s is a book. Hidden folders (".x") are never scanned. */
fun scanLibrary(roots: List<FileNode>): List<Book> {
    val books = mutableListOf<Book>()
    for (root in roots) scanDirectory(root, root.uri, root.name, "", books)
    return books.sortedWith(compareBy(naturalOrder) { it.title })
}

/** Returns the index in [out] of this folder's own book, or -1 if it is no book (or unreadable). */
private fun scanDirectory(dir: FileNode, rootUri: String, title: String, relPath: String, out: MutableList<Book>): Int {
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
    val childBooks = ArrayList<Int>()
    for (sub in children) {
        if (!sub.isDirectory || sub.name.startsWith(".")) continue
        val idx = scanDirectory(sub, rootUri, sub.name, if (relPath.isEmpty()) sub.name else "$relPath/${sub.name}", out)
        if (idx >= 0) childBooks += idx
    }
    if (relPath.isNotEmpty() && childBooks.size >= 2) {
        val ref = CollectionRef("$rootUri/$relPath", title, coverOf(files)?.uri)
        for (i in childBooks) out[i] = out[i].copy(collection = ref)
    }
    return own
}
