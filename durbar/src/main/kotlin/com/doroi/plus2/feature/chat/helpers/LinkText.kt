package com.doroi.plus2.feature.chat.helpers

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.view.View
import android.widget.TextView
import android.widget.Toast

object LinkText {

    private const val LINK_COLOR = "#FF0B57D0"

    private val PHONE = Regex("(?<![\\w+])\\+?(?:\\(\\d{1,4}\\)[ .-]?)?\\d(?:[ .-]?\\d){6,14}(?!\\w)")
    private val DATE = Regex("^\\d{4}[-.]\\d{1,2}[-.]\\d{1,2}$|^\\d{1,2}[-.]\\d{1,2}[-.]\\d{4}$")

    private class WebSpan(private val url: String) : ClickableSpan() {
        override fun onClick(widget: View) {
            open(widget.context, url)
        }

        override fun updateDrawState(ds: TextPaint) {
            ds.color = Color.parseColor(LINK_COLOR)
            ds.isUnderlineText = true
        }
    }

    private class PhoneSpan(private val number: String) : ClickableSpan() {
        override fun onClick(widget: View) {
            dial(widget.context, number)
        }

        override fun updateDrawState(ds: TextPaint) {
            ds.color = Color.parseColor(LINK_COLOR)
            ds.isUnderlineText = true
        }
    }

    fun open(context: Context, url: String) {
        val intent = if (url.lowercase().startsWith("mailto:")) {
            Intent(Intent.ACTION_SENDTO, Uri.parse(url))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app found to open this link", Toast.LENGTH_SHORT).show()
        }
    }

    fun dial(context: Context, number: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app found to make a call", Toast.LENGTH_SHORT).show()
        }
    }

    fun bind(view: TextView, text: String, longClick: View.OnLongClickListener? = null) {
        val spannable = SpannableString(text)
        Linkify.addLinks(spannable, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES)
        val found = spannable.getSpans(0, spannable.length, URLSpan::class.java)

        val taken = ArrayList<IntArray>()
        var count = 0

        found.forEach { span ->
            val start = spannable.getSpanStart(span)
            val end = spannable.getSpanEnd(span)
            val url = span.url
            spannable.removeSpan(span)
            val lower = url.lowercase()
            if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")) {
                spannable.setSpan(WebSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                taken.add(intArrayOf(start, end))
                count++
            }
        }

        PHONE.findAll(text).forEach { match ->
            val start = match.range.first
            val end = match.range.last + 1
            if (taken.any { start < it[1] && end > it[0] }) return@forEach

            val raw = match.value
            val digits = raw.count { it.isDigit() }
            if (digits !in 7..15) return@forEach
            if (DATE.matches(raw)) return@forEach

            val number = (if (raw.startsWith("+")) "+" else "") + raw.filter { it.isDigit() }
            spannable.setSpan(PhoneSpan(number), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            taken.add(intArrayOf(start, end))
            count++
        }

        if (count == 0) {
            view.text = text
            view.movementMethod = null
            return
        }

        view.text = spannable
        view.setLinkTextColor(Color.parseColor(LINK_COLOR))
        view.movementMethod = LinkMovementMethod.getInstance()
        if (longClick != null) view.setOnLongClickListener(longClick)
    }
}