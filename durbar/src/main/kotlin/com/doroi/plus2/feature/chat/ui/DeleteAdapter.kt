package com.doroi.plus2.feature.chat.ui

import androidx.appcompat.app.AlertDialog
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase

interface DeleteAdapter {

    val forMeLabel: String get() = "Delete for you"

    fun forMe(message: Message): (() -> Unit)?

    fun forEveryone(message: Message, mine: Boolean): (() -> Unit)?

    fun clearAll() {}
}

private fun withinDeleteWindow(message: Message): Boolean {
    if (message.sentAt <= 0L) return true
    return System.currentTimeMillis() - message.sentAt <= ChatActivity.DELETE_WINDOW_MILLIS
}

class DirectDeleteAdapter(
    private val host: ChatActivity,
    private val store: () -> LocalChatStore?,
    private val chatId: () -> String,
    private val messages: () -> List<Message>
) : DeleteAdapter {

    override fun forMe(message: Message): (() -> Unit)? = {
        store()?.hideMessage(message.id)
        if (host.replyingTo?.id == message.id || host.editing?.id == message.id) host.clearReply()
        host.toast("Deleted for you")
    }

    override fun forEveryone(message: Message, mine: Boolean): (() -> Unit)? {
        if (!mine || !withinDeleteWindow(message)) return null
        return { confirm(message) }
    }

    private fun confirm(message: Message) {
        AlertDialog.Builder(host)
            .setTitle("Delete permanently?")
            .setMessage("This message will be removed for both of you.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> perform(message) }
            .show()
    }

    private fun perform(message: Message) {
        val id = chatId()
        if (id.isBlank()) return
        val current = messages().firstOrNull { it.id == message.id }
        if (current == null) {
            host.toast("Message not found")
            return
        }
        if (!withinDeleteWindow(current)) {
            host.toast("Delete time is over")
            return
        }
        if (host.replyingTo?.id == message.id || host.editing?.id == message.id) host.clearReply()
        store()?.deleteMessage(message.id)
        FirebaseDatabase.getInstance().getReference("chats").child(id).child(message.id)
            .removeValue()
            .addOnFailureListener { host.toast("Failed to delete message") }
    }
}

class GroupDeleteAdapter(
    private val host: ChatActivity,
    private val groupRef: () -> DatabaseReference
) : DeleteAdapter {

    override fun forMe(message: Message): (() -> Unit)? = null

    override fun forEveryone(message: Message, mine: Boolean): (() -> Unit)? {
        if (!mine || !withinDeleteWindow(message)) return null
        return { confirm(message) }
    }

    private fun confirm(message: Message) {
        AlertDialog.Builder(host)
            .setTitle("Delete permanently?")
            .setMessage("This message will be removed for everyone in the group.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                if (!withinDeleteWindow(message)) {
                    host.toast("Delete time is over")
                    return@setPositiveButton
                }
                if (host.replyingTo?.id == message.id || host.editing?.id == message.id) host.clearReply()
                groupRef().child(message.id).removeValue()
                    .addOnFailureListener { host.toast("Failed to delete message") }
            }
            .show()
    }
}

class AiDeleteAdapter(
    private val host: ChatActivity,
    private val messages: MutableList<AiChatStore.Msg>,
    private val isBusy: () -> Boolean,
    private val onClear: () -> Unit,
    private val onChanged: () -> Unit
) : DeleteAdapter {

    override val forMeLabel: String = "Delete"

    override fun forMe(message: Message): (() -> Unit)? = { delete(message.id) }

    override fun forEveryone(message: Message, mine: Boolean): (() -> Unit)? = null

    override fun clearAll() {
        AlertDialog.Builder(host)
            .setTitle("Clear chat?")
            .setMessage("This deletes your conversation with Durbar AI from this device.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> onClear() }
            .show()
    }

    private fun delete(id: String) {
        if (isBusy()) {
            host.toast("Please wait for the reply to finish")
            return
        }
        val index = id.substringAfterLast('_').toIntOrNull() ?: return
        if (index !in messages.indices) return
        messages.removeAt(index)
        onChanged()
        host.toast("Deleted")
    }
}