package app.vsmobile.library

data class BookCollection(val id: String, val name: String, val coverUri: String?, val books: List<Book>)

sealed interface LibraryRow {
    /** Unique among the rows of one list; used as the LazyColumn key. */
    val key: String

    data class BookItem(val book: Book, val favourite: Boolean, val showCollection: Boolean) : LibraryRow {
        override val key get() = "book:${book.id}"
    }

    data class CollectionItem(val collection: BookCollection) : LibraryRow {
        override val key get() = "collection:${collection.id}"
    }
}

/** The collections that [books] belong to, in natural order of name. Books keep their incoming order. */
fun collectionsOf(books: List<Book>): List<BookCollection> {
    val byId = LinkedHashMap<String, MutableList<Book>>()
    val refs = HashMap<String, CollectionRef>()
    for (b in books) {
        val c = b.collection ?: continue
        refs.putIfAbsent(c.id, c)
        byId.getOrPut(c.id) { ArrayList() } += b
    }
    return byId.map { (id, list) ->
        val ref = refs.getValue(id)
        val sorted = list.sortedWith(compareBy(naturalOrder) { it.title })
        BookCollection(id, ref.name, ref.coverUri ?: sorted.first().coverUri, sorted)
    }.sortedWith(compareBy(naturalOrder) { it.name })
}

/** Books of [c], favourites first; natural order within each group. */
fun collectionBooks(c: BookCollection, favourites: Set<String>): List<Book> {
    val sorted = c.books.distinctBy { it.id }.sortedWith(compareBy(naturalOrder) { it.title })
    return sorted.filter { it.id in favourites } + sorted.filter { it.id !in favourites }
}

/**
 * [shown] = books after tab and search; [grouped] = All tab without a search; [matching] = collections to list by name.
 * Favourites come first. Grouped: other books of a collection are folded into one collection row, and a favourite from a
 * collection appears on top as a book as well. Keys are unique: [matching] collections that are already listed are skipped.
 */
fun libraryRows(
    shown: List<Book>,
    favourites: Set<String>,
    grouped: Boolean,
    matching: List<BookCollection> = emptyList(),
    /** True when [shown] is already in the order to keep (most recently listened first), favourites included. */
    keepOrder: Boolean = false,
    /** Every book's collections: a grouped row shows its whole collection (counts, finished) even where [shown] has only some of its books. */
    whole: List<BookCollection> = emptyList(),
): List<LibraryRow> {
    val rows = ArrayList<LibraryRow>()
    val seen = HashSet<String>()
    fun add(r: LibraryRow) { if (seen.add(r.key)) rows += r }
    val naturalTitle = compareBy<Book, String>(naturalOrder) { it.title }
    val favs = shown.filter { it.id in favourites }.let { if (keepOrder) it else it.sortedWith(naturalTitle) }
    if (!grouped) {
        for (c in matching) add(LibraryRow.CollectionItem(c))
        for (b in favs) add(LibraryRow.BookItem(b, true, b.collection != null))
        for (b in shown) if (b.id !in favourites) add(LibraryRow.BookItem(b, false, b.collection != null))
        return rows
    }
    for (b in favs) add(LibraryRow.BookItem(b, true, b.collection != null))
    val wholeById = whole.associateBy { it.id }
    val colls = collectionsOf(shown).map { wholeById[it.id] ?: it }
    // Single books and collections interleave in natural order of title / name.
    data class Entry(val sortKey: String, val row: LibraryRow)
    val entries = ArrayList<Entry>()
    for (b in shown) if (b.collection == null && b.id !in favourites) entries += Entry(b.title, LibraryRow.BookItem(b, false, false))
    for (c in colls) entries += Entry(c.name, LibraryRow.CollectionItem(c))
    entries.sortWith(compareBy<Entry, String>(naturalOrder) { it.sortKey })
    for (e in entries) add(e.row)
    for (c in matching) add(LibraryRow.CollectionItem(c))
    return rows
}
