package com.damn.aisuper.headless

import com.damn.aisuper.permissions.AppletPermissionList
import com.damn.aisuper.permissions.Grant
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json

class RemoteAppletClient(
    private val baseUrl: String,
    private val httpClient: HttpClient = defaultClient,
    private val json: Json = defaultJson
) {
    suspend fun createSession(manifestPath: String): CreateSessionResponse {
        return httpClient.post("$baseUrl/sessions") {
            setBody(CreateSessionRequest(manifestPath))
        }.body()
    }

    suspend fun getSessionState(sessionId: String): HeadlessSessionSnapshot {
        return httpClient.get("$baseUrl/sessions/$sessionId/state").body()
    }

    suspend fun sendAction(sessionId: String, action: String, args: List<kotlinx.serialization.json.JsonElement> = emptyList()): HeadlessSessionSnapshot {
        return httpClient.post("$baseUrl/sessions/$sessionId/action") {
            setBody(ActionRequest(action, args))
        }.body()
    }

    suspend fun setValue(sessionId: String, id: String, value: kotlinx.serialization.json.JsonElement): HeadlessSessionSnapshot {
        return httpClient.post("$baseUrl/sessions/$sessionId/value") {
            setBody(SetValueRequest(id, value))
        }.body()
    }

    suspend fun sendModuleCommand(
        sessionId: String,
        moduleType: String,
        target: String,
        command: String,
        args: List<kotlinx.serialization.json.JsonElement> = emptyList()
    ): HeadlessSessionSnapshot {
        return httpClient.post("$baseUrl/sessions/$sessionId/module-command") {
            setBody(ModuleCommandRequest(moduleType, target, command, args))
        }.body()
    }

    suspend fun respondModal(sessionId: String, id: String, confirmed: Boolean): HeadlessSessionSnapshot {
        return httpClient.post("$baseUrl/sessions/$sessionId/modal-response") {
            setBody(ModalResponseRequest(id, confirmed))
        }.body()
    }

    suspend fun permissions(): List<AppletPermissionList> = httpClient.get("$baseUrl/permissions").body()

    suspend fun setPermission(appletId: String, permission: String, grant: Grant): List<AppletPermissionList> {
        return httpClient.post("$baseUrl/permissions") {
            setBody(SetPermissionRequest(appletId, permission, grant))
        }.body()
    }

    fun events(sessionId: String): Flow<HeadlessSessionSnapshot> = channelFlow {
        // Not get(), which would wait for the end of the stream.
        httpClient.prepareGet("$baseUrl/sessions/$sessionId/events").execute { response ->
            val channel = response.bodyAsChannel()
            while (true) {
                val line = channel.readUTF8Line() ?: break
                // The server writes every message on one line.
                if (line.startsWith("data:")) send(json.decodeFromString<HeadlessSessionSnapshot>(line.removePrefix("data:")))
            }
        }
    }

    fun close() {
        httpClient.close()
    }

    companion object {
        private val defaultJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        private val defaultClient = HttpClient(CIO) {
            engine { requestTimeout = 0 } // events() stays open, and an action may take long
            expectSuccess = true
            defaultRequest { contentType(ContentType.Application.Json) }
            install(ContentNegotiation) {
                json(defaultJson)
            }
        }
    }
}

