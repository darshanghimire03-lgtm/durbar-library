package com.doroi.plus2.feature.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.data.model.AppUpdate
import com.google.firebase.auth.FirebaseAuth

class UpdateActivity : AppCompatActivity() {

    private lateinit var ivBack: ImageView
    private lateinit var ivPushUpdate: ImageView
    private lateinit var tvAppName: TextView
    private lateinit var tvCurrentVersion: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvWhatsNew: TextView
    private lateinit var progressCheck: ProgressBar
    private lateinit var btnCheckForUpdate: TextView
    private lateinit var btnDownloadUpdate: TextView

    private var latestUpdate: AppUpdate? = null

    companion object {
        private const val PUSH_UPDATE_ALLOWED_EMAIL = "darshanghimire03@gmail.com"

        fun open(context: Context) {
            context.startActivity(Intent(context, UpdateActivity::class.java))
        }
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ApkDownloadService.ACTION_PROGRESS -> {
                    val percent = intent.getIntExtra(ApkDownloadService.EXTRA_PROGRESS, 0)
                    btnDownloadUpdate.text = "Downloading $percent%"
                    btnDownloadUpdate.isEnabled = false
                }

                ApkDownloadService.ACTION_COMPLETE -> {
                    refreshDownloadButtonState()
                }

                ApkDownloadService.ACTION_FAILED -> {
                    btnDownloadUpdate.text = "Download update"
                    btnDownloadUpdate.isEnabled = true
                    Toast.makeText(this@UpdateActivity, "Download failed, try again", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)

        ivBack = findViewById(R.id.ivUpdateBack)
        ivPushUpdate = findViewById(R.id.ivUpdatePushUpdate)
        tvAppName = findViewById(R.id.tvUpdateAppName)
        tvCurrentVersion = findViewById(R.id.tvUpdateCurrentVersion)
        tvStatusBadge = findViewById(R.id.tvUpdateStatusBadge)
        tvWhatsNew = findViewById(R.id.tvUpdateWhatsNew)
        progressCheck = findViewById(R.id.progressUpdateCheck)
        btnCheckForUpdate = findViewById(R.id.btnCheckForUpdate)
        btnDownloadUpdate = findViewById(R.id.btnDownloadUpdate)

        val ivAppIcon = findViewById<ImageView>(R.id.ivUpdateAppIcon)
        Glide.with(this)
            .load(R.mipmap.ic_launcher)
            .into(ivAppIcon)

        tvAppName.text = getString(R.string.app_name)

        val currentVersionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }
        tvCurrentVersion.text = "Current version $currentVersionName"

        if (isPushUpdateAllowed()) {
            ivPushUpdate.visibility = View.VISIBLE
        } else {
            ivPushUpdate.visibility = View.GONE
        }

        ivBack.setOnClickListener { finish() }

        ivPushUpdate.setOnClickListener {
            showPushUpdateDialog()
        }

        btnCheckForUpdate.setOnClickListener {
            fetchLatestUpdate(showToastIfUpToDate = true)
        }

        btnDownloadUpdate.setOnClickListener {
            handleDownloadButtonClick()
        }

        fetchLatestUpdate(showToastIfUpToDate = false)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(ApkDownloadService.ACTION_PROGRESS)
            addAction(ApkDownloadService.ACTION_COMPLETE)
            addAction(ApkDownloadService.ACTION_FAILED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(downloadReceiver, filter)
        }
        refreshDownloadButtonState()
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(downloadReceiver)
        } catch (ignored: Exception) {
        }
    }

    private fun isPushUpdateAllowed(): Boolean {
        val email = FirebaseAuth.getInstance().currentUser?.email ?: return false
        return email.equals(PUSH_UPDATE_ALLOWED_EMAIL, ignoreCase = true)
    }

    private fun showPushUpdateDialog() {
        if (!isPushUpdateAllowed()) {
            Toast.makeText(this, "You are not authorized to push updates", Toast.LENGTH_SHORT).show()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_push_update, null)

        val etVersionCode = dialogView.findViewById<EditText>(R.id.etPushUpdateVersionCode)
        val etVersionName = dialogView.findViewById<EditText>(R.id.etPushUpdateVersionName)
        val etDownloadUrl = dialogView.findViewById<EditText>(R.id.etPushUpdateDownloadUrl)
        val etWhatsNew = dialogView.findViewById<EditText>(R.id.etPushUpdateWhatsNew)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnPushUpdateCancel).setOnClickListener {
            dialog.dismiss()
        }

        dialogView.findViewById<View>(R.id.btnPushUpdateConfirm).setOnClickListener {
            val versionCodeText = etVersionCode.text.toString().trim()
            val versionName = etVersionName.text.toString().trim()
            val downloadUrl = etDownloadUrl.text.toString().trim()
            val whatsNew = etWhatsNew.text.toString().trim()

            val versionCode = versionCodeText.toLongOrNull()
            if (versionCode == null) {
                etVersionCode.error = "Enter a valid number"
                return@setOnClickListener
            }
            if (versionName.isBlank()) {
                etVersionName.error = "Required"
                return@setOnClickListener
            }
            if (downloadUrl.isBlank()) {
                etDownloadUrl.error = "Required"
                return@setOnClickListener
            }
            if (whatsNew.isBlank()) {
                etWhatsNew.error = "Required"
                return@setOnClickListener
            }

            pushUpdate(versionCode, versionName, downloadUrl, whatsNew)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun pushUpdate(versionCode: Long, versionName: String, downloadUrl: String, whatsNew: String) {
        if (!isPushUpdateAllowed()) {
            Toast.makeText(this, "You are not authorized to push updates", Toast.LENGTH_SHORT).show()
            return
        }

        val update = AppUpdate(
            versionName = versionName,
            versionCode = versionCode,
            packageName = packageName,
            downloadUrl = downloadUrl,
            whatsNew = whatsNew,
            updatedAt = System.currentTimeMillis()
        )

        FirebaseUtils.appUpdateRef().setValue(update)
            .addOnSuccessListener {
                NotifyClient.notifyUpdate()
                Toast.makeText(this, "Update pushed successfully", Toast.LENGTH_SHORT).show()
                fetchLatestUpdate(showToastIfUpToDate = false)
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to push update", Toast.LENGTH_SHORT).show()
            }
    }

    private fun currentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        } catch (e: Exception) {
            0L
        }
    }

    private fun fetchLatestUpdate(showToastIfUpToDate: Boolean) {
        progressCheck.visibility = View.VISIBLE
        btnCheckForUpdate.visibility = View.GONE

        FirebaseUtils.appUpdateRef().get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                progressCheck.visibility = View.GONE

                val update = snapshot.getValue(AppUpdate::class.java)
                latestUpdate = update

                if (update == null || update.downloadUrl.isBlank()) {
                    showNoUpdateState(showToastIfUpToDate)
                    return@addOnSuccessListener
                }

                val hasUpdate = update.versionCode > currentVersionCode()
                if (hasUpdate) {
                    showUpdateAvailableState(update)
                } else {
                    showNoUpdateState(showToastIfUpToDate)
                }
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                progressCheck.visibility = View.GONE
                btnCheckForUpdate.visibility = View.VISIBLE
                if (showToastIfUpToDate) {
                    Toast.makeText(
                        this@UpdateActivity,
                        "Unable to check for update",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
    }

    private fun showUpdateAvailableState(update: AppUpdate) {
        tvStatusBadge.visibility = View.VISIBLE
        tvStatusBadge.text = "Update available • v${update.versionName}"
        tvWhatsNew.text = update.whatsNew.ifBlank { "No release notes provided." }

        btnCheckForUpdate.visibility = View.GONE
        btnDownloadUpdate.visibility = View.VISIBLE
        refreshDownloadButtonState()
    }

    private fun showNoUpdateState(showToast: Boolean) {
        tvStatusBadge.visibility = View.GONE
        tvWhatsNew.text = latestUpdate?.whatsNew?.ifBlank { "You're on the latest version." }
            ?: "You're on the latest version."

        btnDownloadUpdate.visibility = View.GONE
        btnCheckForUpdate.visibility = View.VISIBLE

        if (showToast) {
            Toast.makeText(this, "You're already up to date", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshDownloadButtonState() {
        val update = latestUpdate ?: return
        when {
            ApkDownloadService.isDownloadedVersion(this, update.versionCode) -> {
                btnDownloadUpdate.text = "Install update"
                btnDownloadUpdate.isEnabled = true
            }

            ApkDownloadService.isDownloadInProgress(this) -> {
                btnDownloadUpdate.text = "Downloading..."
                btnDownloadUpdate.isEnabled = false
            }

            else -> {
                btnDownloadUpdate.text = "Download update"
                btnDownloadUpdate.isEnabled = true
            }
        }
    }

    private fun handleDownloadButtonClick() {
        val update = latestUpdate ?: return

        if (ApkDownloadService.isDownloadedVersion(this, update.versionCode)) {
            ApkDownloadService.installApk(this)
            return
        }

        if (ApkDownloadService.isDownloadInProgress(this)) {
            Toast.makeText(this, "Download already in progress", Toast.LENGTH_SHORT).show()
            return
        }

        startApkDownload(update)
    }

    private fun startApkDownload(update: AppUpdate) {
        val url = update.downloadUrl
        if (url.isBlank()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow installing unknown apps to continue", Toast.LENGTH_LONG).show()
            try {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (ignored: Exception) {
            }
            return
        }

        btnDownloadUpdate.text = "Downloading 0%"
        btnDownloadUpdate.isEnabled = false

        ApkDownloadService.start(this, url, update.versionName, update.versionCode)
        Toast.makeText(this, "Downloading update in background", Toast.LENGTH_SHORT).show()
    }
}