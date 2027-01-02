package com.lordyhas.sleeplab.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class BackupFile(val fileName: String, val uri: Uri, val sizeBytes: Long, val createdAt: Long)

/** The folder the user picked, through the Storage Access Framework (no storage permission). */
class BackupFolder(private val context: Context, private val tree: Uri) {
    private val resolver = context.contentResolver
    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    /** Our backups in the folder, newest first. Other files are left out. */
    fun list(): List<BackupFile> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("Folder unavailable")
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val parsed = BackupNames.parse(name) ?: continue
                    add(
                        BackupFile(
                            fileName = name,
                            uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                            sizeBytes = c.getLong(2),
                            createdAt = parsed.createdAt
                        )
                    )
                }
            }
        }.sortedByDescending { it.createdAt }
    }

    /** Writes a new file; a half-written one is removed if [write] fails. */
    fun create(fileName: String, write: (OutputStream) -> Unit) {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        val file = DocumentsContract.createDocument(resolver, root, "application/zip", fileName)
            ?: throw IOException("Could not create $fileName")
        try {
            (resolver.openOutputStream(file, "w") ?: throw IOException("Could not open $fileName")).use(write)
        } catch (e: Exception) {
            runCatching { delete(file) }
            throw e
        }
    }

    fun open(file: BackupFile): InputStream =
        resolver.openInputStream(file.uri) ?: throw IOException("Could not open ${file.fileName}")

    fun delete(file: Uri) {
        if (!DocumentsContract.deleteDocument(resolver, file)) throw IOException("Could not delete a backup")
    }

    /** Keeps access across restarts (Android drops it when the app is uninstalled). */
    fun keepAccess() = resolver.takePersistableUriPermission(tree, ACCESS)

    fun releaseAccess() {
        try {
            resolver.releasePersistableUriPermission(tree, ACCESS)
        } catch (e: SecurityException) {
            // Already withdrawn.
        }
    }

    companion object {
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Readable path of a picked folder, like "Documents/SleepLab". */
        fun label(tree: Uri): String =
            DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { tree.authority.orEmpty() }
    }
}
