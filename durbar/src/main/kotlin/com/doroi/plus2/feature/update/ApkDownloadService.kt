package com.doroi.plus2.feature.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.doroi.plus2.R
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class ApkDownloadService : Service() {

    companion object {
        const val CHANNEL_ID_DOWNLOAD = "channel_apk_download"
        const val FOREGROUND_ID = 990500

        const val EXTRA_URL = "extra_download_url"
        const val EXTRA_VERSION_NAME = "extra_version_name"
        const val EXTRA_VERSION_CODE = "extra_version_code"

        const val ACTION_PROGRESS = "com.doroi.plus2.action.DOWNLOAD_PROGRESS"
        const val ACTION_COMPLETE = "com.doroi.plus2.action.DOWNLOAD_COMPLETE"
        const val ACTION_FAILED = "com.doroi.plus2.action.DOWNLOAD_FAILED"
        const val EXTRA_PROGRESS = "extra_progress"

        private const val PREFS_NAME = "apk_download_state"
        private const val KEY_DOWNLOADED_VERSION_CODE = "downloaded_version_code"
        private const val KEY_IS_DOWNLOADING = "is_downloading"

        private const val APK_FILE_NAME = "durbar_update.apk"

        fun start(context: Context, url: String, versionName: String, versionCode: Long) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_VERSION_NAME, versionName)
                putExtra(EXTRA_VERSION_CODE, versionCode)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun apkFile(context: Context): File {
            val downloadDir = File(context.cacheDir, "apk_downloads")
            return File(downloadDir, APK_FILE_NAME)
        }

        private fun prefs(context: Context): SharedPreferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        fun isDownloadedVersion(context: Context, versionCode: Long): Boolean {
            if (versionCode <= 0L) return false
            val downloadedVersionCode = prefs(context).getLong(KEY_DOWNLOADED_VERSION_CODE, -1L)
            return downloadedVersionCode == versionCode && apkFile(context).exists()
        }

        fun isDownloadInProgress(context: Context): Boolean {
            return prefs(context).getBoolean(KEY_IS_DOWNLOADING, false)
        }

        fun markDownloadStarted(context: Context) {
            prefs(context).edit().putBoolean(KEY_IS_DOWNLOADING, true).apply()
        }

        fun markDownloadFinished(context: Context, versionCode: Long, success: Boolean) {
            val editor = prefs(context).edit()
            editor.putBoolean(KEY_IS_DOWNLOADING, false)
            if (success) {
                editor.putLong(KEY_DOWNLOADED_VERSION_CODE, versionCode)
            }
            editor.apply()
        }

        fun installApk(context: Context) {
            val file = apkFile(context)
            if (!file.exists()) return

            val apkUri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }

            try {
                context.startActivity(installIntent)
            } catch (ignored: Exception) {
            }
        }
    }

    private var downloadThread: Thread? = null
    private var isDownloading = false

    override fun onCreate() {
        super.onCreate()
        createDownloadChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val versionName = intent?.getStringExtra(EXTRA_VERSION_NAME).orEmpty()
        val versionCode = intent?.getLongExtra(EXTRA_VERSION_CODE, 0L) ?: 0L

        if (url.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (isDownloading) {
            return START_NOT_STICKY
        }

        if (isDownloadedVersion(applicationContext, versionCode)) {
            stopSelf()
            return START_NOT_STICKY
        }

        markDownloadStarted(applicationContext)
        startForeground(FOREGROUND_ID, buildProgressNotification(0, versionName, indeterminate = true))
        beginDownload(url, versionName, versionCode)

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        if (isDownloading) {
            markDownloadFinished(applicationContext, 0L, success = false)
        }
        isDownloading = false
        downloadThread?.interrupt()
        downloadThread = null
    }

    private fun beginDownload(urlString: String, versionName: String, versionCode: Long) {
        isDownloading = true

        downloadThread = Thread {
            var connection: HttpURLConnection? = null
            var outputStream: FileOutputStream? = null
            try {
                val downloadDir = File(cacheDir, "apk_downloads")
                if (!downloadDir.exists()) downloadDir.mkdirs()
                val outputFile = apkFile(applicationContext)
                if (outputFile.exists()) outputFile.delete()

                val url = URL(urlString)
                connection = url.openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = true
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.connect()

                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw Exception("Server returned ${connection.responseCode}")
                }

                val totalBytes = connection.contentLength
                val inputStream = connection.inputStream
                outputStream = FileOutputStream(outputFile)

                val buffer = ByteArray(8192)
                var downloadedBytes = 0L
                var lastNotifiedPercent = -1

                while (isDownloading) {
                    val readCount = inputStream.read(buffer)
                    if (readCount == -1) break

                    outputStream.write(buffer, 0, readCount)
                    downloadedBytes += readCount

                    if (totalBytes > 0) {
                        val percent = ((downloadedBytes * 100) / totalBytes).toInt()
                        if (percent != lastNotifiedPercent) {
                            lastNotifiedPercent = percent
                            updateProgressNotification(percent, versionName, indeterminate = false)
                            broadcastProgress(percent)
                        }
                    }
                }

                inputStream.close()
                outputStream.flush()
                outputStream.close()
                connection.disconnect()

                if (!isDownloading) {
                    outputFile.delete()
                    markDownloadFinished(applicationContext, 0L, success = false)
                    return@Thread
                }

                markDownloadFinished(applicationContext, versionCode, success = true)
                showCompleteNotification(versionName)
                broadcastComplete()
            } catch (e: Exception) {
                markDownloadFinished(applicationContext, 0L, success = false)
                showFailedNotification(versionName)
                broadcastFailed(e.message ?: "Download failed")
            } finally {
                try {
                    outputStream?.close()
                } catch (ignored: Exception) {
                }
                try {
                    connection?.disconnect()
                } catch (ignored: Exception) {
                }
                isDownloading = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        downloadThread?.start()
    }

    private fun createDownloadChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID_DOWNLOAD,
            "App Update",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress while downloading app updates"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildProgressNotification(percent: Int, versionName: String, indeterminate: Boolean): Notification {
        val title = if (versionName.isNotBlank()) "Downloading update v$versionName" else "Downloading update"
        return NotificationCompat.Builder(this, CHANNEL_ID_DOWNLOAD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Starting download..." else "$percent%")
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateProgressNotification(percent: Int, versionName: String, indeterminate: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(FOREGROUND_ID, buildProgressNotification(percent, versionName, indeterminate))
    }

    private fun showCompleteNotification(versionName: String) {
        val file = apkFile(applicationContext)
        val apkUri: Uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file
        )

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            FOREGROUND_ID,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (versionName.isNotBlank()) "Update v$versionName downloaded" else "Update downloaded"

        val notification = NotificationCompat.Builder(this, CHANNEL_ID_DOWNLOAD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("Tap to install")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(FOREGROUND_ID, notification)
    }

    private fun showFailedNotification(versionName: String) {
        val title = if (versionName.isNotBlank()) "Update v$versionName failed" else "Update download failed"
        val notification = NotificationCompat.Builder(this, CHANNEL_ID_DOWNLOAD)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("Tap to try again from the app")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(FOREGROUND_ID, notification)
    }

    private fun broadcastProgress(percent: Int) {
        val intent = Intent(ACTION_PROGRESS).apply {
            putExtra(EXTRA_PROGRESS, percent)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun broadcastComplete() {
        val intent = Intent(ACTION_COMPLETE).apply {
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun broadcastFailed(reason: String) {
        val intent = Intent(ACTION_FAILED).apply {
            putExtra("reason", reason)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }
}