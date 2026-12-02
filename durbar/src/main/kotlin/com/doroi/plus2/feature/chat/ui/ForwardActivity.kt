package com.doroi.plus2.feature.chat.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.ChatSync
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.adapter.ForwardAdapter
import com.doroi.plus2.feature.chat.adapter.ForwardTarget
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.doroi.plus2.feature.onboarding.WelcomeActivity
import com.doroi.plus2.feature.share.ShareContent
import com.google.android.material.button.MaterialButton
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration

class ForwardActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_IMGS = "extra_imgs"
        private const val MAX_SELECTED = 10
        private const val AI_NAME = "Durbar AI"

        fun start(context: Context, text: String, imgUrls: List<String>) {
            context.startActivity(
                Intent(context, ForwardActivity::class.java)
                    .putExtra(EXTRA_TEXT, text)
                    .putStringArrayListExtra(
                        EXTRA_IMGS,
                        ArrayList(imgUrls.filter { it.isNotBlank() })
                    )
            )
        }

        fun start(context: Context, text: String, imgUrl: String) {
            start(context, text, if (imgUrl.isBlank()) emptyList() else listOf(imgUrl))
        }

        fun startShared(context: Context, text: String, uris: List<Uri>) {
            val intent = Intent(context, ForwardActivity::class.java)
                .putExtra(EXTRA_TEXT, text)
            ShareContent.attachUris(intent, uris)
            context.startActivity(intent)
        }
    }

    private class Ready(val text: String, val img: List<String>)

    private lateinit var adapter: ForwardAdapter
    private lateinit var tvCount: TextView
    private lateinit var tvSelected: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var etText: EditText
    private lateinit var btnSend: MaterialButton
    private lateinit var store: LocalChatStore

    private var me = ""
    private var text = ""
    private var imgUrls: List<String> = emptyList()
    private var items: List<ShareContent.Item> = emptyList()
    private var query = ""
    private var allUsers: List<User> = emptyList()
    private var allGroups: List<Group> = emptyList()
    private var usersFromServer = false
    private var usersReady = false
    private var sending = false
    private var usersReg: ListenerRegistration? = null
    private var groupsReg: ListenerRegistration? = null
    private val selected = LinkedHashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_forward)

        me = FirebaseUtils.currentUserId().orEmpty()
        val fromShare = ShareContent.isShare(intent)

        if (fromShare) {
            if (me.isBlank()) {
                Toast.makeText(this, "Please sign in to Durbar first", Toast.LENGTH_LONG).show()
                startActivity(Intent(this, WelcomeActivity::class.java))
                finish()
                return
            }
            text = ShareContent.textFrom(intent)
            imgUrls = emptyList()
            items = ShareContent.streamUrisFrom(intent).map { ShareContent.Item(it, ShareContent.kindOf(this, it)) }
            if (text.isBlank() && items.isEmpty()) {
                Toast.makeText(this, "Nothing to share", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
        } else {
            text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
            imgUrls = intent.getStringArrayListExtra(EXTRA_IMGS).orEmpty().filter { it.isNotBlank() }
            items = ShareContent.readUris(intent).map { ShareContent.Item(it, ShareContent.kindOf(this, it)) }
        }

        if (me.isBlank() || (text.isBlank() && imgUrls.isEmpty() && items.isEmpty())) {
            finish()
            return
        }

        tvCount = findViewById(R.id.tvForwardCount)
        tvSelected = findViewById(R.id.tvForwardSelected)
        tvEmpty = findViewById(R.id.tvForwardEmpty)
        etText = findViewById(R.id.etForwardText)
        btnSend = findViewById(R.id.btnForwardSend)
        val tvSummary = findViewById<TextView>(R.id.tvForwardSummary)
        val photoCard = findViewById<View>(R.id.cardForwardPhoto)
        val photo = findViewById<ImageView>(R.id.ivForwardPhoto)
        val search = findViewById<EditText>(R.id.etForwardSearch)
        val recycler = findViewById<RecyclerView>(R.id.rvForward)

        search.hint = "Search people, groups or AI"

        etText.setText(text)
        etText.setSelection(etText.text.length)

        if (items.isEmpty()) {
            if (imgUrls.isEmpty()) {
                etText.hint = "Message"
                tvSummary.visibility = View.GONE
                photoCard.visibility = View.GONE
            } else {
                etText.hint = "Add a caption"
                tvSummary.text = if (imgUrls.size == 1) "Photo" else "${imgUrls.size} photos"
                tvSummary.visibility = View.VISIBLE
                photoCard.visibility = View.VISIBLE
                Glide.with(this).load(imgUrls.first()).centerCrop().into(photo)
            }
        } else {
            etText.hint = "Add a caption"
            tvSummary.text = ShareContent.describe("", items)
            tvSummary.visibility = View.VISIBLE
            val first = items.firstOrNull { it.kind != ShareContent.Kind.FILE }
            if (first == null) {
                photoCard.visibility = View.GONE
            } else {
                photoCard.visibility = View.VISIBLE
                Glide.with(this).load(first.uri).centerCrop().into(photo)
            }
        }

        adapter = ForwardAdapter(
            isSelected = { it in selected },
            onToggle = { toggle(it) }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<View>(R.id.btnForwardBack).setOnClickListener { finish() }
        btnSend.setOnClickListener { send() }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                refresh()
            }
        })

        store = LocalChatStore.get(this, me)
        store.loadUsers { cached ->
            if (isDestroyed || usersFromServer) return@loadUsers
            allUsers = cached
            usersReady = cached.isNotEmpty()
            refresh()
        }

        usersReg = FirebaseUtils.usersCol().addSnapshotListener { snap, error ->
            if (error != null || snap == null || isDestroyed) return@addSnapshotListener
            val list = snap.documents.mapNotNull { d ->
                d.toObject(User::class.java)?.let { u ->
                    if (u.uid.isBlank()) u.copy(uid = d.id) else u
                }
            }
            usersFromServer = true
            usersReady = true
            allUsers = list
            store.saveUsers(list)
            refresh()
        }

        groupsReg = FirebaseUtils.groupsCol()
            .whereArrayContains("uid", me)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null || isDestroyed) return@addSnapshotListener
                allGroups = snap.documents.mapNotNull { d -> parseGroup(d) }
                refresh()
            }

        refresh()
    }

    override fun onDestroy() {
        usersReg?.remove()
        usersReg = null
        groupsReg?.remove()
        groupsReg = null
        super.onDestroy()
    }

    private fun parseGroup(d: DocumentSnapshot): Group? {
        return try {
            val members = (d.get("uid") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val admins = (d.get("admin") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            Group(
                groupId = (d.getString("groupId") ?: "").ifBlank { d.id },
                name = d.getString("name").orEmpty(),
                profileUrl = d.getString("profileUrl").orEmpty(),
                uid = members,
                admin = admins,
                createdBy = d.getString("createdBy").orEmpty(),
                createdAt = (d.get("createdAt") as? Number)?.toLong() ?: 0L
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun isGroupId(id: String): Boolean = allGroups.any { it.groupId == id }

    private fun needsUsers(): Boolean =
        selected.any { it != AiChatStore.UID && !isGroupId(it) }

    private fun nameFor(id: String): String = when {
        id == AiChatStore.UID -> AI_NAME
        isGroupId(id) -> allGroups.first { it.groupId == id }.name.ifBlank { "Group" }
        else -> allUsers.firstOrNull { it.uid == id }?.fullName?.ifBlank { "User" } ?: "User"
    }

    private fun buildTargets(): List<ForwardTarget> {
        val out = ArrayList<ForwardTarget>()
        val myChats = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty().toSet()

        if (query.isEmpty() || AI_NAME.contains(query, ignoreCase = true)) {
            out.add(ForwardTarget(AiChatStore.UID, AI_NAME, "AI assistant", "", ForwardTarget.Kind.AI))
        }

        allGroups
            .filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .forEach { g ->
                val count = g.uid.size
                out.add(
                    ForwardTarget(
                        g.groupId,
                        g.name.ifBlank { "Group" },
                        if (count == 1) "Group  •  1 member" else "Group  •  $count members",
                        g.profileUrl,
                        ForwardTarget.Kind.GROUP
                    )
                )
            }

        allUsers
            .filter { it.uid.isNotBlank() && it.uid != me }
            .filter { user ->
                if (query.isEmpty()) {
                    user.chats.any { it in myChats }
                } else {
                    user.fullName.contains(query, ignoreCase = true)
                }
            }
            .sortedBy { it.fullName.lowercase() }
            .forEach { user ->
                val parts = ArrayList<String>()
                if (user.role.isNotBlank()) parts.add(user.role.replaceFirstChar { it.uppercase() })
                if (user.section.isNotBlank()) parts.add(user.section)
                out.add(
                    ForwardTarget(
                        user.uid,
                        user.fullName.ifBlank { "User" },
                        parts.joinToString("  •  "),
                        user.profileImageUrl,
                        ForwardTarget.Kind.USER
                    )
                )
            }

        return out
    }

    private fun refresh() {
        if (!::adapter.isInitialized) return
        val rows = buildTargets()
        adapter.submitList(rows)
        tvEmpty.text = if (query.isEmpty()) "No chats yet. Search to find people" else "No results found"
        tvEmpty.visibility = if (rows.isEmpty() && usersReady) View.VISIBLE else View.GONE
        updateBar()
    }

    private fun toggle(id: String) {
        if (sending) return
        if (id in selected) {
            selected.remove(id)
        } else {
            if (selected.size >= MAX_SELECTED) {
                Toast.makeText(this, "You can send to $MAX_SELECTED chats at most", Toast.LENGTH_SHORT).show()
                return
            }
            selected.add(id)
        }
        val index = adapter.currentList.indexOfFirst { it.id == id }
        if (index >= 0) adapter.notifyItemChanged(index)
        updateBar()
    }

    private fun updateBar() {
        val count = selected.size
        tvCount.text = if (count == 0) "Select chats" else "$count selected"
        if (!sending) {
            tvSelected.text = if (count == 0) {
                "No one selected"
            } else {
                selected.joinToString(", ") { nameFor(it) }
            }
        }
        val enabled = count > 0 && !sending && (usersReady || !needsUsers())
        btnSend.isEnabled = enabled
        btnSend.alpha = if (enabled) 1f else 0.5f
    }

    private fun send() {
        if (sending || selected.isEmpty()) return
        if (needsUsers() && !usersReady) return

        val edited = etText.text.toString().trim()
        if (edited.isEmpty() && imgUrls.isEmpty() && items.isEmpty()) {
            Toast.makeText(this, "Message can't be empty", Toast.LENGTH_SHORT).show()
            return
        }

        text = edited
        sending = true
        etText.isEnabled = false
        btnSend.text = "Sending"
        updateBar()

        prepare { ready ->
            if (isDestroyed) return@prepare
            val app = applicationContext
            val myChats = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty().toSet()
            val targets = selected.toList()
            var toAi = false

            targets.forEach { id ->
                when {
                    id == AiChatStore.UID -> toAi = true
                    isGroupId(id) -> {
                        val group = allGroups.first { it.groupId == id }
                        deliverGroup(app, me, group, ready)
                    }
                    else -> {
                        val other = allUsers.firstOrNull { it.uid == id } ?: return@forEach
                        deliverAll(app, me, other, myChats, ready)
                    }
                }
            }

            Toast.makeText(
                app,
                if (targets.size == 1) "Sent" else "Sent to ${targets.size} chats",
                Toast.LENGTH_SHORT
            ).show()

            if (toAi) openAi(app, ready)
            finish()
        }
    }

    private fun openAi(app: Context, ready: List<Ready>) {
        val prompt = ready.map { it.text.trim() }.filter { it.isNotBlank() }.joinToString("\n")
        val images = ready.flatMap { it.img }
        if (prompt.isBlank() && images.isEmpty()) return
        AiChatStore.setPending(app, me, prompt, images)
        ChatActivity.openAi(this)
    }

    private fun prepare(onDone: (List<Ready>) -> Unit) {
        if (items.isEmpty()) {
            onDone(listOf(Ready(text, imgUrls)))
            return
        }
        uploadNext(0, ArrayList(), ArrayList(), onDone)
    }

    private fun buildReady(images: List<String>, others: List<String>): List<Ready> {
        val out = ArrayList<Ready>()
        var caption = text
        if (images.isNotEmpty()) {
            out.add(Ready(caption, images))
            caption = ""
        }
        others.forEach { url ->
            out.add(Ready(if (caption.isBlank()) url else "$caption\n$url", emptyList()))
            caption = ""
        }
        if (out.isEmpty() && text.isNotBlank()) out.add(Ready(text, emptyList()))
        return out
    }

    private fun uploadNext(
        index: Int,
        images: ArrayList<String>,
        others: ArrayList<String>,
        onDone: (List<Ready>) -> Unit
    ) {
        if (index >= items.size) {
            onDone(buildReady(images, others))
            return
        }

        val item = items[index]
        tvSelected.text = "Uploading ${index + 1} of ${items.size}"

        val callback = object : UploadHelper.UploadCallback {
            override fun onSuccess(url: String) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (item.kind == ShareContent.Kind.IMAGE) {
                        images.add(url)
                    } else {
                        others.add(url)
                    }
                    uploadNext(index + 1, images, others, onDone)
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    sending = false
                    etText.isEnabled = true
                    btnSend.text = "Send"
                    updateBar()
                    Toast.makeText(this@ForwardActivity, "Upload failed: $error", Toast.LENGTH_LONG).show()
                }
            }
        }

        when (item.kind) {
            ShareContent.Kind.IMAGE -> UploadHelper.uploadImage(this, item.uri, callback)
            ShareContent.Kind.VIDEO -> UploadHelper.uploadVideo(this, item.uri, callback)
            ShareContent.Kind.FILE -> UploadHelper.uploadDocument(
                this,
                item.uri,
                UploadHelper.getFileName(this, item.uri),
                callback
            )
        }
    }

    private fun deliverGroup(app: Context, sender: String, group: Group, ready: List<Ready>) {
        val ref = FirebaseDatabase.getInstance().getReference("groupChats").child(group.groupId)
        val name = group.name.ifBlank { "group" }
        val base = System.currentTimeMillis()

        ready.forEachIndexed { index, item ->
            val child = ref.push()
            val messageId = child.key.orEmpty()
            val at = base + index

            val data = hashMapOf<String, Any>(
                "messageId" to messageId,
                "senderId" to sender,
                "text" to item.text,
                "img" to item.img,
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

    private fun deliverAll(
        app: Context,
        sender: String,
        other: User,
        myChats: Set<String>,
        ready: List<Ready>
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
        ready.forEachIndexed { index, item ->
            val ref = chat.push()
            val messageId = ref.key.orEmpty()
            refs.add(ref)

            val data = hashMapOf<String, Any>(
                "senderId" to sender,
                "text" to item.text,
                "img" to item.img,
                "imgUrl" to item.img.firstOrNull().orEmpty(),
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