package com.damn.aisuper.harness

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * [AppletFs] over a zip archive. [applyChanges] repacks the whole archive once: it calls [backup] with the old bytes,
 * then [save] with the new ones. Wrap it in [OverlayFs] so that a batch of edits means a single repack.
 *
 * @wk-id zip-fs
 * @wk-tags kotlin, harness, filesystem, zip
 * @wk-categories ai-harness-skill
 */
class ZipFs(
    private val rootPrefix: String = "",
    private val load: () -> ByteArray,
    private val backup: (ByteArray) -> Unit,
    private val save: (ByteArray) -> Unit
) : AppletFs {
    // ponytail: whole archive in memory, applets are small
    private var files: Map<String, ByteArray>? = null

    @Synchronized
    private fun files() = files ?: unzip(load()).also { files = it }

    override fun list(dir: String): List<AppletFs.Entry> {
        val d = AppletFs.normalize(dir)
        val prefix = rootPrefix + if (d.isEmpty()) "" else "$d/"
        return files().filterKeys { it.startsWith(prefix) }.map { (path, bytes) ->
            val rest = path.removePrefix(prefix)
            if ('/' in rest) AppletFs.Entry(rest.substringBefore('/'), true, 0)
            else AppletFs.Entry(rest, false, bytes.size.toLong())
        }.distinctBy { it.name }
    }

    override fun read(path: String): ByteArray? =
        AppletFs.normalize(path).let { files()[rootPrefix + it] ?: files()[it] }

    override fun write(path: String, bytes: ByteArray) = applyChanges(mapOf(path to bytes))

    override fun delete(path: String): Boolean = (read(path) != null).also { if (it) applyChanges(mapOf(path to null)) }

    @Synchronized
    override fun applyChanges(changes: Map<String, ByteArray?>) {
        val old = load()
        val updated = LinkedHashMap(unzip(old))
        check(manifestPrefix(updated.keys) != null) { "The archive on disk is not a valid applet, not overwriting it" }
        for ((path, bytes) in changes) {
            val key = rootPrefix + AppletFs.normalize(path)
            if (bytes == null) updated.remove(key) else updated[key] = bytes
        }
        check(manifestPrefix(updated.keys) != null) { "applet.json is missing, not repacking" }
        val new = zip(updated)
        backup(old)
        try {
            save(new)
            check(load().contentEquals(new)) { "The archive was not written completely" }
        } catch (e: Exception) {
            runCatching { save(old) }
            throw e
        }
        files = updated
    }

    companion object {
        fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) put(entry.name.replace('\\', '/').removePrefix("/"), zis.readBytes())
                }
            }
        }

        fun zip(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                for ((path, bytes) in files) {
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }.toByteArray()

        /** Folder prefix ("" or "wrapper/") that holds the applet, same lookup order as the scanners; null if none. */
        fun manifestPrefix(paths: Collection<String>): String? {
            if ("applet.json" in paths || "files/applet.json" in paths) return ""
            return paths.firstOrNull { Regex("[^/]+/(files/)?applet\\.json").matches(it) }?.let { it.substringBefore('/') + "/" }
        }
    }
}
