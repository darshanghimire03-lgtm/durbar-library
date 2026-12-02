package com.doroi.plus2.core.upload

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.bumptech.glide.Glide
import com.doroi.plus2.core.util.DocumentUtils
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject

object UploadHelper {

    private const val IMGBB_KEY = "303993ee7899893174e5ea35aa54d996"
    private const val IMGBB_URL = "https://api.imgbb.com/1/upload"

    private const val CLOUDINARY_FILE_CLOUD_NAME = "ddgpgkjpz"
    private const val CLOUDINARY_FILE_PRESET = "Durbar"
    private const val CLOUDINARY_VIDEO_CLOUD_NAME = "qo3uznog"
    private const val CLOUDINARY_VIDEO_PRESET = "Durbar Shorts"
    private const val CLOUDINARY_BASE = "https://api.cloudinary.com/v1_1"

    private const val MAX_IMAGE_BYTES = 10L * 1024 * 1024
    private const val MAX_PROFILE_BYTES = 5L * 1024 * 1024
    private const val MAX_VIDEO_BYTES = 100L * 1024 * 1024
    private const val MAX_FILE_BYTES = 10L * 1024 * 1024
    private const val MAX_IMAGE_DIMENSION = 1600
    private const val MAX_PROFILE_DIMENSION = 800
    private const val JPEG_QUALITY = 80
    private const val MAX_NAME_LENGTH = 150
    private const val BAD_NAME_CHARS = "?&#\\%<>"

    interface UploadCallback {
        fun onSuccess(url: String)
        fun onFailure(error: String)
    }

    private class UploadException(message: String) : Exception(message)

    private class Prepared(val file: File?, val trace: String)

    private val executor = Executors.newCachedThreadPool()

    private val client = OkHttpClient.Builder()
        .connectTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .build()

    fun uploadImage(context: Context, imageUri: Uri, callback: UploadCallback) {
        val app = context.applicationContext
        run(callback) {
            val prepared = prepareImage(app, imageUri, MAX_IMAGE_DIMENSION)
            val temp = prepared.file ?: throw UploadException("Image error ${prepared.trace}")
            try {
                checkSize(temp, MAX_IMAGE_BYTES)
                postImgbb(temp, "img_${System.currentTimeMillis()}")
            } finally {
                temp.delete()
            }
        }
    }

    fun uploadProfileImage(context: Context, imageUri: Uri, uid: String, callback: UploadCallback) {
        val app = context.applicationContext
        run(callback) {
            val prepared = prepareImage(app, imageUri, MAX_PROFILE_DIMENSION)
            val temp = prepared.file ?: throw UploadException("Image error ${prepared.trace}")
            try {
                checkSize(temp, MAX_PROFILE_BYTES)
                postImgbb(temp, "profile_${uid}_${System.currentTimeMillis()}")
            } finally {
                temp.delete()
            }
        }
    }

    fun uploadVideo(context: Context, videoUri: Uri, callback: UploadCallback) {
        val app = context.applicationContext
        run(callback) {
            val mime = app.contentResolver.getType(videoUri) ?: "video/mp4"
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "mp4"
            val temp = copyToTemp(app, videoUri, ".$ext", StringBuilder())
                ?: throw UploadException("Could not read selected video")
            try {
                checkSize(temp, MAX_VIDEO_BYTES)
                postCloudinary(
                    cloud = CLOUDINARY_VIDEO_CLOUD_NAME,
                    resource = "video",
                    preset = CLOUDINARY_VIDEO_PRESET,
                    file = temp,
                    name = "short_${System.currentTimeMillis()}.$ext",
                    mime = mime
                )
            } finally {
                temp.delete()
            }
        }
    }

    fun uploadDocument(context: Context, fileUri: Uri, fileName: String, callback: UploadCallback) {
        val app = context.applicationContext
        run(callback) {
            val name = safeName(fileName, "document_${System.currentTimeMillis()}")
            val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) ".tmp" else ".$it" }
            val temp = copyToTemp(app, fileUri, ext, StringBuilder())
                ?: throw UploadException("Could not read file")
            try {
                checkSize(temp, MAX_FILE_BYTES)
                postCloudinary(
                    cloud = CLOUDINARY_FILE_CLOUD_NAME,
                    resource = "raw",
                    preset = CLOUDINARY_FILE_PRESET,
                    file = temp,
                    name = name,
                    mime = DocumentUtils.mimeTypeFor(name)
                )
            } finally {
                temp.delete()
            }
        }
    }

    fun uploadPdf(context: Context, pdfUri: Uri, fileName: String, callback: UploadCallback) {
        uploadDocument(context, pdfUri, fileName, callback)
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        var size = 0L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index != -1 && cursor.moveToFirst()) {
                    size = cursor.getLong(index)
                }
            }
        } catch (e: Exception) {
            size = 0L
        }
        return size
    }

    fun getFileName(context: Context, uri: Uri): String {
        var name = "document"
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1 && cursor.moveToFirst()) {
                    name = cursor.getString(index) ?: name
                }
            }
        } catch (e: Exception) {
            name = "document"
        }
        return name
    }

    private fun run(callback: UploadCallback, block: () -> String) {
        executor.execute {
            val result = try {
                Result.success(block())
            } catch (e: UploadException) {
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(UploadException(e.message ?: "Upload failed"))
            } catch (e: OutOfMemoryError) {
                Result.failure(UploadException("Image is too large to process"))
            }
            result
                .onSuccess { callback.onSuccess(it) }
                .onFailure { callback.onFailure(it.message ?: "Upload failed") }
        }
    }

    private fun checkSize(file: File, maxBytes: Long) {
        val size = file.length()
        if (size <= 0L) throw UploadException("File is empty")
        if (size > maxBytes) {
            throw UploadException("File is too large (max ${maxBytes / (1024 * 1024)} MB)")
        }
    }

    private fun postImgbb(file: File, name: String): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("name", name)
            .addFormDataPart(
                "image",
                "$name.jpg",
                file.asRequestBody("image/jpeg".toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url("$IMGBB_URL?key=$IMGBB_KEY")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw UploadException(errorMessage(text, response.code))
            val data = try {
                JSONObject(text).optJSONObject("data")
            } catch (e: Exception) {
                null
            }
            val url = data?.optString("url", "").orEmpty()
                .ifBlank { data?.optString("display_url", "").orEmpty() }
            if (url.isBlank()) throw UploadException("Upload server returned an invalid response")
            return url
        }
    }

    private fun postCloudinary(
        cloud: String,
        resource: String,
        preset: String,
        file: File,
        name: String,
        mime: String
    ): String {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("upload_preset", preset)
            .addFormDataPart("file", name, file.asRequestBody(mime.toMediaTypeOrNull()))
            .build()

        val request = Request.Builder()
            .url("$CLOUDINARY_BASE/$cloud/$resource/upload")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw UploadException(errorMessage(text, response.code))
            val url = try {
                JSONObject(text).optString("secure_url", "")
            } catch (e: Exception) {
                ""
            }
            if (url.isBlank()) throw UploadException("Upload server returned an invalid response")
            return url
        }
    }

    private fun errorMessage(body: String, code: Int): String {
        val message = try {
            when (val error = JSONObject(body).opt("error")) {
                is JSONObject -> error.optString("message")
                is String -> error
                else -> ""
            }
        } catch (e: Exception) {
            ""
        }
        if (message.isNotBlank()) return message
        return when (code) {
            401, 403 -> "Upload not authorized"
            413 -> "File is too large"
            429 -> "Too many uploads, please try again later"
            502 -> "Upload service failed, please try again"
            503, 504 -> "Upload server is busy, please try again"
            else -> "Upload failed: $code"
        }
    }

    private fun readExifOrientation(file: File): Int {
        return try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun orientationMatrix(orientation: Int): Matrix? {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return null
        }
        return m
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = orientationMatrix(orientation) ?: return bitmap
        return try {
            val rotated = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (rotated !== bitmap) bitmap.recycle()
            rotated
        } catch (e: Throwable) {
            bitmap
        }
    }

    private fun decodeWithFactory(file: File, maxDimension: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            while (largest / (sample * 2) >= maxDimension) sample *= 2

            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
            applyOrientation(decoded, readExifOrientation(file))
        } catch (e: Throwable) {
            null
        }
    }

    private fun decodeWithImageDecoder(file: File, maxDimension: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 28) return null
        return try {
            val source = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val largest = maxOf(width, height)
                if (largest > maxDimension) {
                    val factor = maxDimension.toFloat() / largest
                    decoder.setTargetSize(
                        (width * factor).toInt().coerceAtLeast(1),
                        (height * factor).toInt().coerceAtLeast(1)
                    )
                }
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun decodeWithGlide(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            val glide = Glide.with(context)
            val target = glide.asBitmap()
                .load(uri)
                .override(maxDimension, maxDimension)
                .submit()
            try {
                target.get()?.copy(Bitmap.Config.ARGB_8888, false)
            } finally {
                glide.clear(target)
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun fetchFileWithGlide(context: Context, uri: Uri): File? {
        return try {
            val glide = Glide.with(context)
            val target = glide.asFile().load(uri).submit()
            val cached = try {
                target.get()
            } finally {
                glide.clear(target)
            } ?: return null
            val temp = File.createTempFile("upload_", ".src", context.cacheDir)
            cached.copyTo(temp, true)
            if (temp.length() > 0L) {
                temp
            } else {
                temp.delete()
                null
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun encodeJpeg(context: Context, source: Bitmap, maxDimension: Int): File? {
        var current: Bitmap = source
        try {
            val side = maxOf(current.width, current.height)
            if (side > maxDimension) {
                val factor = maxDimension.toFloat() / side
                val scaled = Bitmap.createScaledBitmap(
                    current,
                    (current.width * factor).toInt().coerceAtLeast(1),
                    (current.height * factor).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== current) {
                    current.recycle()
                    current = scaled
                }
            }

            if (current.hasAlpha()) {
                val flat = Bitmap.createBitmap(current.width, current.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(flat)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(current, 0f, 0f, null)
                current.recycle()
                current = flat
            }

            val temp = File.createTempFile("upload_img_", ".jpg", context.cacheDir)
            return try {
                val ok = FileOutputStream(temp).use {
                    current.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
                }
                if (ok && temp.length() > 0L) {
                    temp
                } else {
                    temp.delete()
                    null
                }
            } catch (e: Throwable) {
                temp.delete()
                null
            }
        } catch (e: Throwable) {
            return null
        } finally {
            if (!current.isRecycled) current.recycle()
        }
    }

    private fun prepareImage(context: Context, uri: Uri, maxDimension: Int): Prepared {
        val trace = StringBuilder()
        val notes = StringBuilder()

        var source = copyToTemp(context, uri, ".src", notes)
        trace.append("c").append(if (source != null) 1 else 0)

        if (source == null) {
            source = fetchFileWithGlide(context, uri)
            trace.append(" G").append(if (source != null) 1 else 0)
        }

        var bitmap: Bitmap? = null

        if (source != null) {
            bitmap = decodeWithFactory(source, maxDimension)
            trace.append(" f").append(if (bitmap != null) 1 else 0)

            if (bitmap == null) {
                bitmap = decodeWithImageDecoder(source, maxDimension)
                trace.append(" d").append(if (bitmap != null) 1 else 0)
            }
        }

        if (bitmap == null) {
            bitmap = decodeWithGlide(context, uri, maxDimension)
            trace.append(" g").append(if (bitmap != null) 1 else 0)
        }

        if (bitmap != null) {
            val encoded = encodeJpeg(context, bitmap, maxDimension)
            trace.append(" e").append(if (encoded != null) 1 else 0)
            if (encoded != null) {
                source?.delete()
                return Prepared(encoded, trace.toString())
            }
        }

        if (source != null && source.length() > 0L) {
            return Prepared(source, trace.append(" raw").toString())
        }

        source?.delete()
        if (notes.isNotEmpty()) trace.append(" ").append(notes)
        return Prepared(null, trace.toString())
    }

    private fun copyToTemp(context: Context, uri: Uri, suffix: String, notes: StringBuilder): File? {
        val temp = try {
            File.createTempFile("upload_", suffix, context.cacheDir)
        } catch (e: Exception) {
            notes.append("tmp=").append(e.javaClass.simpleName)
            return null
        }
        return try {
            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                notes.append("stream=null")
                temp.delete()
                null
            } else {
                input.use { source -> FileOutputStream(temp).use { source.copyTo(it) } }
                if (temp.length() <= 0L) {
                    notes.append("empty")
                    temp.delete()
                    null
                } else {
                    temp
                }
            }
        } catch (e: Exception) {
            notes.append("copy=").append(e.javaClass.simpleName)
            temp.delete()
            null
        }
    }

    private fun safeName(raw: String, fallback: String): String {
        var name = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        name = name.map { c -> if (c in BAD_NAME_CHARS || c.isISOControl()) '_' else c }.joinToString("")
        name = name.trimStart('.')
        if (name.isEmpty()) name = fallback
        if (name.length > MAX_NAME_LENGTH) {
            val ext = name.substringAfterLast('.', "").let {
                if (it.isNotEmpty() && it.length <= 10) ".$it" else ""
            }
            name = name.removeSuffix(ext).take(MAX_NAME_LENGTH - ext.length) + ext
        }
        return name
    }
}