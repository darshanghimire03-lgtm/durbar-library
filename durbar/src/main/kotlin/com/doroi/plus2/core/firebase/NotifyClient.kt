package com.doroi.plus2.core.firebase

import com.google.firebase.auth.FirebaseAuth
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

object NotifyClient {

    private const val ENDPOINT = "https://durbar-plus2.vercel.app/api/notify"
    private const val MAX_ATTEMPTS = 3

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun notifyPost(postId: String) {
        if (postId.isBlank()) return
        send(
            JSONObject()
                .put("type", "post")
                .put("postId", postId)
        )
    }

    fun notifyMessage(chatId: String, messageId: String) {
        if (chatId.isBlank() || messageId.isBlank()) return
        send(
            JSONObject()
                .put("type", "message")
                .put("chatId", chatId)
                .put("messageId", messageId)
        )
    }

    fun notifyGroupMessage(groupId: String, messageId: String) {
        if (groupId.isBlank() || messageId.isBlank()) return
        send(
            JSONObject()
                .put("type", "groupMessage")
                .put("groupId", groupId)
                .put("messageId", messageId)
        )
    }

    fun notifyNote(subjectKey: String, unitId: String, noteId: String) {
        send(
            JSONObject()
                .put("type", "note")
                .put("subjectKey", FirebaseUtils.sanitizeKey(subjectKey))
                .put("unitId", unitId)
                .put("noteId", noteId)
        )
    }

    fun notifyUpdate() {
        send(JSONObject().put("type", "update"))
    }

    fun notifyEvent(year: Int, month: Int, eventType: String, eventId: String) {
        send(
            JSONObject()
                .put("type", "event")
                .put("year", year)
                .put("month", month)
                .put("eventType", eventType)
                .put("eventId", eventId)
        )
    }

    private fun send(body: JSONObject, attempt: Int = 0) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        user.getIdToken(attempt > 0).addOnSuccessListener { result ->
            val token = result.token ?: return@addOnSuccessListener
            val request = Request.Builder()
                .url(ENDPOINT)
                .addHeader("Authorization", "Bearer $token")
                .post(body.toString().toRequestBody(jsonType))
                .build()
            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (attempt + 1 < MAX_ATTEMPTS) send(body, attempt + 1)
                }

                override fun onResponse(call: Call, response: Response) {
                    val code = response.code
                    response.close()
                    val retry = code == 401 || code >= 500
                    if (retry && attempt + 1 < MAX_ATTEMPTS) send(body, attempt + 1)
                }
            })
        }
    }
}