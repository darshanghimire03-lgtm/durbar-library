package com.doroi.plus2.data.model

data class ChatItem(
    val uid: String,
    val name: String,
    val photoUrl: String,
    val subtitle: String,
    val time: String,
    val unreadCount: Int,
    val tick: Int = TICK_NONE,
    val isGroup: Boolean = false,
    val isAi: Boolean = false,
    val chatId: String = "",
    val muted: Boolean = false,
    val markedUnread: Boolean = false
) {
    val hasUnread: Boolean get() = unreadCount > 0 || markedUnread
    val badgeValue: Int get() = if (unreadCount > 0) unreadCount else if (markedUnread) 1 else 0

    companion object {
        const val TICK_NONE = 0
        const val TICK_SENT = 1
        const val TICK_DELIVERED = 2
        const val TICK_SEEN = 3
    }
}