package com.damn.aisuper.widget

import android.content.Context
import android.net.Uri
import com.damn.aisuper.modules.impl.http.PlainHttp
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Caches images from validated http/https URLs into app-private storage so they can be
 * served on demand by [WidgetImageContentProvider] using an opaque SHA-1 content:// key.
 */
object WidgetImageCache {

    private const val DIR = "widget_image_cache"
    const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
    private const val MAX_REDIRECTS = 3
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000

    private val KEY_REGEX = Regex("^[0-9a-f]{40}\\.[a-z0-9]{2,4}$")
    private val EXT_REGEX = Regex("^[a-zA-Z0-9]{2,4}$")
    private val allowedUrls = ConcurrentHashMap<String, String>()

    fun cacheDir(context: Context): File =
        File(context.filesDir, DIR).also { it.mkdirs() }

    /** Allows only http/https URLs with a non-blank host. */
    fun isAllowedImageUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    /** Deterministic opaque cache key: SHA-1 of the URL plus a sanitized extension. */
    fun cacheKey(url: String): String {
        val hash = sha1(url)
        val ext = runCatching {
            URI(url.trim()).path
                ?.substringAfterLast('/')
                ?.substringAfterLast('.', "")
                ?.takeIf { EXT_REGEX.matches(it) }
                ?.lowercase()
        }.getOrNull() ?: "img"
        return "$hash.$ext"
    }

    fun isValidCacheKey(key: String?): Boolean = key != null && KEY_REGEX.matches(key)

    /** Registers an allowed image URL in memory and returns its opaque cache key. */
    fun registerUrl(url: String): String? {
        if (!isAllowedImageUrl(url)) return null
        val key = cacheKey(url)
        allowedUrls[key] = url
        return key
    }

    /** Looks up a URL previously registered by the app for [key]. */
    fun registeredUrl(key: String): String? =
        if (isValidCacheKey(key)) allowedUrls[key] else null

    /** Resolves [key] strictly inside [cacheDir], rejecting traversal or invalid keys. */
    fun resolveSafeCacheFile(cacheDir: File, key: String): File? {
        if (!isValidCacheKey(key)) return null
        return runCatching {
            val dir = cacheDir.canonicalFile
            val file = File(dir, key).canonicalFile
            file.takeIf { it.parentFile == dir }
        }.getOrNull()
    }

    /** Cache file for an allowed URL, or null if the URL is rejected. */
    fun cacheFile(context: Context, url: String): File? {
        if (!isAllowedImageUrl(url)) return null
        return resolveSafeCacheFile(cacheDir(context), cacheKey(url))
    }

    /**
     * Build the content:// URI for [imageUrl] using an opaque SHA-1 key.
     * Returns null for disallowed URL schemes or malformed URLs.
     */
    fun contentUri(context: Context, imageUrl: String): Uri? {
        val key = registerUrl(imageUrl) ?: return null
        return Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.widget_images")
            .appendPath(key)
            .build()
    }

    /** Extract a validated cache key from a single-segment content URI. */
    fun keyFromUri(uri: Uri): String? {
        if (uri.pathSegments.size != 1) return null
        val key = uri.lastPathSegment
        return key.takeIf { isValidCacheKey(it) }
    }

    /**
     * Downloads an image from a validated http/https URL, re-validating every redirect target
     * and enforcing [MAX_IMAGE_BYTES].
     */
    fun downloadImageBytes(imageUrl: String): ByteArray {
        var currentUrl = imageUrl
        var redirects = 0
        while (true) {
            if (!isAllowedImageUrl(currentUrl)) {
                throw SecurityException("Disallowed image URL scheme or host")
            }
            PlainHttp.check(currentUrl)
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header")
                    if (redirects >= MAX_REDIRECTS) {
                        throw IllegalStateException("Too many redirects")
                    }
                    val resolved = URI(currentUrl).resolve(location).toString()
                    if (!isAllowedImageUrl(resolved)) {
                        throw SecurityException("Disallowed redirect URL scheme or host")
                    }
                    currentUrl = resolved
                    redirects += 1
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code downloading widget image")
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_IMAGE_BYTES) {
                    throw IllegalStateException("Widget image exceeds size limit")
                }
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) {
                            throw IllegalStateException("Widget image exceeds size limit")
                        }
                        out.write(buf, 0, read)
                    }
                    return out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    /** Downloads and atomically caches an allowed image URL; returns null if URL is disallowed. */
    fun downloadToCache(context: Context, imageUrl: String): File? {
        val key = registerUrl(imageUrl) ?: return null
        val dir = cacheDir(context)
        val target = resolveSafeCacheFile(dir, key) ?: return null
        if (target.isFile) return target
        val bytes = downloadImageBytes(imageUrl)
        writeAtomically(dir, target, bytes)
        return target
    }

    internal fun writeAtomically(cacheDir: File, target: File, bytes: ByteArray) {
        cacheDir.mkdirs()
        val temp = File.createTempFile("tmp_", ".img", cacheDir)
        try {
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
    }

    private fun sha1(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
