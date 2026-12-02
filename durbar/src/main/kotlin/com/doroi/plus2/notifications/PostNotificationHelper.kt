package com.doroi.plus2.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.TaskStackBuilder
import com.doroi.plus2.R
import com.doroi.plus2.feature.post.CommentActivity
import com.doroi.plus2.feature.subjects.NotesDetailActivity
import com.doroi.plus2.ui.main.MainActivity

object PostNotificationHelper {

    const val CHANNEL_ID_POSTS = "channel_new_posts"

    private const val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    private const val ACCENT = 0xFF0B3BFF.toInt()

    fun createChannels(context: Context) {
        MessageNotificationHelper.createChannel(context)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val postsChannel = NotificationChannel(
            CHANNEL_ID_POSTS,
            "Updates",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifies you about new posts, notes, events and app updates"
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(postsChannel)
    }

    fun showNewPostNotification(
        context: Context,
        postId: String,
        authorName: String,
        authorPhotoUrl: String?,
        text: String,
        photoCount: Int,
        photoUrl: String?,
        loadImages: Boolean = true,
        quiet: Boolean = false
    ): Boolean {
        val app = context.applicationContext
        val avatarUrl = authorPhotoUrl.orEmpty()
        val bigUrl = photoUrl.orEmpty()

        if (loadImages && quiet && avatarUrl.isBlank() && bigUrl.isBlank()) return true

        val avatar = when {
            avatarUrl.isBlank() -> null
            loadImages -> NotificationAssets.loadAvatar(app, avatarUrl)
            else -> NotificationAssets.cachedAvatar(app, avatarUrl)
        }
        val photo = when {
            bigUrl.isBlank() -> null
            loadImages -> NotificationAssets.loadPhotoBitmap(app, bigUrl)
            else -> NotificationAssets.cachedPhotoBitmap(app, bigUrl)
        }

        val notificationId = ("post_" + postId).hashCode()

        val commentIntent = Intent(app, CommentActivity::class.java).apply {
            putExtra("extra_post_id", postId)
        }
        val tapPendingIntent = TaskStackBuilder.create(app)
            .addNextIntent(Intent(app, MainActivity::class.java))
            .addNextIntent(commentIntent)
            .getPendingIntent(notificationId, PENDING_FLAGS)

        val body = buildString {
            if (text.isNotBlank()) append(text.trim())
            if (photoCount > 0) {
                if (isNotEmpty()) append("\n")
                append(if (photoCount == 1) "📷 1 photo" else "📷 $photoCount photos")
            }
        }.ifBlank { "added a new post" }

        val builder = NotificationCompat.Builder(app, CHANNEL_ID_POSTS)
            .setSmallIcon(R.drawable.ic_stat_post)
            .setColor(ACCENT)
            .setContentTitle("$authorName posted")
            .setContentText(body.lineSequence().first())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(quiet)
            .setContentIntent(tapPendingIntent)

        if (avatar != null) builder.setLargeIcon(avatar)

        if (photo != null) {
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(photo)
                    .bigLargeIcon(null as Bitmap?)
                    .setSummaryText(body)
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, builder.build())

        return (avatarUrl.isBlank() || avatar != null) && (bigUrl.isBlank() || photo != null)
    }

    fun showNewNoteNotification(
        context: Context,
        subjectKey: String,
        noteTitle: String,
        noteId: String,
        unitId: String,
        notePosition: Int
    ) {
        val appContext = context.applicationContext
        val notificationId = ("note_" + subjectKey + unitId + noteId).hashCode()

        val stack = TaskStackBuilder.create(appContext)
            .addNextIntent(Intent(appContext, MainActivity::class.java))

        if (unitId.isNotBlank()) {
            stack.addNextIntent(
                Intent(appContext, NotesDetailActivity::class.java).apply {
                    putExtra("unitId", unitId)
                    putExtra("subjectKey", subjectKey)
                    putExtra("noteId", noteId)
                    putExtra("notePosition", notePosition)
                }
            )
        }
        val tapPendingIntent = stack.getPendingIntent(notificationId, PENDING_FLAGS)

        val subjectLabel = subjectKey.replace("_", " ")
        val text = if (noteTitle.isBlank()) "New notes added" else "New notes added: $noteTitle"

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID_POSTS)
            .setSmallIcon(R.drawable.ic_stat_subject)
            .setColor(ACCENT)
            .setContentTitle(subjectLabel)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(tapPendingIntent)

        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, builder.build())
    }

    fun showEventNotification(
        context: Context,
        eventId: String,
        heading: String,
        title: String,
        text: String,
        photoUrl: String?,
        loadImages: Boolean = true,
        quiet: Boolean = false
    ): Boolean {
        val app = context.applicationContext
        val bigUrl = photoUrl.orEmpty()

        if (loadImages && quiet && bigUrl.isBlank()) return true

        val photo = when {
            bigUrl.isBlank() -> null
            loadImages -> NotificationAssets.loadPhotoBitmap(app, bigUrl)
            else -> NotificationAssets.cachedPhotoBitmap(app, bigUrl)
        }

        val notificationId = ("event_" + eventId).hashCode()

        val tapIntent = Intent(app, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tapPendingIntent = PendingIntent.getActivity(app, notificationId, tapIntent, PENDING_FLAGS)

        val contentText = if (title.isBlank()) text else "$title • $text"

        val builder = NotificationCompat.Builder(app, CHANNEL_ID_POSTS)
            .setSmallIcon(R.drawable.ic_stat_event)
            .setColor(ACCENT)
            .setContentTitle(heading)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(quiet)
            .setContentIntent(tapPendingIntent)

        if (photo != null) {
            builder.setLargeIcon(photo)
            builder.setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(photo)
                    .bigLargeIcon(null as Bitmap?)
                    .setSummaryText(contentText)
            )
        }

        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, builder.build())

        return bigUrl.isBlank() || photo != null
    }

    fun showUpdateNotification(
        context: Context,
        versionName: String,
        versionCode: Long
    ) {
        val appContext = context.applicationContext
        val notificationId = ("update_" + versionCode).hashCode()

        val tapIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val tapPendingIntent = PendingIntent.getActivity(appContext, notificationId, tapIntent, PENDING_FLAGS)

        val text = if (versionName.isBlank()) "Tap to update" else "Version $versionName is ready"

        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID_POSTS)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setColor(ACCENT)
            .setContentTitle("App update available")
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(tapPendingIntent)

        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, builder.build())
    }
}