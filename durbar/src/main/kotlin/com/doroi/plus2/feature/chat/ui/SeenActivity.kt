package com.doroi.plus2.feature.chat.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.chat.adapter.SeenAdapter
import com.doroi.plus2.feature.chat.adapter.SeenItem
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.ListenerRegistration

class SeenActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_GROUP_ID = "extra_group_id"
        private const val EXTRA_MESSAGE_ID = "extra_message_id"
        private const val CHUNK_SIZE = 10

        fun intent(context: Context, groupId: String, messageId: String): Intent =
            Intent(context, SeenActivity::class.java)
                .putExtra(EXTRA_GROUP_ID, groupId)
                .putExtra(EXTRA_MESSAGE_ID, messageId)
    }

    private lateinit var tvCount: TextView
    private lateinit var rvSeen: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: SeenAdapter

    private var me = ""
    private var groupId = ""
    private var messageId = ""
    private var group: Group? = null
    private var senderId = ""
    private var seenBy: Set<String> = emptySet()
    private var messageLoaded = false
    private val users = HashMap<String, User>()
    private val loadingUsers = HashSet<String>()
    private var groupReg: ListenerRegistration? = null
    private var messageRef: DatabaseReference? = null
    private var messageListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        setContentView(R.layout.activity_seen)

        me = FirebaseUtils.currentUserId().orEmpty()
        groupId = intent.getStringExtra(EXTRA_GROUP_ID).orEmpty()
        messageId = intent.getStringExtra(EXTRA_MESSAGE_ID).orEmpty()
        if (me.isBlank() || groupId.isBlank() || messageId.isBlank()) {
            finish()
            return
        }

        tvCount = findViewById(R.id.tvSeenCount)
        rvSeen = findViewById(R.id.rvSeen)
        tvEmpty = findViewById(R.id.tvSeenEmpty)

        adapter = SeenAdapter()
        rvSeen.layoutManager = LinearLayoutManager(this)
        rvSeen.adapter = adapter

        findViewById<View>(R.id.btnSeenBack).setOnClickListener { finish() }

        listenGroup()
        listenMessage()
    }

    override fun onDestroy() {
        groupReg?.remove()
        groupReg = null
        val ref = messageRef
        val listener = messageListener
        if (ref != null && listener != null) ref.removeEventListener(listener)
        messageRef = null
        messageListener = null
        super.onDestroy()
    }

    private fun listenGroup() {
        groupReg = FirebaseUtils.groupDoc(groupId).addSnapshotListener { snap, error ->
            if (error != null || snap == null || isDestroyed) return@addSnapshotListener
            val loaded = snap.toObject(Group::class.java)
            if (loaded == null || me !in loaded.uid) {
                finish()
                return@addSnapshotListener
            }
            group = loaded.copy(groupId = loaded.groupId.ifBlank { snap.id })
            loadUsers()
            render()
        }
    }

    private fun listenMessage() {
        val ref = FirebaseDatabase.getInstance()
            .getReference("groupChats")
            .child(groupId)
            .child(messageId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (isDestroyed) return
                if (!snapshot.exists()) {
                    finish()
                    return
                }
                val message = Message.from(snapshot)
                senderId = message.senderId
                seenBy = message.seenBy.toSet()
                messageLoaded = true
                render()
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        messageRef = ref
        messageListener = listener
        ref.addValueEventListener(listener)
    }

    private fun loadUsers() {
        val g = group ?: return
        val missing = g.uid
            .filter { it.isNotBlank() && it !in users && it !in loadingUsers }
            .distinct()
        if (missing.isEmpty()) return
        loadingUsers.addAll(missing)
        missing.chunked(CHUNK_SIZE).forEach { chunk ->
            FirebaseUtils.usersCol().whereIn(FieldPath.documentId(), chunk).get()
                .addOnSuccessListener { snap ->
                    loadingUsers.removeAll(chunk.toSet())
                    if (isFinishing || isDestroyed) return@addOnSuccessListener
                    snap.documents.forEach { d ->
                        d.toObject(User::class.java)?.let { u ->
                            users[d.id] = if (u.uid.isBlank()) u.copy(uid = d.id) else u
                        }
                    }
                    render()
                }
                .addOnFailureListener {
                    loadingUsers.removeAll(chunk.toSet())
                }
        }
    }

    private fun render() {
        val g = group ?: return
        if (!messageLoaded) return

        val members = g.uid
            .filter { it.isNotBlank() && it != senderId }
            .distinct()

        val resolve = { uid: String -> users[uid] ?: User(uid = uid, fullName = "User") }

        val seen = members
            .filter { it in seenBy }
            .map(resolve)
            .sortedBy { it.fullName.lowercase() }

        val others = members
            .filter { it !in seenBy }
            .map(resolve)
            .sortedBy { it.fullName.lowercase() }

        val items = ArrayList<SeenItem>()
        if (seen.isNotEmpty()) {
            items.add(SeenItem.Header("seen", "Seen by ${seen.size}"))
            seen.forEach { items.add(SeenItem.UserRow(it)) }
        }
        if (others.isNotEmpty()) {
            items.add(SeenItem.Header("others", "Others ${others.size}"))
            others.forEach { items.add(SeenItem.UserRow(it)) }
        }

        tvCount.text = "${seen.size} of ${members.size} seen"
        adapter.submitList(items)
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}