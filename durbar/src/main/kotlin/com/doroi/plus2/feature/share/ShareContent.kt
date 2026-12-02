package com.doroi.plus2.feature.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Patterns

object ShareContent {

    enum class Kind { IMAGE, VIDEO, FILE }

    data class Item(val uri: Uri, val kind: Kind)

    fun kindOf(context: Context, uri: Uri): Kind {
        val mime = try {
            context.contentResolver.getType(uri).orEmpty()
        } catch (e: Exception) {
            ""
        }
        return when {
            mime.startsWith("image/") -> Kind.IMAGE
            mime.startsWith("video/") -> Kind.VIDEO
            else -> Kind.FILE
        }
    }

    fun hasLink(text: String): Boolean = Patterns.WEB_URL.matcher(text).find()

    fun describe(text: String, items: List<Item>): String {
        val parts = ArrayList<String>()
        val images = items.count { it.kind == Kind.IMAGE }
        val videos = items.count { it.kind == Kind.VIDEO }
        val files = items.count { it.kind == Kind.FILE }
        if (images > 0) parts.add(if (images == 1) "1 photo" else "$images photos")
        if (videos > 0) parts.add(if (videos == 1) "1 video" else "$videos videos")
        if (files > 0) parts.add(if (files == 1) "1 file" else "$files files")
        if (text.isNotBlank()) parts.add(if (hasLink(text)) "Link" else "Text")
        return parts.joinToString(" + ")
    }

    fun attachUris(intent: Intent, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val clip = ClipData.newRawUri("shared", uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun readUris(intent: Intent): List<Uri> {
        val clip = intent.clipData ?: return emptyList()
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
    }

    fun isShare(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_SEND || intent?.action == Intent.ACTION_SEND_MULTIPLE

    fun textFrom(intent: Intent): String {
        val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().trim()
        return if (subject.isNotBlank() && body.isNotBlank() && !body.contains(subject)) {
            "$subject\n$body"
        } else {
            body
        }
    }

    @Suppress("DEPRECATION")
    fun streamUrisFrom(intent: Intent): List<Uri> {
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                }
                list.orEmpty()
            }
            else -> emptyList()
        }
    }
}