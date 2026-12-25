package com.damn.aisuper.headless

import com.damn.aisuper.runtime.Applet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.selects.select

class HeadlessSessionManager(
    private val appletFactory: (sessionId: String) -> Applet,
    private val idFactory: () -> String
) {
    private val sessions = linkedMapOf<String, HeadlessSession>()

    suspend fun create(manifestPath: String): HeadlessSession {
        val id = idFactory()
        val applet = appletFactory(id)
        val session = HeadlessSession(id = id, applet = applet)
        try {
            session.untilDoneOrDialog { applet.loadApplet(manifestPath) }
        } catch (e: Throwable) {
            session.close()
            throw e
        }
        sessions[id] = session
        return session
    }

    fun get(id: String?): HeadlessSession? = id?.let { sessions[it] }

    fun list(): List<HeadlessSession> = sessions.values.toList()

    fun close(id: String): Boolean {
        val session = sessions.remove(id) ?: return false
        session.close()
        return true
    }

    fun closeAll() {
        sessions.values.forEach { it.close() }
        sessions.clear()
    }
}

class HeadlessSession(
    val id: String,
    val applet: Applet
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _events = MutableSharedFlow<HeadlessSessionSnapshot>(replay = 1, extraBufferCapacity = 64)
    val events: Flow<HeadlessSessionSnapshot> = _events.asSharedFlow()

    init {
        applet.sessionSnapshots(id).onEach { payload ->
            _events.emit(payload)
        }.launchIn(scope)
    }

    fun snapshot(reason: String): HeadlessSessionSnapshot = applet.sessionSnapshot(id, reason)

    /**
     * Runs [block], but returns early when a dialog opens. The script then waits for the client,
     * and the client can only see the dialog in the answer to its request. [block] keeps running.
     */
    suspend fun untilDoneOrDialog(block: suspend () -> Unit) {
        val before = applet.modalHost.activeModal.value?.id
        val work = scope.async { block() }
        val dialog = scope.async { applet.modalHost.activeModal.first { it != null && it.id != before } }
        try {
            select {
                work.onAwait { }
                dialog.onAwait { }
            }
        } finally {
            dialog.cancel()
        }
    }

    fun close() {
        applet.close()
        scope.cancel()
    }
}



