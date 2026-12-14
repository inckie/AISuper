package com.damn.aisuper.harness

import java.io.File

/**
 * Applet file tree used by the MCP `file_*` tools. Paths are relative to the applet root, `/`-separated.
 *
 * @wk-id applet-fs
 * @wk-tags kotlin, mcp, harness, filesystem
 * @wk-categories ai-harness-skill
 */
interface AppletFs {
    data class Entry(val name: String, val isDirectory: Boolean, val size: Long)

    /** Direct children of [dir] ("" = root); empty if [dir] does not exist. */
    fun list(dir: String): List<Entry>

    /** File bytes, or null when missing. */
    fun read(path: String): ByteArray?

    fun write(path: String, bytes: ByteArray)

    /** @return true if the file existed. */
    fun delete(path: String): Boolean

    companion object {
        /** Normalizes [path] and rejects anything that escapes the applet root. */
        fun normalize(path: String): String {
            val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            require(".." !in parts) { "Access denied: path is outside of applet directory" }
            return parts.joinToString("/")
        }
    }
}

/** Plain directory on disk (desktop applet folder, Android app-private folder). */
class DirFs(private val root: File) : AppletFs {
    private fun file(path: String) = File(root, AppletFs.normalize(path))

    override fun list(dir: String): List<AppletFs.Entry> =
        file(dir).listFiles()?.map { AppletFs.Entry(it.name, it.isDirectory, it.length()) } ?: emptyList()

    override fun read(path: String): ByteArray? = file(path).takeIf { it.isFile }?.readBytes()

    override fun write(path: String, bytes: ByteArray) {
        val f = file(path)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }

    override fun delete(path: String): Boolean = file(path).let { it.isFile && it.delete() }
}
