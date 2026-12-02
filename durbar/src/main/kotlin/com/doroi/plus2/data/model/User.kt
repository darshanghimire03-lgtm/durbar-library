package com.doroi.plus2.data.model

data class User(
    val uid: String = "",
    val email: String = "",
    val fullName: String = "",
    val profileImageUrl: String = "",
    val role: String = "student",
    val phone: String = "",
    val gender: String = "",
    val assignedSubject: String = "",
    val classLevel: String = ClassSection.DEFAULT_CLASS,
    val section: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val bannerUrl: String = "",
    val bio: String = "",
    val chats: List<String> = emptyList()
)