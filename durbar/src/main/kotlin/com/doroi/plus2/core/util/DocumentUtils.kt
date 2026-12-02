package com.doroi.plus2.core.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.util.Locale

object DocumentUtils {

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot == -1 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun mimeTypeFor(name: String): String {
        return when (extensionOf(name)) {
            "pdf" -> "application/pdf"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            else -> "*/*"
        }
    }

    fun labelFor(name: String): String {
        return when (extensionOf(name)) {
            "pdf" -> "PDF"
            "doc", "docx" -> "WORD"
            else -> "FILE"
        }
    }

    fun cleanTitle(name: String): String {
        val ext = extensionOf(name)
        return if (ext.isNotEmpty()) name.removeSuffix(".$ext").removeSuffix(".${ext.uppercase(Locale.ROOT)}") else name
    }

    fun openExternally(context: Context, url: String, name: String) {
        if (url.isBlank()) {
            Toast.makeText(context, "File link is not available", Toast.LENGTH_SHORT).show()
            return
        }
        val mimeType = mimeTypeFor(name)
        try {
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType(Uri.parse(url), mimeType)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(intent, "Open with")
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (e: Exception) {
            try {
                val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallbackIntent)
            } catch (e2: Exception) {
                Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val PICKER_MIME_TYPES: Array<String> = arrayOf(
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    )
}