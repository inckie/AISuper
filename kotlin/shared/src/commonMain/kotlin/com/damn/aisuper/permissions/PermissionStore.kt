package com.damn.aisuper.permissions

import com.damn.aisuper.modules.NativeModules
import com.damn.aisuper.rpc.MethodDescriptor
import com.damn.aisuper.rpc.Sensitivity
import com.damn.aisuper.storage.PlatformPersistentStringStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The user's choice for one permission of one applet. */
@Serializable
enum class Grant {
    @SerialName("ask") ASK,
    @SerialName("allow") ALLOW,
    @SerialName("deny") DENY
}

/** What is kept about one applet. `AppletRecord` in packages/rpc-core-ts/src/permissions.ts is the same JSON. */
@Serializable
data class AppletRecord(
    val name: String = "",
    /** The modules that it has used, as JSON of `SurfaceDescriptor`, so the screen can show them without running it. */
    val modules: List<JsonObject> = emptyList(),
    val grants: Map<String, Grant> = emptyMap(),
    /** Permissions that the user refused once. The second time is final. */
    val denials: Set<String> = emptySet()
)

/** One applet on the permission screen. */
@Serializable
data class AppletPermissionList(
    val id: String,
    val name: String,
    val permissions: List<PermissionItem>,
    val modules: List<JsonObject>
)

@Serializable
data class PermissionItem(
    val id: String,
    /** Completes "The applet wants to …". */
    val label: String,
    val sensitivity: String,
    val grant: Grant,
    /** Qualified names of the functions that it covers. */
    val methods: List<String>
)

/** Keeps the choices of the user for all applets, outside the storage that applets can reach. */
open class PermissionStore internal constructor(
    private val read: suspend (id: String) -> String?,
    private val write: suspend (id: String, json: String) -> Unit,
    private val ids: suspend () -> List<String>
) {
    private val mutex = Mutex()

    /** Goes up when the user changes a choice on the screen; a running applet then forgets what it was told. */
    internal var revision = 0
        private set

    internal suspend fun get(appletId: String): AppletRecord =
        read(appletId)?.let { runCatching { json.decodeFromString<AppletRecord>(it) }.getOrNull() } ?: AppletRecord()

    internal suspend fun update(appletId: String, change: (AppletRecord) -> AppletRecord) = mutex.withLock {
        val old = get(appletId)
        val new = change(old)
        if (new != old) write(appletId, json.encodeToString(AppletRecord.serializer(), new))
    }

    suspend fun setGrant(appletId: String, permission: String, grant: Grant) {
        update(appletId) { it.copy(grants = it.grants + (permission to grant), denials = it.denials - permission) }
        revision++
    }

    /** The applets that have run, by name. */
    suspend fun list(): List<AppletPermissionList> = ids().map { id ->
        val record = get(id)
        AppletPermissionList(id, record.name.ifBlank { id }, permissionsOf(record), record.modules)
    }.sortedBy { it.name.lowercase() }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The store of this installation. */
object SavedPermissions : PermissionStore(saved::get, saved::put, saved::keys)

private val saved = PlatformPersistentStringStore("aisuper.permissions")

/** Forgets everything with the process; for tests. */
class MemoryPermissionStore private constructor(records: MutableMap<String, String>) :
    PermissionStore({ records[it] }, { id, json -> records[id] = json }, { records.keys.toList() }) {
    constructor() : this(mutableMapOf())
}

internal fun defaultGrant(sensitivity: Sensitivity) = if (sensitivity == Sensitivity.NORMAL) Grant.ALLOW else Grant.ASK

internal fun permissionLabel(permission: String, methods: List<String>): String =
    NativeModules.permissionLabels[permission] ?: "run ${methods.joinToString()}"

private fun permissionsOf(record: AppletRecord): List<PermissionItem> = record.modules
    .flatMap { module ->
        val name = (module["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        (module["methods"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { json -> MethodDescriptor.fromJson(name, json) } }
    }
    .filter { it.requiredPermission != null }
    .groupBy { it.requiredPermission!! }
    .map { (id, methods) ->
        val names = methods.map { it.qualifiedName }
        val sensitivity = methods.maxOf { it.sensitivity }
        PermissionItem(id, permissionLabel(id, names), sensitivity.wireName, record.grants[id] ?: defaultGrant(sensitivity), names)
    }
