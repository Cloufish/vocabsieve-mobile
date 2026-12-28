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

    @Test fun aScanThatIsNoLongerWantedStopsAtTheNextFolder() {
        val second = dir("Zwei", file("01.mp3"))
        val third = dir("Drei", file("01.mp3"))
        var folders = 0
        // Wanted for the root and the first book folder only, as if the profile switched meanwhile.
        val books = scanLibrary(listOf(root(dir("Eins", file("01.mp3")), second, third)), keepGoing = { folders++ < 2 })
        assertEquals(listOf("Eins"), books.map { it.title })
        assertEquals(0, second.childrenCalls)
        assertEquals(0, third.childrenCalls)
    }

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

    @Test fun seriesFolderBecomesACollectionOfItsBooks() {
        val books = scanLibrary(listOf(root(dir("Die Tribute von Panem",
            dir("Band 1", file("a.mp3")), dir("Band 2", file("a.mp3")), dir("Band 10", file("a.mp3"))))))
        assertEquals(3, books.size)
        for (b in books) {
            assertEquals("Die Tribute von Panem", b.collection!!.name)
            assertEquals("content://tree/Audio/Die Tribute von Panem", b.collection!!.id)
        }
    }

    @Test fun singleBookFolderAndRootLevelBooksHaveNoCollection() {
        val books = scanLibrary(listOf(root(dir("Solo", dir("Band 1", file("a.mp3"))), file("loose.mp3"))))
        assertEquals(2, books.size)
        assertTrue(books.all { it.collection == null })
    }

    @Test fun libraryRootIsNeverACollection() {
        val books = scanLibrary(listOf(root(dir("A", file("a.mp3")), dir("B", file("b.mp3")))))
        assertTrue(books.all { it.collection == null })
    }

    @Test fun onlyTheDirectParentCountsAndDeeperBooksDoNotMakeAFolderACollection() {
        val books = scanLibrary(listOf(root(dir("Autor",
            dir("Serie", dir("A", file("a.mp3")), dir("B", file("b.mp3"))),
            dir("Other", dir("Sub", dir("C", file("c.mp3"))))))))
        assertEquals("Serie", books.first { it.title == "A" }.collection!!.name)
        assertEquals("Serie", books.first { it.title == "B" }.collection!!.name)
        assertNull(books.first { it.title == "C" }.collection)
    }

    @Test fun sameFolderNameUnderTwoRootsGivesTwoCollectionIds() {
        val r1 = FakeNode("One", listOf(dir("Serie", dir("A", file("a.mp3")), dir("B", file("b.mp3")))), parentUri = "content://t1")
        val r2 = FakeNode("Two", listOf(dir("Serie", dir("A", file("a.mp3")), dir("B", file("b.mp3")))), parentUri = "content://t2")
        val ids = scanLibrary(listOf(r1, r2)).mapNotNull { it.collection?.id }.toSet()
        assertEquals(2, ids.size)
    }

    @Test fun collectionCoverIsTheFoldersOwnImage() {
        val books = scanLibrary(listOf(root(dir("Serie", file("cover.jpg"),
            dir("A", file("a.mp3"), file("cover.png")), dir("B", file("b.mp3"))))))
        assertEquals("content://tree/Audio/Serie/cover.jpg", books[0].collection!!.coverUri)
    }

    @Test fun collectionWithoutOwnCoverHasNullCoverUri() {
        val books = scanLibrary(listOf(root(dir("Serie", dir("A", file("a.mp3")), dir("B", file("b.mp3"))))))
        assertNull(books[0].collection!!.coverUri)
    }

    @Test fun collectionsDoNotChangeBookIds() {
        val books = scanLibrary(listOf(root(dir("Serie", dir("A", file("a.mp3")), dir("B", file("b.mp3"))))))
        assertEquals(listOf("content://tree/Audio/Serie/A", "content://tree/Audio/Serie/B"), books.map { it.id })
    }

    @Test fun aFolderWithItsOwnMp3sAndTwoBookSubfoldersIsABookAndACollection() {
        val books = scanLibrary(listOf(root(dir("Serie", file("intro.mp3"), dir("A", file("a.mp3")), dir("B", file("b.mp3"))))))
        assertEquals(listOf("A", "B", "Serie"), books.map { it.title })
        val own = books.first { it.title == "Serie" }
        assertNull(own.collection)
        assertEquals("content://tree/Audio/Serie", own.id)
        assertEquals(setOf("content://tree/Audio/Serie"), books.filter { it.title != "Serie" }.map { it.collection!!.id }.toSet())
    }

    @Test fun unreadableSubfolderStillSkipsOnlyItselfAndDoesNotCount() {
        val bad = FakeNode("Bad", failure = java.io.IOException("x"))
        val books = scanLibrary(listOf(root(dir("Serie", dir("A", file("a.mp3")), bad))))
        assertEquals(1, books.size)
        assertNull(books[0].collection)
    }

    @Test fun discFoldersMakeOneBook() {
        val r = root(dir("Der Hobbit",
            file("cover.jpg"),
            dir("CD 2", file("01 Track.mp3")),
            dir("CD1", file("01 Track.mp3"), file("02 Track.mp3"), file("02 Track.srt", t = 5)),
        ))
        val b = scanLibrary(listOf(r)).single()
        assertEquals("Der Hobbit", b.title)
        assertEquals("content://tree/Audio/Der Hobbit", b.id)
        assertEquals(listOf("CD1 \u2013 01 Track", "CD1 \u2013 02 Track", "CD 2 \u2013 01 Track"), b.chapters.map { it.name })
        assertNotNull(b.chapters[1].srtUri)
        assertEquals("content://tree/Audio/Der Hobbit/cover.jpg", b.coverUri)
        assertNull(b.collection)
    }

    @Test fun foldersThatArentAllDiscsStaySeparateBooks() {
        val r = root(dir("Serie", dir("CD1", file("a.mp3")), dir("Bonus", file("b.mp3"))))
        assertEquals(listOf("Bonus", "CD1"), scanLibrary(listOf(r)).map { it.title })
        val parts = root(dir("Reihe", dir("Teil 1", file("a.mp3")), dir("Teil 2", file("b.mp3"))))
        assertEquals(listOf("Teil 1", "Teil 2"), scanLibrary(listOf(parts)).map { it.title })
    }

    @Test fun eachEpubIsAnEbookOfItsOwn() {
        val books = scanLibrary(listOf(root(file("Momo.epub"), dir("Kafka", file("Der Prozess.EPUB"), file("cover.jpg")))))
        assertEquals(listOf("Der Prozess", "Momo"), books.map { it.title })
        val momo = books.first { it.title == "Momo" }
        assertTrue(momo.isEbook)
        assertEquals("content://tree/Audio/Momo.epub", momo.id)
        assertEquals("content://tree/Audio/Momo.epub", momo.epubUri)
        assertTrue(momo.chapters.isEmpty())
        assertEquals("content://tree/Audio/Kafka/Der Prozess.EPUB", books.first { it.title == "Der Prozess" }.id)
        assertNull("a single book in a folder is no collection", books.first { it.title == "Der Prozess" }.collection)
    }

    @Test fun anAudiobookFolderWithItsEpubIsACollectionOfBoth() {
        val books = scanLibrary(listOf(root(dir("Momo", file("01.mp3"), file("Momo.epub")))))
        assertEquals(2, books.size)
        assertEquals("content://tree/Audio/Momo", books.single { !it.isEbook }.id)
        assertEquals("content://tree/Audio/Momo/Momo.epub", books.single { it.isEbook }.id)
        assertTrue(books.all { it.collection?.name == "Momo" && it.collection?.id == "content://tree/Audio/Momo" })
    }

    @Test fun anAudiobookWithItsEpubInsideASeriesStaysItsOwnCollection() {
        val books = scanLibrary(listOf(root(dir("Reihe", dir("Band 1", file("01.mp3"), file("Band 1.epub")), dir("Band 2", file("01.mp3"))))))
        assertEquals(3, books.size)
        assertEquals(listOf("Band 1", "Band 1"), books.filter { it.collection?.name == "Band 1" }.map { it.title })
        // Band 2 alone is no collection: one book under "Reihe" is no series.
        assertNull(books.single { it.id.endsWith("Band 2") }.collection)
    }

    @Test fun anAudiobookFolderWithoutEpubsIsNoCollection() {
        val books = scanLibrary(listOf(root(dir("Momo", file("01.mp3"), file("01.srt")))))
        assertNull(books.single().collection)
    }

    @Test fun severalEpubsInAFolderMakeACollection() {
        val books = scanLibrary(listOf(root(dir("Harry Potter", file("Band 2.epub"), file("Band 1.epub"), dir("Hörbuch 1", file("01.mp3"))))))
        assertEquals(3, books.size)
        assertTrue(books.all { it.collection?.name == "Harry Potter" })
    }
}
