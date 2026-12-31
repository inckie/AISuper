package com.damn.aisuper.permissions

import com.damn.aisuper.modal.ModalAnswer
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.Sensitivity
import com.damn.aisuper.rpc.SurfaceDescriptor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A question to the user. */
data class PermissionQuestion(val title: String, val message: String, val isDestructive: Boolean)

/**
 * Decides whether a running applet may call a protected function, and asks the user when that is open.
 *
 * @wk-id applet-permission-check
 * @wk-tags kotlin, permissions, security
 * @wk-categories applet-permissions
 *
 * `AppletPermissions` in packages/rpc-core-ts/src/permissions.ts follows the same rules for the JavaScript cores;
 * packages/rpc-core-ts/tests/permission-cases.json is checked against both. See [[applet-permissions]].
 */
class AppletPermissions(
    private val appletId: String,
    private val appletName: String,
    private val store: PermissionStore,
    /** False where there is no screen to take back a refusal: then a refusal ends with the run. */
    private val keepDenials: Boolean = true,
    /** Null where no dialog can be shown, such as a widget: what is not allowed yet is refused. */
    private val ask: (suspend (PermissionQuestion) -> ModalAnswer?)?
) {
    /** One question at a time. */
    private val asking = Mutex()

    /** Answers that count until the applet restarts. */
    private val thisRun = mutableMapOf<String, Boolean>()
    private var seenRevision = store.revision

    /** The strictest function decides for all that share a permission. */
    private var sensitivities = emptyMap<String, Sensitivity>()

    /** Remembers what the [modules] of the running feature do. [declared] names all modules in the manifest. */
    suspend fun describe(modules: List<SurfaceDescriptor>, declared: Set<String>) {
        val methods = modules.flatMap { it.methods }.filter { it.requiredPermission != null }
        sensitivities = methods.groupBy { it.requiredPermission!! }.mapValues { (_, list) -> list.maxOf { it.sensitivity } }
        val current = modules.associate { module ->
            module.name to JsonObject(module.toJson().filterKeys { it in listOf("name", "description", "methods") })
        }
        store.update(appletId) { record ->
            val others = record.modules.filter { old ->
                val name = (old["name"] as? JsonPrimitive)?.content
                name in declared && name !in current
            }
            record.copy(name = appletName, modules = others + current.values)
        }
    }

    suspend fun authorize(method: MethodDescriptor): Boolean {
        val permission = method.requiredPermission ?: return true
        val sensitivity = maxOf(method.sensitivity, sensitivities[permission] ?: Sensitivity.NORMAL)
        // Without the lock: a call that needs no question must not wait for the answer to another one.
        known(permission, sensitivity)?.let { return it }
        return asking.withLock {
            known(permission, sensitivity) ?: askUser(permission, sensitivity, method)
        }
    }

    private suspend fun known(permission: String, sensitivity: Sensitivity): Boolean? {
        if (seenRevision != store.revision) {
            seenRevision = store.revision
            thisRun.clear()
        }
        return when (store.get(appletId).grants[permission] ?: defaultGrant(sensitivity)) {
            Grant.ALLOW -> true
            Grant.DENY -> false
            Grant.ASK -> thisRun[permission]
        }
    }

    private suspend fun askUser(permission: String, sensitivity: Sensitivity, method: MethodDescriptor): Boolean {
        val destructive = sensitivity == Sensitivity.DESTRUCTIVE
        val answer = ask?.invoke(question(permission, destructive, method)) ?: return false // Closed without an answer.
        val allowed = answer.confirmed
        if (destructive) return allowed
        if (!answer.byUser || !allowed) thisRun[permission] = allowed
        if (answer.byUser) store.update(appletId) { record ->
            when {
                allowed -> record.copy(grants = record.grants + (permission to Grant.ALLOW), denials = record.denials - permission)
                !keepDenials -> record
                permission in record.denials -> record.copy(grants = record.grants + (permission to Grant.DENY), denials = record.denials - permission)
                else -> record.copy(denials = record.denials + permission)
            }
        }
        return allowed
    }

    private fun question(permission: String, destructive: Boolean, method: MethodDescriptor): PermissionQuestion {
        val label = permissionLabel(permission, listOf(method.qualifiedName))
        val name = appletName.ifBlank { appletId }.take(60)
        // The words of a JS module are the applet's own, so they stay short and after ours.
        val details = method.description.trim().take(200).takeIf { it.isNotEmpty() && label.startsWith("run ") }
        return PermissionQuestion(
            title = if (destructive) "Allow this action?" else "Permission request",
            message = "\"$name\" wants to $label." + details?.let { "\n\n$it" }.orEmpty(),
            isDestructive = destructive
        )
    }
}
