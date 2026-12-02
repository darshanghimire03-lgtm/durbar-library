package com.doroi.plus2.data.model

import java.util.Locale

data class NotePdf(
    val url: String = "",
    val name: String = "",
    val sizeBytes: Long = 0
)

data class NotePhoto(
    val url: String = ""
)

data class NoteYoutubeLink(
    val url: String = "",
    val videoId: String = "",
    val videoNumber: Int = 0
)

data class Note(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val pdfs: List<NotePdf> = emptyList(),
    val photos: List<NotePhoto> = emptyList(),
    val youtubeLinks: List<NoteYoutubeLink> = emptyList(),
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class UnitModel(
    val id: String = "",
    val name: String = "",
    val notes: Map<String, Note> = emptyMap(),
    val createdByRole: String = ""
) {
    companion object {
        private const val SUPER_ALLOWED_EMAIL = "darshanghimire03@gmail.com"

        fun resolveCreatorRole(user: User?, currentUserEmail: String?): String {
            val email = (user?.email ?: currentUserEmail).orEmpty().trim().lowercase(Locale.ROOT)
            if (email == SUPER_ALLOWED_EMAIL) return "moderator"

            val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
            return if (role == "professor") "professor" else "moderator"
        }

        fun canManage(user: User?, currentUserEmail: String?): Boolean {
            val email = (user?.email ?: currentUserEmail).orEmpty().trim().lowercase(Locale.ROOT)
            if (email == SUPER_ALLOWED_EMAIL) return true

            val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
            return role == "professor" || role == "moderator"
        }

        fun canManageSubject(user: User?, currentUserEmail: String?, subjectName: String): Boolean {
            val email = (user?.email ?: currentUserEmail).orEmpty().trim().lowercase(Locale.ROOT)
            if (email == SUPER_ALLOWED_EMAIL) return true

            val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
            if (role != "professor" && role != "moderator") return false

            if (role == "professor") return true

            val assigned = user?.assignedSubject.orEmpty().trim()
            if (assigned.isEmpty()) return false

            return assigned.equals(subjectName.trim(), ignoreCase = true)
        }

        fun canManageNotice(user: User?, currentUserEmail: String?): Boolean {
            val email = (user?.email ?: currentUserEmail).orEmpty().trim().lowercase(Locale.ROOT)
            if (email == SUPER_ALLOWED_EMAIL) return true

            val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
            return role == "professor" || role == "moderator" || role == "monitor"
        }

        fun isSuperUser(user: User?, currentUserEmail: String?): Boolean {
            val email = (user?.email ?: currentUserEmail).orEmpty().trim().lowercase(Locale.ROOT)
            return email == SUPER_ALLOWED_EMAIL
        }

        fun isSubjectRestricted(user: User?, currentUserEmail: String?): Boolean {
            if (isSuperUser(user, currentUserEmail)) return false
            val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
            return role == "professor" || role == "moderator"
        }

        fun canManageMockSubject(user: User?, currentUserEmail: String?, subjectName: String): Boolean {
            if (isSuperUser(user, currentUserEmail)) return true
            if (!isSubjectRestricted(user, currentUserEmail)) return false

            val assigned = user?.assignedSubject.orEmpty().trim()
            if (assigned.isEmpty()) return false

            return assigned.equals(subjectName.trim(), ignoreCase = true)
        }
    }
}