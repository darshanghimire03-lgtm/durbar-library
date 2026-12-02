package com.doroi.plus2.data.model

object PostPrivacy {
    const val EVERYONE = "everyone"
    const val SECTION = "section"
}

data class Post(
    val postId: String = "",
    val authorUid: String = "",
    val text: String = "",
    val photos: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val privacy: String = PostPrivacy.EVERYONE,
    val likes: Map<String, Boolean> = emptyMap(),
    val comments: Map<String, Comment> = emptyMap()
) {
    fun isVisibleTo(viewerUid: String?): Boolean = true
}