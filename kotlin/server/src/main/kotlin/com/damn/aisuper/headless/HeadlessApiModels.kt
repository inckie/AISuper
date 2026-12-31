package com.damn.aisuper.headless

import com.damn.aisuper.permissions.Grant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class CreateSessionRequest(
    val manifestPath: String
)

@Serializable
data class CreateSessionResponse(
    val id: String,
    val manifestPath: String,
    val state: HeadlessSessionSnapshot
)

@Serializable
data class ActionRequest(
    val action: String,
    val args: List<JsonElement> = emptyList()
)

@Serializable
data class SetValueRequest(
    val id: String,
    val value: JsonElement
)

@Serializable
data class ModuleCommandRequest(
    val moduleType: String,
    val target: String,
    val command: String,
    val args: List<JsonElement> = emptyList()
)

@Serializable
data class SetPermissionRequest(
    val appletId: String,
    val permission: String,
    val grant: Grant
)

@Serializable
data class ModalResponseRequest(
    val id: String,
    val confirmed: Boolean
)
