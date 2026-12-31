package com.damn.aisuper.modal

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Base sealed interface for modal requests presented over the UI.
 * Allows extending with future modal primitives (Alert, Prompt, BottomSheet, etc.).
 */
sealed interface ModalRequest {
    val id: String
}

/**
 * Confirmation modal primitive.
 * Awaitable and non-cancellable: requires the user to explicitly confirm or decline.
 */
data class ConfirmationRequest(
    override val id: String,
    val title: String,
    val message: String,
    val confirmText: String = "OK",
    val cancelText: String = "Cancel",
    val isDestructive: Boolean = false,
    val onResult: (Boolean) -> Unit
) : ModalRequest

/** An answer to a dialog. [byUser] is false when a test tool gave it; such an answer must not be remembered. */
data class ModalAnswer(val confirmed: Boolean, val byUser: Boolean = true)

/**
 * Interface for modal context / host state.
 */
interface ModalHostState {
    val activeModal: StateFlow<ModalRequest?>

    /** Shows a dialog, after those that are already open. Null when it was closed without an answer. */
    suspend fun ask(
        title: String,
        message: String,
        confirmText: String = "OK",
        cancelText: String = "Cancel",
        isDestructive: Boolean = false
    ): ModalAnswer?

    suspend fun showConfirmation(
        title: String,
        message: String,
        confirmText: String = "OK",
        cancelText: String = "Cancel",
        isDestructive: Boolean = false
    ): Boolean = ask(title, message, confirmText, cancelText, isDestructive)?.confirmed == true

    fun respondToActive(confirmed: Boolean, byUser: Boolean = true): Boolean

    /** Answers the dialog with this [id]. False, with nothing changed, when another one or none is open. */
    fun respond(id: String, confirmed: Boolean): Boolean {
        val request = activeModal.value as? ConfirmationRequest
        if (request?.id != id) return false
        request.onResult(confirmed)
        return true
    }

    /** Closes all dialogs without an answer, because the script that waits for them ends. */
    fun dismissAll()
}

/**
 * Default implementation of ModalHostState for managing modal dialogs.
 * Dialogs wait for each other: an applet cannot close a permission question by opening a dialog of its own.
 */
class DefaultModalHostState : ModalHostState {
    private class Open(val request: ConfirmationRequest, val answer: CompletableDeferred<ModalAnswer?>)

    private val queue = MutableStateFlow<List<Open>>(emptyList())
    private val _activeModal = MutableStateFlow<ModalRequest?>(null)
    override val activeModal: StateFlow<ModalRequest?> = _activeModal.asStateFlow()

    override suspend fun ask(
        title: String,
        message: String,
        confirmText: String,
        cancelText: String,
        isDestructive: Boolean
    ): ModalAnswer? {
        val answer = CompletableDeferred<ModalAnswer?>()
        val open = Open(
            ConfirmationRequest(
                id = "modal_confirm_" + (100000..999999).random(),
                title = title,
                message = message,
                confirmText = confirmText,
                cancelText = cancelText,
                isDestructive = isDestructive,
                onResult = { answer.complete(ModalAnswer(it)) }
            ),
            answer
        )
        answer.invokeOnCompletion { change { it - open } }
        change { it + open }
        try {
            return answer.await()
        } finally {
            answer.cancel() // The script may have ended while the dialog was open.
        }
    }

    private fun change(update: (List<Open>) -> List<Open>) {
        queue.update(update)
        do {
            val first = queue.value.firstOrNull()
            _activeModal.value = first?.request
        } while (queue.value.firstOrNull() !== first)
    }

    override fun respondToActive(confirmed: Boolean, byUser: Boolean): Boolean =
        queue.value.firstOrNull()?.answer?.complete(ModalAnswer(confirmed, byUser)) == true

    override fun dismissAll() = queue.value.forEach { it.answer.complete(null) }
}
