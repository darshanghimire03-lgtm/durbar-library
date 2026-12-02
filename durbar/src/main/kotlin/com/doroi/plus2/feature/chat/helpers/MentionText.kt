package com.doroi.plus2.feature.chat.helpers

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.TextView

object MentionText {

    private val COLOR = Color.parseColor("#FF0B57D0")

    fun apply(view: TextView, names: List<String>) {
        if (names.isEmpty()) return
        val plain = view.text?.toString().orEmpty()
        if (plain.indexOf('@') < 0) return

        val taken = BooleanArray(plain.length)
        val ranges = ArrayList<IntArray>()

        names.distinct().sortedByDescending { it.length }.forEach { name ->
            val token = "@$name"
            var from = plain.indexOf(token, 0, true)
            while (from >= 0) {
                val end = from + token.length
                val startOk = from == 0 || !plain[from - 1].isLetterOrDigit()
                val endOk = end >= plain.length || !plain[end].isLetterOrDigit()
                var free = true
                for (i in from until end) {
                    if (taken[i]) {
                        free = false
                        break
                    }
                }
                if (startOk && endOk && free) {
                    for (i in from until end) taken[i] = true
                    ranges.add(intArrayOf(from, end))
                }
                from = plain.indexOf(token, end, true)
            }
        }

        if (ranges.isEmpty()) return

        val spannable = SpannableString(view.text)
        ranges.forEach { range ->
            spannable.setSpan(
                ForegroundColorSpan(COLOR),
                range[0],
                range[1],
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            spannable.setSpan(
                StyleSpan(Typeface.BOLD),
                range[0],
                range[1],
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        view.text = spannable
    }
}