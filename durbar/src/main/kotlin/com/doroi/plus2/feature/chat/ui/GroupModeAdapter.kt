package com.doroi.plus2.feature.chat.ui

import android.view.View
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.adapter.GroupAdapter
import com.doroi.plus2.feature.chat.adapter.GroupRow
import com.doroi.plus2.feature.chat.helpers.ChatDates
import com.doroi.plus2.feature.chat.helpers.ChatPrefs
import com.doroi.plus2.feature.chat.helpers.MentionPopup
import com.doroi.plus2.feature.chat.helpers.MessageBottomSheet
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.notifications.MessageNotificationHelper
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.ListenerRegistration

class GroupModeAdapter(host: ChatActivity) : ModeAdapter(host) {

    private companion object {
        const val CHUNK_SIZE = 10
        const val MESSAGE_LIMIT = 300
    }

    private var groupAdapter: GroupAdapter? = null
    private var store: LocalChatStore? = null
    private var group: Group? = null
    private var mention: MentionPopup? = null
    private val users = HashMap<String, User>()
    private var rawMessages: List<Message> = emptyList()
    private var serverLoaded = false
    private var lastCount = -1
    private val marking = HashSet<String>()
    private var groupReg: ListenerRegistration? = null
    private var messagesQuery: Query? = null
    private var messagesListener: ValueEventListener? = null

    override val delete: DeleteAdapter =
        GroupDeleteAdapter(host) { groupRef() }

    override fun renderOutgoing() = render()

    override fun setup() {
        host.btnCall.visibility = View.GONE
        host.ivPhoto.setImageResource(R.drawable.ic_default_group)

        val adapter = GroupAdapter(
            onLongClick = { row -> showActions(row) },
            onSenderClick = { uid -> UserProfileActivity.open(host, uid) },
            onCancel = { row -> cancelOutgoing(row.message.id) },
            mentionNames = { mentionNames() }
        )
        groupAdapter = adapter
        host.rvMessages.adapter = adapter

        mention = MentionPopup(
            host,
            host.etMessage,
            host.findViewById<View>(R.id.chatInputBar)
        ) { mentionCandidates() }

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
        localStore.loadGroupMessages(targetId) { cached ->
            if (host.isDestroyed || serverLoaded || cached.isEmpty()) return@loadGroupMessages
            rawMessages = cached
            render()
        }

        listenGroup()
        listenMessages()
    }

    override fun onResume() {
        ChatActivity.activeOtherUid = targetId
        MessageNotificationHelper.clear(host, targetId)
        markSeen()
        render()
    }

    override fun onPause() {
        if (ChatActivity.activeOtherUid == targetId) ChatActivity.activeOtherUid = ""
        mention?.dismiss()
    }

    override fun onDestroy() {
        if (ChatActivity.activeOtherUid == targetId) ChatActivity.activeOtherUid = ""
        mention?.release()
        mention = null
        groupReg?.remove()
        groupReg = null
        val query = messagesQuery
        val listener = messagesListener
        if (query != null && listener != null) query.removeEventListener(listener)
        messagesQuery = null
        messagesListener = null
    }

    override fun onHeaderClick() {
        host.launchDetail(DetailActivity.groupIntent(host, targetId))
    }

    override fun menuItems(): List<Pair<String, () -> Unit>> = listOf(
        "Group info" to { onHeaderClick() },
        closeItem()
    )

    override fun send() {
        if (group == null) return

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

        val updates = hashMapOf<String, Any>("text" to text, "editedAt" to now)
        groupRef().child(edit.id).updateChildren(updates)
            .addOnFailureListener { host.toast("Failed to edit message") }
        host.clearReply()
    }

    private fun groupRef(): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("groupChats").child(targetId)

    private fun nameOf(uid: String): String =
        users[uid]?.fullName?.ifBlank { "User" } ?: "User"

    private fun mentionCandidates(): List<User> {
        val g = group ?: return emptyList()
        return g.uid
            .distinct()
            .filter { it != me }
            .mapNotNull { users[it] }
            .filter { it.fullName.isNotBlank() }
    }

    private fun mentionNames(): List<String> =
        users.values.map { it.fullName.trim() }.filter { it.isNotBlank() }

    private fun listenGroup() {
        groupReg = FirebaseUtils.groupDoc(targetId).addSnapshotListener { snap, error ->
            if (error != null || snap == null || host.isDestroyed) return@addSnapshotListener
            val loaded = snap.toObject(Group::class.java)
            if (loaded == null || me !in loaded.uid) {
                store?.deleteGroupMessages(targetId)
                host.toast("You are not in this group")
                host.finish()
                return@addSnapshotListener
            }
            group = loaded.copy(groupId = loaded.groupId.ifBlank { snap.id })
            bindHeader()
            loadMembers()
            render()
        }
    }

    private fun bindHeader() {
        val g = group ?: return
        host.tvName.text = g.name.ifBlank { "Group" }
        val count = g.uid.size
        host.tvSub.visibility = View.VISIBLE
        host.tvSub.text = if (count == 1) "1 member" else "$count members"
        if (g.profileUrl.isBlank()) {
            host.ivPhoto.setImageResource(R.drawable.ic_default_group)
        } else {
            Glide.with(host)
                .load(g.profileUrl)
                .placeholder(R.drawable.ic_default_group)
                .error(R.drawable.ic_default_group)
                .into(host.ivPhoto)
        }
    }

    private fun loadMembers() {
        val g = group ?: return
        val missing = g.uid.filter { it.isNotBlank() && it !in users }.distinct()
        missing.chunked(CHUNK_SIZE).forEach { chunk ->
            FirebaseUtils.usersCol().whereIn(FieldPath.documentId(), chunk).get()
                .addOnSuccessListener { snap ->
                    if (host.isDestroyed) return@addOnSuccessListener
                    snap.documents.forEach { d ->
                        d.toObject(User::class.java)?.let { u ->
                            users[d.id] = if (u.uid.isBlank()) u.copy(uid = d.id) else u
                        }
                    }
                    render()
                    groupAdapter?.let { it.notifyItemRangeChanged(0, it.itemCount) }
                }
        }
    }

    private fun listenMessages() {
        val query = groupRef().orderByChild("createdAt").limitToLast(MESSAGE_LIMIT)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (host.isDestroyed) return
                rawMessages = snapshot.children
                    .map { Message.from(it) }
                    .sortedBy { it.sentAt }
                serverLoaded = true
                store?.replaceGroupMessages(targetId, rawMessages)
                render()
                markSeen()
            }

            override fun onCancelled(error: DatabaseError) {
                if (host.isDestroyed) return
                host.toast("Failed to load messages")
            }
        }
        messagesQuery = query
        messagesListener = listener
        query.addValueEventListener(listener)
    }

    private fun markSeen() {
        if (!host.active) return
        val unseen = rawMessages
            .filter { it.senderId != me && me !in it.seenBy && it.id !in marking }
            .map { it.id }
        if (unseen.isEmpty()) return
        marking.addAll(unseen)

        val updates = HashMap<String, Any>()
        unseen.forEach { updates["$it/isSeen/$me"] = true }
        groupRef().updateChildren(updates)
            .addOnCompleteListener { marking.removeAll(unseen.toSet()) }
    }

    private fun render() {
        val adapter = groupAdapter ?: return
        val g = group

        val serverIds = HashSet<String>()
        rawMessages.forEach { serverIds.add(it.id) }
        outgoing.removeAll { it.message.id in serverIds }

        val hiddenAt = ChatPrefs.hiddenAt(host, targetId)
        val all = (rawMessages + outgoing.map { it.message })
            .filter { it.sentAt <= 0L || it.sentAt > hiddenAt }
        val byId = all.associateBy { it.id }

        val rows = ArrayList<GroupRow>()
        var lastDay = Long.MIN_VALUE

        all.forEach { message ->
            val stamp = if (message.sentAt > 0L) message.sentAt else System.currentTimeMillis()
            val day = ChatDates.dayStart(stamp)
            if (day != lastDay) {
                lastDay = day
                rows.add(
                    GroupRow(
                        message = Message(id = "date_$day"),
                        mine = false,
                        header = ChatDates.dayLabel(day)
                    )
                )
            }

            val mine = message.senderId == me
            val replied = if (message.replyTo.isBlank()) null else byId[message.replyTo]

            var tick = GroupAdapter.TICK_SENT
            if (mine && g != null) {
                val others = g.uid.filter { it != message.senderId }.toSet()
                val seenCount = message.seenBy.count { it in others }
                tick = when {
                    others.isNotEmpty() && seenCount >= others.size -> GroupAdapter.TICK_ALL
                    seenCount > 0 -> GroupAdapter.TICK_PARTIAL
                    else -> GroupAdapter.TICK_SENT
                }
            }

            rows.add(
                GroupRow(
                    message = message,
                    mine = mine,
                    senderName = nameOf(message.senderId),
                    senderPhoto = users[message.senderId]?.profileImageUrl.orEmpty(),
                    replied = replied,
                    repliedName = if (replied == null) "" else if (replied.senderId == me) "You" else nameOf(replied.senderId),
                    tick = tick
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

    private fun startReply(row: GroupRow) {
        if (row.header != null || row.message.uploading) return
        host.startReply(row.message, if (row.mine) "You" else row.senderName.ifBlank { "User" })
    }

    private fun seenUidsOf(message: Message): List<String> {
        val g = group ?: return emptyList()
        val members = g.uid.toSet()
        return message.seenBy
            .filter { it in members && it != message.senderId }
            .distinct()
    }

    private fun showActions(row: GroupRow) {
        if (row.header != null || row.message.uploading) return
        val message = row.message
        val hasText = message.text.isNotBlank()
        val hasImage = message.hasImage
        val who = if (row.mine) "You" else row.senderName.ifBlank { "User" }

        val editable = row.mine && hasText &&
            System.currentTimeMillis() - message.sentAt <= ChatActivity.EDIT_WINDOW_MILLIS

        val seenUids = if (row.mine) seenUidsOf(message) else emptyList()
        val seenPhotos = if (row.mine) {
            seenUids.take(2).map { users[it]?.profileImageUrl.orEmpty() }
        } else {
            null
        }

        MessageBottomSheet.show(
            fragmentManager = host.supportFragmentManager,
            who = who,
            text = message.text,
            imgUrl = message.imgUrl,
            sentAt = message.sentAt,
            photoCount = message.img.size,
            actions = MessageBottomSheet.Actions(
                onReply = { startReply(row) },
                onForward = if (hasText || hasImage) ({ forward(message) }) else null,
                onCopy = if (hasText) ({ host.copyText(message.text) }) else null,
                onEdit = if (editable) ({ host.beginEdit(message) }) else null,
                onDeleteEveryone = delete.forEveryone(message, row.mine),
                seenPhotos = seenPhotos,
                seenCount = seenUids.size,
                onSeeAll = if (row.mine) ({
                    host.startActivity(SeenActivity.intent(host, targetId, message.id))
                }) else null
            )
        )
    }

    private fun forward(message: Message) {
        if (message.uploading) return
        if (message.text.isBlank() && !message.hasImage) return
        ForwardActivity.start(host, message.text, message.img)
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

        val data = hashMapOf<String, Any>(
            "messageId" to messageId,
            "senderId" to me,
            "text" to text,
            "img" to urls,
            "replyTo" to replyId,
            "isSeen" to hashMapOf<String, Any>(me to true),
            "sentAt" to sentAt,
            "createdAt" to sentAt
        )

        groupRef().child(messageId).setValue(data)
            .addOnSuccessListener {
                entry?.let { dropOutgoingLater(it) }
                NotifyClient.notifyGroupMessage(targetId, messageId)
            }
            .addOnFailureListener {
                entry?.let { dropOutgoing(it) }
                host.toast("Message failed to send")
            }
    }
}