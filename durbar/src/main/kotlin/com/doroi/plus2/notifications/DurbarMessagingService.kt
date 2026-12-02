package com.doroi.plus2.notifications

import com.doroi.plus2.core.firebase.FcmTopicManager
import com.doroi.plus2.feature.chat.helpers.ChatPrefs
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.doroi.plus2.feature.update.ApkDownloadService
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class DurbarMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        FcmTopicManager.onNewToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val currentUid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val data = message.data
        val app = applicationContext

        PostNotificationHelper.createChannels(app)

        when (data["type"]) {
            "post" -> {
                val postId = data["postId"].orEmpty()
                if (postId.isBlank()) return
                if (data["authorUid"] == currentUid) return

                val authorName = data["authorName"].orEmpty().ifBlank { "Someone" }
                val authorPhoto = data["authorPhotoUrl"].orEmpty()
                val text = data["text"].orEmpty()
                val count = data["photoCount"]?.toIntOrNull() ?: 0
                val photo = data["photoUrl"].orEmpty()

                PostNotificationHelper.showNewPostNotification(
                    app, postId, authorName, authorPhoto, text, count, photo,
                    loadImages = false, quiet = false
                )
                val complete = PostNotificationHelper.showNewPostNotification(
                    app, postId, authorName, authorPhoto, text, count, photo,
                    loadImages = true, quiet = true
                )
                if (!complete) NotificationWorker.enqueueData(app, NotificationWorker.TYPE_POST, postId, data)
            }

            "message" -> showChat(data, currentUid, false)

            "groupMessage" -> showChat(data, currentUid, true)

            "note" -> {
                val noteId = data["noteId"].orEmpty()
                val subject = data["subject"].orEmpty()
                if (noteId.isBlank() || subject.isBlank()) return

                PostNotificationHelper.showNewNoteNotification(
                    app,
                    data["subjectKey"].orEmpty().ifBlank { subject },
                    data["title"].orEmpty(),
                    noteId,
                    data["unitId"].orEmpty(),
                    data["notePosition"]?.toIntOrNull() ?: 0
                )
            }

            "event" -> {
                val eventType = data["eventType"].orEmpty()
                val allowed = setOf("test", "exam", "school_event", "vacation")
                if (eventType !in allowed) return

                val eventId = data["eventId"].orEmpty()
                if (eventId.isBlank()) return

                val heading = data["heading"].orEmpty().ifBlank { "New event" }
                val title = data["title"].orEmpty()
                val text = data["text"].orEmpty()
                val photo = data["photoUrl"].orEmpty()

                PostNotificationHelper.showEventNotification(
                    app, eventId, heading, title, text, photo,
                    loadImages = false, quiet = false
                )
                val complete = PostNotificationHelper.showEventNotification(
                    app, eventId, heading, title, text, photo,
                    loadImages = true, quiet = true
                )
                if (!complete) NotificationWorker.enqueueData(app, NotificationWorker.TYPE_EVENT, eventId, data)
            }

            "update" -> {
                val versionName = data["versionName"].orEmpty()
                val versionCode = data["versionCode"]?.toLongOrNull() ?: return
                val downloadUrl = data["downloadUrl"].orEmpty()

                if (currentVersionCode() >= versionCode) return

                PostNotificationHelper.showUpdateNotification(app, versionName, versionCode)

                if (downloadUrl.isNotBlank() &&
                    !ApkDownloadService.isDownloadedVersion(app, versionCode) &&
                    !ApkDownloadService.isDownloadInProgress(app)
                ) {
                    try {
                        ApkDownloadService.start(app, downloadUrl, versionName, versionCode)
                    } catch (ignored: Exception) {
                    }
                }
            }
        }
    }

    private fun showChat(data: Map<String, String>, currentUid: String, isGroup: Boolean) {
        val app = applicationContext
        val toUid = data["toUid"].orEmpty()
        if (toUid.isNotBlank() && toUid != currentUid) return

        val senderUid = data["senderUid"].orEmpty()
        val key = if (isGroup) data["groupId"].orEmpty() else senderUid
        val chatId = if (isGroup) key else data["chatId"].orEmpty()

        if (key.isBlank() || chatId.isBlank() || senderUid.isBlank() || senderUid == currentUid) return
        if (ChatActivity.activeOtherUid == key) return

        val text = data["text"].orEmpty()
        val mentionsMe = isGroup && MessageNotificationHelper.isMentioned(app, text)

        if (ChatPrefs.isMuted(app, key) && !mentionsMe) return

        val senderName = data["senderName"].orEmpty().ifBlank { "Someone" }
        val senderPhoto = data["senderPhotoUrl"].orEmpty()
        val sentAt = data["sentAt"]?.toLongOrNull()?.takeIf { it > 0L } ?: System.currentTimeMillis()

        MessageNotificationHelper.show(
            app,
            IncomingMessage(
                chatId = chatId,
                key = key,
                isGroup = isGroup,
                title = if (isGroup) data["groupName"].orEmpty().ifBlank { "Group" } else senderName,
                titlePhotoUrl = if (isGroup) data["groupPhotoUrl"].orEmpty() else senderPhoto,
                messageId = data["messageId"].orEmpty(),
                senderUid = senderUid,
                senderName = senderName,
                senderPhotoUrl = senderPhoto,
                text = text,
                photoCount = data["photoCount"]?.toIntOrNull() ?: 0,
                photoUrl = data["photoUrl"].orEmpty(),
                sentAt = sentAt,
                replyToSenderUid = data["replyToSenderUid"].orEmpty(),
                replyToName = data["replyToName"].orEmpty(),
                replyToText = data["replyToText"].orEmpty(),
                mentionsMe = mentionsMe
            )
        )

        if (!MessageNotificationHelper.loadAssets(app, key)) {
            NotificationWorker.enqueueChat(app, key)
        }
    }

    private fun currentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        } catch (e: Exception) {
            0L
        }
    }
}