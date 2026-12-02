package com.doroi.plus2.feature.chat.helpers

import android.content.Context

object ChatPrefs {

    private const val FILE = "chat_prefs"
    private const val MUTE_PREFIX = "muted_"
    private const val UNREAD_PREFIX = "marked_unread_"
    private const val CLEARED_PREFIX = "cleared_at_"
    private const val HIDDEN_PREFIX = "hidden_at_"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isMuted(context: Context, id: String): Boolean =
        prefs(context).getBoolean(MUTE_PREFIX + id, false)

    fun setMuted(context: Context, id: String, muted: Boolean) {
        prefs(context).edit().putBoolean(MUTE_PREFIX + id, muted).apply()
    }

    fun isMarkedUnread(context: Context, id: String): Boolean =
        prefs(context).getBoolean(UNREAD_PREFIX + id, false)

    fun setMarkedUnread(context: Context, id: String, value: Boolean) {
        val editor = prefs(context).edit()
        if (value) editor.putBoolean(UNREAD_PREFIX + id, true) else editor.remove(UNREAD_PREFIX + id)
        editor.apply()
    }

    fun clearedAt(context: Context, id: String): Long =
        prefs(context).getLong(CLEARED_PREFIX + id, 0L)

    fun setClearedAt(context: Context, id: String, at: Long) {
        prefs(context).edit().putLong(CLEARED_PREFIX + id, at).apply()
    }

    fun hiddenAt(context: Context, id: String): Long =
        prefs(context).getLong(HIDDEN_PREFIX + id, 0L)

    fun setHiddenAt(context: Context, id: String, at: Long) {
        prefs(context).edit().putLong(HIDDEN_PREFIX + id, at).apply()
    }

    fun forget(context: Context, id: String) {
        prefs(context).edit()
            .remove(MUTE_PREFIX + id)
            .remove(UNREAD_PREFIX + id)
            .remove(CLEARED_PREFIX + id)
            .remove(HIDDEN_PREFIX + id)
            .apply()
    }
}