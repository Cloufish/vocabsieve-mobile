package app.vsmobile.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/** Read-only view of a SAF document tree. One children query per [children] call. */
class SafFileNode(
    private val context: Context,
    private val treeUri: Uri,
    private val documentId: String,
    override val name: String,
    override val isDirectory: Boolean,
    override val lastModified: Long,
) : FileNode {
    override val uri: String = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId).toString()

    override fun children(): List<FileNode> {
        if (!isDirectory) return emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
            ?: throw IllegalStateException("No provider for $childrenUri")
        val result = ArrayList<FileNode>()
        cursor.use {
            while (it.moveToNext()) {
                result += SafFileNode(
                    context, treeUri,
                    documentId = it.getString(0),
                    name = it.getString(1) ?: "",
                    isDirectory = it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                    lastModified = if (it.isNull(3)) 0L else it.getLong(3),
                )
            }
        }
        return result
    }

    companion object {
        /** Root node for a granted tree, or null if the root document can't be queried (folder gone/unavailable). */
        fun root(context: Context, treeUri: Uri): SafFileNode? {
            val id = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
            val name = try {
                context.contentResolver.query(
                    docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
                )?.use { if (it.moveToFirst()) it.getString(0) ?: "Library" else null }
            } catch (e: Exception) {
                null
            } ?: return null
            return SafFileNode(context, treeUri, id, name, isDirectory = true, lastModified = 0L)
        }
    }
}
