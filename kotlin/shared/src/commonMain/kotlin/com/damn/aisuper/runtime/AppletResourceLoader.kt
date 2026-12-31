package com.damn.aisuper.runtime

/**
 * Abstraction used by runtime/module code to load applet artifacts.
 * Compose UI can back this with resources; server mode can back this with file IO.
 */
fun interface AppletResourceLoader {
    suspend fun readBytes(path: String): ByteArray
}


/**
 * [path] relative to the folder of the applet, which is all that an applet may read. Throws when it leads outside.
 * A leading `/` stands for that folder. `resolvePath` in `applet_session.js` of TinyJS does the same.
 */
internal fun pathInsideApplet(path: String): String {
    val parts = mutableListOf<String>()
    for (part in path.replace('\\', '/').split('/')) when (part) {
        "", "." -> Unit
        ".." -> requireNotNull(parts.removeLastOrNull()) { "Path is outside of the applet folder: $path" }
        else -> parts += part
    }
    require(':' !in parts.firstOrNull().orEmpty()) { "Path is outside of the applet folder: $path" } // C:/
    return parts.joinToString("/")
}
