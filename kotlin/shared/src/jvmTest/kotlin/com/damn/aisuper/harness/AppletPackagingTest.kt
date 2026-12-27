package com.damn.aisuper.harness

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class AppletPackagingTest {
    private val dir: File = createTempDirectory().toFile()
    private val root = DirFs(dir)

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun createPackUnpackKeepsFiles() {
        val packaging = AppletPackaging(root)
        val folder = packaging.create("My \"First\" Applet")
        assertEquals("my-first-applet", folder)
        assertEquals("my-first-applet-2", packaging.create("my first applet"))
        val files = root.readAll(folder)

        val zip = packaging.pack(folder)
        assertEquals("my-first-applet.zip", zip)
        assertTrue(!File(dir, folder).exists())

        val original = root.read(zip)!!
        var backup: ByteArray? = null
        assertEquals(folder, packaging.unpack(zip) { backup = it })
        assertContentEquals(original, backup)
        assertTrue(!File(dir, zip).exists())
        assertEquals(files.mapValues { it.value.decodeToString() }, root.readAll(folder).mapValues { it.value.decodeToString() })
    }

    @Test
    fun unpackRejectsEscapingPathsAndKeepsZip() {
        root.write("evil.zip", ZipFs.zip(mapOf("applet.json" to byteArrayOf(1), "../out.txt" to byteArrayOf(2))))
        assertFails { AppletPackaging(root).unpack("evil.zip") {} }
        assertEquals(listOf("evil.zip"), dir.list()!!.toList())
    }

    @Test
    fun overlayCommitRepacksZipOnceWithBackup() {
        val old = ZipFs.zip(mapOf("wrap/applet.json" to "{}".encodeToByteArray(), "wrap/files/a.js" to "a".encodeToByteArray(), "README" to byteArrayOf(7)))
        var archive = old
        val backups = mutableListOf<ByteArray>()
        val overlay = OverlayFs(ZipFs("wrap/", { archive }, { backups += it }, { archive = it }))
        overlay.write("files/b.js", "b".encodeToByteArray())
        overlay.delete("files/a.js")
        assertContentEquals(old, archive)
        assertEquals(listOf("b.js"), overlay.list("files").map { it.name })

        assertEquals(2, overlay.commit())
        assertContentEquals(old, backups.single())
        assertEquals(setOf("wrap/applet.json", "README", "wrap/files/b.js"), ZipFs.unzip(archive).keys)
        assertEquals("b", overlay.read("files/b.js")!!.decodeToString())
    }

    @Test
    fun failedRepackKeepsOldZipAndChanges() {
        val old = ZipFs.zip(mapOf("applet.json" to "{}".encodeToByteArray()))
        var archive = old
        var broken = true
        val overlay = OverlayFs(ZipFs(load = { archive }, backup = {}, save = { bytes ->
            if (broken) { broken = false; archive = bytes.copyOf(5); error("disk full") } else archive = bytes
        }))
        overlay.write("files/a.js", "a".encodeToByteArray())
        assertFails { overlay.commit() }
        assertContentEquals(old, archive)
        assertEquals(1, overlay.changeCount())
        assertEquals(1, overlay.commit())
        assertEquals(setOf("applet.json", "files/a.js"), ZipFs.unzip(archive).keys)
    }

    @Test
    fun unpackStripsAisuperExtension() {
        val content = mapOf("applet.json" to "{}".encodeToByteArray(), "files/a.js" to "a".encodeToByteArray())
        root.write("demo.aisuper", ZipFs.zip(content))
        var backedUp = false
        val target = AppletPackaging(root).unpack("demo.aisuper") { backedUp = true }
        assertEquals("demo", target)
        assertTrue(backedUp)
        assertTrue(!File(dir, "demo.aisuper").exists())
        assertEquals(content.mapValues { it.value.decodeToString() }, root.readAll(target).mapValues { it.value.decodeToString() })
    }
}
