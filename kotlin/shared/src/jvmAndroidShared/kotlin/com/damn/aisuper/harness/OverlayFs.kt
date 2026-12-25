package com.damn.aisuper.harness

import com.damn.aisuper.runtime.AppletResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/**
 * In-memory working copy over [base]: edits stay in memory until [commit] writes them to [base]
 * (like `git commit`) or [discard] drops them. Also serves as the applet's [AppletResourceLoader],
 * so `applet_reload` runs the uncommitted code.
 *
 * @wk-id overlay-fs
 * @wk-tags kotlin, mcp, harness, filesystem
 * @wk-categories ai-harness-skill
 */
class OverlayFs(private val base: AppletFs) : AppletFs, AppletResourceLoader {
    /** path -> new bytes, or null when deleted. */
    private val changes = LinkedHashMap<String, ByteArray?>()

    override suspend fun readBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        read(path) ?: throw FileNotFoundException("Applet resource not found: $path")
    }

    @Synchronized
    override fun read(path: String): ByteArray? {
        val p = AppletFs.normalize(path)
        return if (p in changes) changes[p] else base.read(p)
    }

    @Synchronized
    override fun write(path: String, bytes: ByteArray) {
        changes[AppletFs.normalize(path)] = bytes
    }

    @Synchronized
    override fun delete(path: String): Boolean {
        val p = AppletFs.normalize(path)
        val existed = read(p) != null
        changes[p] = null
        return existed
    }

    @Synchronized
    override fun list(dir: String): List<AppletFs.Entry> {
        val d = AppletFs.normalize(dir)
        val prefix = if (d.isEmpty()) "" else "$d/"
        val entries = base.list(d).associateBy { it.name }.toMutableMap()
        for ((path, bytes) in changes) {
            if (!path.startsWith(prefix)) continue
            val rest = path.removePrefix(prefix)
            val name = rest.substringBefore('/')
            when {
                '/' in rest -> if (bytes != null) entries[name] = AppletFs.Entry(name, true, 0)
                bytes == null -> entries.remove(name)
                else -> entries[name] = AppletFs.Entry(name, false, bytes.size.toLong())
            }
        }
        return entries.values.toList()
    }

    @Synchronized
    fun changeCount(): Int = changes.size

    /** path -> "added" | "modified" | "deleted". */
    @Synchronized
    fun status(): Map<String, String> = changes.mapValues { (path, bytes) ->
        when {
            bytes == null -> "deleted"
            base.read(path) == null -> "added"
            else -> "modified"
        }
    }

    /** Writes every change to [base] and clears the overlay; returns the number of changes. */
    @Synchronized
    fun commit(): Int {
        val count = changes.size
        base.applyChanges(changes)
        changes.clear()
        return count
    }

    /** Drops the pending change to [path], or puts back an earlier [change] captured with [pending]. */
    @Synchronized
    fun restore(path: String, change: Pair<Boolean, ByteArray?>) {
        val p = AppletFs.normalize(path)
        if (change.first) changes[p] = change.second else changes.remove(p)
    }

    /** Whether [path] has a pending change, and its bytes. */
    @Synchronized
    fun pending(path: String): Pair<Boolean, ByteArray?> =
        AppletFs.normalize(path).let { (it in changes) to changes[it] }

    @Synchronized
    fun discard(): Int = changes.size.also { changes.clear() }
}
