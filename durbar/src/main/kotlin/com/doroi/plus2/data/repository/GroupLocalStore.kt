package com.doroi.plus2.data.repository

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import com.doroi.plus2.data.model.Message
import org.json.JSONArray
import java.util.concurrent.Executors

object GroupLocalStore {

    data class Summary(val groupId: String, val last: Message, val unread: Int)

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun values(groupId: String, m: Message): ContentValues = ContentValues().apply {
        put("id", m.id)
        put("groupId", groupId)
        put("senderId", m.senderId)
        put("text", m.text)
        put("img", m.imgJson())
        put("seenBy", JSONArray(m.seenBy).toString())
        put("sentAt", m.sentAt)
        put("replyTo", m.replyTo)
        put("editedAt", m.editedAt)
    }

    private fun seenFrom(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun merge(
        store: LocalChatStore,
        groupId: String,
        messages: List<Message>,
        limit: Int,
        onDone: () -> Unit = {}
    ) {
        if (groupId.isBlank()) return
        val snapshot = messages.filter { it.id.isNotBlank() }
        val windowFull = messages.size >= limit
        worker.execute {
            try {
                val db = store.writableDatabase
                db.beginTransaction()
                try {
                    if (windowFull && snapshot.isNotEmpty()) {
                        val from = snapshot.minOf { it.sentAt }
                        db.delete("group_messages", "groupId = ? AND sentAt >= $from", arrayOf(groupId))
                    } else {
                        db.delete("group_messages", "groupId = ?", arrayOf(groupId))
                    }
                    snapshot.forEach {
                        db.insertWithOnConflict(
                            "group_messages",
                            null,
                            values(groupId, it),
                            SQLiteDatabase.CONFLICT_REPLACE
                        )
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (e: Exception) {
            }
            main.post { onDone() }
        }
    }

    fun loadSummaries(
        store: LocalChatStore,
        me: String,
        hiddenAt: (String) -> Long,
        callback: (Map<String, Summary>) -> Unit
    ) {
        worker.execute {
            val last = HashMap<String, Message>()
            val unread = HashMap<String, Int>()
            try {
                store.readableDatabase.rawQuery(
                    "SELECT groupId, id, senderId, text, img, seenBy, sentAt, replyTo, editedAt " +
                        "FROM group_messages ORDER BY sentAt ASC, id ASC",
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        val groupId = c.getString(0).orEmpty()
                        val sentAt = c.getLong(6)
                        if (sentAt <= hiddenAt(groupId)) continue
                        val seenBy = seenFrom(c.getString(5).orEmpty())
                        val message = Message(
                            id = c.getString(1).orEmpty(),
                            senderId = c.getString(2).orEmpty(),
                            text = c.getString(3).orEmpty(),
                            img = Message.imgFromJson(c.getString(4).orEmpty()),
                            seenBy = seenBy,
                            sentAt = sentAt,
                            replyTo = c.getString(7).orEmpty(),
                            editedAt = c.getLong(8)
                        )
                        last[groupId] = message
                        if (message.senderId != me && me !in seenBy) {
                            unread[groupId] = (unread[groupId] ?: 0) + 1
                        }
                    }
                }
            } catch (e: Exception) {
            }
            val result = HashMap<String, Summary>()
            last.forEach { (id, message) -> result[id] = Summary(id, message, unread[id] ?: 0) }
            main.post { callback(result) }
        }
    }
}