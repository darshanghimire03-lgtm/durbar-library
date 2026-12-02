package com.doroi.plus2.data.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Handler
import android.os.Looper
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class LocalChatStore private constructor(context: Context, val uid: String) :
    SQLiteOpenHelper(context.applicationContext, "durbar_chat_$uid.db", null, 3) {

    data class Summary(val chatId: String, val last: Message, val unread: Int)

    companion object {
        private const val MSG_COLS =
            "id, senderId, text, imgUrl, isSeen, isDelivered, sentAt, replyTo, editedAt"
        private const val MSG_COLS_M =
            "m.id, m.senderId, m.text, m.imgUrl, m.isSeen, m.isDelivered, m.sentAt, m.replyTo, m.editedAt"
        private const val VISIBLE = "id NOT IN (SELECT id FROM hidden_messages)"

        @Volatile
        private var instance: LocalChatStore? = null

        fun get(context: Context, uid: String): LocalChatStore {
            val current = instance
            if (current != null && current.uid == uid) return current
            return synchronized(this) {
                val again = instance
                if (again != null && again.uid == uid) {
                    again
                } else {
                    LocalChatStore(context, uid).also { instance = it }
                }
            }
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val ping = Runnable { listeners.forEach { it() } }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE messages (" +
                "id TEXT PRIMARY KEY, " +
                "chatId TEXT NOT NULL, " +
                "senderId TEXT NOT NULL DEFAULT '', " +
                "text TEXT NOT NULL DEFAULT '', " +
                "imgUrl TEXT NOT NULL DEFAULT '', " +
                "isSeen INTEGER NOT NULL DEFAULT 0, " +
                "isDelivered INTEGER NOT NULL DEFAULT 0, " +
                "sentAt INTEGER NOT NULL DEFAULT 0, " +
                "replyTo TEXT NOT NULL DEFAULT '', " +
                "editedAt INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX idx_messages_chat_time ON messages (chatId, sentAt)")
        db.execSQL("CREATE TABLE hidden_messages (id TEXT PRIMARY KEY)")
        db.execSQL(
            "CREATE TABLE users (" +
                "uid TEXT PRIMARY KEY, " +
                "name TEXT NOT NULL DEFAULT '', " +
                "photo TEXT NOT NULL DEFAULT '', " +
                "role TEXT NOT NULL DEFAULT '', " +
                "section TEXT NOT NULL DEFAULT '', " +
                "phone TEXT NOT NULL DEFAULT '', " +
                "chats TEXT NOT NULL DEFAULT '')"
        )
        createGroupTable(db)
    }

    private fun createGroupTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS group_messages (" +
                "id TEXT PRIMARY KEY, " +
                "groupId TEXT NOT NULL, " +
                "senderId TEXT NOT NULL DEFAULT '', " +
                "text TEXT NOT NULL DEFAULT '', " +
                "img TEXT NOT NULL DEFAULT '', " +
                "seenBy TEXT NOT NULL DEFAULT '', " +
                "sentAt INTEGER NOT NULL DEFAULT 0, " +
                "replyTo TEXT NOT NULL DEFAULT '', " +
                "editedAt INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_group_messages_time ON group_messages (groupId, sentAt)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS messages")
            db.execSQL("DROP TABLE IF EXISTS hidden_messages")
            db.execSQL("DROP TABLE IF EXISTS users")
            onCreate(db)
            return
        }
        createGroupTable(db)
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun changed() {
        main.removeCallbacks(ping)
        main.postDelayed(ping, 40L)
    }

    private fun async(block: () -> Unit) {
        worker.execute {
            try {
                block()
            } catch (e: Exception) {
            }
        }
    }

    private fun cleanHidden(db: SQLiteDatabase) {
        db.execSQL("DELETE FROM hidden_messages WHERE id NOT IN (SELECT id FROM messages)")
    }

    private fun messageValues(chatId: String, m: Message): ContentValues = ContentValues().apply {
        put("id", m.id)
        put("chatId", chatId)
        put("senderId", m.senderId)
        put("text", m.text)
        put("imgUrl", m.imgJson())
        put("isSeen", if (m.isSeen) 1 else 0)
        put("isDelivered", if (m.isDelivered || m.isSeen) 1 else 0)
        put("sentAt", m.sentAt)
        put("replyTo", m.replyTo)
        put("editedAt", m.editedAt)
    }

    private fun readMessage(c: Cursor): Message = Message(
        id = c.getString(0).orEmpty(),
        senderId = c.getString(1).orEmpty(),
        text = c.getString(2).orEmpty(),
        img = Message.imgFromJson(c.getString(3).orEmpty()),
        isSeen = c.getInt(4) == 1,
        isDelivered = c.getInt(5) == 1,
        sentAt = c.getLong(6),
        replyTo = c.getString(7).orEmpty(),
        editedAt = c.getLong(8)
    )

    fun upsertMessage(chatId: String, message: Message) {
        async {
            writableDatabase.insertWithOnConflict(
                "messages",
                null,
                messageValues(chatId, message),
                SQLiteDatabase.CONFLICT_REPLACE
            )
            changed()
        }
    }

    fun hideMessage(id: String) {
        async {
            writableDatabase.execSQL("INSERT OR IGNORE INTO hidden_messages (id) VALUES (?)", arrayOf(id))
            changed()
        }
    }

    fun deleteMessage(id: String) {
        async {
            val db = writableDatabase
            val n = db.delete("messages", "id = ?", arrayOf(id))
            db.delete("hidden_messages", "id = ?", arrayOf(id))
            if (n > 0) changed()
        }
    }

    fun deleteChat(chatId: String) {
        async {
            val db = writableDatabase
            val n = db.delete("messages", "chatId = ?", arrayOf(chatId))
            cleanHidden(db)
            if (n > 0) changed()
        }
    }

    fun deleteExpired(cutoff: Long) {
        async {
            val db = writableDatabase
            val n = db.delete("messages", "sentAt > 0 AND sentAt < $cutoff", null)
            if (n > 0) {
                cleanHidden(db)
                changed()
            }
        }
    }

    fun retainChats(ids: Set<String>) {
        async {
            val db = writableDatabase
            val n = if (ids.isEmpty()) {
                db.delete("messages", null, null)
            } else {
                val marks = ids.joinToString(",") { "?" }
                db.delete("messages", "chatId NOT IN ($marks)", ids.toTypedArray())
            }
            if (n > 0) {
                cleanHidden(db)
                changed()
            }
        }
    }

    private fun groupValues(groupId: String, m: Message): ContentValues = ContentValues().apply {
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

    private fun seenFromJson(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun replaceGroupMessages(groupId: String, messages: List<Message>) {
        if (groupId.isBlank()) return
        val snapshot = messages.toList()
        async {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete("group_messages", "groupId = ?", arrayOf(groupId))
                snapshot.filter { it.id.isNotBlank() }.forEach {
                    db.insertWithOnConflict(
                        "group_messages",
                        null,
                        groupValues(groupId, it),
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun loadGroupMessages(groupId: String, callback: (List<Message>) -> Unit) {
        worker.execute {
            val out = ArrayList<Message>()
            try {
                readableDatabase.rawQuery(
                    "SELECT id, senderId, text, img, seenBy, sentAt, replyTo, editedAt " +
                        "FROM group_messages WHERE groupId = ? ORDER BY sentAt ASC, id ASC",
                    arrayOf(groupId)
                ).use { c ->
                    while (c.moveToNext()) {
                        out.add(
                            Message(
                                id = c.getString(0).orEmpty(),
                                senderId = c.getString(1).orEmpty(),
                                text = c.getString(2).orEmpty(),
                                img = Message.imgFromJson(c.getString(3).orEmpty()),
                                seenBy = seenFromJson(c.getString(4).orEmpty()),
                                sentAt = c.getLong(5),
                                replyTo = c.getString(6).orEmpty(),
                                editedAt = c.getLong(7)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
            }
            main.post { callback(out) }
        }
    }

    fun deleteGroupMessages(groupId: String) {
        async {
            writableDatabase.delete("group_messages", "groupId = ?", arrayOf(groupId))
        }
    }

    fun syncAnchor(chatId: String, callback: (Long) -> Unit) {
        worker.execute {
            var anchor = 0L
            try {
                readableDatabase.rawQuery(
                    "SELECT MAX(sentAt), MIN(CASE WHEN isSeen = 0 THEN sentAt END) " +
                        "FROM messages WHERE chatId = ?",
                    arrayOf(chatId)
                ).use { c ->
                    if (c.moveToFirst()) {
                        val last = if (c.isNull(0)) 0L else c.getLong(0)
                        val pending = if (c.isNull(1)) 0L else c.getLong(1)
                        anchor = when {
                            last <= 0L -> 0L
                            pending in 1L..last -> pending
                            else -> last
                        }
                    }
                }
            } catch (e: Exception) {
                anchor = 0L
            }
            main.post { callback(anchor) }
        }
    }

    fun loadMessages(chatId: String, cutoff: Long, callback: (List<Message>) -> Unit) {
        worker.execute {
            val out = ArrayList<Message>()
            try {
                readableDatabase.rawQuery(
                    "SELECT $MSG_COLS FROM messages " +
                        "WHERE chatId = ? AND sentAt >= $cutoff AND $VISIBLE " +
                        "ORDER BY sentAt ASC, id ASC",
                    arrayOf(chatId)
                ).use { c ->
                    while (c.moveToNext()) out.add(readMessage(c))
                }
            } catch (e: Exception) {
            }
            main.post { callback(out) }
        }
    }

    fun loadSummaries(me: String, cutoff: Long, callback: (Map<String, Summary>) -> Unit) {
        worker.execute {
            val last = HashMap<String, Message>()
            val unread = HashMap<String, Int>()
            try {
                readableDatabase.rawQuery(
                    "SELECT $MSG_COLS_M, m.chatId FROM messages m " +
                        "WHERE m.sentAt >= $cutoff " +
                        "AND m.id NOT IN (SELECT id FROM hidden_messages) " +
                        "AND m.sentAt = (" +
                        "SELECT MAX(x.sentAt) FROM messages x " +
                        "WHERE x.chatId = m.chatId AND x.sentAt >= $cutoff " +
                        "AND x.id NOT IN (SELECT id FROM hidden_messages))",
                    null
                ).use { c ->
                    while (c.moveToNext()) last[c.getString(9).orEmpty()] = readMessage(c)
                }
                readableDatabase.rawQuery(
                    "SELECT chatId, COUNT(*) FROM messages " +
                        "WHERE senderId != ? AND isSeen = 0 AND sentAt >= $cutoff AND $VISIBLE " +
                        "GROUP BY chatId",
                    arrayOf(me)
                ).use { c ->
                    while (c.moveToNext()) unread[c.getString(0).orEmpty()] = c.getInt(1)
                }
            } catch (e: Exception) {
            }
            val result = HashMap<String, Summary>()
            last.forEach { (chatId, message) ->
                result[chatId] = Summary(chatId, message, unread[chatId] ?: 0)
            }
            main.post { callback(result) }
        }
    }

    fun searchChats(query: String, cutoff: Long, callback: (Set<String>) -> Unit) {
        worker.execute {
            val ids = HashSet<String>()
            try {
                val like = "%" + query
                    .replace("\\", "\\\\")
                    .replace("%", "\\%")
                    .replace("_", "\\_") + "%"
                readableDatabase.rawQuery(
                    "SELECT DISTINCT chatId FROM messages " +
                        "WHERE sentAt >= $cutoff AND $VISIBLE AND text LIKE ? ESCAPE '\\'",
                    arrayOf(like)
                ).use { c ->
                    while (c.moveToNext()) ids.add(c.getString(0).orEmpty())
                }
            } catch (e: Exception) {
            }
            main.post { callback(ids) }
        }
    }

    private fun userValues(u: User): ContentValues = ContentValues().apply {
        put("uid", u.uid)
        put("name", u.fullName)
        put("photo", u.profileImageUrl)
        put("role", u.role)
        put("section", u.section)
        put("phone", u.phone)
        put("chats", u.chats.joinToString(","))
    }

    private fun readUser(c: Cursor): User = User(
        uid = c.getString(0).orEmpty(),
        fullName = c.getString(1).orEmpty(),
        profileImageUrl = c.getString(2).orEmpty(),
        role = c.getString(3).orEmpty().ifBlank { "student" },
        section = c.getString(4).orEmpty(),
        phone = c.getString(5).orEmpty(),
        chats = c.getString(6).orEmpty().split(",").filter { it.isNotBlank() }
    )

    fun saveUser(user: User) {
        if (user.uid.isBlank()) return
        async {
            writableDatabase.insertWithOnConflict(
                "users",
                null,
                userValues(user),
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    fun saveUsers(users: List<User>) {
        async {
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete("users", null, null)
                users.filter { it.uid.isNotBlank() }.forEach {
                    db.insertWithOnConflict("users", null, userValues(it), SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    fun loadUsers(callback: (List<User>) -> Unit) {
        worker.execute {
            val out = ArrayList<User>()
            try {
                readableDatabase.rawQuery(
                    "SELECT uid, name, photo, role, section, phone, chats FROM users",
                    null
                ).use { c ->
                    while (c.moveToNext()) out.add(readUser(c))
                }
            } catch (e: Exception) {
            }
            main.post { callback(out) }
        }
    }

    fun loadUser(uid: String, callback: (User?) -> Unit) {
        worker.execute {
            var user: User? = null
            try {
                readableDatabase.rawQuery(
                    "SELECT uid, name, photo, role, section, phone, chats FROM users WHERE uid = ?",
                    arrayOf(uid)
                ).use { c ->
                    if (c.moveToFirst()) user = readUser(c)
                }
            } catch (e: Exception) {
            }
            main.post { callback(user) }
        }
    }

    fun userNow(uid: String): User? {
        return try {
            readableDatabase.rawQuery(
                "SELECT uid, name, photo, role, section, phone, chats FROM users WHERE uid = ?",
                arrayOf(uid)
            ).use { c ->
                if (c.moveToFirst()) readUser(c) else null
            }
        } catch (e: Exception) {
            null
        }
    }
}