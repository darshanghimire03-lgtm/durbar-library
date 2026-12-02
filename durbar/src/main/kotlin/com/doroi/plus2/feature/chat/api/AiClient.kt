package com.doroi.plus2.feature.chat.api

import com.doroi.plus2.data.repository.CalendarRepository
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import com.doroi.plus2.feature.chat.helpers.AiChatStore

sealed class AiEvent {
    data class Delta(val text: String) : AiEvent()
    data class Status(val text: String) : AiEvent()
    object Reset : AiEvent()
    data class Done(val text: String, val image: String) : AiEvent()
    data class Failure(val message: String) : AiEvent()
}

data class AiProfile(
    val fullName: String,
    val role: String,
    val classLevel: String,
    val section: String
)

object AiClient {

    private const val STREAM_URL = "https://durbar-ai.vercel.app/chat/stream"
    private const val HISTORY_LIMIT = 12
    private const val GENERIC_ERROR = "Something went wrong. Please try again."
    private const val IMAGE_PROMPT = "What is in this photo?"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun stream(
        message: String,
        history: List<AiChatStore.Msg>,
        profile: AiProfile?,
        imageUrls: List<String>
    ): Flow<AiEvent> = flow {
        val body = buildBody(message, history, profile, imageUrls)
        val request = Request.Builder()
            .url(STREAM_URL)
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val call = client.newCall(request)
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val text = response.body?.string().orEmpty()
                    emit(AiEvent.Failure(errorMessage(response.code, text)))
                    return@use
                }
                val source = response.body?.source()
                if (source == null) {
                    emit(AiEvent.Failure(GENERIC_ERROR))
                    return@use
                }

                val data = StringBuilder()
                var finished = false

                while (!finished) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isEmpty()) {
                        if (data.isNotEmpty()) {
                            val event = parseEvent(data.toString())
                            data.setLength(0)
                            if (event != null) {
                                emit(event)
                                finished = event is AiEvent.Done || event is AiEvent.Failure
                            }
                        }
                    } else if (line.startsWith("data:")) {
                        if (data.isNotEmpty()) data.append('\n')
                        data.append(line.substring(5).removePrefix(" "))
                    }
                }

                if (!finished && data.isNotEmpty()) {
                    val event = parseEvent(data.toString())
                    if (event != null) {
                        emit(event)
                        finished = event is AiEvent.Done || event is AiEvent.Failure
                    }
                }

                if (!finished) emit(AiEvent.Failure("Connection lost. Please try again."))
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            emit(AiEvent.Failure("Couldn't reach Durbar AI. Check your connection."))
        } finally {
            handle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    private fun buildBody(
        message: String,
        history: List<AiChatStore.Msg>,
        profile: AiProfile?,
        imageUrls: List<String>
    ): JSONObject {
        val historyJson = JSONArray()
        history.filter { it.text.isNotBlank() }.takeLast(HISTORY_LIMIT).forEach {
            historyJson.put(
                JSONObject()
                    .put("role", if (it.isUser) "user" else "assistant")
                    .put("content", it.text)
            )
        }

        val body = JSONObject()
            .put("message", if (message.isBlank() && imageUrls.isNotEmpty()) IMAGE_PROMPT else message)
            .put("history", historyJson)

        if (imageUrls.isNotEmpty()) {
            body.put("image", imageUrls.first())
            body.put("images", JSONArray(imageUrls))
        }

        CalendarRepository.findToday()?.let {
            body.put(
                "today_bs",
                JSONObject().put("year", it.year).put("month", it.month).put("day", it.day)
            )
        }

        if (profile != null) {
            body.put(
                "user",
                JSONObject()
                    .put("fullName", profile.fullName)
                    .put("role", profile.role)
                    .put("classLevel", profile.classLevel)
                    .put("section", profile.section)
            )
        }
        return body
    }

    private fun parseEvent(raw: String): AiEvent? {
        val json = try {
            JSONObject(raw)
        } catch (e: JSONException) {
            return null
        }
        return when (json.optString("type")) {
            "delta" -> json.optString("text").takeIf { it.isNotEmpty() }?.let { AiEvent.Delta(it) }
            "status" -> AiEvent.Status(json.optString("text"))
            "reset" -> AiEvent.Reset
            "done" -> {
                var text = json.optString("reply").trim()
                val people = peopleLines(json.optJSONObject("cards"))
                if (people.isNotEmpty()) text = (text + "\n\n" + people.joinToString("\n")).trim()
                AiEvent.Done(text, firstImage(json.optJSONArray("images")))
            }
            "error" -> AiEvent.Failure(json.optString("error").ifBlank { GENERIC_ERROR })
            else -> null
        }
    }

    private fun peopleLines(cards: JSONObject?): List<String> {
        if (cards == null || cards.optString("type") != "people") return emptyList()
        val array = cards.optJSONArray("people") ?: return emptyList()
        val lines = ArrayList<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val name = item.optString("name")
            if (name.isBlank()) continue
            val role = item.optString("role").replaceFirstChar { it.uppercase() }
            val subject = item.optString("subject")
            val classLevel = item.optString("class_level")
            val section = item.optString("section")
            val extra = listOf(subject, classLevel, section).filter { it.isNotBlank() }.joinToString(" · ")
            lines.add("• $name" + (if (role.isNotBlank()) " — $role" else "") + (if (extra.isNotBlank()) " ($extra)" else ""))
        }
        return lines
    }

    private fun firstImage(array: JSONArray?): String {
        if (array == null) return ""
        for (i in 0 until array.length()) {
            val url = array.optJSONObject(i)?.optString("url").orEmpty()
            if (url.startsWith("http")) return url
        }
        return ""
    }

    private fun errorMessage(code: Int, text: String): String {
        val fromServer = try {
            JSONObject(text).optString("error")
        } catch (e: Exception) {
            ""
        }
        return fromServer.ifBlank { "Server error ($code). Please try again." }
    }
}