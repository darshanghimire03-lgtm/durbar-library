package com.doroi.plus2.data.model

data class ProfInvite(
    val accessToken: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val creatorUid: String = ""
)

data class StudentInvite(
    val token: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val creatorUid: String = ""
)