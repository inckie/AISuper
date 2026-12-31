package com.damn.aisuper.widget

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WidgetImageCacheTest {
    private val cacheDir: File = createTempDirectory("widget_image_cache_test").toFile()

    @AfterTest
    fun cleanUp() {
        cacheDir.deleteRecursively()
    }

    @Test
    fun isAllowedImageUrlAcceptsOnlyHttpAndHttpsWithHost() {
        assertTrue(WidgetImageCache.isAllowedImageUrl("https://example.com/icon.png"))
        assertTrue(WidgetImageCache.isAllowedImageUrl("http://192.168.1.50:8080/a.jpg?token=1"))
        assertTrue(WidgetImageCache.isAllowedImageUrl("  HTTPS://example.com/a.webp  "))

        assertFalse(WidgetImageCache.isAllowedImageUrl("file:///data/data/com.damn.aisuper.androidapp/shared_prefs/ai_settings.xml"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("content://com.damn.aisuper.androidapp.widget_images/abc"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("javascript:alert(1)"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("ftp://example.com/a.png"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("http:///no-host.png"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("https://"))
        assertFalse(WidgetImageCache.isAllowedImageUrl("not a url"))
        assertFalse(WidgetImageCache.isAllowedImageUrl(""))
    }

    @Test
    fun registerUrlTracksOnlyAllowedUrlsAndRejectsUnknownKeys() {
        val url = "https://example.com/art/cover.png?size=large"
        val key = WidgetImageCache.registerUrl(url)
        assertNotNull(key)
        assertEquals(url, WidgetImageCache.registeredUrl(key))

        assertNull(WidgetImageCache.registerUrl("file:///etc/passwd"))
        assertNull(WidgetImageCache.registeredUrl("0123456789abcdef0123456789abcdef01234567.png"))
        assertNull(WidgetImageCache.registeredUrl("../secret.png"))
    }

    @Test
    fun cacheKeyStripsQueryStringAndUnsafeExtensions() {
        val pngKey = WidgetImageCache.cacheKey("https://example.com/pic.PNG?foo=bar&baz=1#frag")
        assertTrue(WidgetImageCache.isValidCacheKey(pngKey))
        assertTrue(pngKey.endsWith(".png"))

        val unsafeExtKey = WidgetImageCache.cacheKey("https://example.com/pic.png!evil")
        assertTrue(WidgetImageCache.isValidCacheKey(unsafeExtKey))
        assertTrue(unsafeExtKey.endsWith(".img"))

        val noExtKey = WidgetImageCache.cacheKey("https://example.com/image?format=png")
        assertTrue(WidgetImageCache.isValidCacheKey(noExtKey))
        assertTrue(noExtKey.endsWith(".img"))
    }

    @Test
    fun resolveSafeCacheFileAcceptsValidKeysAndRejectsTraversal() {
        val validKey = WidgetImageCache.cacheKey("https://example.com/valid.jpg")
        val resolved = WidgetImageCache.resolveSafeCacheFile(cacheDir, validKey)
        assertNotNull(resolved)
        assertEquals(cacheDir.canonicalFile, resolved.parentFile)

        assertFalse(WidgetImageCache.isValidCacheKey("../secret.jpg"))
        assertNull(WidgetImageCache.resolveSafeCacheFile(cacheDir, "../secret.jpg"))
        assertNull(WidgetImageCache.resolveSafeCacheFile(cacheDir, "sub/$validKey"))
        assertNull(WidgetImageCache.resolveSafeCacheFile(cacheDir, validKey.uppercase()))
        assertNull(WidgetImageCache.resolveSafeCacheFile(cacheDir, "$validKey\n"))
        assertNull(WidgetImageCache.resolveSafeCacheFile(cacheDir, "not-a-sha1.png"))
    }
}
