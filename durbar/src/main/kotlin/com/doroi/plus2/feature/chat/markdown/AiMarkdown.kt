package com.doroi.plus2.feature.chat.markdown

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan

object AiMarkdown {

    private const val FLAG = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    private val heading = Regex("^(#{1,6})\\s+(.*)$")
    private val bullet = Regex("^\\s*[-*+]\\s+(.*)$")
    private val inline = Regex(
        "\\*\\*(.+?)\\*\\*|`([^`\\n]+)`|\\*(?!\\s)([^*\\n]+?)(?<!\\s)\\*|\\[([^\\]\\n]+)]\\(([^)\\n]+)\\)"
    )

    fun render(source: String): CharSequence {
        val out = SpannableStringBuilder()
        var inCode = false
        val code = StringBuilder()

        source.replace("\r\n", "\n").split("\n").forEach { line ->
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                if (inCode) {
                    appendCode(out, code.toString().trimEnd('\n'))
                    code.setLength(0)
                    inCode = false
                } else {
                    inCode = true
                }
                return@forEach
            }

            if (inCode) {
                code.append(line).append('\n')
                return@forEach
            }

            val h = heading.matchEntire(trimmed)
            when {
                h != null -> {
                    val level = h.groupValues[1].length
                    val start = out.length
                    appendInline(out, h.groupValues[2])
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, FLAG)
                    val scale = when (level) {
                        1 -> 1.3f
                        2 -> 1.18f
                        else -> 1.08f
                    }
                    out.setSpan(RelativeSizeSpan(scale), start, out.length, FLAG)
                    out.append('\n')
                }
                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    out.append("────────\n")
                }
                trimmed.startsWith(">") -> {
                    val start = out.length
                    appendInline(out, trimmed.removePrefix(">").trim())
                    out.setSpan(StyleSpan(Typeface.ITALIC), start, out.length, FLAG)
                    out.append('\n')
                }
                else -> {
                    val b = bullet.matchEntire(line)
                    if (b != null) {
                        out.append("•  ")
                        appendInline(out, b.groupValues[1])
                    } else {
                        appendInline(out, line)
                    }
                    out.append('\n')
                }
            }
        }

        if (inCode && code.isNotEmpty()) appendCode(out, code.toString().trimEnd('\n'))

        while (out.isNotEmpty() && out[out.length - 1] == '\n') {
            out.delete(out.length - 1, out.length)
        }
        return out
    }

    private fun appendCode(out: SpannableStringBuilder, code: String) {
        val start = out.length
        out.append(code)
        out.setSpan(TypefaceSpan("monospace"), start, out.length, FLAG)
        out.setSpan(BackgroundColorSpan(0x14000000), start, out.length, FLAG)
        out.setSpan(RelativeSizeSpan(0.92f), start, out.length, FLAG)
        out.append('\n')
    }

    private fun appendInline(out: SpannableStringBuilder, text: String) {
        var last = 0
        inline.findAll(text).forEach { m ->
            out.append(text, last, m.range.first)
            val start = out.length
            when {
                m.groups[1] != null -> {
                    out.append(m.groupValues[1])
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, FLAG)
                }
                m.groups[2] != null -> {
                    out.append(m.groupValues[2])
                    out.setSpan(TypefaceSpan("monospace"), start, out.length, FLAG)
                    out.setSpan(BackgroundColorSpan(0x1F000000), start, out.length, FLAG)
                }
                m.groups[3] != null -> {
                    out.append(m.groupValues[3])
                    out.setSpan(StyleSpan(Typeface.ITALIC), start, out.length, FLAG)
                }
                else -> {
                    out.append(m.groupValues[4])
                    out.setSpan(UnderlineSpan(), start, out.length, FLAG)
                    out.setSpan(ForegroundColorSpan(Color.parseColor("#FF1E3A8A")), start, out.length, FLAG)
                }
            }
            last = m.range.last + 1
        }
        out.append(text, last, text.length)
    }
}