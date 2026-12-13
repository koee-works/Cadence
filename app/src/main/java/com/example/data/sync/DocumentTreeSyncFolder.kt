package com.example.data.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * [SyncFolder] over a folder the user picked with ACTION_OPEN_DOCUMENT_TREE (Storage Access
 * Framework). Works with local storage and with any app that provides folders to the system
 * picker (Syncthing, Nextcloud, FolderSync, some cloud drives).
 *
 * Paths are resolved by walking child documents from the tree root, so they work across
 * providers whose document IDs aren't path-like.
 */
class DocumentTreeSyncFolder(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
) : SyncFolder {

    private data class Child(val documentId: String, val name: String, val mimeType: String, val modified: Long, val size: Long) {
        val isDirectory get() = mimeType == Document.MIME_TYPE_DIR
    }

    private val rootId: String = DocumentsContract.getTreeDocumentId(treeUri)

    private fun docUri(documentId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    private fun children(parentId: String): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
        )
        val out = mutableListOf<Child>()
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                out += Child(
                    documentId = c.getString(0),
                    name = c.getString(1) ?: continue,
                    mimeType = c.getString(2) ?: "",
                    modified = if (c.isNull(3)) 0L else c.getLong(3),
                    size = if (c.isNull(4)) 0L else c.getLong(4),
                )
            }
        }
        return out
    }

    private fun segments(path: String) = path.split("/").filter { it.isNotEmpty() }

    /** Document ID for [path], or null if any part of it is missing. */
    private fun find(path: String): Child? {
        var current = Child(rootId, "", Document.MIME_TYPE_DIR, 0, 0)
        for (segment in segments(path)) {
            if (!current.isDirectory) return null
            current = children(current.documentId).firstOrNull { it.name == segment } ?: return null
        }
        return current
    }

    /** Document ID of the folder at [path], creating missing folders. */
    private fun ensureDirId(path: String): String {
        var currentId = rootId
        for (segment in segments(path)) {
            val existing = children(currentId).firstOrNull { it.name == segment }
            currentId = when {
                existing == null -> DocumentsContract.createDocument(
                    resolver, docUri(currentId), Document.MIME_TYPE_DIR, segment,
                )?.let { DocumentsContract.getDocumentId(it) }
                    ?: throw FileNotFoundException("Couldn't create folder \"$segment\"")
                existing.isDirectory -> existing.documentId
                else -> throw FileNotFoundException("\"$segment\" is a file, not a folder")
            }
        }
        return currentId
    }

    private fun parentAndName(path: String): Pair<String, String> {
        val parts = segments(path)
        return parts.dropLast(1).joinToString("/") to parts.last()
    }

    private fun writeTo(documentId: String, content: String) {
        // "wt" truncates; some providers only honour "w", so fall back to it.
        val uri = docUri(documentId)
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } ?: throw FileNotFoundException("Couldn't open $uri for writing")
        stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }

    override suspend fun list(dir: String): List<FolderEntry> = withContext(Dispatchers.IO) {
        val folder = find(dir)?.takeIf { it.isDirectory } ?: return@withContext emptyList()
        children(folder.documentId).map { FolderEntry(it.name, it.isDirectory, it.modified, it.size) }
    }

    override suspend fun read(path: String): String? = withContext(Dispatchers.IO) {
        val file = find(path)?.takeIf { !it.isDirectory } ?: return@withContext null
        try {
            resolver.openInputStream(docUri(file.documentId))?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override suspend fun writeAtomic(path: String, content: String) = withContext(Dispatchers.IO) {
        val (parent, name) = parentAndName(path)
        val parentId = ensureDirId(parent)
        val siblings = children(parentId)
        val existing = siblings.firstOrNull { it.name == name }

        // Write a hidden temp file and rename it over the target, so other devices never
        // read a half-written file. Providers that can't rename get an in-place rewrite.
        val tempName = ".$name.tmp"
        siblings.firstOrNull { it.name == tempName }?.let {
            DocumentsContract.deleteDocument(resolver, docUri(it.documentId))
        }
        val tempUri = DocumentsContract.createDocument(resolver, docUri(parentId), "application/json", tempName)
        if (tempUri != null) {
            val tempId = DocumentsContract.getDocumentId(tempUri)
            writeTo(tempId, content)
            val renamed = try {
                existing?.let { DocumentsContract.deleteDocument(resolver, docUri(it.documentId)) }
                DocumentsContract.renameDocument(resolver, tempUri, name)
            } catch (_: UnsupportedOperationException) {
                null
            }
            if (renamed != null) return@withContext
            // Rename unsupported: clean up the temp file and write in place instead.
            runCatching { DocumentsContract.deleteDocument(resolver, tempUri) }
        }
        val targetId = children(parentId).firstOrNull { it.name == name }?.documentId
            ?: DocumentsContract.createDocument(resolver, docUri(parentId), "application/json", name)
                ?.let { DocumentsContract.getDocumentId(it) }
            ?: throw FileNotFoundException("Couldn't create $path")
        writeTo(targetId, content)
    }

    override suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        val source = find(from) ?: throw FileNotFoundException("$from does not exist")
        val text = resolver.openInputStream(docUri(source.documentId))?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw FileNotFoundException("Couldn't read $from")
        // Copy then delete: DocumentsContract.moveDocument isn't supported by most providers.
        writeAtomic(to, text)
        DocumentsContract.deleteDocument(resolver, docUri(source.documentId))
        Unit
    }

    override suspend fun remove(path: String) = withContext(Dispatchers.IO) {
        find(path)?.let { DocumentsContract.deleteDocument(resolver, docUri(it.documentId)) }
        Unit
    }

    override suspend fun ensureDir(path: String) = withContext(Dispatchers.IO) {
        ensureDirId(path)
        Unit
    }

    companion object {
        /** A readable name for the picked folder, for settings. */
        fun displayName(resolver: ContentResolver, treeUri: Uri): String? = runCatching {
            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
