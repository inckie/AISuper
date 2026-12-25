package com.damn.aisuper.harness

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/** [AppletFs] over a Storage Access Framework folder (needs a write grant to commit). */
class SafTreeFs(
    private val context: Context,
    private val treeUri: Uri,
    private val rootDocumentId: String
) : AppletFs {

    private class Doc(val id: String, val name: String, val isDir: Boolean, val size: Long)

    private fun children(dirId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE
        )
        return context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Doc(c.getString(0), c.getString(1), c.getString(2) == Document.MIME_TYPE_DIR, c.getLong(3)))
                }
            }
        } ?: emptyList()
    }

    /** Document for [path], or null; "" is the root. */
    private fun find(path: String): Doc? {
        var doc = Doc(rootDocumentId, "", true, 0)
        for (name in AppletFs.normalize(path).split('/').filter { it.isNotEmpty() }) {
            doc = children(doc.id).firstOrNull { it.name == name } ?: return null
        }
        return doc
    }

    private fun uri(doc: Doc) = DocumentsContract.buildDocumentUriUsingTree(treeUri, doc.id)

    override fun list(dir: String): List<AppletFs.Entry> =
        find(dir)?.takeIf { it.isDir }?.let { d -> children(d.id).map { AppletFs.Entry(it.name, it.isDir, it.size) } }
            ?: emptyList()

    override fun read(path: String): ByteArray? =
        find(path)?.takeIf { !it.isDir }?.let { doc ->
            context.contentResolver.openInputStream(uri(doc))?.use { it.readBytes() }
        }

    override fun write(path: String, bytes: ByteArray) {
        val parts = AppletFs.normalize(path).split('/')
        var dir = Doc(rootDocumentId, "", true, 0)
        for (name in parts.dropLast(1)) {
            dir = children(dir.id).firstOrNull { it.name == name && it.isDir }
                ?: create(dir, Document.MIME_TYPE_DIR, name).let { Doc(DocumentsContract.getDocumentId(it), name, true, 0) }
        }
        val name = parts.last()
        val target = children(dir.id).firstOrNull { it.name == name }?.let(::uri)
            ?: create(dir, "application/octet-stream", name)
        context.contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) }
            ?: error("Unable to write $path")
    }

    private fun create(parent: Doc, mime: String, name: String): Uri =
        DocumentsContract.createDocument(context.contentResolver, uri(parent), mime, name)
            ?: error("Unable to create $name (is write access granted for this folder?)")

    override fun delete(path: String): Boolean =
        find(path)?.takeIf { !it.isDir }?.let { DocumentsContract.deleteDocument(context.contentResolver, uri(it)) } ?: false

    override fun deleteDir(dir: String) {
        require(AppletFs.normalize(dir).isNotEmpty()) { "Refusing to delete the root folder" }
        val doc = find(dir)?.takeIf { it.isDir } ?: return
        check(DocumentsContract.deleteDocument(context.contentResolver, uri(doc))) { "Unable to delete $dir" }
    }
}
