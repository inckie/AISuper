package com.damn.aisuper.modules

import com.damn.aisuper.modules.impl.http.HttpComponent
import com.damn.aisuper.modules.impl.http.PlainHttp
import com.damn.aisuper.modules.impl.http.PlainHttpBlockedException
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PlainHttpTest {
    private val default = PlainHttp.isAllowed

    // Answers /redirect with an address that is not one of the local names
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            if (exchange.requestURI.path == "/redirect") {
                exchange.responseHeaders.add("Location", "http://127.0.0.2:${address.port}/")
                exchange.sendResponseHeaders(302, -1)
            } else {
                exchange.sendResponseHeaders(200, 2)
                exchange.responseBody.use { it.write("ok".toByteArray()) }
            }
            exchange.close()
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"

    @BeforeTest
    fun block() {
        PlainHttp.isAllowed = { false }
    }

    @AfterTest
    fun restore() {
        PlainHttp.isAllowed = default
        server.stop(0)
    }

    @Test
    fun blocksOnlyPlainConnectionsToOtherHosts() {
        listOf("http://192.168.1.5:9091/transmission/rpc", "HTTP://example.com", "ws://example.com", "http://notlocal", "http://local.example.com")
            .forEach { assertFailsWith<PlainHttpBlockedException>(it) { PlainHttp.check(it) } }
        listOf("https://example.com", "http://localhost:80", "http://127.0.0.1", "http://nas.local", "http://a.b.lan", "file:///music/a.mp3")
            .forEach { PlainHttp.check(it) }
        PlainHttp.isAllowed = { true }
        PlainHttp.check("http://192.168.1.5:9091/transmission/rpc")
    }

    @Test
    fun appletRequestsFollowTheSetting() = runBlocking {
        assertContains(HttpComponent.requestRaw("POST", "http://127.0.0.2:${server.address.port}/", "{}"), "Allow HTTP")
        assertContains(HttpComponent.get("$base/"), "ok")
        assertContains(HttpComponent.get("$base/redirect"), "Allow HTTP")
        PlainHttp.isAllowed = { true }
        // Nothing listens there, so the request fails, but no longer because of the setting
        assertFalse("Allow HTTP" in HttpComponent.get("$base/redirect"))
    }
}
