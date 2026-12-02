package com.doroi.plus2.data.model

object SectionSet {
    private val letterToken = Regex("(?<![A-Z])[A-Z](?![A-Z])")

    fun parse(raw: String?): Set<String> {
        val text = raw.orEmpty().trim().uppercase()
        if (text.isEmpty()) return emptySet()
        return letterToken.findAll(text)
            .map { it.value }
            .filter { it in ClassSection.SECTIONS }
            .toSet()
    }

    fun encode(sections: Collection<String>): String {
        return sections
            .map { it.trim().uppercase() }
            .filter { it in ClassSection.SECTIONS }
            .distinct()
            .sorted()
            .joinToString(",")
    }
}

object PostAudience {
    private const val SECTION_WORD = "section"

    fun forSection(section: String): String = "$SECTION_WORD:" + section.trim().uppercase()

    fun isSectionOnly(privacy: String): Boolean {
        return privacy.trim().lowercase().startsWith(SECTION_WORD)
    }

    fun targetSections(privacy: String): Set<String> {
        val trimmed = privacy.trim()
        if (!trimmed.lowercase().startsWith(SECTION_WORD)) return emptySet()
        return SectionSet.parse(trimmed.substring(SECTION_WORD.length))
    }

    fun normalize(privacy: String): String {
        if (!isSectionOnly(privacy)) return PostPrivacy.EVERYONE
        val targets = targetSections(privacy)
        if (targets.isNotEmpty() && targets.containsAll(ClassSection.SECTIONS)) {
            return PostPrivacy.EVERYONE
        }
        return privacy
    }

    fun needsAuthorLookup(privacy: String): Boolean {
        val value = normalize(privacy)
        return isSectionOnly(value) && targetSections(value).isEmpty()
    }

    fun isVisible(
        privacy: String,
        authorUid: String,
        viewerUid: String?,
        viewerSections: Set<String>,
        authorSections: Set<String>?
    ): Boolean {
        val value = normalize(privacy)
        if (!isSectionOnly(value)) return true
        if (viewerUid != null && viewerUid == authorUid) return true

        val targets = targetSections(value).ifEmpty { authorSections ?: return false }

        if (targets.isEmpty() || viewerSections.isEmpty()) return false
        return viewerSections.any { it in targets }
    }
}