package com.doroi.plus2.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.RemoteInput
import com.doroi.plus2.core.firebase.NotifyClient
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase
import java.util.concurrent.atomic.AtomicBoolean

class ChatReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MessageNotificationHelper.ACTION_REPLY) return

        val me = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val chatId = intent.getStringExtra(MessageNotificationHelper.EXTRA_CHAT_ID).orEmpty()
        val targetId = intent.getStringExtra(MessageNotificationHelper.EXTRA_TARGET_ID).orEmpty()
        val isGroup = intent.getBooleanExtra(MessageNotificationHelper.EXTRA_IS_GROUP, false)
        val title = intent.getStringExtra(MessageNotificationHelper.EXTRA_TITLE).orEmpty()
        val titlePhoto = intent.getStringExtra(MessageNotificationHelper.EXTRA_TITLE_PHOTO).orEmpty()
        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(MessageNotificationHelper.KEY_REPLY)
            ?.toString()
            ?.trim()
            .orEmpty()

        if (chatId.isBlank() || targetId.isBlank() || reply.isEmpty()) return

        val appContext = context.applicationContext
        val pending = goAsync()
        val finished = AtomicBoolean(false)
        fun finish() {
            if (finished.compareAndSet(false, true)) pending.finish()
        }

        val now = System.currentTimeMillis()
        val root = FirebaseDatabase.getInstance()
            .getReference(if (isGroup) "groupChats" else "chats")
            .child(chatId)
        val ref = root.push()
        val messageId = ref.key.orEmpty()

        val data: HashMap<String, Any> = if (isGroup) {
            hashMapOf(
                "messageId" to messageId,
                "senderId" to me,
                "text" to reply,
                "img" to emptyList<String>(),
                "replyTo" to "",
                "isSeen" to hashMapOf<String, Any>(me to true),
                "sentAt" to now,
                "createdAt" to now
            )
        } else {
            hashMapOf(
                "senderId" to me,
                "text" to reply,
                "img" to emptyList<String>(),
                "imgUrl" to "",
                "isSeen" to false,
                "isDelivered" to false,
                "sentAt" to now
            )
        }

        ref.setValue(data).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                if (isGroup) {
                    NotifyClient.notifyGroupMessage(chatId, messageId)
                } else {
                    NotifyClient.notifyMessage(chatId, messageId)
                }
            }
            Thread {
                MessageNotificationHelper.addReply(
                    appContext,
                    chatId,
                    targetId,
                    isGroup,
                    title,
                    titlePhoto,
                    reply,
                    task.isSuccessful
                )
                MessageNotificationHelper.loadAssets(appContext, targetId)
                finish()
            }.start()
        }

        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 9000)
    }
}