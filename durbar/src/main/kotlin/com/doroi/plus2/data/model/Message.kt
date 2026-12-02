package com.doroi.plus2.data.model

import com.google.firebase.database.DataSnapshot
import org.json.JSONArray

data class Message(
    val id: String = "",
    val senderId: String = "",
    val text: String = "",
    val img: List<String> = emptyList(),
    val isSeen: Boolean = false,
    val seenBy: List<String> = emptyList(),
    val sentAt: Long = 0L,
    val replyTo: String = "",
    val isDelivered: Boolean = false,
    val editedAt: Long = 0L,
    val uploading: Boolean = false
) {
    val imgUrl: String get() = img.firstOrNull().orEmpty()
    val hasImage: Boolean get() = img.isNotEmpty()

    fun imgJson(): String = JSONArray(img).toString()

    companion object {
        fun imgFromJson(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            } catch (e: Exception) {
                if (raw.startsWith("http")) listOf(raw) else emptyList()
            }
        }

        fun from(s: DataSnapshot): Message {
            val seenNode = s.child("isSeen")
            val seenBy = if (seenNode.hasChildren()) seenNode.children.mapNotNull { it.key } else emptyList()

            val imgNode = s.child("img")
            val urls = when {
                imgNode.hasChildren() -> imgNode.children.mapNotNull { it.value as? String }
                imgNode.value is String -> listOf(imgNode.value as String)
                else -> listOf((s.child("imgUrl").value as? String).orEmpty())
            }.filter { it.isNotBlank() }

            val sentAt = (s.child("sentAt").value as? Number)?.toLong()
                ?: (s.child("createdAt").value as? Number)?.toLong()
                ?: 0L

            return Message(
                id = s.key.orEmpty(),
                senderId = (s.child("senderId").value as? String).orEmpty(),
                text = (s.child("text").value as? String).orEmpty(),
                img = urls,
                isSeen = (seenNode.value as? Boolean) ?: false,
                seenBy = seenBy,
                sentAt = sentAt,
                replyTo = (s.child("replyTo").value as? String).orEmpty(),
                isDelivered = (s.child("isDelivered").value as? Boolean) ?: false,
                editedAt = (s.child("editedAt").value as? Number)?.toLong() ?: 0L
            )
        }
    }
}