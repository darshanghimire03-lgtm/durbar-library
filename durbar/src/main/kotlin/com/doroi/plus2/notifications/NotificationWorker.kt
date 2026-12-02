package com.doroi.plus2.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class NotificationWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    companion object {
        const val TYPE_CHAT = "chat"
        const val TYPE_POST = "post"
        const val TYPE_EVENT = "event"

        private const val KEY_TYPE = "worker_type"
        private const val KEY_ID = "worker_id"
        private const val MAX_ATTEMPTS = 3

        fun enqueueChat(context: Context, key: String) {
            if (key.isBlank()) return
            val data = Data.Builder()
                .putString(KEY_TYPE, TYPE_CHAT)
                .putString(KEY_ID, key)
                .build()
            enqueue(context, "notif_chat_$key", data)
        }

        fun enqueueData(context: Context, type: String, id: String, payload: Map<String, String>) {
            if (id.isBlank()) return
            val data = Data.Builder()
                .putAll(payload)
                .putString(KEY_TYPE, type)
                .putString(KEY_ID, id)
                .build()
            enqueue(context, "notif_${type}_$id", data)
        }

        private fun enqueue(context: Context, name: String, data: Data) {
            val request = OneTimeWorkRequestBuilder<NotificationWorker>()
                .setInputData(data)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 20, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, request)
        }
    }

    private fun text(key: String): String = inputData.getString(key).orEmpty()

    override fun doWork(): Result {
        val app = applicationContext
        PostNotificationHelper.createChannels(app)

        val complete = when (text(KEY_TYPE)) {
            TYPE_CHAT -> MessageNotificationHelper.loadAssets(app, text(KEY_ID))

            TYPE_POST -> PostNotificationHelper.showNewPostNotification(
                app,
                text("postId"),
                text("authorName").ifBlank { "Someone" },
                text("authorPhotoUrl"),
                text("text"),
                text("photoCount").toIntOrNull() ?: 0,
                text("photoUrl"),
                loadImages = true,
                quiet = true
            )

            TYPE_EVENT -> PostNotificationHelper.showEventNotification(
                app,
                text("eventId"),
                text("heading").ifBlank { "New event" },
                text("title"),
                text("text"),
                text("photoUrl"),
                loadImages = true,
                quiet = true
            )

            else -> true
        }

        return if (complete || runAttemptCount >= MAX_ATTEMPTS) Result.success() else Result.retry()
    }
}