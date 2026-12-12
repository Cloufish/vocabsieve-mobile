package app.vsmobile.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeNode(
    override val name: String,
    private val kids: List<FakeNode>? = null,
    override val lastModified: Long = 0,
    private val failure: Exception? = null,
    private val parentUri: String = "",
) : FileNode {
    private var parent: FakeNode? = null
    init { kids?.forEach { it.parent = this } }
    override val uri: String get() = "${parent?.uri ?: parentUri}/$name"
    override val isDirectory: Boolean get() = kids != null || failure != null
    var childrenCalls = 0
    override fun children(): List<FileNode> {
        childrenCalls++
        failure?.let { throw it }
        return kids.orEmpty()
    }
}

private fun dir(name: String, vararg kids: FakeNode) = FakeNode(name, kids.toList())
private fun file(name: String, t: Long = 0) = FakeNode(name, lastModified = t)

class LibraryScannerTest {
    private fun root(vararg kids: FakeNode) = FakeNode("Audio", kids.toList(), parentUri = "content://tree")

    @Test fun eachFolderWithMp3sIsABookInNaturalOrder() {
        val books = scanLibrary(listOf(root(dir("Der Marsianer", file("Kapitel 10.mp3"), file("Kapitel 2.mp3")))))
        assertEquals(1, books.size)
        assertEquals("Der Marsianer", books[0].title)
        assertEquals(listOf("Kapitel 2", "Kapitel 10"), books[0].chapters.map { it.name })
        assertEquals("content://tree/Audio/Der Marsianer", books[0].id)
    }

    @Test fun nestedFoldersAndRootLevelMp3s() {
        val r = root(dir("Podcasts", dir("Show A", file("ep1.mp3"))), file("loose.mp3"))
        val books = scanLibrary(listOf(r))
        assertEquals(listOf("Audio", "Show A"), books.map { it.title })
        assertEquals("content://tree/Audio/", books.first { it.title == "Audio" }.id)
        assertEquals("content://tree/Audio/Podcasts/Show A", books.first { it.title == "Show A" }.id)
    }

    @Test fun hiddenFoldersAreNeverScanned() {
        val stversions = dir(".stversions", dir("Der Marsianer", file("Kapitel 1~2024.mp3")))
        val stfolder = dir(".stfolder")
        val r = root(stversions, stfolder)
        assertTrue(scanLibrary(listOf(r)).isEmpty())
        assertEquals(0, stversions.childrenCalls)
    }

    @Test fun hiddenFilesAreIgnored() {
        val books = scanLibrary(listOf(root(dir("B", file("._Kapitel 1.mp3"), file("Kapitel 1.mp3"), file("._Kapitel 1.srt"), file(".cover.jpg")))))
        assertEquals(listOf("Kapitel 1"), books[0].chapters.map { it.name })
        assertEquals(TranscriptStatus.MISSING, books[0].chapters[0].status)
        assertNull(books[0].coverUri)
        assertTrue(scanLibrary(listOf(root(dir("C", file("._x.mp3"))))).isEmpty())
    }

    @Test fun srtPairingStatusAndCaseInsensitiveExtension() {
        val book = scanLibrary(listOf(root(dir("B",
            file("Kapitel 1.mp3", 100), file("Kapitel 1.SRT", 200),
            file("Kapitel 2.mp3", 300), file("Kapitel 2.srt", 100),
            file("Kapitel 3.mp3", 50),
            file("Kapitel 4.srt", 10),
            file("kapitel 1.srt", 999),
            file("Same.MP3", 100), file("Same.srt", 100),
        )))).single()
        val byName = book.chapters.associateBy { it.name }
        assertEquals(setOf("Kapitel 1", "Kapitel 2", "Kapitel 3", "Same"), byName.keys)
        assertEquals(TranscriptStatus.READY, byName.getValue("Kapitel 1").status)
        assertTrue(byName.getValue("Kapitel 1").srtUri!!.endsWith("/Kapitel 1.SRT"))
        assertEquals(TranscriptStatus.STALE, byName.getValue("Kapitel 2").status)
        assertNotNull(byName.getValue("Kapitel 2").srtUri)
        assertEquals(TranscriptStatus.MISSING, byName.getValue("Kapitel 3").status)
        assertNull(byName.getValue("Kapitel 3").srtUri)
        assertEquals(TranscriptStatus.READY, byName.getValue("Same").status)
    }

    @Test fun coverDetection() {
        val book = scanLibrary(listOf(root(dir("B", file("a.mp3"), file("Folder.JPG"))))).single()
        assertEquals("content://tree/Audio/B/Folder.JPG", book.coverUri)
    }

    @Test fun coverPriorityAndAbsence() {
        val b = scanLibrary(listOf(root(dir("B", file("a.mp3"), file("folder.jpg"), file("Cover.PNG"), file("cover.jpg"))))).single()
        assertEquals("content://tree/Audio/B/cover.jpg", b.coverUri)
        val none = scanLibrary(listOf(root(dir("B", file("a.mp3"), file("photo.jpg"))))).single()
        assertNull(none.coverUri)
    }

    @Test fun nonMp3FilesIgnored() {
        val book = scanLibrary(listOf(root(dir("B", file("a.mp3"), file("b.m4b"), file("c.txt"), file("a.vsieve.json"))))).single()
        assertEquals(listOf("a"), book.chapters.map { it.name })
        assertTrue(scanLibrary(listOf(root(dir("B", file("b.m4b"), file("c.txt"))))).isEmpty())
    }

    @Test fun booksSortedNaturallyByTitleAcrossRoots() {
        val r1 = root(dir("Buch 10", file("a.mp3")), dir("Buch 2", file("a.mp3")))
        assertEquals(listOf("Buch 2", "Buch 10"), scanLibrary(listOf(r1)).map { it.title })
    }

    @Test fun failingDirectoryIsSkippedAndScanContinues() {
        val broken = FakeNode("Broken", failure = SecurityException("revoked"))
        val r = root(broken, dir("Good", file("a.mp3")))
        assertEquals(listOf("Good"), scanLibrary(listOf(r)).map { it.title })
        val brokenRoot = FakeNode("Gone", failure = java.io.IOException("io"), parentUri = "content://x")
        assertEquals(listOf("Good"), scanLibrary(listOf(brokenRoot, r)).map { it.title })
    }

    @Test fun eachDirectoryChildrenCalledOnce() {
        val show = dir("Show", file("a.mp3"))
        val r = root(dir("P", show))
        scanLibrary(listOf(r))
        assertEquals(1, r.childrenCalls)
        assertEquals(1, show.childrenCalls)
    }
}
