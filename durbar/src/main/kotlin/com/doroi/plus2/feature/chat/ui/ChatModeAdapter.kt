package com.doroi.plus2.feature.chat.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.ChatSync
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.adapter.MessageAdapter
import com.doroi.plus2.feature.chat.adapter.MessageRow
import com.doroi.plus2.feature.chat.helpers.ChatDates
import com.doroi.plus2.feature.chat.helpers.MessageBottomSheet
import com.doroi.plus2.notifications.MessageNotificationHelper
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration

class ChatModeAdapter(host: ChatActivity) : ModeAdapter(host) {

    private companion object {
        const val EXPIRY_TICK_MILLIS = 60_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val onStoreChanged: () -> Unit = { loadLocal() }
    private val expiryTick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, EXPIRY_TICK_MILLIS)
        }
    }

    private var messageAdapter: MessageAdapter? = null
    private var store: LocalChatStore? = null
    private var rawMessages: List<Message> = emptyList()
    private var otherPhone = ""
    private var otherPhoto = ""
    private var chatId = ""
    private var myChats: List<String> = emptyList()
    private var otherChats: List<String> = emptyList()
    private var otherFromServer = false
    private var lastCount = -1
    private val marking = HashSet<String>()
    private var myReg: ListenerRegistration? = null
    private var otherReg: ListenerRegistration? = null

    override val delete: DeleteAdapter =
        DirectDeleteAdapter(host, { store }, { chatId }, { rawMessages })

    override fun renderOutgoing() = render()

    override fun setup() {
        host.btnCall.visibility = View.VISIBLE
        host.btnCall.setOnClickListener { callOther() }

        val adapter = MessageAdapter(
            onLongClick = { row -> showActions(row) },
            onCancel = { row -> cancelOutgoing(row.message.id) },
            onAvatarClick = { onHeaderClick() }
        )
        messageAdapter = adapter
        host.rvMessages.adapter = adapter

        host.attachSwipe(
            onReply = { position ->
                adapter.currentList.getOrNull(position)?.let { startReply(it) }
            },
            onForward = { position ->
                adapter.currentList.getOrNull(position)?.let { row ->
                    if (row.header == null) forward(row.message)
                }
            }
        )

        val localStore = LocalChatStore.get(host, me)
        store = localStore
        localStore.addListener(onStoreChanged)
        ChatSync.start(host)

        seedFromLocal()
        listenUsers()
    }

    override fun onResume() {
        ChatActivity.activeOtherUid = targetId
        MessageNotificationHelper.clear(host, targetId)
        markIncomingSeen()
        handler.removeCallbacks(expiryTick)
        handler.postDelayed(expiryTick, EXPIRY_TICK_MILLIS)
    }

    override fun onPause() {
        if (ChatActivity.activeOtherUid == targetId) ChatActivity.activeOtherUid = ""
        handler.removeCallbacks(expiryTick)
    }

    override fun onDestroy() {
        handler.removeCallbacks(expiryTick)
        myReg?.remove()
        otherReg?.remove()
        myReg = null
        otherReg = null
        store?.removeListener(onStoreChanged)
    }

    override fun onHeaderClick() {
        host.launchDetail(DetailActivity.directIntent(host, targetId, chatId))
    }

    override fun send() {
        val edit = host.editing
        if (edit != null) {
            applyEdit(edit)
            return
        }

        val text = host.etMessage.text.toString().trim()
        val uris = host.pendingUris
        if (text.isEmpty() && uris.isEmpty()) return

        val replyId = host.replyingTo?.id.orEmpty()
        val messageId = newMessageId()
        val sentAt = System.currentTimeMillis()

        host.etMessage.setText("")
        host.clearPending()
        host.clearReply()

        if (uris.isEmpty()) {
            push(messageId, text, emptyList(), sentAt, replyId, null)
            return
        }

        val entry = Outgoing(
            Message(
                id = messageId,
                senderId = me,
                text = text,
                img = uris.map { it.toString() },
                sentAt = sentAt,
                replyTo = replyId,
                uploading = true
            )
        )
        outgoing.add(entry)
        render()

        uploadAll(
            uris = uris,
            entry = entry,
            onFail = { error ->
                dropOutgoing(entry)
                host.toast("Upload failed: $error", true)
            },
            onDone = { urls ->
                entry.message = entry.message.copy(uploading = false)
                render()
                push(messageId, text, urls, sentAt, replyId, entry)
            }
        )
    }

    override fun menuItems(): List<Pair<String, () -> Unit>> = listOf(
        "View profile" to { onHeaderClick() },
        "Call" to { callOther() },
        "Copy number" to { copyNumber() },
        closeItem()
    )

    private fun chatRef(id: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("chats").child(id)

    private fun startReply(row: MessageRow) {
        if (row.header != null || row.message.uploading) return
        host.startReply(
            row.message,
            if (row.mine) "You" else host.tvName.text.toString().ifBlank { "User" }
        )
    }

    private fun showActions(row: MessageRow) {
        if (row.header != null || row.message.uploading) return
        val message = row.message
        val hasText = message.text.isNotBlank()
        val hasImage = message.hasImage
        val editable = row.mine && hasText &&
            System.currentTimeMillis() - message.sentAt <= ChatActivity.EDIT_WINDOW_MILLIS
        val who = if (row.mine) "You" else host.tvName.text.toString().ifBlank { "User" }

        val forwardAction: (() -> Unit)? =
            if (hasText || hasImage) ({ forward(message) }) else null
        val copyAction: (() -> Unit)? =
            if (hasText) ({ host.copyText(message.text) }) else null
        val editAction: (() -> Unit)? =
            if (editable) ({ host.beginEdit(message) }) else null

        MessageBottomSheet.show(
            fragmentManager = host.supportFragmentManager,
            who = who,
            text = message.text,
            imgUrl = message.imgUrl,
            sentAt = message.sentAt,
            photoCount = message.img.size,
            actions = MessageBottomSheet.Actions(
                onReply = { startReply(row) },
                onForward = forwardAction,
                onCopy = copyAction,
                onEdit = editAction,
                onDeleteForMe = delete.forMe(message),
                onDeleteEveryone = delete.forEveryone(message, row.mine),
                deleteLabel = delete.forMeLabel
            )
        )
    }

    private fun forward(message: Message) {
        if (message.uploading) return
        if (message.text.isBlank() && !message.hasImage) return
        ForwardActivity.start(host, message.text, message.img)
    }

    private fun applyEdit(edit: Message) {
        val text = host.etMessage.text.toString().trim()
        if (text.isEmpty()) {
            host.toast("Message can't be empty")
            return
        }
        if (text == edit.text) {
            host.clearReply()
            return
        }
        val now = System.currentTimeMillis()
        if (now - edit.sentAt > ChatActivity.EDIT_WINDOW_MILLIS) {
            host.toast("Edit time is over")
            host.clearReply()
            return
        }
        if (chatId.isBlank()) return

        val updates = hashMapOf<String, Any>("text" to text, "editedAt" to now)
        chatRef(chatId).child(edit.id).updateChildren(updates)
            .addOnFailureListener { host.toast("Failed to edit message") }
        host.clearReply()
    }

    private fun callOther() {
        val phone = otherPhone.trim()
        if (phone.isEmpty()) {
            host.toast("No phone number available")
            return
        }
        try {
            host.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))))
        } catch (e: ActivityNotFoundException) {
            host.toast("No dialer app found")
        }
    }

    private fun copyNumber() {
        val phone = otherPhone.trim()
        if (phone.isEmpty()) {
            host.toast("No phone number available")
            return
        }
        host.copyText(phone, "phone", "Number copied")
    }

    private fun seedFromLocal() {
        store?.loadUser(me) { user ->
            if (host.isDestroyed || user == null || myChats.isNotEmpty()) return@loadUser
            myChats = user.chats
            resolveChat()
        }
        store?.loadUser(targetId) { user ->
            if (host.isDestroyed || user == null || otherFromServer) return@loadUser
            applyOther(user)
        }
    }

    private fun applyOther(user: User) {
        otherChats = user.chats
        otherPhone = user.phone
        otherPhoto = user.profileImageUrl
        host.tvName.text = user.fullName.ifBlank { "User" }
        if (user.profileImageUrl.isBlank()) {
            host.ivPhoto.setImageResource(R.drawable.ic_default_profile)
        } else {
            Glide.with(host)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(host.ivPhoto)
        }
        resolveChat()
        render()
    }

    private fun listenUsers() {
        myReg = FirebaseUtils.userDoc(me).addSnapshotListener { snap, error ->
            if (error != null || snap == null || host.isDestroyed) return@addSnapshotListener
            myChats = snap.toObject(User::class.java)?.chats.orEmpty()
            resolveChat()
        }

        otherReg = FirebaseUtils.userDoc(targetId).addSnapshotListener { snap, error ->
            if (error != null || snap == null || host.isDestroyed) return@addSnapshotListener
            val user = snap.toObject(User::class.java) ?: return@addSnapshotListener
            otherFromServer = true
            store?.saveUser(if (user.uid.isBlank()) user.copy(uid = snap.id) else user)
            applyOther(user)
        }
    }

    private fun resolveChat() {
        val shared = myChats.intersect(otherChats.toSet()).sorted().firstOrNull().orEmpty()
        if (shared.isNotBlank() && shared != chatId) {
            chatId = shared
            lastCount = -1
            marking.clear()
            rawMessages = emptyList()
            ChatSync.watch(host, chatId)
            loadLocal()
        }
    }

    private fun loadLocal() {
        if (host.isDestroyed) return
        val id = chatId
        if (id.isBlank()) {
            rawMessages = emptyList()
            render()
            return
        }
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS
        store?.loadMessages(id, cutoff) { list ->
            if (host.isDestroyed || id != chatId) return@loadMessages
            rawMessages = list
            render()
            markIncomingSeen()
        }
    }

    private fun markIncomingSeen() {
        if (!host.active || chatId.isBlank()) return
        val unseen = rawMessages
            .filter { it.senderId != me && !it.isSeen && it.id !in marking }
            .map { it.id }
        if (unseen.isEmpty()) return
        marking.addAll(unseen)

        val updates = HashMap<String, Any>()
        unseen.forEach {
            updates["$it/isSeen"] = true
            updates["$it/isDelivered"] = true
        }
        chatRef(chatId).updateChildren(updates)
            .addOnCompleteListener { marking.removeAll(unseen.toSet()) }
    }

    private fun render() {
        val adapter = messageAdapter ?: return
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS

        val serverIds = HashSet<String>()
        rawMessages.forEach { serverIds.add(it.id) }
        outgoing.removeAll { it.message.id in serverIds }

        val all = rawMessages + outgoing.map { it.message }
        val byId = all.associateBy { it.id }
        val otherName = host.tvName.text.toString().ifBlank { "User" }

        val rows = ArrayList<MessageRow>()
        var lastDay = Long.MIN_VALUE

        all
            .filter { it.sentAt == 0L || it.sentAt >= cutoff }
            .forEach { message ->
                val stamp = if (message.sentAt > 0L) message.sentAt else System.currentTimeMillis()
                val day = ChatDates.dayStart(stamp)
                if (day != lastDay) {
                    lastDay = day
                    rows.add(
                        MessageRow(
                            message = Message(id = "date_$day"),
                            mine = false,
                            header = ChatDates.dayLabel(day)
                        )
                    )
                }
                val replied = if (message.replyTo.isBlank()) null else byId[message.replyTo]
                rows.add(
                    MessageRow(
                        message = message,
                        mine = message.senderId == me,
                        replied = replied,
                        repliedName = if (replied?.senderId == me) "You" else otherName,
                        senderPhoto = otherPhoto
                    )
                )
            }

        adapter.submitList(rows) {
            if (rows.size != lastCount) {
                lastCount = rows.size
                if (rows.isNotEmpty()) host.rvMessages.scrollToPosition(rows.size - 1)
            }
        }
    }

    private fun push(
        messageId: String,
        text: String,
        urls: List<String>,
        sentAt: Long,
        replyId: String,
        entry: Outgoing?
    ) {
        if (host.isDestroyed) return
        val isNew = chatId.isBlank()
        val id = if (isNew) FirebaseUtils.newId() else chatId
        val ref = chatRef(id).child(messageId)

        val data = hashMapOf<String, Any>(
            "senderId" to me,
            "text" to text,
            "img" to urls,
            "imgUrl" to urls.firstOrNull().orEmpty(),
            "isSeen" to false,
            "isDelivered" to false,
            "sentAt" to sentAt
        )

        if (replyId.isNotBlank()) {
            data["replyTo"] = replyId
        }

        var chatReady = !isNew
        var messageReady = false
        fun notifyIfReady() {
            if (chatReady && messageReady) NotifyClient.notifyMessage(id, messageId)
        }

        if (isNew) {
            chatId = id
            lastCount = -1
            marking.clear()
            ChatSync.watch(host, id)

            val batch = FirebaseUtils.db().batch()
            batch.update(FirebaseUtils.userDoc(me), "chats", FieldValue.arrayUnion(id))
            batch.update(FirebaseUtils.userDoc(targetId), "chats", FieldValue.arrayUnion(id))
            batch.commit()
                .addOnSuccessListener {
                    chatReady = true
                    notifyIfReady()
                }
                .addOnFailureListener {
                    ref.removeValue()
                    entry?.let { dropOutgoing(it) }
                    if (id !in myChats) {
                        ChatSync.drop(id)
                        chatId = ""
                        rawMessages = emptyList()
                        render()
                    }
                    host.toast("Message failed to send")
                }
        }

        ref.setValue(data)
            .addOnSuccessListener {
                messageReady = true
                notifyIfReady()
                entry?.let { dropOutgoingLater(it) }
            }
            .addOnFailureListener {
                entry?.let { dropOutgoing(it) }
                host.toast("Message failed to send")
            }
    }
}