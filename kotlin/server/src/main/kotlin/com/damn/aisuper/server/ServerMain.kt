package com.damn.aisuper.server

import com.damn.aisuper.applet.AppletProviders
import com.damn.aisuper.applet.JvmAppletScanner
import com.damn.aisuper.engine.createAppJSEngine
import com.damn.aisuper.headless.ActionRequest
import com.damn.aisuper.headless.CreateSessionRequest
import com.damn.aisuper.headless.CreateSessionResponse
import com.damn.aisuper.headless.HeadlessSession
import com.damn.aisuper.headless.HeadlessSessionManager
import com.damn.aisuper.headless.HeadlessSessionSnapshot
import com.damn.aisuper.headless.ModalResponseRequest
import com.damn.aisuper.headless.ModuleCommandRequest
import com.damn.aisuper.headless.SetPermissionRequest
import com.damn.aisuper.headless.SetValueRequest
import com.damn.aisuper.permissions.PermissionStore
import com.damn.aisuper.permissions.SavedPermissions
import com.damn.aisuper.runtime.Applet
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import java.nio.file.Paths
import java.util.UUID

fun main(args: Array<String>) {
    val resolvedCli = args.firstOrNull()?.let { pathString ->
        JvmAppletScanner.resolveAppletPath(Paths.get(pathString))
    }

    val resourceLoader = (resolvedCli?.provider ?: AppletProviders.filesystem()).createLoader()
    val defaultEntryPath = resolvedCli?.entry?.entryPath ?: "applet.json"

    val manager = HeadlessSessionManager(
        appletFactory = { sessionId ->
            Applet(
                engineFactory = { createAppJSEngine("server:$sessionId") },
                resourceLoader = resourceLoader
            )
        },
        idFactory = { UUID.randomUUID().toString() }
    )

    // TODO(AIS-48): requires no token, so applets, websites and the network can answer dialogs and change permissions.
    embeddedServer(Netty, port = 8080, host = "0.0.0.0") { appletApi(manager, defaultEntryPath) }.start(wait = true)
}

internal fun Application.appletApi(
    manager: HeadlessSessionManager,
    defaultEntryPath: String,
    permissions: PermissionStore = SavedPermissions
) {
    install(CallLogging)
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            explicitNulls = false
        })
    }
    install(CORS) {
        anyHost()
        allowHeader("Content-Type")
        allowMethod(io.ktor.http.HttpMethod.Get)
        allowMethod(io.ktor.http.HttpMethod.Post)
    }
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.respond(
                HttpStatusCode.InternalServerError,
                mapOf("error" to (cause.message ?: "Internal server error"))
            )
        }
    }

    routing {
        get("/health") {
            call.respond(mapOf("ok" to true))
        }

        /** The permission screen: every applet that has run, its modules and the user's choices. */
        get("/permissions") {
            call.respond(permissions.list())
        }

        post("/permissions") {
            val request = call.receive<SetPermissionRequest>()
            permissions.setGrant(request.appletId, request.permission, request.grant)
            call.respond(permissions.list())
        }

        route("/sessions") {
            post {
                val request = call.receive<CreateSessionRequest>()
                
                val entryPath = request.manifestPath.takeIf { it.isNotEmpty() }
                    ?: defaultEntryPath

                val session = manager.create(entryPath)
                val createdState = session.snapshot("created")
                if (createdState.featureId.isBlank()) {
                    manager.close(session.id)
                    call.respond(
                        HttpStatusCode.BadRequest,
                        mapOf(
                            "error" to "Failed to load applet from '$entryPath'. Verify the manifest path and entry feature."
                        )
                    )
                    return@post
                }
                call.respond(
                    CreateSessionResponse(
                        id = session.id,
                        manifestPath = entryPath,
                        state = createdState
                    )
                )
            }

            get {
                call.respond(manager.list().map { it.id })
            }

            get("/{id}/state") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@get
                call.respond(session.snapshot("state"))
            }

            post("/{id}/action") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@post
                val request = call.receive<ActionRequest>()
                session.untilDoneOrDialog { session.applet.handleAction(request.action, request.args) }
                call.respond(session.snapshot("action:${request.action}"))
            }

            post("/{id}/value") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@post
                val request = call.receive<SetValueRequest>()
                session.applet.updateValue(request.id, request.value)
                call.respond(session.snapshot("value:${request.id}"))
            }

            post("/{id}/modal-response") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@post
                val request = call.receive<ModalResponseRequest>()
                if (!session.applet.modalHost.respond(request.id, request.confirmed)) {
                    call.respond(HttpStatusCode.Conflict, mapOf("error" to "Dialog '${request.id}' is not open"))
                    return@post
                }
                call.respond(session.snapshot("modal-response"))
            }

            post("/{id}/module-command") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@post
                val request = call.receive<ModuleCommandRequest>()
                session.applet.handleModuleCommand(
                    moduleType = request.moduleType,
                    target = request.target,
                    command = request.command,
                    args = request.args
                )
                call.respond(session.snapshot("module:${request.moduleType}:${request.command}"))
            }

            get("/{id}/events") {
                val session = manager.get(call.parameters["id"]).orNotFound(call) ?: return@get
                call.respondTextWriter(contentType = ContentType.Text.EventStream) {
                    // Initial event helps clients bootstrap quickly.
                    writeSseEvent(session.snapshot("connected"))

                    session.events.collect { payload ->
                        if (!coroutineContext.isActive) return@collect
                        writeSseEvent(payload)
                    }
                }
            }
        }
    }
}

private suspend fun java.io.Writer.writeSseEvent(payload: HeadlessSessionSnapshot) {
    val body = serverJson.encodeToString(HeadlessSessionSnapshot.serializer(), payload)
    write("event: state\n")
    write("data: $body\n\n")
    flush()
}

private val serverJson = Json {
    prettyPrint = false
    explicitNulls = false
}

private suspend fun HeadlessSession?.orNotFound(call: io.ktor.server.application.ApplicationCall): HeadlessSession? {
    if (this == null) {
        call.respond(HttpStatusCode.NotFound, mapOf("error" to "Session not found"))
    }
    return this
}


