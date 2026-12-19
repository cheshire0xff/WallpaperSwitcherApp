package com.cheshire.wallpaperswitcher.testutil

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import org.robolectric.Robolectric

/** A fake storage provider: each query returns the cursor set for its URI. */
class TestContentProvider : ContentProvider() {
    companion object {
        val mockCursors = mutableMapOf<Uri, Cursor>()
    }

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = mockCursors[uri]

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}

/** A folder the tests pick, on the fake provider. */
val baseTestUri: Uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3APictures")

/** Clears the fake provider and registers it for the external storage authority. */
fun resetTestFolder() {
    TestContentProvider.mockCursors.clear()
    Robolectric.setupContentProvider(TestContentProvider::class.java, "com.android.externalstorage.documents")
}

/** The folder [uri] lists [files], as names with last-modified dates. */
fun mockChildren(
    uri: Uri,
    files: List<Pair<String, Long>>,
) {
    val childrenUri =
        DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
    val cursor =
        MatrixCursor(
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
        )
    files.forEach { (name, modified) -> cursor.addRow(arrayOf<Any>("primary:Pictures/$name", name, modified)) }
    TestContentProvider.mockCursors[childrenUri] = cursor
}

/** The folder [uri] reports [lastModified] as its own date. */
fun mockDirectoryLastModified(
    uri: Uri,
    lastModified: Long,
) {
    val documentId = DocumentsContract.getTreeDocumentId(uri)
    val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
    val cursor = MatrixCursor(arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED))
    cursor.addRow(arrayOf(lastModified))
    TestContentProvider.mockCursors[documentUri] = cursor
    Robolectric.setupContentProvider(TestContentProvider::class.java, uri.authority!!)
}
