package com.doroi.plus2.feature.settings

import com.doroi.plus2.core.util.GoogleAuthConfig
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.ProfInvite
import com.doroi.plus2.feature.account.AccountCenterActivity
import com.doroi.plus2.feature.onboarding.WelcomeActivity
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.doroi.plus2.feature.update.UpdateActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import java.security.SecureRandom

class SettingsActivity : AppCompatActivity() {

    companion object {
        private const val INVITE_BASE_URL = "https://durbar-plus2.vercel.app/signup/"
        private const val APP_SHARE_URL = "https://durbar-plus2.vercel.app/"
        private const val TOKEN_DIGITS = 6
        private const val PROF_TOKEN_LETTERS = 2
        private const val MAX_TOKEN_ATTEMPTS = 5

        private const val PREFS_NAME = "durbar_settings"
        private const val KEY_NOTIFICATION = "toggle_notification"

        fun open(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }

    private lateinit var cardAccountSettings: LinearLayout
    private lateinit var cardUsers: LinearLayout
    private lateinit var cardInviteShare: LinearLayout
    private lateinit var cardPermissions: LinearLayout
    private lateinit var cardAppInfo: LinearLayout
    private lateinit var cardLogout: LinearLayout
    private lateinit var tvAppVersion: TextView

    private var packageInstallerSwitch: SwitchMaterial? = null
    private var isSyncingPackageInstaller = false

    private val secureRandom = SecureRandom()
    private var isCreatingInvite = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        cardAccountSettings = findViewById(R.id.cardAccountSettings)
        cardUsers = findViewById(R.id.cardUsers)
        cardInviteShare = findViewById(R.id.cardInviteShare)
        cardPermissions = findViewById(R.id.cardPermissions)
        cardAppInfo = findViewById(R.id.cardAppInfo)
        cardLogout = findViewById(R.id.cardLogout)
        tvAppVersion = findViewById(R.id.tvAppVersion)

        tvAppVersion.text = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
        } catch (e: Exception) {
            "1.0"
        }

        addRow(cardAccountSettings, R.drawable.ic_account_center, "Account Center") {
            startActivity(Intent(this, AccountCenterActivity::class.java))
        }
        addRow(cardAccountSettings, R.drawable.ic_website, "Website") {
            openWebsite()
        }

        addRow(cardUsers, R.drawable.ic_person, "Users") {
            UsersActivity.open(this)
        }

        addRow(cardInviteShare, R.drawable.ic_share, "Share app") {
            shareApp()
        }

        addPackageInstallerRow(cardPermissions)
        addOfflineSyncRow(cardPermissions)
        addToggleRow(cardPermissions, R.drawable.ic_notifications, "Notification", KEY_NOTIFICATION, true)

        addRow(cardAppInfo, R.drawable.ic_update, "Check for update") {
            UpdateActivity.open(this)
        }

        addRow(
            cardLogout,
            R.drawable.ic_logout,
            "Log Out",
            ContextCompat.getColor(this, R.color.brand_red)
        ) {
            showLogoutConfirmationDialog()
        }

        showProfessorInviteIfAllowed()
    }

    override fun onResume() {
        super.onResume()
        syncPackageInstallerSwitch()
    }

    private fun showProfessorInviteIfAllowed() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val role = snapshot.getString("role").orEmpty()
                if (role == Constants.ROLE_CAPTAIN || role == Constants.ROLE_PROFESSOR) {
                    addRowAt(cardInviteShare, 0, R.drawable.ic_person, "Invite Professor") {
                        createInvite()
                    }
                }
            }
    }

    private fun createInvite() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            Toast.makeText(this, "Please log in again", Toast.LENGTH_SHORT).show()
            return
        }
        if (isCreatingInvite) return
        isCreatingInvite = true
        attemptCreateInvite(uid, 0)
    }

    private fun attemptCreateInvite(uid: String, attempt: Int) {
        if (attempt >= MAX_TOKEN_ATTEMPTS) {
            isCreatingInvite = false
            Toast.makeText(this, "Unable to create invite link. Try again", Toast.LENGTH_LONG).show()
            return
        }

        val token = generateToken(PROF_TOKEN_LETTERS)
        val createdAt = System.currentTimeMillis()
        val inviteRef = FirebaseUtils.profLinksRef().child(token)
        val invite = ProfInvite(accessToken = token, createdAt = createdAt, creatorUid = uid)

        inviteRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                if (currentData.value != null) return Transaction.abort()
                currentData.value = invite
                return Transaction.success(currentData)
            }

            override fun onComplete(
                error: DatabaseError?,
                committed: Boolean,
                currentData: DataSnapshot?
            ) {
                if (isFinishing || isDestroyed) {
                    isCreatingInvite = false
                    return
                }
                when {
                    error != null -> {
                        isCreatingInvite = false
                        Toast.makeText(
                            this@SettingsActivity,
                            "Unable to create invite link: ${error.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    !committed -> attemptCreateInvite(uid, attempt + 1)
                    else -> {
                        isCreatingInvite = false
                        shareInviteLink(buildInviteLink(token))
                    }
                }
            }
        })
    }

    private fun generateToken(letterCount: Int): String {
        val builder = StringBuilder()
        repeat(TOKEN_DIGITS) { builder.append(secureRandom.nextInt(10)) }
        repeat(letterCount) { builder.append('A' + secureRandom.nextInt(26)) }
        return builder.toString()
    }

    private fun buildInviteLink(token: String): String {
        return "${INVITE_BASE_URL}prof/$token/"
    }

    private fun shareInviteLink(link: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, link)
        }
        startActivity(Intent.createChooser(sendIntent, "Invite professor via"))
    }

    private fun shareApp() {
        ShareBottomSheet.show(supportFragmentManager, "Join me on Durbar: $APP_SHARE_URL")
    }

    private fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun openInstallPermissionSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to open settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun syncPackageInstallerSwitch() {
        val toggle = packageInstallerSwitch ?: return
        val actual = canInstallPackages()
        if (toggle.isChecked != actual) {
            isSyncingPackageInstaller = true
            toggle.isChecked = actual
            isSyncingPackageInstaller = false
        }
    }

    private fun addPackageInstallerRow(container: LinearLayout) {
        addDividerIfNeeded(container)

        val row = layoutInflater.inflate(R.layout.item_settings_toggle, container, false)
        row.findViewById<ImageView>(R.id.ivToggleIcon).setImageResource(R.drawable.ic_package_installer)
        row.findViewById<TextView>(R.id.tvToggleTitle).text = "Package installer"

        val toggle = row.findViewById<SwitchMaterial>(R.id.switchToggle)
        toggle.isChecked = canInstallPackages()
        toggle.setOnCheckedChangeListener { _, _ ->
            if (isSyncingPackageInstaller) return@setOnCheckedChangeListener
            openInstallPermissionSettings()
            syncPackageInstallerSwitch()
        }
        row.setOnClickListener { toggle.toggle() }

        packageInstallerSwitch = toggle
        container.addView(row)
    }

    private fun addOfflineSyncRow(container: LinearLayout) {
        addDividerIfNeeded(container)

        val row = layoutInflater.inflate(R.layout.item_settings_toggle, container, false)
        row.findViewById<ImageView>(R.id.ivToggleIcon).setImageResource(R.drawable.ic_offline_mode)
        row.findViewById<TextView>(R.id.tvToggleTitle).text = "Offline sync"

        val toggle = row.findViewById<SwitchMaterial>(R.id.switchToggle)
        toggle.isChecked = FirebaseUtils.isOfflineSyncEnabled(this)
        toggle.setOnCheckedChangeListener { _, isChecked ->
            FirebaseUtils.setOfflineSync(this, isChecked)
            Toast.makeText(
                this,
                if (isChecked) "Offline sync on" else "Offline sync off",
                Toast.LENGTH_SHORT
            ).show()
        }
        row.setOnClickListener { toggle.toggle() }

        container.addView(row)
    }

    private fun addDividerIfNeeded(container: LinearLayout) {
        if (container.childCount == 0) return
        container.addView(buildDivider())
    }

    private fun buildDivider(): View {
        val divider = View(this)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        params.marginStart = dp(14)
        params.marginEnd = dp(14)
        divider.layoutParams = params
        divider.setBackgroundColor(ContextCompat.getColor(this, R.color.field_border))
        return divider
    }

    private fun buildRow(
        container: LinearLayout,
        iconRes: Int,
        title: String,
        titleColor: Int?,
        onClick: () -> Unit
    ): View {
        val row = layoutInflater.inflate(R.layout.item_settings_row, container, false)
        val icon = row.findViewById<ImageView>(R.id.ivRowIcon)
        icon.setImageResource(iconRes)
        val tvTitle = row.findViewById<TextView>(R.id.tvRowTitle)
        tvTitle.text = title
        if (titleColor != null) {
            tvTitle.setTextColor(titleColor)
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(titleColor))
            row.findViewById<View>(R.id.flRowIcon).setBackgroundResource(R.drawable.bg_sheet_icon_tile_red)
        }
        row.setOnClickListener { onClick() }
        return row
    }

    private fun addRow(
        container: LinearLayout,
        iconRes: Int,
        title: String,
        titleColor: Int? = null,
        onClick: () -> Unit
    ) {
        addDividerIfNeeded(container)
        container.addView(buildRow(container, iconRes, title, titleColor, onClick))
    }

    private fun addRowAt(
        container: LinearLayout,
        rowIndex: Int,
        iconRes: Int,
        title: String,
        onClick: () -> Unit
    ) {
        val rowCount = (container.childCount + 1) / 2
        val target = rowIndex.coerceIn(0, rowCount)
        val viewIndex = target * 2
        val row = buildRow(container, iconRes, title, null, onClick)
        if (target == 0) {
            container.addView(row, 0)
            if (container.childCount > 1) container.addView(buildDivider(), 1)
        } else {
            container.addView(buildDivider(), viewIndex - 1)
            container.addView(row, viewIndex)
        }
    }

    private fun addToggleRow(
        container: LinearLayout,
        iconRes: Int,
        title: String,
        prefKey: String,
        defaultValue: Boolean
    ) {
        addDividerIfNeeded(container)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val row = layoutInflater.inflate(R.layout.item_settings_toggle, container, false)
        row.findViewById<ImageView>(R.id.ivToggleIcon).setImageResource(iconRes)
        row.findViewById<TextView>(R.id.tvToggleTitle).text = title

        val toggle = row.findViewById<SwitchMaterial>(R.id.switchToggle)
        toggle.isChecked = prefs.getBoolean(prefKey, defaultValue)
        toggle.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(prefKey, isChecked).apply()
        }
        row.setOnClickListener { toggle.toggle() }

        container.addView(row)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun openWebsite() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APP_SHARE_URL)))
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to open website", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showLogoutConfirmationDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_logout, null)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnLogoutConfirm).setOnClickListener {
            dialog.dismiss()
            performLogout()
        }

        dialog.show()
    }

    private fun performLogout() {
        FirebaseAuth.getInstance().signOut()

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(GoogleAuthConfig.webClientId(this))
            .requestEmail()
            .build()
        GoogleSignIn.getClient(this, gso).signOut()

        val intent = Intent(this, WelcomeActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}