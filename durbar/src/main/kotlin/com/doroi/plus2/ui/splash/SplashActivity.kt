package com.doroi.plus2.ui.splash

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.DocumentUtils
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.onboarding.WelcomeActivity
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.feature.viewer.PdfActivity
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.doroi.plus2.ui.main.MainActivity
import com.google.firebase.auth.FirebaseAuth

class SplashActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PROFILE_UID = "extra_uid"
        private val ALLOWED_FILE_HOSTS = listOf(
            "cloudinary.com",
            "ibb.co",
            "firebasestorage.googleapis.com"
        )
    }

    private lateinit var auth: FirebaseAuth
    private var pendingProfileUid: String? = null
    private var pendingImageUrl: String? = null
    private var pendingPdfUrl: String? = null
    private var navigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        auth = FirebaseAuth.getInstance()
        pendingProfileUid = extractProfileUidFromIntent(intent)
        pendingImageUrl = extractFileUrlFromIntent(intent, "img")
        pendingPdfUrl = extractFileUrlFromIntent(intent, "pdf")

        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            goToWelcome()
            return
        }

        FirebaseUtils.userDoc(firebaseUser.uid).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    val user = snapshot.toObject(User::class.java)
                    goToMain(user?.role)
                } else {
                    auth.signOut()
                    goToWelcome()
                }
            }
            .addOnFailureListener {
                if (auth.currentUser != null) {
                    goToMain(null)
                } else {
                    goToWelcome()
                }
            }
    }

    private fun extractProfileUidFromIntent(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (intent.action != Intent.ACTION_VIEW) return null

        val segments = data.pathSegments
        val userIndex = segments.indexOf("user")
        if (userIndex == -1 || userIndex + 1 >= segments.size) return null

        return segments[userIndex + 1].trim().takeIf { it.isNotBlank() }
    }

    private fun extractFileUrlFromIntent(intent: Intent?, type: String): String? {
        val data = intent?.data ?: return null
        if (intent.action != Intent.ACTION_VIEW) return null

        val segments = data.pathSegments
        if (segments.size < 3 || segments[0] != "durbar" || segments[1] != type) return null

        val fileUrl = data.getQueryParameter("u")?.trim().orEmpty()
        if (fileUrl.isBlank()) return null

        val fileUri = Uri.parse(fileUrl)
        if (fileUri.scheme != "https") return null

        val host = fileUri.host?.lowercase() ?: return null
        val allowed = ALLOWED_FILE_HOSTS.any { host == it || host.endsWith(".$it") }

        return if (allowed) fileUrl else null
    }

    private fun buildImageIntent(url: String): Intent {
        return Intent(this, PhotoActivity::class.java).apply {
            putStringArrayListExtra(PhotoActivity.EXTRA_IMAGE_URLS, arrayListOf(url))
            putExtra(PhotoActivity.EXTRA_START_POSITION, 0)
            putExtra(PhotoActivity.EXTRA_SOURCE, PhotoActivity.SOURCE_NOTES)
        }
    }

    private fun buildPdfIntent(url: String): Intent {
        val rawName = Uri.parse(url).lastPathSegment.orEmpty().ifBlank { "Document" }
        return Intent(this, PdfActivity::class.java).apply {
            putExtra(PdfActivity.EXTRA_PDF_URL, url)
            putExtra(PdfActivity.EXTRA_PDF_TITLE, DocumentUtils.cleanTitle(rawName))
        }
    }

    private fun goToWelcome() {
        if (navigated) return
        navigated = true
        startActivity(Intent(this, WelcomeActivity::class.java))
        finish()
    }

    private fun goToMain(role: String?) {
        if (navigated) return
        navigated = true

        val mainIntent = Intent(this, MainActivity::class.java)
        mainIntent.putExtra("role", role ?: "student")
        mainIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK

        val stack = arrayListOf(mainIntent)

        val profileUid = pendingProfileUid
        if (!profileUid.isNullOrBlank()) {
            val profileIntent = Intent(this, UserProfileActivity::class.java)
            profileIntent.putExtra(EXTRA_PROFILE_UID, profileUid)
            stack.add(profileIntent)
        }

        pendingImageUrl?.let { stack.add(buildImageIntent(it)) }
        pendingPdfUrl?.let { stack.add(buildPdfIntent(it)) }

        if (stack.size > 1) {
            startActivities(stack.toTypedArray())
        } else {
            startActivity(mainIntent)
        }
        finish()
    }
}