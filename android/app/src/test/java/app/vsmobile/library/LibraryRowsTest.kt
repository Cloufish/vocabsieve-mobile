package app.vsmobile.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRowsTest {
    private fun ref(name: String) = CollectionRef("root/$name", name, null)
    private fun book(title: String, col: String? = null) =
        Book("root/${if (col != null) "$col/" else ""}$title", title, emptyList(), null, col?.let(::ref))

    private val panem = listOf(book("Band 1", "Panem"), book("Band 2", "Panem"), book("Band 10", "Panem"))

    private fun keys(rows: List<LibraryRow>) = rows.map { it.key }

    @Test fun collectionsOfGroupsByIdInNaturalOrder() {
        val cs = collectionsOf(listOf(book("Solo"), panem[2], panem[0], book("X1", "Alpha"), book("X2", "Alpha"), panem[1]))
        assertEquals(listOf("Alpha", "Panem"), cs.map { it.name })
        assertEquals(listOf("Band 1", "Band 2", "Band 10"), cs.last().books.map { it.title })
    }

    @Test fun groupedOrderFavouritesThenBooksAndCollectionsTogether() {
        val solo = listOf(book("Zebra"), book("Apfel"), book("Fav"))
        val shown = solo + panem
        val rows = libraryRows(shown, setOf(solo[2].id), grouped = true)
        assertEquals(listOf("book:${solo[2].id}", "book:${solo[1].id}", "collection:root/Panem", "book:${solo[0].id}"), keys(rows))
    }

    @Test fun favouriteInCollectionShowsOnTopAndCollectionKeepsIt() {
        val rows = libraryRows(panem, setOf(panem[1].id), grouped = true)
        assertEquals(listOf("book:${panem[1].id}", "collection:root/Panem"), keys(rows))
        val c = (rows[1] as LibraryRow.CollectionItem).collection
        assertEquals(3, c.books.size)
        assertTrue((rows[0] as LibraryRow.BookItem).favourite)
        assertTrue((rows[0] as LibraryRow.BookItem).showCollection)
    }

    @Test fun notGroupedListsFavouritesFirstThenRestWithCollectionFlag() {
        val solo = book("Solo")
        val rows = libraryRows(listOf(solo) + panem, setOf(panem[2].id), grouped = false)
        assertEquals(listOf(panem[2].id, solo.id, panem[0].id, panem[1].id), rows.map { (it as LibraryRow.BookItem).book.id })
        val items = rows.map { it as LibraryRow.BookItem }
        assertTrue(items[0].showCollection)
        assertFalse(items[1].showCollection)
        assertTrue(items[2].showCollection)
    }

    @Test fun keysAreUniqueEvenWithMatchingCollections() {
        val matching = collectionsOf(panem)
        val rows = libraryRows(panem + book("Solo"), setOf(panem[0].id, "root/Solo"), grouped = false, matching = matching)
        assertEquals(rows.size, keys(rows).toSet().size)
        assertEquals("collection:root/Panem", keys(rows).first { it.startsWith("collection:") })
        val grouped = libraryRows(panem, setOf(panem[0].id), grouped = true, matching = matching)
        assertEquals(grouped.size, keys(grouped).toSet().size)
    }

    @Test fun matchingCollectionsComeFirstAfterNothingElseAndBeforeBooks() {
        val rows = libraryRows(panem, emptySet(), grouped = false, matching = collectionsOf(panem))
        assertEquals("collection:root/Panem", rows[0].key)
        assertEquals(4, rows.size)
    }

    @Test fun matchingCollectionStaysAboveAFavouriteBook() {
        val solo = book("Solo")
        val rows = libraryRows(listOf(solo), setOf(solo.id), grouped = false, matching = collectionsOf(panem))
        assertEquals(listOf("collection:root/Panem", "book:${solo.id}"), keys(rows))
    }

    @Test fun collectionCoverComesFromTheFirstBookInNaturalOrder() {
        val withCover = panem.map { it.copy(coverUri = "cover-of-${it.title}") }
        val c = collectionsOf(listOf(withCover[2], withCover[1], withCover[0])).single()
        assertEquals("cover-of-Band 1", c.coverUri)
        val own = collectionsOf(withCover.map { it.copy(collection = it.collection!!.copy(coverUri = "folder")) }).single()
        assertEquals("folder", own.coverUri)
    }

    @Test fun collectionBooksHasNoDuplicateIds() {
        val c = BookCollection("root/Panem", "Panem", null, panem + panem[0])
        assertEquals(3, collectionBooks(c, emptySet()).size)
        assertEquals(3, collectionBooks(c, setOf(panem[0].id)).size)
    }

    @Test fun collectionBooksPutsFavouritesFirstInNaturalOrder() {
        val c = collectionsOf(panem).single()
        assertEquals(listOf("Band 10", "Band 1", "Band 2"), collectionBooks(c, setOf(panem[2].id)).map { it.title })
        assertEquals(listOf("Band 1", "Band 2", "Band 10"), collectionBooks(c, emptySet()).map { it.title })
    }
}
