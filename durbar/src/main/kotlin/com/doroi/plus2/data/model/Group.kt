package com.doroi.plus2.data.model

import com.doroi.plus2.core.util.Constants

data class Group(
    val groupId: String = "",
    val name: String = "",
    val profileUrl: String = "",
    val uid: List<String> = emptyList(),
    val admin: List<String> = emptyList(),
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

object GroupRules {
    fun canCreate(role: String): Boolean {
        return when (role.trim().lowercase()) {
            Constants.ROLE_PROFESSOR,
            Constants.ROLE_MODERATOR,
            Constants.ROLE_CAPTAIN -> true
            else -> false
        }
    }
}