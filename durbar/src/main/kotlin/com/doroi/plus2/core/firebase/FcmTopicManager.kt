package com.doroi.plus2.core.firebase

import android.content.Context
import android.content.SharedPreferences
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.messaging.FirebaseMessaging

object FcmTopicManager {

    const val TOPIC_POSTS_ALL = "posts_all"
    const val TOPIC_NOTES = "notes"
    const val TOPIC_APP_UPDATE = "app_update"
    private const val TOPIC_SECTION_PREFIX = "section_"

    private const val PREFS_NAME = "durbar_fcm_topics"
    private const val KEY_SUBSCRIBED = "subscribed"

    private val lock = Any()

    @Volatile
    private var attached = false
    @Volatile
    private var tokenSavedFor: String? = null
    private var userRegistration: ListenerRegistration? = null

    fun attach(context: Context) {
        if (attached) return
        attached = true
        val appContext = context.applicationContext

        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            detachUserListener()
            tokenSavedFor = null

            val uid = auth.currentUser?.uid
            if (uid == null) {
                sync(appContext, emptySet())
                return@addAuthStateListener
            }

            userRegistration = FirebaseUtils.userDoc(uid).addSnapshotListener { snapshot, _ ->
                val user = snapshot?.toObject(User::class.java) ?: return@addSnapshotListener
                sync(appContext, desiredTopics(user))
                ensureToken(uid)
            }
        }
    }

    fun onNewToken(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        saveToken(uid, token) {}
    }

    private fun ensureToken(uid: String) {
        if (tokenSavedFor == uid) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            saveToken(uid, token) { tokenSavedFor = uid }
        }
    }

    private fun saveToken(uid: String, token: String, onDone: () -> Unit) {
        FirebaseUtils.userDoc(uid)
            .update("fcmTokens", FieldValue.arrayUnion(token))
            .addOnSuccessListener { onDone() }
    }

    private fun detachUserListener() {
        userRegistration?.remove()
        userRegistration = null
    }

    private fun desiredTopics(user: User): Set<String> {
        val topics = mutableSetOf(TOPIC_POSTS_ALL, TOPIC_APP_UPDATE)

        SectionSet.parse(user.section).forEach { section ->
            topics.add(TOPIC_SECTION_PREFIX + section)
        }

        val role = user.role.trim().lowercase()
        if (role == Constants.ROLE_STUDENT || role == Constants.ROLE_CAPTAIN) {
            topics.add(TOPIC_NOTES)
        }

        return topics
    }

    private fun sync(context: Context, desired: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = synchronized(lock) {
            prefs.getStringSet(KEY_SUBSCRIBED, emptySet()).orEmpty().toSet()
        }
        val messaging = FirebaseMessaging.getInstance()

        (desired - current).forEach { topic ->
            messaging.subscribeToTopic(topic).addOnSuccessListener {
                updateStored(prefs, topic, true)
            }
        }

        (current - desired).forEach { topic ->
            messaging.unsubscribeFromTopic(topic).addOnSuccessListener {
                updateStored(prefs, topic, false)
            }
        }
    }

    private fun updateStored(prefs: SharedPreferences, topic: String, add: Boolean) {
        synchronized(lock) {
            val set = prefs.getStringSet(KEY_SUBSCRIBED, emptySet()).orEmpty().toMutableSet()
            if (add) set.add(topic) else set.remove(topic)
            prefs.edit().putStringSet(KEY_SUBSCRIBED, set).apply()
        }
    }
}