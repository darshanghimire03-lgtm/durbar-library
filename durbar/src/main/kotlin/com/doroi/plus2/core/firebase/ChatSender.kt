package com.doroi.plus2.core.firebase

import android.content.Context
import android.widget.Toast
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.ChatSync
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.FieldValue

object ChatSender {

    fun sendGroupTexts(
        app: Context,
        sender: String,
        group: Group,
        texts: List<String>
    ) {
        val ref = FirebaseDatabase.getInstance().getReference("groupChats").child(group.groupId)
        val name = group.name.ifBlank { "group" }
        val base = System.currentTimeMillis()

        texts.forEachIndexed { index, text ->
            val child = ref.push()
            val messageId = child.key.orEmpty()
            val at = base + index

            val data = hashMapOf<String, Any>(
                "messageId" to messageId,
                "senderId" to sender,
                "text" to text,
                "img" to emptyList<String>(),
                "replyTo" to "",
                "isSeen" to hashMapOf<String, Any>(sender to true),
                "sentAt" to at,
                "createdAt" to at
            )

            child.setValue(data)
                .addOnSuccessListener {
                    NotifyClient.notifyGroupMessage(group.groupId, messageId)
                }
                .addOnFailureListener {
                    Toast.makeText(app, "Failed to send to $name", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun sendTexts(
        app: Context,
        sender: String,
        other: User,
        myChats: Set<String>,
        texts: List<String>
    ) {
        val shared = myChats.intersect(other.chats.toSet()).sorted().firstOrNull()
        val isNew = shared == null
        val id = shared ?: FirebaseUtils.newId()
        val chat = FirebaseDatabase.getInstance().getReference("chats").child(id)
        val name = other.fullName.ifBlank { "user" }

        var chatReady = !isNew
        val written = ArrayList<String>()
        val refs = ArrayList<DatabaseReference>()

        fun flush() {
            if (!chatReady) return
            written.forEach { NotifyClient.notifyMessage(id, it) }
            written.clear()
        }

        if (isNew) {
            ChatSync.watch(app, id)
            val batch = FirebaseUtils.db().batch()
            batch.update(FirebaseUtils.userDoc(sender), "chats", FieldValue.arrayUnion(id))
            batch.update(FirebaseUtils.userDoc(other.uid), "chats", FieldValue.arrayUnion(id))
            batch.commit()
                .addOnSuccessListener {
                    chatReady = true
                    flush()
                }
                .addOnFailureListener {
                    refs.forEach { it.removeValue() }
                    ChatSync.drop(id)
                    Toast.makeText(app, "Failed to send to $name", Toast.LENGTH_SHORT).show()
                }
        }

        val base = System.currentTimeMillis()
        texts.forEachIndexed { index, text ->
            val ref = chat.push()
            val messageId = ref.key.orEmpty()
            refs.add(ref)

            val data = hashMapOf<String, Any>(
                "senderId" to sender,
                "text" to text,
                "imgUrl" to "",
                "isSeen" to false,
                "isDelivered" to false,
                "sentAt" to base + index
            )

            ref.setValue(data)
                .addOnSuccessListener {
                    written.add(messageId)
                    flush()
                }
                .addOnFailureListener {
                    Toast.makeText(app, "Failed to send to $name", Toast.LENGTH_SHORT).show()
                }
        }
    }
}