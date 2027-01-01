package com.damn.aisuper.modules.impl.http

import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.Url
import kotlinx.io.IOException

/** A connection without encryption that the user has not allowed. */
class PlainHttpBlockedException(host: String) :
    IOException("Plain HTTP to $host is blocked. Use HTTPS, or turn on \"Allow HTTP\" in the AISuper settings.")

/**
 * Whether connections without encryption may leave the device. Hosts of the device itself and of local name domains are
 * always allowed. Everything that connects to an address from an applet or from the user has to call [check].
 */
object PlainHttp {
    private val localHosts = setOf("localhost", "127.0.0.1", "10.0.2.2")
    private val localDomains = listOf("local", "lan", "home.arpa", "localdomain", "internal")

    /** The user's setting. Platforms without the setting allow plain HTTP. */
    var isAllowed: () -> Boolean = { true }

    fun check(scheme: String, host: String) {
        if (scheme.lowercase() !in setOf("http", "ws") || isLocal(host.lowercase()) || isAllowed()) return
        throw PlainHttpBlockedException(host)
    }

    fun check(url: String) = Url(url.trim()).let { check(it.protocol.name, it.host) }

    private fun isLocal(host: String) =
        host in localHosts || localDomains.any { host == it || host.endsWith(".$it") }
}

/** Checks every request that a client sends, redirects included. */
val PlainHttpGuard = createClientPlugin("PlainHttpGuard") {
    on(SendingRequest) { request, _ -> PlainHttp.check(request.url.protocol.name, request.url.host) }
}
