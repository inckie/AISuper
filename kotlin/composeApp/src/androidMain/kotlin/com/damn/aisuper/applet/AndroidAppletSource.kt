package com.damn.aisuper.applet

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Stored in pinned shortcuts and home screen widgets, so the names must stay as they are, also when a class moves. */
@Serializable
sealed interface AndroidAppletRef {
    @Serializable
    @SerialName("com.damn.aisuper.applet.AndroidAppletRef.LocalDirectory")
    data class LocalDirectory(
        val path: String,
        val entryPath: String = "applet.json"
    ) : AndroidAppletRef

    @Serializable
    @SerialName("com.damn.aisuper.applet.AndroidAppletRef.LocalZip")
    data class LocalZip(
        val path: String,
        val entryPath: String = "applet.json",
        val rootPrefix: String = ""
    ) : AndroidAppletRef

    @Serializable
    @SerialName("com.damn.aisuper.applet.AndroidAppletRef.SafDirectory")
    data class SafDirectory(
        val treeUri: String,
        val documentId: String,
        val entryPath: String = "applet.json"
    ) : AndroidAppletRef

    @Serializable
    @SerialName("com.damn.aisuper.applet.AndroidAppletRef.SafZip")
    data class SafZip(
        val documentUri: String,
        val entryPath: String = "applet.json",
        val rootPrefix: String = ""
    ) : AndroidAppletRef
}

private val refJson = Json { ignoreUnknownKeys = true }

fun AndroidAppletRef.encodeToJson(): String = refJson.encodeToString(this)

fun decodeAndroidAppletRef(raw: String): AndroidAppletRef =
    refJson.decodeFromString<AndroidAppletRef>(raw)
