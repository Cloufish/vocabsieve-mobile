package app.vsmobile.hardcover

import android.content.Context
import android.net.Uri
import app.vsmobile.library.Book
import app.vsmobile.library.epubInfo

/** How Hardcover is searched for [book]: its title and series, and for an e-book its own title, author and ISBNs. */
fun hardcoverRef(context: Context, book: Book): BookRef =
    BookRef(book.title, book.collection?.name, book.epubUri?.let { epub -> { epubInfo(context.applicationContext, Uri.parse(epub)) } })
