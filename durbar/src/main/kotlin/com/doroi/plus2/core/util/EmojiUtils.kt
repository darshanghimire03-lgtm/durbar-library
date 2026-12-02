package com.doroi.plus2.core.util

object EmojiUtils {

    private const val MAX_BIG = 6

    fun bigEmojiCount(text: String): Int {
        val t = text.trim()
        if (t.isEmpty() || t.length > 60) return 0

        var count = 0
        var pendingRegional = false
        var i = 0

        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)

            if (Character.isWhitespace(cp)) continue

            when {
                cp == 0x200D || cp == 0xFE0F || cp == 0x20E3 -> {}
                cp in 0x1F3FB..0x1F3FF -> {}
                cp in 0xE0020..0xE007F -> {}
                cp in 0x1F1E6..0x1F1FF -> {
                    if (pendingRegional) {
                        pendingRegional = false
                    } else {
                        pendingRegional = true
                        count++
                    }
                }
                isEmojiBase(cp) -> {
                    pendingRegional = false
                    count++
                }
                else -> return 0
            }
        }

        return if (count in 1..MAX_BIG) count else 0
    }

    fun sizeSp(count: Int): Float = when (count) {
        1 -> 56f
        2 -> 44f
        3 -> 36f
        else -> 28f
    }

    private fun isEmojiBase(cp: Int): Boolean =
        cp in 0x1F300..0x1FAFF ||
            cp in 0x1F000..0x1F2FF ||
            cp in 0x2600..0x27BF ||
            cp in 0x2B00..0x2BFF ||
            cp in 0x2300..0x23FF ||
            cp in 0x2194..0x2199 ||
            cp == 0x21A9 || cp == 0x21AA ||
            cp == 0x00A9 || cp == 0x00AE ||
            cp == 0x203C || cp == 0x2049 ||
            cp == 0x2122 || cp == 0x2139 ||
            cp == 0x3030 || cp == 0x303D ||
            cp == 0x3297 || cp == 0x3299
}