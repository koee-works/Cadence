package com.example

import com.example.data.sync.FolderEntry
import com.example.data.sync.SyncFolder

/**
 * An in-memory SyncFolder for tests. All devices share one instance, as if the sync client
 * delivered every change instantly; tests add conflicted copies and partial files by hand.
 * Mirrors web/tests/memorySyncFolder.ts.
 */
class MemorySyncFolder : SyncFolder {
    data class StoredFile(val content: String, val modifiedMillis: Long)

    val files = linkedMapOf<String, StoredFile>()
    private val dirs = mutableSetOf<String>()
    val reads = mutableListOf<String>()
    val writes = mutableListOf<String>()
    private var clock = 1_000L

    fun put(path: String, content: String, modifiedMillis: Long = ++clock) {
        files[path] = StoredFile(content, modifiedMillis)
        val parts = path.split("/")
        for (i in 1 until parts.size) dirs += parts.take(i).joinToString("/")
    }

    override suspend fun list(dir: String): List<FolderEntry> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val out = linkedMapOf<String, FolderEntry>()
        for ((path, f) in files) {
            if (!path.startsWith(prefix)) continue
            val rest = path.removePrefix(prefix).split("/")
            val head = rest.first()
            val isDir = rest.size > 1
            out[head] = FolderEntry(head, isDir, f.modifiedMillis, if (isDir) 0 else f.content.length.toLong())
        }
        for (d in dirs) {
            if (!d.startsWith(prefix)) continue
            val head = d.removePrefix(prefix).split("/").first()
            if (head.isNotEmpty() && head !in out) out[head] = FolderEntry(head, true, 0, 0)
        }
        return out.values.toList()
    }

    override suspend fun read(path: String): String? {
        reads += path
        return files[path]?.content
    }

    override suspend fun writeAtomic(path: String, content: String) {
        writes += path
        put(path, content)
    }

    override suspend fun move(from: String, to: String) {
        val f = files.remove(from) ?: error("move: $from does not exist")
        put(to, f.content, f.modifiedMillis)
    }

    override suspend fun remove(path: String) {
        files.keys.removeAll { it == path || it.startsWith("$path/") }
        dirs.removeAll { it == path || it.startsWith("$path/") }
    }

    override suspend fun ensureDir(path: String) {
        val parts = path.split("/")
        for (i in 1..parts.size) dirs += parts.take(i).joinToString("/")
    }

    fun names(dir: String): List<String> =
        files.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/") }.sorted()
}
