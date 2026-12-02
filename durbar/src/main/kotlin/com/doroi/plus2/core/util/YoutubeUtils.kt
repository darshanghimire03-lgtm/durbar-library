package com.doroi.plus2.core.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.regex.Pattern

object YoutubeUtils {

    private val ID_PATTERN = Pattern.compile(
        "(?:youtube\\.com/(?:watch\\?v=|shorts/|embed/)|youtu\\.be/)([a-zA-Z0-9_-]{11})"
    )

    fun extractVideoId(url: String): String? {
        val matcher = ID_PATTERN.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    fun isValidYoutubeUrl(url: String): Boolean = extractVideoId(url) != null

    fun thumbnailUrl(videoId: String): String =
        "https://img.youtube.com/vi/$videoId/hqdefault.jpg"

    fun openInYoutube(context: Context, videoId: String) {
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId"))
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/watch?v=$videoId")
        )
        try {
            context.startActivity(appIntent)
        } catch (e: Exception) {
            context.startActivity(webIntent)
        }
    }
}