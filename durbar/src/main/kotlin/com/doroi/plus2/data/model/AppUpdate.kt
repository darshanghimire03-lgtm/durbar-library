package com.doroi.plus2.data.model

data class AppUpdate(
    val versionName: String = "",
    val versionCode: Long = 0L,
    val packageName: String = "",
    val downloadUrl: String = "",
    val whatsNew: String = "",
    val updatedAt: Long = 0L
)