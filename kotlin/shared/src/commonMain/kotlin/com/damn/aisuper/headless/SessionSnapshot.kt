package com.damn.aisuper.headless

import com.damn.aisuper.layout.LayoutRoot
import com.damn.aisuper.layout.StyleSheet
import com.damn.aisuper.modal.ConfirmationRequest
import com.damn.aisuper.modal.ModalRequest
import com.damn.aisuper.runtime.Applet
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * What a client outside this process draws. The Kotlin server and the C++ bridge send it.
 * The web client's copy is `HeadlessSessionSnapshot` in packages/applet-web-runtime/src/types.ts;
 * packages/applet-web-runtime/tests/session-message.json is checked against both.
 */
@Serializable
data class HeadlessSessionSnapshot(
    val sessionId: String,
    val reason: String,
    val featureId: String = "",
    val values: Map<String, JsonElement> = emptyMap(),
    val layout: LayoutRoot? = null,
    val styleSheet: StyleSheet? = null,
    val framework: String = "Rikka",
    /** The dialog that waits for an answer; null means that there is none. */
    val modal: ConfirmationModal? = null
)

@Serializable
data class ConfirmationModal(
    val id: String,
    val title: String,
    val message: String,
    // No defaults: the server leaves out default values, and each client has its own words for missing labels.
    val confirmText: String,
    val cancelText: String,
    val isDestructive: Boolean = false
)

fun Applet.sessionSnapshot(sessionId: String, reason: String): HeadlessSessionSnapshot {
    val feature = currentFeature.value
    return HeadlessSessionSnapshot(
        sessionId = sessionId,
        reason = reason,
        featureId = feature?.id ?: "",
        values = feature?.values?.value ?: emptyMap(),
        layout = feature?.layoutRoot?.value,
        styleSheet = currentStyleSheet.value,
        framework = currentFramework.value,
        modal = modalHost.activeModal.value?.toMessage()
    )
}

/** A snapshot now and after every change that a client can see. */
@OptIn(ExperimentalCoroutinesApi::class)
fun Applet.sessionSnapshots(sessionId: String): Flow<HeadlessSessionSnapshot> = combine(
    currentFeature.flatMapLatest { feature ->
        if (feature == null) flowOf(Unit) else combine(feature.values, feature.layoutRoot) { _, _ -> }
    },
    currentStyleSheet,
    currentFramework,
    modalHost.activeModal
) { _, _, _, _ -> sessionSnapshot(sessionId, "update") }

private fun ModalRequest.toMessage(): ConfirmationModal = when (this) {
    is ConfirmationRequest -> ConfirmationModal(id, title, message, confirmText, cancelText, isDestructive)
}
