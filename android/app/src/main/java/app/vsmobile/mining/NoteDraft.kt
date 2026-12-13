package app.vsmobile.mining

import java.io.File

/** Everything the user confirmed in the mining sheet, before it is mapped onto the Anki note type. */
data class NoteDraft(
    val bookId: String?,
    val bookTitle: String?,
    val sentence: String,
    val word: String,
    val definition1: String,
    val definition2: String,
    val pronunciationHtml: String = "",
    val clipFile: File?,
    val imageFile: File?,
    val tags: List<String>,
    val unverified: Boolean = false,
    /** The chosen pronunciation recording, downloaded; null for none. */
    val pronunciationFile: File? = null,
)
