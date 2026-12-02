package com.doroi.plus2.feature.chat.api

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.doroi.plus2.feature.chat.helpers.SourceParser
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.doroi.plus2.notifications.IncomingMessage
import com.doroi.plus2.notifications.MessageNotificationHelper
import com.doroi.plus2.notifications.NotificationAssets
import com.doroi.plus2.notifications.PostNotificationHelper
import kotlinx.coroutines.CancellationException

class AiReplyWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val KEY_UID = "uid"

        fun uniqueName(uid: String): String = "ai_reply_$uid"

        fun enqueue(context: Context, uid: String) {
            val request = OneTimeWorkRequestBuilder<AiReplyWorker>()
                .setInputData(workDataOf(KEY_UID to uid))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(uniqueName(uid), ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context, uid: String) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(uid))
        }
    }

    override suspend fun doWork(): Result {
        val app = applicationContext
        val uid = inputData.getString(KEY_UID).orEmpty()
        if (uid.isBlank()) return Result.success()

        val inflight = AiChatStore.inflight(app, uid) ?: return Result.success()
        val history = AiChatStore.load(app, uid).filter { it.at < inflight.at }
        val profile = if (inflight.fullName.isBlank()) {
            null
        } else {
            AiProfile(inflight.fullName, inflight.role, inflight.classLevel, inflight.section)
        }

        var done: AiEvent.Done? = null
        var failure: String? = null
        val buffer = StringBuilder()

        try {
            AiClient.stream(inflight.text, history, profile, inflight.images).collect { event ->
                when (event) {
                    is AiEvent.Delta -> buffer.append(event.text)
                    is AiEvent.Reset -> buffer.setLength(0)
                    is AiEvent.Done -> done = event
                    is AiEvent.Failure -> failure = event.message
                    is AiEvent.Status -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message
        }

        val replyText = done?.text?.takeIf { it.isNotBlank() }
            ?: buffer.toString().trim().takeIf { it.isNotBlank() }
        val replyImage = done?.image.orEmpty()

        val reply = if (replyText != null || replyImage.isNotBlank()) {
            AiChatStore.Msg(
                replyText.orEmpty(),
                false,
                if (replyImage.isBlank()) emptyList() else listOf(replyImage)
            )
        } else {
            AiChatStore.Msg(
                failure?.takeIf { it.isNotBlank() } ?: "I couldn't get a reply. Please try again.",
                false
            )
        }

        AiChatStore.append(app, uid, reply)
        AiChatStore.clearInflight(app, uid)

        if (ChatActivity.activeOtherUid != AiChatStore.UID) {
            PostNotificationHelper.createChannels(app)
            val preview = preview(reply.text).ifBlank { if (reply.images.isEmpty()) "New reply" else "" }
            MessageNotificationHelper.show(
                app,
                IncomingMessage(
                    chatId = AiChatStore.UID,
                    key = AiChatStore.UID,
                    isGroup = false,
                    title = "Durbar AI",
                    titlePhotoUrl = NotificationAssets.AI_AVATAR,
                    messageId = "ai_${reply.at}",
                    senderUid = AiChatStore.UID,
                    senderName = "Durbar AI",
                    senderPhotoUrl = NotificationAssets.AI_AVATAR,
                    text = preview,
                    photoCount = reply.images.size,
                    photoUrl = reply.imgUrl,
                    sentAt = reply.at,
                    replyToSenderUid = "",
                    replyToName = "",
                    replyToText = "",
                    isAi = true
                )
            )
            MessageNotificationHelper.loadAssets(app, AiChatStore.UID)
        }

        return Result.success()
    }

    private fun preview(text: String): String {
        val body = SourceParser.split(SourceParser.clean(text)).first
        val plain = body
            .replace(Regex("[*_`#>]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (plain.length > 240) plain.substring(0, 237) + "..." else plain
    }
}