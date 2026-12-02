package com.doroi.plus2.data.repository

import android.content.Context
import com.doroi.plus2.core.firebase.FirebaseUtils
import org.json.JSONArray

object MockLocalStore {

    private const val PREFS = "mock_local_store"

    fun orderedIds(context: Context, subject: String, available: List<String>): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val uid = FirebaseUtils.currentUserId() ?: "guest"
        val key = "order_${uid}_${FirebaseUtils.sanitizeKey(subject)}"

        val saved = readList(prefs.getString(key, null))
        val availableSet = available.toHashSet()
        val kept = saved.filter { it in availableSet }
        val keptSet = kept.toHashSet()
        val fresh = available.filter { it !in keptSet }.shuffled()
        val result = kept + fresh

        if (result != saved) {
            prefs.edit().putString(key, JSONArray(result).toString()).apply()
        }
        return result
    }

    private fun readList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val list = ArrayList<String>(array.length())
            for (i in 0 until array.length()) {
                list.add(array.getString(i))
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }
}