package com.doroi.plus2.core.util

import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request

enum class LinkPreviewType {
    YOUTUBE, TIKTOK, FACEBOOK, GENERIC
}

data class LinkPreviewData(
    val url: String,
    val type: LinkPreviewType,
    val title: String,
    val imageUrl: String,
    val siteName: String
)

object LinkPreviewUtils {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val cache = mutableMapOf<String, LinkPreviewData>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val titleTagPattern = Pattern.compile(
        "<title[^>]*>(.*?)</title>",
        Pattern.CASE_INSENSITIVE or Pattern.DOTALL
    )
    private val ogTitlePattern = Pattern.compile(
        "<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"'](.*?)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ogTitlePatternAlt = Pattern.compile(
        "<meta[^>]+content=[\"'](.*?)[\"'][^>]+property=[\"']og:title[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ogImagePattern = Pattern.compile(
        "<meta[^>]+property=[\"']og:image[\"'][^>]+content=[\"'](.*?)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ogImagePatternAlt = Pattern.compile(
        "<meta[^>]+content=[\"'](.*?)[\"'][^>]+property=[\"']og:image[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val ogSiteNamePattern = Pattern.compile(
        "<meta[^>]+property=[\"']og:site_name[\"'][^>]+content=[\"'](.*?)[\"']",
        Pattern.CASE_INSENSITIVE
    )

    fun detectType(url: String): LinkPreviewType {
        val host = try {
            java.net.URI(url).host?.lowercase() ?: ""
        } catch (e: Exception) {
            ""
        }
        return when {
            host.contains("youtube.com") || host.contains("youtu.be") -> LinkPreviewType.YOUTUBE
            host.contains("tiktok.com") -> LinkPreviewType.TIKTOK
            host.contains("facebook.com") || host.contains("fb.watch") -> LinkPreviewType.FACEBOOK
            else -> LinkPreviewType.GENERIC
        }
    }

    private fun youtubeVideoId(url: String): String? {
        val patterns = listOf(
            Pattern.compile("(?:youtube\\.com/watch\\?v=|youtube\\.com/shorts/|youtu\\.be/)([\\w-]{11})")
        )
        for (p in patterns) {
            val m = p.matcher(url)
            if (m.find()) return m.group(1)
        }
        return null
    }

    private fun faviconUrl(url: String): String {
        val host = try {
            java.net.URI(url).host ?: ""
        } catch (e: Exception) {
            ""
        }
        return "https://www.google.com/s2/favicons?sz=128&domain=$host"
    }

    private fun decodeHtmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .trim()
    }

    fun fetchPreview(url: String, onResult: (LinkPreviewData?) -> Unit) {
        cache[url]?.let {
            onResult(it)
            return
        }

        val type = detectType(url)

        if (type == LinkPreviewType.YOUTUBE) {
            val videoId = youtubeVideoId(url)
            if (videoId != null) {
                val thumb = "https://img.youtube.com/vi/$videoId/hqdefault.jpg"
                fetchOgTitle(url) { title ->
                    val data = LinkPreviewData(
                        url = url,
                        type = LinkPreviewType.YOUTUBE,
                        title = title ?: "YouTube Video",
                        imageUrl = thumb,
                        siteName = "YouTube"
                    )
                    cache[url] = data
                    onResult(data)
                }
                return
            }
        }

        fetchOgData(url) { title, image, siteName ->
            val fallbackSite = when (type) {
                LinkPreviewType.TIKTOK -> "TikTok"
                LinkPreviewType.FACEBOOK -> "Facebook"
                LinkPreviewType.YOUTUBE -> "YouTube"
                LinkPreviewType.GENERIC -> siteName ?: hostOf(url)
            }
            val data = LinkPreviewData(
                url = url,
                type = type,
                title = title ?: fallbackTitle(type),
                imageUrl = image ?: if (type == LinkPreviewType.GENERIC) faviconUrl(url) else "",
                siteName = fallbackSite
            )
            cache[url] = data
            onResult(data)
        }
    }

    private fun fallbackTitle(type: LinkPreviewType): String {
        return when (type) {
            LinkPreviewType.YOUTUBE -> "YouTube Video"
            LinkPreviewType.TIKTOK -> "TikTok Video"
            LinkPreviewType.FACEBOOK -> "Facebook Post"
            LinkPreviewType.GENERIC -> "Shared Link"
        }
    }

    private fun hostOf(url: String): String {
        return try {
            java.net.URI(url).host ?: url
        } catch (e: Exception) {
            url
        }
    }

    private fun fetchOgTitle(url: String, onResult: (String?) -> Unit) {
        fetchOgData(url) { title, _, _ -> onResult(title) }
    }

    private fun fetchOgData(url: String, onResult: (String?, String?, String?) -> Unit) {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
            )
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                mainHandler.post { onResult(null, null, null) }
            }

            override fun onResponse(call: Call, response: okhttp3.Response) {
                try {
                    val body = response.body?.string() ?: ""
                    val html = if (body.length > 200_000) body.substring(0, 200_000) else body

                    var title = firstMatch(ogTitlePattern, html) ?: firstMatch(ogTitlePatternAlt, html)
                    if (title == null) {
                        title = firstMatch(titleTagPattern, html)
                    }
                    title = title?.let { decodeHtmlEntities(it) }

                    var image = firstMatch(ogImagePattern, html) ?: firstMatch(ogImagePatternAlt, html)
                    image = image?.let { decodeHtmlEntities(it) }

                    val siteName = firstMatch(ogSiteNamePattern, html)?.let { decodeHtmlEntities(it) }

                    mainHandler.post { onResult(title, image, siteName) }
                } catch (e: Exception) {
                    mainHandler.post { onResult(null, null, null) }
                } finally {
                    response.close()
                }
            }
        })
    }

    private fun firstMatch(pattern: Pattern, text: String): String? {
        val m = pattern.matcher(text)
        return if (m.find()) m.group(1)?.trim() else null
    }
}