package com.damn.aisuper.modules.impl.os

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.pclose
import platform.posix.popen

internal actual val osPlatform: OsPlatform = NativeUnixOs

@OptIn(ExperimentalForeignApi::class)
private object NativeUnixOs : UnixOs(isMac = false) {
    override fun run(command: String): String? {
        val pipe = popen("($command) 2>/dev/null", "r") ?: return null
        val buffer = ByteArray(4096) // The output of every command here is shorter, or its start is enough.
        val size = buffer.usePinned { fread(it.addressOf(0), 1.convert(), buffer.size.convert(), pipe) }
        return if (pclose(pipe) == 0) buffer.decodeToString(0, size.toInt()) else null
    }

    override suspend fun setClipboard(text: String): Boolean {
        val pipe = popen("if [ -n \"\$WAYLAND_DISPLAY\" ]; then wl-copy; else xclip -selection clipboard; fi >/dev/null 2>&1", "w") ?: return false
        val bytes = text.encodeToByteArray()
        if (bytes.isNotEmpty()) bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), pipe) }
        return pclose(pipe) == 0
    }
}
