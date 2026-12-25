package com.damn.aisuper.harness

import android.content.Context
import com.damn.aisuper.applet.AndroidUriZipAppletProvider
import com.damn.aisuper.applet.AndroidZipAppletProvider
import com.damn.aisuper.applet.AppletEntry
import com.damn.aisuper.applet.AppletProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes zip applets back to where they came from and keeps the last [KEEP] versions of each in
 * `<app storage>/applet_backups/<applet>/`.
 */
class AndroidZipStorage(private val context: Context) {
    private class Archive(val rootPrefix: String, val load: () -> ByteArray, val save: (ByteArray) -> Unit)

    private fun archive(provider: AppletProvider): Archive? = when (provider) {
        is AndroidZipAppletProvider -> Archive(provider.rootPrefix, { provider.zipFile.readBytes() }) { bytes ->
            val temp = File(provider.zipFile.path + ".tmp")
            temp.writeBytes(bytes)
            check(temp.renameTo(provider.zipFile)) { "Unable to replace ${provider.zipFile.name}" }
        }

        is AndroidUriZipAppletProvider -> Archive(
            provider.rootPrefix,
            { context.contentResolver.openInputStream(provider.uri)?.use { it.readBytes() } ?: error("Unable to read the zip") }
        ) { bytes ->
            try {
                context.contentResolver.openOutputStream(provider.uri, "wt")?.use { it.write(bytes) }
                    ?: error("Unable to write the zip")
            } catch (e: SecurityException) {
                throw IllegalStateException("No write access to this zip. Pick the applets folder or the zip again to grant it", e)
            }
        }

        else -> null
    }

    fun open(entry: AppletEntry, provider: AppletProvider): ZipFs? =
        archive(provider)?.let { ZipFs(it.rootPrefix, it.load, { old -> backup(entry, old) }, it.save) }

    fun backup(entry: AppletEntry, bytes: ByteArray) {
        val dir = backupDir(entry).apply { mkdirs() }
        File(dir, SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date()) + ".zip").writeBytes(bytes)
        backups(entry).dropLast(KEEP).forEach { it.delete() }
    }

    /** Swaps the zip with its newest backup. */
    fun restore(entry: AppletEntry, provider: AppletProvider) {
        val archive = archive(provider) ?: error("Not a zip applet")
        val restored = backups(entry).lastOrNull()?.readBytes() ?: error("there is no backup yet")
        backup(entry, archive.load())
        archive.save(restored)
    }

    private fun backups(entry: AppletEntry) = backupDir(entry).listFiles().orEmpty().sortedBy { it.name }

    private fun backupDir(entry: AppletEntry) = File(
        File(context.getExternalFilesDir(null) ?: context.filesDir, "applet_backups"),
        entry.displayPath.replace(Regex("[^\\w.-]"), "_") + "_" + entry.sourceRef.hashCode().toUInt()
    )

    private companion object {
        const val KEEP = 10
    }
}
