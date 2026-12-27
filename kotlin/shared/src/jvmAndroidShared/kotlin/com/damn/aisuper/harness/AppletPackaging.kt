package com.damn.aisuper.harness

import kotlinx.serialization.json.JsonPrimitive

/**
 * Creates applets and converts them between folder and zip inside the applets directory [root].
 *
 * @wk-id applet-packaging
 * @wk-tags kotlin, applets, zip
 * @wk-categories applet-lifecycle
 */
class AppletPackaging(private val root: AppletFs) {

    /** Writes a minimal runnable applet; returns its folder name. */
    fun create(name: String): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "applet" }
        val folder = uniqueName(slug, "")
        root.write("$folder/files/main_layout.json", STARTER_LAYOUT.encodeToByteArray())
        root.write("$folder/files/styles/light_style.json", STARTER_STYLE.encodeToByteArray())
        root.write("$folder/files/main_script.js", STARTER_SCRIPT.encodeToByteArray())
        root.write("$folder/applet.json", starterManifest("local.$folder", name).encodeToByteArray())
        return folder
    }

    /** Folder -> zip. The folder is deleted only after the archive was read back intact. Returns the zip name. */
    fun pack(folder: String): String {
        val files = root.readAll(folder)
        check(ZipFs.manifestPrefix(files.keys) != null) { "No applet.json in $folder" }
        val target = uniqueName(folder, ".zip")
        try {
            root.write(target, ZipFs.zip(files))
            val written = ZipFs.unzip(root.read(target) ?: error("$target was not written"))
            check(sameFiles(files, written)) { "$target was not written completely" }
        } catch (e: Exception) {
            runCatching { root.delete(target) }
            throw e
        }
        root.deleteDir(folder)
        return target
    }

    /** Zip -> folder. The zip goes to [backup] and is deleted only after the folder was read back intact. */
    fun unpack(zipName: String, backup: (ByteArray) -> Unit): String {
        val bytes = root.read(zipName) ?: error("$zipName not found")
        val all = ZipFs.unzip(bytes)
        val prefix = ZipFs.manifestPrefix(all.keys) ?: error("No applet.json in $zipName")
        val files = all.filterKeys { it.startsWith(prefix) }.mapKeys { AppletFs.normalize(it.key.removePrefix(prefix)) }
        val baseName = when {
            zipName.endsWith(".zip", ignoreCase = true) -> zipName.dropLast(".zip".length)
            zipName.endsWith(".aisuper", ignoreCase = true) -> zipName.dropLast(".aisuper".length)
            else -> zipName
        }
        val target = uniqueName(baseName, "")
        try {
            files.forEach { (path, content) -> root.write("$target/$path", content) }
            check(sameFiles(files, root.readAll(target))) { "$target was not written completely" }
            backup(bytes)
        } catch (e: Exception) {
            runCatching { root.deleteDir(target) }
            throw e
        }
        root.delete(zipName)
        return target
    }

    private fun sameFiles(a: Map<String, ByteArray>, b: Map<String, ByteArray>) =
        a.keys == b.keys && a.all { (path, bytes) -> bytes.contentEquals(b[path]) }

    private fun uniqueName(base: String, extension: String): String {
        val taken = root.list("").map { it.name.lowercase() }.toSet()
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) "$base$extension" else "$base-$it$extension" }
            .first { it.lowercase() !in taken }
    }

    private companion object {
        fun starterManifest(id: String, name: String) = """
            {
              "id": ${JsonPrimitive(id)},
              "name": ${JsonPrimitive(name)},
              "entryFeature": "main",
              "styles": {
                "light": { "name": "Light", "file": "files/styles/light_style.json" }
              },
              "defaultStyle": "light",
              "features": {
                "main": {
                  "name": ${JsonPrimitive(name)},
                  "layout": "files/main_layout.json",
                  "script": "files/main_script.js"
                }
              }
            }
        """.trimIndent()

        val STARTER_LAYOUT = """
            {
              "layout": {
                "type": "Column",
                "fillMaxSize": true,
                "classes": ["screen"],
                "children": [
                  { "type": "Text", "id": "message", "text": "" }
                ]
              }
            }
        """.trimIndent()

        val STARTER_STYLE = """
            {
              "name": "Light",
              "scheme": "light",
              "tokens": { "accentColor": "#2563EB", "destructiveColor": "#DC2626" },
              "defaults": {
                "Row": { "paddingVertical": 4 },
                "Text": { "textColor": "#1F2937", "paddingVertical": 4 },
                "TextField": { "containerColor": "#F3F4F6", "textColor": "#111827", "cornerRadius": 12, "paddingVertical": 4 },
                "Button": { "containerColor": "#2563EB", "textColor": "#FFFFFF", "cornerRadius": 12, "padding": 4 }
              },
              "classes": {
                "screen": { "backgroundColor": "#F8FAFC", "padding": 16 },
                "header_text": { "textColor": "#0F172A", "fontSize": 24, "fontWeight": "bold", "paddingVertical": 8 },
                "card": { "backgroundColor": "#FFFFFF", "cornerRadius": 12, "padding": 12 },
                "secondary_button": { "containerColor": "#64748B", "textColor": "#FFFFFF" }
              }
            }
        """.trimIndent()

        val STARTER_SCRIPT = """
            function initialize() {
                setValue("message", "New applet");
            }
        """.trimIndent()
    }
}
