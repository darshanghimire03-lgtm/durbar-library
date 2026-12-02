package com.doroi.plus2.data.repository

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.ListenerRegistration
import com.doroi.plus2.feature.chat.ui.ChatActivity

object ChatSync {

    private const val TICK_MILLIS = 60_000L

    private class Watch(val query: Query, val listener: ChildEventListener)

    private val main = Handler(Looper.getMainLooper())
    private val wanted = HashSet<String>()
    private val watches = HashMap<String, Watch>()
    private val delivering = HashSet<String>()
    private var knownIds: Set<String> = emptySet()
    private var firstSync = true
    private var userReg: ListenerRegistration? = null
    private var appContext: Context? = null
    private var me = ""
    private var ticking = false

    private val tick = object : Runnable {
        override fun run() {
            purgeAll()
            if (watches.isNotEmpty()) {
                main.postDelayed(this, TICK_MILLIS)
            } else {
                ticking = false
            }
        }
    }

    private fun store(): LocalChatStore? {
        val context = appContext ?: return null
        if (me.isBlank()) return null
        return LocalChatStore.get(context, me)
    }

    private fun chatRef(id: String): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("chats").child(id)

    fun start(context: Context) {
        val uid = FirebaseUtils.currentUserId().orEmpty()
        if (uid.isBlank()) return
        if (uid != me) stopAll()
        me = uid
        appContext = context.applicationContext
        if (userReg != null) return

        userReg = FirebaseUtils.userDoc(uid).addSnapshotListener { snap, error ->
            if (error != null || snap == null || !snap.exists()) return@addSnapshotListener
            val user = snap.toObject(User::class.java) ?: return@addSnapshotListener
            val withId = if (user.uid.isBlank()) user.copy(uid = snap.id) else user
            store()?.saveUser(withId)
            syncChats(withId.chats.toSet())
        }
    }

    fun watch(context: Context, chatId: String) {
        if (chatId.isBlank()) return
        val uid = FirebaseUtils.currentUserId().orEmpty()
        if (uid.isBlank()) return
        if (uid != me) stopAll()
        me = uid
        appContext = context.applicationContext
        attach(chatId)
    }

    fun drop(chatId: String) {
        detach(chatId)
        store()?.deleteChat(chatId)
    }

    fun stopAll() {
        main.removeCallbacks(tick)
        ticking = false
        userReg?.remove()
        userReg = null
        watches.values.forEach { it.query.removeEventListener(it.listener) }
        watches.clear()
        wanted.clear()
        delivering.clear()
        knownIds = emptySet()
        firstSync = true
    }

    private fun syncChats(ids: Set<String>) {
        val store = store() ?: return
        (knownIds - ids).forEach { drop(it) }
        if (firstSync) {
            firstSync = false
            store.retainChats(ids + wanted)
        }
        knownIds = ids
        ids.forEach { attach(it) }
    }

    private fun detach(chatId: String) {
        wanted.remove(chatId)
        watches.remove(chatId)?.let { it.query.removeEventListener(it.listener) }
    }

    private fun attach(chatId: String) {
        if (!wanted.add(chatId)) return
        val store = store() ?: return

        store.syncAnchor(chatId) { anchor ->
            if (chatId !in wanted || watches.containsKey(chatId)) return@syncAnchor

            val query = chatRef(chatId).orderByChild("sentAt").startAt(anchor.toDouble())
            val listener = object : ChildEventListener {
                override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                    handle(chatId, snapshot)
                }

                override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                    handle(chatId, snapshot)
                }

                override fun onChildRemoved(snapshot: DataSnapshot) {
                    val key = snapshot.key ?: return
                    store()?.deleteMessage(key)
                }

                override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}

                override fun onCancelled(error: DatabaseError) {}
            }
            query.addChildEventListener(listener)
            watches[chatId] = Watch(query, listener)
            purge(chatId)
            startTick()
        }
    }

    private fun handle(chatId: String, snapshot: DataSnapshot) {
        val key = snapshot.key ?: return
        val store = store() ?: return
        val message = Message.from(snapshot)
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS

        if (message.sentAt in 1L until cutoff) {
            chatRef(chatId).child(key).removeValue()
            store.deleteMessage(key)
            return
        }

        store.upsertMessage(chatId, message)

        if (message.senderId.isNotBlank() &&
            message.senderId != me &&
            !message.isDelivered &&
            !message.isSeen &&
            delivering.add(key)
        ) {
            chatRef(chatId).child(key).child("isDelivered").setValue(true)
                .addOnCompleteListener { delivering.remove(key) }
        }
    }

    private fun purge(chatId: String) {
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS
        chatRef(chatId).orderByChild("sentAt").endAt(cutoff.toDouble())
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val updates = HashMap<String, Any?>()
                    snapshot.children.forEach { child ->
                        val key = child.key
                        if (key != null) updates[key] = null
                    }
                    if (updates.isNotEmpty()) chatRef(chatId).updateChildren(updates)
                }

                override fun onCancelled(error: DatabaseError) {}
            })
    }

    private fun purgeAll() {
        watches.keys.toList().forEach { purge(it) }
        store()?.deleteExpired(System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS)
    }

    private fun startTick() {
        if (ticking) return
        ticking = true
        main.postDelayed(tick, TICK_MILLIS)
    }
}