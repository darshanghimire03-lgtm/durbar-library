package com.doroi.plus2.core.firebase

import android.content.Context
import com.doroi.plus2.data.model.MockQuestion
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query

object FirebaseUtils {

    const val SETTINGS_PREFS_NAME = "durbar_settings"
    const val KEY_OFFLINE_SYNC = "toggle_offline_sync"

    fun db(): FirebaseFirestore = FirebaseFirestore.getInstance()

    fun currentUserId(): String? = FirebaseAuth.getInstance().currentUser?.uid

    fun newId(): String = db().collection("ids").document().id

    fun usersCol(): CollectionReference = db().collection("users")
    fun userDoc(uid: String): DocumentReference = usersCol().document(uid)

    fun groupsCol(): CollectionReference = db().collection("groups")
    fun groupDoc(groupId: String): DocumentReference = groupsCol().document(groupId)

    fun postsCol(): CollectionReference = db().collection("posts")
    fun postDoc(postId: String): DocumentReference = postsCol().document(postId)

    fun badgeCol(): CollectionReference = db().collection("badge")

    fun subjectsCol(): CollectionReference = db().collection("subjects")

    fun sanitizeKey(rawKey: String): String =
        rawKey.replace(".", "_")
            .replace("#", "_")
            .replace("$", "_")
            .replace("[", "_")
            .replace("]", "_")

    fun unitsGroup(): Query = db().collectionGroup("unitItems")

    fun unitsCol(subjectKey: String): CollectionReference =
        db().collection("units").document(sanitizeKey(subjectKey)).collection("unitItems")

    fun unitDoc(subjectKey: String, unitId: String): DocumentReference =
        unitsCol(subjectKey).document(unitId)

    fun mocksCol(): CollectionReference = db().collection("mocks")
    fun mockDoc(subject: String): DocumentReference = mocksCol().document(sanitizeKey(subject))

    fun calendarCol(): CollectionReference = db().collection("calendar")
    fun calendarDoc(id: String): DocumentReference = calendarCol().document(id)

    fun appUpdateRef(): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("config").child("app_update")

    fun profLinksRef(): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("invite").child("proflinks")

    fun studentLinksRef(): DatabaseReference =
        FirebaseDatabase.getInstance().getReference("invite").child("studentlinks")

    fun parseMockQuestion(key: String, raw: Any?): MockQuestion? {
        val m = raw as? Map<*, *> ?: return null
        return MockQuestion(
            questionId = (m["questionId"] as? String).orEmpty().ifBlank { key },
            question = (m["question"] as? String).orEmpty(),
            options = (m["options"] as? List<*>)?.map { it?.toString().orEmpty() } ?: emptyList(),
            answerIndex = (m["answerIndex"] as? Number)?.toInt() ?: 0,
            photos = (m["photos"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
            subject = (m["subject"] as? String).orEmpty()
        )
    }

    fun isOfflineSyncEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OFFLINE_SYNC, true)

    fun applyOfflineSync(enabled: Boolean) {}

    fun setOfflineSync(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OFFLINE_SYNC, enabled)
            .apply()
        applyOfflineSync(enabled)
    }
}