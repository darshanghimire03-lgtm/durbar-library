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
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.TaskStackBuilder
import androidx.core.graphics.drawable.IconCompat
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.doroi.plus2.ui.main.MainActivity
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

data class IncomingMessage(
    val chatId: String,
    val key: String,
    val isGroup: Boolean,
    val title: String,
    val titlePhotoUrl: String,
    val messageId: String,
    val senderUid: String,
    val senderName: String,
    val senderPhotoUrl: String,
    val text: String,
    val photoCount: Int,
    val photoUrl: String,
    val sentAt: Long,
    val replyToSenderUid: String,
    val replyToName: String,
    val replyToText: String,
    val isAi: Boolean = false,
    val mentionsMe: Boolean = false
)

object MessageNotificationHelper {

    const val CHANNEL_ID_MESSAGES = "channel_messages"
    const val ACTION_REPLY = "com.doroi.plus2.action.CHAT_REPLY"
    const val KEY_REPLY = "key_chat_reply"
    const val EXTRA_CHAT_ID = "extra_chat_id"
    const val EXTRA_TARGET_ID = "extra_target_id"
    const val EXTRA_IS_GROUP = "extra_is_group"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_TITLE_PHOTO = "extra_title_photo"

    private const val PREFS = "durbar_notif_state"
    private const val MAX_LINES = 8
    private const val ACCENT = 0xFF0B3BFF.toInt()

    private class Line(
        val messageId: String,
        val text: String,
        val time: Long,
        val mine: Boolean,
        val senderUid: String,
        val senderName: String,
        val senderPhoto: String,
        val photoUrl: String
    )

    private class Convo(
        val chatId: String,
        val key: String,
        val isGroup: Boolean,
        val isAi: Boolean,
        var title: String,
        var titlePhoto: String
    ) {
        val lines = ArrayList<Line>()
    }

    private val convos = HashMap<String, Convo>()

    @Volatile
    private var myPhoto = ""

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID_MESSAGES,
            "Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifies you about new chat, group and AI messages"
            enableVibration(true)
            setShowBadge(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun isMentioned(context: Context, text: String): Boolean {
        if (text.indexOf('@') < 0) return false
        val name = myDisplayName(context)
        if (name.isBlank()) return false

        val token = "@$name"
        var from = text.indexOf(token, 0, true)
        while (from >= 0) {
            val end = from + token.length
            val startOk = from == 0 || !text[from - 1].isLetterOrDigit()
            val endOk = end >= text.length || !text[end].isLetterOrDigit()
            if (startOk && endOk) return true
            from = text.indexOf(token, end, true)
        }
        return false
    }

    @Synchronized
    fun show(context: Context, message: IncomingMessage) {
        val app = context.applicationContext
        val convo = convoFor(app, message.key) ?: Convo(
            message.chatId,
            message.key,
            message.isGroup,
            message.isAi,
            message.title,
            message.titlePhotoUrl
        ).also { convos[message.key] = it }

        if (message.title.isNotBlank()) convo.title = message.title
        if (message.titlePhotoUrl.isNotBlank()) convo.titlePhoto = message.titlePhotoUrl
        if (message.messageId.isNotBlank() && convo.lines.any { it.messageId == message.messageId }) return

        convo.lines.add(
            Line(
                messageId = message.messageId,
                text = lineText(message, myUid()),
                time = message.sentAt,
                mine = false,
                senderUid = message.senderUid,
                senderName = message.senderName.ifBlank { "Someone" },
                senderPhoto = message.senderPhotoUrl,
                photoUrl = message.photoUrl
            )
        )
        convo.lines.sortBy { it.time }
        while (convo.lines.size > MAX_LINES) convo.lines.removeAt(0)

        save(app, convo)
        render(app, message.key, false)
    }

    @Synchronized
    fun addReply(
        context: Context,
        chatId: String,
        key: String,
        isGroup: Boolean,
        title: String,
        titlePhoto: String,
        reply: String,
        sent: Boolean
    ) {
        val app = context.applicationContext
        val convo = convoFor(app, key)
            ?: Convo(chatId, key, isGroup, false, title, titlePhoto).also { convos[key] = it }

        if (sent) {
            convo.lines.add(
                Line("", reply, System.currentTimeMillis(), true, myUid(), "You", "", "")
            )
            while (convo.lines.size > MAX_LINES) convo.lines.removeAt(0)
            save(app, convo)
        }
        render(app, key, true)
    }

    @Synchronized
    fun clear(context: Context, key: String) {
        val app = context.applicationContext
        convos.remove(key)
        prefs(app).edit().remove("convo_$key").apply()
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(notificationId(key))
    }

    fun loadAssets(context: Context, key: String): Boolean {
        val app = context.applicationContext
        val circles = LinkedHashSet<String>()
        val photos = LinkedHashSet<String>()
        var hasMine = false

        synchronized(this) {
            val convo = convoFor(app, key) ?: return true
            if (convo.titlePhoto.isNotBlank()) circles.add(convo.titlePhoto)
            if (convo.isGroup && convo.titlePhoto.isBlank()) circles.add(NotificationAssets.DEFAULT_GROUP)
            convo.lines.forEach { line ->
                if (line.mine) {
                    hasMine = true
                } else if (line.senderPhoto.isNotBlank()) {
                    circles.add(line.senderPhoto)
                }
                if (line.photoUrl.isNotBlank()) photos.add(line.photoUrl)
            }
        }

        val myUid = myUid()
        if (hasMine && myUid.isNotBlank()) {
            val url = myPhotoUrl(app, myUid)
            if (url.isNotBlank()) {
                myPhoto = url
                circles.add(url)
            }
        }

        var changed = false
        var missing = false

        circles.forEach { url ->
            if (NotificationAssets.cachedAvatar(app, url) == null) {
                if (NotificationAssets.loadAvatar(app, url) != null) changed = true else missing = true
            }
        }
        photos.forEach { url ->
            if (NotificationAssets.cachedPhotoUri(app, url) == null) {
                if (NotificationAssets.loadPhoto(app, url) != null) changed = true else missing = true
            }
        }

        if (changed) {
            synchronized(this) { render(app, key, true) }
        }
        return !missing
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun notificationId(key: String): Int = ("chat_" + key).hashCode()

    private fun myUid(): String = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

    private fun convoFor(context: Context, key: String): Convo? {
        convos[key]?.let { return it }
        val loaded = load(context, key) ?: return null
        convos[key] = loaded
        return loaded
    }

    private fun save(context: Context, convo: Convo) {
        val lines = JSONArray()
        convo.lines.forEach {
            lines.put(
                JSONObject()
                    .put("id", it.messageId)
                    .put("text", it.text)
                    .put("time", it.time)
                    .put("mine", it.mine)
                    .put("uid", it.senderUid)
                    .put("name", it.senderName)
                    .put("photo", it.senderPhoto)
                    .put("photoUrl", it.photoUrl)
            )
        }
        val json = JSONObject()
            .put("chatId", convo.chatId)
            .put("isGroup", convo.isGroup)
            .put("isAi", convo.isAi)
            .put("title", convo.title)
            .put("titlePhoto", convo.titlePhoto)
            .put("lines", lines)
        prefs(context).edit().putString("convo_" + convo.key, json.toString()).apply()
    }

    private fun load(context: Context, key: String): Convo? {
        val raw = prefs(context).getString("convo_$key", null) ?: return null
        return try {
            val json = JSONObject(raw)
            val convo = Convo(
                json.optString("chatId"),
                key,
                json.optBoolean("isGroup"),
                json.optBoolean("isAi"),
                json.optString("title"),
                json.optString("titlePhoto")
            )
            val array = json.optJSONArray("lines") ?: JSONArray()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                convo.lines.add(
                    Line(
                        o.optString("id"),
                        o.optString("text"),
                        o.optLong("time"),
                        o.optBoolean("mine"),
                        o.optString("uid"),
                        o.optString("name"),
                        o.optString("photo"),
                        o.optString("photoUrl")
                    )
                )
            }
            convo
        } catch (e: Exception) {
            null
        }
    }

    private fun lineText(message: IncomingMessage, myUid: String): String {
        val sb = StringBuilder()
        if (message.replyToSenderUid.isNotBlank() || message.replyToName.isNotBlank()) {
            val who = if (message.replyToSenderUid == myUid) "you" else message.replyToName.ifBlank { "someone" }
            sb.append("↩ replied to ").append(who)
            if (message.replyToText.isNotBlank()) {
                sb.append(": “").append(message.replyToText).append("”")
            }
            sb.append("\n")
        }
        if (message.photoCount > 0) {
            sb.append(if (message.photoCount == 1) "📷 Photo" else "📷 ${message.photoCount} photos")
            if (message.text.isNotBlank()) sb.append("  ")
        }
        if (message.mentionsMe) sb.append("mentioned you: ")
        sb.append(message.text)
        return sb.toString().trim().ifBlank { "New message" }
    }

    private fun myDisplayName(context: Context): String {
        val uid = myUid()
        if (uid.isBlank()) return ""
        val cached = try {
            LocalChatStore.get(context, uid).userNow(uid)?.fullName.orEmpty().trim()
        } catch (e: Exception) {
            ""
        }
        if (cached.isNotBlank()) return cached
        return try {
            val snapshot = Tasks.await(FirebaseUtils.userDoc(uid).get(), 6, TimeUnit.SECONDS)
            snapshot.toObject(User::class.java)?.fullName.orEmpty().trim()
        } catch (e: Exception) {
            ""
        }
    }

    private fun myPhotoUrl(context: Context, myUid: String): String {
        if (myPhoto.isNotBlank()) return myPhoto
        val cached = try {
            LocalChatStore.get(context, myUid).userNow(myUid)?.profileImageUrl.orEmpty()
        } catch (e: Exception) {
            ""
        }
        if (cached.isNotBlank()) return cached
        return try {
            val snapshot = Tasks.await(FirebaseUtils.userDoc(myUid).get(), 6, TimeUnit.SECONDS)
            snapshot.toObject(User::class.java)?.profileImageUrl.orEmpty()
        } catch (e: Exception) {
            ""
        }
    }

    private fun render(context: Context, key: String, quiet: Boolean) {
        val convo = convos[key] ?: return
        if (convo.lines.isEmpty()) return

        val id = notificationId(key)
        val myUid = myUid()

        val myAvatar = NotificationAssets.cachedAvatar(context, myPhoto)
        val meBuilder = Person.Builder().setName("You").setKey(myUid.ifBlank { "me" })
        meBuilder.setIcon(
            if (myAvatar != null) {
                IconCompat.createWithBitmap(myAvatar)
            } else {
                IconCompat.createWithResource(context, R.drawable.ic_default_profile)
            }
        )
        val me = meBuilder.build()

        val people = HashMap<String, Person>()
        fun personFor(line: Line): Person {
            if (line.mine) return me
            return people.getOrPut(line.senderUid) {
                val avatar = NotificationAssets.cachedAvatar(context, line.senderPhoto)
                val builder = Person.Builder().setName(line.senderName).setKey(line.senderUid)
                builder.setIcon(
                    if (avatar != null) {
                        IconCompat.createWithBitmap(avatar)
                    } else {
                        IconCompat.createWithResource(context, R.drawable.ic_default_profile)
                    }
                )
                builder.build()
            }
        }

        val style = NotificationCompat.MessagingStyle(me)
        style.isGroupConversation = convo.isGroup
        if (convo.isGroup) style.conversationTitle = convo.title.ifBlank { "Group" }

        convo.lines.forEach { line ->
            val message = NotificationCompat.MessagingStyle.Message(line.text, line.time, personFor(line))
            val uri = NotificationAssets.cachedPhotoUri(context, line.photoUrl)
            if (uri != null) message.setData("image/jpeg", uri)
            style.addMessage(message)
        }

        val target = when {
            convo.isAi -> ChatActivity.aiIntent(context)
            convo.isGroup -> ChatActivity.groupIntent(context, convo.key)
            else -> ChatActivity.intent(context, convo.key)
        }
        val tapPending = TaskStackBuilder.create(context)
            .addNextIntent(Intent(context, MainActivity::class.java))
            .addNextIntent(target)
            .getPendingIntent(id, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val largeIcon: Bitmap? = when {
            convo.isGroup -> NotificationAssets.cachedAvatar(context, convo.titlePhoto)
                ?: NotificationAssets.cachedAvatar(context, NotificationAssets.DEFAULT_GROUP)
            else -> NotificationAssets.cachedAvatar(context, convo.titlePhoto)
        }

        val last = convo.lines.last()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_durbar)
            .setColor(ACCENT)
            .setContentTitle(convo.title.ifBlank { "New message" })
            .setContentText(if (convo.isGroup && !last.mine) last.senderName + ": " + last.text else last.text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(last.time)
            .setShowWhen(true)
            .setOnlyAlertOnce(quiet)
            .setContentIntent(tapPending)

        if (largeIcon != null) builder.setLargeIcon(largeIcon)

        if (!convo.isAi) {
            val replyIntent = Intent(context, ChatReplyReceiver::class.java).apply {
                action = ACTION_REPLY
                putExtra(EXTRA_CHAT_ID, convo.chatId)
                putExtra(EXTRA_TARGET_ID, convo.key)
                putExtra(EXTRA_IS_GROUP, convo.isGroup)
                putExtra(EXTRA_TITLE, convo.title)
                putExtra(EXTRA_TITLE_PHOTO, convo.titlePhoto)
            }
            val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val replyPending = PendingIntent.getBroadcast(
                context,
                id,
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
            )
            val remoteInput = RemoteInput.Builder(KEY_REPLY).setLabel("Reply").build()
            val replyAction = NotificationCompat.Action.Builder(R.drawable.ic_reply, "Reply", replyPending)
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(true)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .build()
            builder.addAction(replyAction)
        }

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(id, builder.build())
    }
}