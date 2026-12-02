package com.doroi.plus2.notifications

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object NotificationAssets {

    const val AI_AVATAR = "res://ai_avatar"
    const val DEFAULT_GROUP = "res://default_group"

    private const val AVATAR_DIR = "notif_avatars"
    private const val PHOTO_DIR = "notif_images"
    private const val MAX_AGE_MS = 3L * 24L * 60L * 60L * 1000L
    private const val AI_INSET = 0.72f

    private val avatars = ConcurrentHashMap<String, Bitmap>()

    fun avatarSize(context: Context): Int {
        val slot = context.resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width)
        return (slot * 2).coerceIn(192, 512)
    }

    private fun dir(context: Context, name: String): File =
        File(context.applicationContext.cacheDir, name).apply { mkdirs() }

    private fun avatarFile(context: Context, url: String): File =
        File(dir(context, AVATAR_DIR), "a_" + Integer.toHexString(url.hashCode()) + ".png")

    private fun photoFile(context: Context, url: String): File =
        File(dir(context, PHOTO_DIR), "n_" + url.hashCode() + ".jpg")

    private fun drawableBitmap(context: Context, resId: Int, size: Int): Bitmap? {
        return try {
            val drawable = ContextCompat.getDrawable(context, resId) ?: return null
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    private fun circleBitmap(source: Bitmap, size: Int): Bitmap {
        val square = Bitmap.createScaledBitmap(source, size, size, true)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(square, 0f, 0f, paint)
        return output
    }

    private fun insetCircleBitmap(source: Bitmap, size: Int, inset: Float): Bitmap {
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, background)

        val inner = (size * inset).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, inner, inner, true)
        val offset = (size - inner) / 2f
        val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(scaled, offset, offset, image)
        return output
    }

    private fun resourceBitmap(context: Context, resId: Int, size: Int, inset: Float = 1f): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
                inScaled = false
            }
            BitmapFactory.decodeResource(context.resources, resId, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inScaled = false
            }
            val decoded = BitmapFactory.decodeResource(context.resources, resId, options) ?: return null
            if (inset < 1f) insetCircleBitmap(decoded, size, inset) else circleBitmap(decoded, size)
        } catch (e: Exception) {
            null
        }
    }

    fun cachedAvatar(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        avatars[url]?.let { return it }

        val app = context.applicationContext
        val builtIn: Bitmap? = when (url) {
            AI_AVATAR -> resourceBitmap(app, R.drawable.durbar_ai, avatarSize(app), AI_INSET)
            DEFAULT_GROUP -> drawableBitmap(app, R.drawable.ic_default_group, avatarSize(app))
            else -> null
        }
        if (builtIn != null) {
            avatars[url] = builtIn
            return builtIn
        }
        if (url == AI_AVATAR || url == DEFAULT_GROUP) return null

        val file = avatarFile(app, url)
        if (!file.exists() || file.length() == 0L) return null
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return null
        avatars[url] = bitmap
        return bitmap
    }

    fun loadAvatar(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        cachedAvatar(context, url)?.let { return it }
        if (url == AI_AVATAR || url == DEFAULT_GROUP) return null
        val app = context.applicationContext
        return try {
            val size = avatarSize(app)
            val bitmap = Glide.with(app)
                .asBitmap()
                .load(url)
                .circleCrop()
                .submit(size, size)
                .get(7, TimeUnit.SECONDS)
            FileOutputStream(avatarFile(app, url)).use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            avatars[url] = bitmap
            prune(app)
            bitmap
        } catch (e: Exception) {
            null
        }
    }

    fun cachedPhotoUri(context: Context, url: String): Uri? {
        if (url.isBlank()) return null
        val app = context.applicationContext
        val file = photoFile(app, url)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", file)
            app.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            uri
        } catch (e: Exception) {
            null
        }
    }

    fun loadPhoto(context: Context, url: String): Uri? {
        if (url.isBlank()) return null
        cachedPhotoUri(context, url)?.let { return it }
        val app = context.applicationContext
        return try {
            val bitmap = Glide.with(app)
                .asBitmap()
                .load(url)
                .fitCenter()
                .submit(1024, 1024)
                .get(10, TimeUnit.SECONDS)
            FileOutputStream(photoFile(app, url)).use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)
            }
            prune(app)
            cachedPhotoUri(app, url)
        } catch (e: Exception) {
            null
        }
    }

    fun cachedPhotoBitmap(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        val file = photoFile(context.applicationContext, url)
        if (!file.exists() || file.length() == 0L) return null
        return BitmapFactory.decodeFile(file.path)
    }

    fun loadPhotoBitmap(context: Context, url: String): Bitmap? {
        if (loadPhoto(context, url) == null) return null
        return cachedPhotoBitmap(context, url)
    }

    private fun prune(context: Context) {
        val now = System.currentTimeMillis()
        listOf(AVATAR_DIR, PHOTO_DIR).forEach { name ->
            dir(context, name).listFiles()
                ?.filter { now - it.lastModified() > MAX_AGE_MS }
                ?.forEach { it.delete() }
        }
    }
}