package com.damn.aisuper.storage

import com.damn.aisuper.util.currentTimeMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** The file cannot be restored. The message is shown to the user. */
class AppletDataException(message: String) : Exception(message)

/**
 * Backup and restore of the persistent data of one applet as a file.
 *
 * @wk-id internals/applet-data-backup
 * @wk-tags kotlin, storage, backup, persistence
 * @wk-categories architecture
 *
 * The file has the `applet-data` format of the FluentOS data export, so either app reads the files of the other.
 * A FluentOS file can hold several applets: only the entries of the asked one are used. A restore writes only into
 * the storage of that applet, whatever the file contains. See [[state-management-and-persistence]].
 */
class AppletDataBackup(private val storage: StateStorage = PersistentStateStorage()) {

    /** Checked data of one applet, ready for [restore]. */
    class Data internal constructor(val createdAt: Long, internal val values: Map<Pair<StorageScope, String>, String>) {
        val size: Int get() = values.size
    }

    suspend fun count(appletId: String): Int = keys(appletId).size

    suspend fun export(appletId: String, appletName: String): String {
        val now = currentTimeMillis()
        val entries = keys(appletId).mapNotNull { (scope, path) ->
            val value = storage.getString(scope, path) ?: return@mapNotNull null
            entry(appletId, appletName, scope, path.removePrefix("$appletId/"), value, now)
        }
        return json.encodeToString(DataFile(FORMAT, VERSION, now, "aisuper", entries))
    }

    /** @throws AppletDataException when [text] is not a complete data file with data of [appletId]. */
    fun read(text: String, appletId: String): Data {
        val root = runCatching { json.parseToJsonElement(text.removePrefix("\uFEFF")) }.getOrNull() as? JsonObject
            ?: throw AppletDataException("The file is damaged or is not a data backup.")
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT) {
            throw AppletDataException("This is not a data backup.")
        }
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: 0
        if (version > VERSION) throw AppletDataException("The file was made by a newer version. Update this app first.")
        val file = runCatching { json.decodeFromJsonElement(DataFile.serializer(), root) }.getOrNull()
        if (file == null || version < 1) throw AppletDataException("The file is damaged.")

        val own = file.entries.filter { it.appletId == appletId }
        if (own.isEmpty()) throw AppletDataException("The file has no data of this applet ($appletId).")
        val values = own.associate { entry ->
            val scope = StorageScope.fromKey(entry.scope) ?: throw AppletDataException("The file is damaged.")
            (scope to "$appletId/${entry.path(scope)}") to entry.value
        }
        if (values.size != own.size) throw AppletDataException("The file is damaged.")
        return Data(file.createdAt, values)
    }

    /** Makes the saved data of [appletId] exactly what [data], which was read for the same applet, contains. */
    suspend fun restore(appletId: String, data: Data) {
        // Deletes last: if the app is killed in between, there is too much data, not too little.
        data.values.forEach { (key, value) -> storage.putString(key.first, key.second, value) }
        (keys(appletId) - data.values.keys).forEach { (scope, path) -> storage.delete(scope, path) }
    }

    private suspend fun keys(appletId: String): List<Pair<StorageScope, String>> =
        StorageScope.entries.flatMap { scope ->
            storage.keys(scope).filter { it.startsWith("$appletId/") }.map { scope to it }
        }

    @Serializable
    private class DataFile(
        val format: String,
        val version: Int,
        val createdAt: Long,
        val source: String,
        val entries: List<Entry>
    )

    @Serializable
    private class Entry(
        val appletId: String,
        val appletName: String,
        val scope: String,
        val scopeId: String,
        val featureId: String = "",
        val moduleId: String? = null,
        val key: String,
        val value: String,
        val updatedAt: Long = 0
    ) {
        /** The storage key without the id of the applet, see [StorageScope]. */
        fun path(scope: StorageScope): String = when (scope) {
            StorageScope.Applet -> key
            StorageScope.Feature, StorageScope.ModuleGlobal, StorageScope.Pod -> "$scopeId/$key"
            StorageScope.Module -> "$featureId/$scopeId/$key"
        }
    }

    /** The reverse of [Entry.path]. */
    private fun entry(appletId: String, name: String, scope: StorageScope, path: String, value: String, now: Long): Entry {
        val idCount = when (scope) {
            StorageScope.Applet -> 0
            StorageScope.Feature, StorageScope.ModuleGlobal, StorageScope.Pod -> 1
            StorageScope.Module -> 2
        }
        val parts = path.split("/", limit = idCount + 1)
        val scopeId = if (idCount == 0) appletId else parts[idCount - 1]
        return Entry(
            appletId = appletId,
            appletName = name,
            scope = scope.key,
            scopeId = scopeId,
            featureId = if (scope == StorageScope.Feature || scope == StorageScope.Module) parts[0] else "",
            moduleId = scopeId.takeIf { scope != StorageScope.Applet && scope != StorageScope.Feature },
            key = parts.last(),
            value = value,
            updatedAt = now
        )
    }

    private companion object {
        const val FORMAT = "applet-data"
        const val VERSION = 1

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
