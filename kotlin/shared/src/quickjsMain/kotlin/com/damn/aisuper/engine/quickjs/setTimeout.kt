package com.damn.aisuper.engine.quickjs

import com.damn.aisuper.util.Logger
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal typealias Cleanup = () -> Unit

/**
 * setTimeout/clearTimeout backed by host coroutines.
 *
 * The delay runs outside QuickJs.evaluate(): the timer fires later in its own evaluate("_fireTimeout(id)").
 * The previous version awaited an async binding, so evaluate() (which drains pending jobs) did not
 * return until the timer fired, and a self-rescheduling timer held the engine forever, blocking
 * every later action call.
 */
internal suspend fun QuickJs.defineSetTimeout(): Cleanup {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var nextId = 1L

    function("_scheduleTimeout") { args ->
        val millis = (args.firstOrNull() as? Number)?.toLong() ?: 0L
        val id = nextId++
        scope.launch {
            delay(millis)
            try {
                evaluate<Any?>("await _fireTimeout($id); undefined")
            } catch (e: Exception) {
                Logger.e("JS", "TimeoutError", throwable = e) { "id=$id message=${e.message}" }
            }
        }
        id
    }

    evaluate<Any?>(
        """
        const _timeouts = {};
        function setTimeout(callback, timeout) {
            const id = _scheduleTimeout(timeout || 0);
            _timeouts[id] = callback;
            return id;
        }
        function clearTimeout(id) {
            delete _timeouts[id];
        }
        function _fireTimeout(id) {
            const cb = _timeouts[id];
            delete _timeouts[id];
            if (cb) return cb();
        }
        """.trimIndent(),
        filename = "setTimeout.js"
    )

    return { scope.cancel() }
}
