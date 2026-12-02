package com.doroi.plus2.data.model

import com.doroi.plus2.core.util.Constants

object ClassSection {
    const val DEFAULT_CLASS = "11"
    val SECTIONS = listOf("A", "B")

    fun label(section: String): String = "Class $DEFAULT_CLASS $section"

    fun isValid(classLevel: String, section: String): Boolean {
        return classLevel == DEFAULT_CLASS && section in SECTIONS
    }

    fun requiresSection(role: String): Boolean {
        return when (role.trim().lowercase()) {
            "",
            Constants.ROLE_STUDENT,
            Constants.ROLE_CAPTAIN,
            Constants.ROLE_MODERATOR -> true
            else -> false
        }
    }
}