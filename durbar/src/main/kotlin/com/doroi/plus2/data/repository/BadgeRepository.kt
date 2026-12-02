package com.doroi.plus2.data.repository

import android.content.Context
import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.google.firebase.firestore.ListenerRegistration

object BadgeRepository {

    private const val PREFS_NAME = "durbar_badges"

    private val roles = listOf(
        Constants.ROLE_CAPTAIN,
        Constants.ROLE_MODERATOR,
        Constants.ROLE_PROFESSOR
    )

    private val urls = HashMap<String, String>()
    private val waiting = mutableListOf<() -> Unit>()
    private var loaded = false
    private var registration: ListenerRegistration? = null

    fun init(context: Context) {
        if (registration != null) return

        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        for (role in roles) {
            val cached = prefs.getString(role, null)
            if (!cached.isNullOrBlank()) urls[role] = cached
        }
        if (urls.isNotEmpty()) loaded = true

        registration = FirebaseUtils.badgeCol().addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) return@addSnapshotListener
            if (snapshot.isEmpty && snapshot.metadata.isFromCache) return@addSnapshotListener

            val doc = snapshot.documents.firstOrNull()
            urls.clear()
            val editor = prefs.edit()
            for (role in roles) {
                val url = doc?.getString(role)?.trim().orEmpty()
                if (url.isNotEmpty()) {
                    urls[role] = url
                    editor.putString(role, url)
                } else {
                    editor.remove(role)
                }
            }
            editor.apply()

            loaded = true
            val pending = waiting.toList()
            waiting.clear()
            pending.forEach { it() }
        }
    }

    fun urlFor(role: String?): String? {
        val key = role?.trim()?.lowercase().orEmpty()
        return urls[key]
    }

    fun bind(view: ImageView, role: String?) {
        val key = role?.trim()?.lowercase().orEmpty()
        view.tag = key

        if (key !in roles) {
            Glide.with(view).clear(view)
            view.visibility = View.GONE
            return
        }

        val url = urls[key]
        if (url != null) {
            view.visibility = View.VISIBLE
            Glide.with(view).load(url).into(view)
            return
        }

        view.visibility = View.GONE
        if (!loaded) {
            waiting.add {
                if (view.isAttachedToWindow && view.tag == key) bind(view, key)
            }
        }
    }
}