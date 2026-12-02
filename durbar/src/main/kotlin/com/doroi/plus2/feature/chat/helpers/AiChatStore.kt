package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object AiChatStore {

    const val UID = "durbar_ai"
    private const val MAX_MESSAGES = 300
    private const val KEY_MESSAGES = "messages"
    private const val KEY_LAST_TEXT = "lastText"
    private const val KEY_LAST_AT = "lastAt"
    private const val KEY_PENDING_TEXT = "pendingText"
    private const val KEY_PENDING_IMAGES = "pendingImages"
    private const val KEY_INFLIGHT = "inflight"

    data class Msg(
        val text: String,
        val isUser: Boolean,
        val images: List<String> = emptyList(),
        val at: Long = System.currentTimeMillis()
    ) {
        val imgUrl: String get() = images.firstOrNull().orEmpty()
    }

    data class Inflight(
        val text: String,
        val images: List<String>,
        val at: Long,
        val fullName: String,
        val role: String,
        val classLevel: String,
        val section: String
    )

    private fun prefs(context: Context, uid: String) =
        context.applicationContext.getSharedPreferences("durbar_ai_chat_$uid", Context.MODE_PRIVATE)

    private fun imagesFrom(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun previewText(m: Msg): String {
        val body = m.text.trim()
        val count = m.images.size
        return when {
            count > 1 -> "📷 $count photos" + if (body.isBlank()) "" else " • $body"
            count == 1 -> "📷 " + body.ifBlank { "Photo" }
            else -> body
        }
    }

    fun load(context: Context, uid: String): MutableList<Msg> {
        val raw = prefs(context, uid).getString(KEY_MESSAGES, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            val list = ArrayList<Msg>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val images = ArrayList<String>()
                val saved = o.optJSONArray("images")
                if (saved != null) {
                    for (j in 0 until saved.length()) {
                        val url = saved.optString(j)
                        if (url.isNotBlank()) images.add(url)
                    }
                }
                if (images.isEmpty()) {
                    val single = o.optString("imgUrl")
                    if (single.isNotBlank()) images.add(single)
                }
                list.add(
                    Msg(
                        text = o.optString("text"),
                        isUser = o.optBoolean("isUser"),
                        images = images,
                        at = o.optLong("at")
                    )
                )
            }
            list
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, uid: String, messages: List<Msg>) {
        val trimmed = messages.takeLast(MAX_MESSAGES)
        val array = JSONArray()
        trimmed.forEach {
            array.put(
                JSONObject()
                    .put("text", it.text)
                    .put("isUser", it.isUser)
                    .put("images", JSONArray(it.images))
                    .put("imgUrl", it.imgUrl)
                    .put("at", it.at)
            )
        }
        val last = trimmed.lastOrNull()
        prefs(context, uid).edit()
            .putString(KEY_MESSAGES, array.toString())
            .putString(KEY_LAST_TEXT, last?.let { previewText(it) }.orEmpty())
            .putLong(KEY_LAST_AT, last?.at ?: 0L)
            .apply()
    }

    fun append(context: Context, uid: String, message: Msg) {
        val list = load(context, uid)
        list.add(message)
        save(context, uid, list)
    }

    fun clear(context: Context, uid: String) {
        prefs(context, uid).edit().clear().apply()
    }

    fun preview(context: Context, uid: String): Pair<String, Long>? {
        val p = prefs(context, uid)
        val text = p.getString(KEY_LAST_TEXT, "").orEmpty()
        val at = p.getLong(KEY_LAST_AT, 0L)
        return if (text.isBlank() || at == 0L) null else text to at
    }

    fun setPending(context: Context, uid: String, text: String, images: List<String>) {
        prefs(context, uid).edit()
            .putString(KEY_PENDING_TEXT, text)
            .putString(KEY_PENDING_IMAGES, JSONArray(images).toString())
            .apply()
    }

    fun takePending(context: Context, uid: String): Msg? {
        val p = prefs(context, uid)
        val text = p.getString(KEY_PENDING_TEXT, null)
        val raw = p.getString(KEY_PENDING_IMAGES, null)
        if (text == null && raw == null) return null
        p.edit().remove(KEY_PENDING_TEXT).remove(KEY_PENDING_IMAGES).apply()
        val images = imagesFrom(raw)
        if (text.isNullOrBlank() && images.isEmpty()) return null
        return Msg(text.orEmpty(), true, images)
    }

    fun setInflight(context: Context, uid: String, inflight: Inflight) {
        val json = JSONObject()
            .put("text", inflight.text)
            .put("images", JSONArray(inflight.images))
            .put("at", inflight.at)
            .put("fullName", inflight.fullName)
            .put("role", inflight.role)
            .put("classLevel", inflight.classLevel)
            .put("section", inflight.section)
        prefs(context, uid).edit().putString(KEY_INFLIGHT, json.toString()).commit()
    }

    fun inflight(context: Context, uid: String): Inflight? {
        val raw = prefs(context, uid).getString(KEY_INFLIGHT, null) ?: return null
        return try {
            val o = JSONObject(raw)
            Inflight(
                text = o.optString("text"),
                images = imagesFrom(o.optJSONArray("images")?.toString()),
                at = o.optLong("at"),
                fullName = o.optString("fullName"),
                role = o.optString("role"),
                classLevel = o.optString("classLevel"),
                section = o.optString("section")
            )
        } catch (e: Exception) {
            null
        }
    }

    fun clearInflight(context: Context, uid: String) {
        prefs(context, uid).edit().remove(KEY_INFLIGHT).commit()
    }
}