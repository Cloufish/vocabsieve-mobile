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

data class Book(val id: String, val title: String, val chapters: List<Chapter>, val coverUri: String?)

private val coverNames = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png")

/** Each folder that directly contains mp3s is a book. Hidden folders (".x") are never scanned. */
fun scanLibrary(roots: List<FileNode>): List<Book> {
    val books = mutableListOf<Book>()
    for (root in roots) scanDirectory(root, root.uri, root.name, "", books)
    return books.sortedWith(compareBy(naturalOrder) { it.title })
}

private fun scanDirectory(dir: FileNode, rootUri: String, title: String, relPath: String, out: MutableList<Book>) {
    val children = try {
        dir.children()
    } catch (e: Exception) {
        return // unreadable (e.g. revoked permission): skip this directory only
    }
    val files = children.filter { !it.isDirectory && !it.name.startsWith(".") } // AppleDouble "._x.mp3" etc.
    val mp3s = files.filter { it.name.endsWith(".mp3", ignoreCase = true) }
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
        val cover = coverNames.firstNotNullOfOrNull { wanted ->
            files.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
        }
        out += Book("$rootUri/$relPath", title, chapters, cover?.uri)
    }
    for (sub in children) {
        if (!sub.isDirectory || sub.name.startsWith(".")) continue
        scanDirectory(sub, rootUri, sub.name, if (relPath.isEmpty()) sub.name else "$relPath/${sub.name}", out)
    }
}
