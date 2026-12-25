package com.damn.aisuper.applet

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pinned shortcuts and home screen widgets keep these texts, so they must stay readable after a class moves. */
class AndroidAppletRefTest {
    private val stored = mapOf(
        """{"type":"com.damn.aisuper.applet.AndroidAppletRef.LocalDirectory","path":"/a/b"}""" to
            AndroidAppletRef.LocalDirectory("/a/b"),
        """{"type":"com.damn.aisuper.applet.AndroidAppletRef.LocalZip","path":"/a.zip","rootPrefix":"x/"}""" to
            AndroidAppletRef.LocalZip("/a.zip", rootPrefix = "x/"),
        """{"type":"com.damn.aisuper.applet.AndroidAppletRef.SafDirectory","treeUri":"content://t","documentId":"d","entryPath":"sub/applet.json"}""" to
            AndroidAppletRef.SafDirectory("content://t", "d", "sub/applet.json"),
        """{"type":"com.damn.aisuper.applet.AndroidAppletRef.SafZip","documentUri":"content://z"}""" to
            AndroidAppletRef.SafZip("content://z"),
    )

    @Test
    fun storedReferencesKeepTheirText() = stored.forEach { (text, ref) ->
        assertEquals(ref, decodeAndroidAppletRef(text))
        assertEquals(text, ref.encodeToJson())
    }
}
