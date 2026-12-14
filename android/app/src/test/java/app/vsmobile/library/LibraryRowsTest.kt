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
    }

    @Test fun notGroupedListsFavouritesFirstThenRestWithCollectionFlag() {
        val solo = book("Solo")
        val rows = libraryRows(listOf(solo) + panem, setOf(panem[2].id), grouped = false)
        assertEquals(listOf(panem[2].id, solo.id, panem[0].id, panem[1].id), rows.map { (it as LibraryRow.BookItem).book.id }.let { ids -> ids })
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

    @Test fun collectionBooksPutsFavouritesFirstInNaturalOrder() {
        val c = collectionsOf(panem).single()
        assertEquals(listOf("Band 10", "Band 1", "Band 2"), collectionBooks(c, setOf(panem[2].id)).map { it.title })
        assertEquals(listOf("Band 1", "Band 2", "Band 10"), collectionBooks(c, emptySet()).map { it.title })
    }
}
