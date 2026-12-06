package dev.odinportal.lumen.core.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Where a source's folder is: a document tree the user granted with `ACTION_OPEN_DOCUMENT_TREE`
 * (`content://…/tree/<root>`), or a folder inside one (`content://…/tree/<root>/document/<folder>`), as the library
 * folder's `gamenative`, `droiddeck` and `roms` folders are. Read access is always the tree's (one grant for all of them).
 */
object SafLocation {
    /** Android's own provider for internal storage and SD cards. */
    const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    /** The granted tree [location] belongs to: what the persisted permission is held for. */
    fun grantUri(location: Uri): Uri =
        DocumentsContract.buildTreeDocumentUri(location.authority, DocumentsContract.getTreeDocumentId(location))

    /** The folder [location] names: the one inside the tree, else the tree's own top. */
    fun documentId(location: Uri): String {
        val segments = location.pathSegments
        val inside = segments.size >= 4 && segments[0] == "tree" && segments[2] == "document"
        return if (inside) segments[3] else DocumentsContract.getTreeDocumentId(location)
    }

    /** The folder [documentId] inside the granted [tree], as a location. */
    fun folderInside(tree: Uri, documentId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(grantUri(tree), documentId)

    /** Whether two locations share one grant (a folder inside the library folder shares the library folder's). */
    fun sameGrant(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        return runCatching { grantUri(Uri.parse(a)) == grantUri(Uri.parse(b)) }.getOrDefault(a == b)
    }

    /** Where the folder picker opens to show [location] (`EXTRA_INITIAL_URI` takes a document URI). */
    fun pickerStart(location: Uri): Uri = DocumentsContract.buildDocumentUri(location.authority, documentId(location))

    /** The picker start for a folder on storage, by its document id (`primary:Documents/Lumen`, `1234-ABCD:ROMs`). */
    fun storageFolder(documentId: String): Uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, documentId)
}

/** Read-only listing of a [location] (a granted tree, or a folder inside one; see [SafLocation]). */
internal class SafTree(private val context: Context, location: Uri) {
    data class Document(val id: String, val name: String, val isDirectory: Boolean)

    /** The granted tree: children and documents are addressed through it. */
    val treeUri: Uri = SafLocation.grantUri(location)

    /** The folder listing starts from. */
    val rootId: String = SafLocation.documentId(location)

    fun hasReadGrant(): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission }

    fun documentUri(documentId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    fun children(parentId: String, folderLabel: String): List<Document> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val cursor = checkNotNull(context.contentResolver.query(childrenUri, projection, null, null, null)) {
            "The $folderLabel folder could not be listed."
        }
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    add(
                        Document(
                            id = it.getString(0),
                            name = it.getString(1) ?: "",
                            isDirectory = it.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        ),
                    )
                }
            }
        }
    }

    fun readBytes(documentId: String, maxBytes: Int): ByteArray {
        val uri = documentUri(documentId)
        val stream = checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open $uri" }
        return stream.use { it.readNBytes(maxBytes) }
    }

    fun readSmallText(documentId: String, maxBytes: Int): String {
        val uri = documentUri(documentId)
        val stream = checkNotNull(context.contentResolver.openInputStream(uri)) { "Cannot open $uri" }
        return stream.use { String(it.readNBytes(maxBytes), Charsets.UTF_8) }
    }
}
