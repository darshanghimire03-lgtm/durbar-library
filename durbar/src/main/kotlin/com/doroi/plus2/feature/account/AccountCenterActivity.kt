package com.doroi.plus2.feature.account

import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.onboarding.WelcomeActivity
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import de.hdodenhof.circleimageview.CircleImageView

class AccountCenterActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth

    private lateinit var ivProfileIcon: CircleImageView
    private lateinit var tvFullName: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvRole: TextView

    private lateinit var tvAccountNameRow: TextView
    private lateinit var tvAccountPhoneRow: TextView
    private lateinit var rowChangeName: LinearLayout
    private lateinit var rowChangePhone: LinearLayout
    private lateinit var tvAccountBioRow: TextView
    private lateinit var rowChangeBio: LinearLayout

    private lateinit var tvEmailMethodStatus: TextView
    private lateinit var tvGoogleMethodStatus: TextView

    private lateinit var tvCreatePasswordLabel: TextView
    private lateinit var rowCreatePassword: LinearLayout
    private lateinit var rowDeleteAccount: LinearLayout

    private var hasPasswordLinked = false
    private var currentName = ""
    private var currentPhone = ""
    private var currentBio = ""

    private val phonePattern = Regex("^9[0-9]{9}$")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account_center)

        auth = FirebaseAuth.getInstance()

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        ivProfileIcon = findViewById(R.id.ivAccountProfileIcon)
        tvFullName = findViewById(R.id.tvAccountFullName)
        tvEmail = findViewById(R.id.tvAccountEmail)
        tvRole = findViewById(R.id.tvAccountRole)

        tvAccountNameRow = findViewById(R.id.tvAccountNameRow)
        tvAccountPhoneRow = findViewById(R.id.tvAccountPhoneRow)
        rowChangeName = findViewById(R.id.rowChangeName)
        rowChangePhone = findViewById(R.id.rowChangePhone)
        tvAccountBioRow = findViewById(R.id.tvAccountBioRow)
        rowChangeBio = findViewById(R.id.rowChangeBio)

        tvEmailMethodStatus = findViewById(R.id.tvEmailMethodStatus)
        tvGoogleMethodStatus = findViewById(R.id.tvGoogleMethodStatus)

        tvCreatePasswordLabel = findViewById(R.id.tvCreatePasswordLabel)
        rowCreatePassword = findViewById(R.id.rowCreatePassword)
        rowDeleteAccount = findViewById(R.id.rowDeleteAccount)

        detectLinkedMethods()
        loadUserDetails()

        rowChangeName.setOnClickListener { showChangeNameDialog() }
        rowChangePhone.setOnClickListener { showChangePhoneDialog() }
        rowChangeBio.setOnClickListener { showChangeBioDialog() }
        rowCreatePassword.setOnClickListener { showChangePasswordDialog() }
        rowDeleteAccount.setOnClickListener { showDeleteAccountDialog() }
    }

    override fun onResume() {
        super.onResume()
        detectLinkedMethods()
    }

    private fun buildDialog(view: View): AlertDialog {
        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        return dialog
    }

    private fun showDialog(dialog: AlertDialog) {
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        )
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun bindPasswordToggle(field: EditText, toggle: ImageView) {
        var visible = false
        toggle.setOnClickListener {
            visible = !visible
            field.inputType = InputType.TYPE_CLASS_TEXT or
                if (visible) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                else InputType.TYPE_TEXT_VARIATION_PASSWORD
            toggle.setImageResource(if (visible) R.drawable.ic_eye_open else R.drawable.ic_eye_closed)
            field.setSelection(field.text.length)
        }
    }

    private fun styleStatusChip(chip: TextView, linked: Boolean) {
        chip.text = if (linked) "Linked" else "Not linked"
        val color = ContextCompat.getColor(
            this,
            if (linked) R.color.ac_green else R.color.ac_text_secondary
        )
        chip.backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun detectLinkedMethods() {
        val firebaseUser = auth.currentUser
        val providers = firebaseUser?.providerData?.map { it.providerId } ?: emptyList()

        hasPasswordLinked = providers.contains("password")
        val hasGoogleLinked = providers.contains("google.com")

        styleStatusChip(tvEmailMethodStatus, hasPasswordLinked)
        styleStatusChip(tvGoogleMethodStatus, hasGoogleLinked)

        tvCreatePasswordLabel.text = if (hasPasswordLinked) "Change Password" else "Create New Password"
    }

    private fun loadUserDetails() {
        val uid = FirebaseUtils.currentUserId()
        val firebaseUser = auth.currentUser

        tvEmail.text = firebaseUser?.email.orEmpty()

        if (uid == null) return

        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java) ?: return@addOnSuccessListener
                bindUser(user)
            }
    }

    private fun bindUser(user: User) {
        currentName = user.fullName
        showName(user.fullName)

        currentPhone = user.phone
        showPhone(user.phone)

        currentBio = user.bio
        showBio(user.bio)

        tvRole.text = user.role
            .ifBlank { Constants.ROLE_STUDENT }
            .replaceFirstChar { it.uppercase() }

        if (user.profileImageUrl.isNotBlank()) {
            Glide.with(this)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(ivProfileIcon)
        } else {
            ivProfileIcon.setImageResource(R.drawable.ic_default_profile)
        }
    }

    private fun showName(name: String) {
        val text = name.ifBlank { "User" }
        tvFullName.text = text
        tvAccountNameRow.text = text
    }

    private fun showPhone(phone: String) {
        tvAccountPhoneRow.text = phone.ifBlank { "Add your phone number" }
    }

    private fun showBio(bio: String) {
        tvAccountBioRow.text = bio.ifBlank { "Add a short bio" }
    }

    private fun showChangeBioDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_change_bio, null)
        val etBio = view.findViewById<EditText>(R.id.etNewBio)
        val tvCancel = view.findViewById<TextView>(R.id.tvChangeBioCancel)
        val tvSave = view.findViewById<TextView>(R.id.tvChangeBioSave)

        etBio.setText(currentBio)
        etBio.setSelection(etBio.text.length)

        val dialog = buildDialog(view)

        tvCancel.setOnClickListener { dialog.dismiss() }
        tvSave.setOnClickListener {
            val bio = etBio.text.toString().trim().replace(Regex("[ \\t]+"), " ")
            if (bio == currentBio) {
                dialog.dismiss()
                return@setOnClickListener
            }
            applyNewBio(bio, dialog)
        }

        showDialog(dialog)
    }

    private fun applyNewBio(bio: String, dialog: AlertDialog) {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            Toast.makeText(this, "No signed-in account found", Toast.LENGTH_SHORT).show()
            return
        }

        FirebaseUtils.userDoc(uid).update("bio", bio)
            .addOnSuccessListener {
                currentBio = bio
                showBio(bio)
                Toast.makeText(this, "Bio updated", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to update: ${it.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun showChangeNameDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_change_name, null)
        val etName = view.findViewById<EditText>(R.id.etNewName)
        val tvCancel = view.findViewById<TextView>(R.id.tvChangeNameCancel)
        val tvSave = view.findViewById<TextView>(R.id.tvChangeNameSave)

        etName.setText(currentName)
        etName.setSelection(etName.text.length)

        val dialog = buildDialog(view)

        tvCancel.setOnClickListener { dialog.dismiss() }
        tvSave.setOnClickListener {
            val name = etName.text.toString().trim().replace(Regex("\\s+"), " ")
            if (name.length < 2) {
                etName.error = "Enter at least 2 characters"
                return@setOnClickListener
            }
            if (name == currentName) {
                dialog.dismiss()
                return@setOnClickListener
            }
            applyNewName(name, dialog)
        }

        showDialog(dialog)
    }

    private fun applyNewName(name: String, dialog: AlertDialog) {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            Toast.makeText(this, "No signed-in account found", Toast.LENGTH_SHORT).show()
            return
        }

        FirebaseUtils.userDoc(uid).update("fullName", name)
            .addOnSuccessListener {
                currentName = name
                showName(name)
                Toast.makeText(this, "Name updated", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to update: ${it.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun localPhoneDigits(stored: String): String {
        val digits = stored.filter { it.isDigit() }
        val local = if (digits.startsWith("977") && digits.length == 13) digits.substring(3) else digits
        return if (phonePattern.matches(local)) local else ""
    }

    private fun showChangePhoneDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_phone, null)
        val etPhone = view.findViewById<EditText>(R.id.etPhoneNumber)
        val tvCancel = view.findViewById<TextView>(R.id.tvPhoneCancel)
        val tvSave = view.findViewById<TextView>(R.id.tvPhoneSave)

        etPhone.setText(localPhoneDigits(currentPhone))
        etPhone.setSelection(etPhone.text.length)

        val dialog = buildDialog(view)

        tvCancel.setOnClickListener { dialog.dismiss() }
        tvSave.setOnClickListener {
            val digits = etPhone.text.toString().trim()
            if (!phonePattern.matches(digits)) {
                etPhone.error = "Enter a valid 10 digit number starting with 9"
                return@setOnClickListener
            }
            val full = "+977$digits"
            if (full == currentPhone) {
                dialog.dismiss()
                return@setOnClickListener
            }
            applyNewPhone(full, dialog)
        }

        showDialog(dialog)
    }

    private fun applyNewPhone(phone: String, dialog: AlertDialog) {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            Toast.makeText(this, "No signed-in account found", Toast.LENGTH_SHORT).show()
            return
        }

        FirebaseUtils.userDoc(uid).update("phone", phone)
            .addOnSuccessListener {
                currentPhone = phone
                showPhone(phone)
                Toast.makeText(this, "Phone number updated", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to update: ${it.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun showChangePasswordDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_change_pass, null)

        val frameOldPass = view.findViewById<View>(R.id.frameOldPass)
        val etOldPass = view.findViewById<EditText>(R.id.etOldPass)
        val etNewPass = view.findViewById<EditText>(R.id.etNewPass)
        val etConfirmPass = view.findViewById<EditText>(R.id.etConfirmPass)
        val ivToggleOldPass = view.findViewById<ImageView>(R.id.ivToggleOldPass)
        val ivToggleNewPass = view.findViewById<ImageView>(R.id.ivToggleNewPass)
        val ivToggleConfirmPass = view.findViewById<ImageView>(R.id.ivToggleConfirmPass)
        val tvTitle = view.findViewById<TextView>(R.id.tvCreatePassTitle)
        val tvCancel = view.findViewById<TextView>(R.id.tvCreatePassCancel)
        val tvConfirm = view.findViewById<TextView>(R.id.tvCreatePassConfirm)

        tvTitle.text = if (hasPasswordLinked) "Change Password" else "Create New Password"
        frameOldPass.visibility = if (hasPasswordLinked) View.VISIBLE else View.GONE

        bindPasswordToggle(etOldPass, ivToggleOldPass)
        bindPasswordToggle(etNewPass, ivToggleNewPass)
        bindPasswordToggle(etConfirmPass, ivToggleConfirmPass)

        val dialog = buildDialog(view)

        tvCancel.setOnClickListener { dialog.dismiss() }
        tvConfirm.setOnClickListener {
            val oldPass = etOldPass.text.toString()
            val newPass = etNewPass.text.toString().trim()
            val confirmPass = etConfirmPass.text.toString().trim()

            if (hasPasswordLinked && oldPass.isEmpty()) {
                etOldPass.error = "Enter your old password"
                return@setOnClickListener
            }

            if (newPass.length < 6) {
                etNewPass.error = "Password must be at least 6 characters"
                return@setOnClickListener
            }

            if (hasPasswordLinked && newPass == oldPass) {
                etNewPass.error = "New password must be different"
                return@setOnClickListener
            }

            if (newPass != confirmPass) {
                etConfirmPass.error = "Passwords do not match"
                return@setOnClickListener
            }

            applyNewPassword(oldPass, newPass, dialog)
        }

        showDialog(dialog)
    }

    private fun applyNewPassword(oldPassword: String, newPassword: String, dialog: AlertDialog) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            Toast.makeText(this, "No signed-in account found", Toast.LENGTH_SHORT).show()
            return
        }

        val email = firebaseUser.email
        if (email == null) {
            Toast.makeText(this, "No email found on this account", Toast.LENGTH_SHORT).show()
            return
        }

        if (!hasPasswordLinked) {
            val credential = EmailAuthProvider.getCredential(email, newPassword)
            firebaseUser.linkWithCredential(credential)
                .addOnSuccessListener {
                    Toast.makeText(
                        this,
                        "Password created. You can now log in with email and password on any device",
                        Toast.LENGTH_LONG
                    ).show()
                    detectLinkedMethods()
                    dialog.dismiss()
                }
                .addOnFailureListener {
                    Toast.makeText(this, "Failed to create password: ${it.message}", Toast.LENGTH_LONG).show()
                }
            return
        }

        val oldCredential = EmailAuthProvider.getCredential(email, oldPassword)
        firebaseUser.reauthenticate(oldCredential)
            .addOnSuccessListener {
                firebaseUser.updatePassword(newPassword)
                    .addOnSuccessListener {
                        Toast.makeText(this, "Password updated successfully", Toast.LENGTH_SHORT).show()
                        detectLinkedMethods()
                        dialog.dismiss()
                    }
                    .addOnFailureListener {
                        Toast.makeText(this, "Failed to update password: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
            .addOnFailureListener {
                Toast.makeText(this, "Old password is incorrect", Toast.LENGTH_SHORT).show()
            }
    }

    private fun showDeleteAccountDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_delete_account, null)

        val etPass = view.findViewById<EditText>(R.id.etDeleteAccountPass)
        val ivTogglePass = view.findViewById<ImageView>(R.id.ivToggleDeletePass)
        val tvCancel = view.findViewById<TextView>(R.id.tvDeleteAccountCancel)
        val tvConfirm = view.findViewById<TextView>(R.id.tvDeleteAccountConfirm)

        bindPasswordToggle(etPass, ivTogglePass)

        val dialog = buildDialog(view)

        tvCancel.setOnClickListener { dialog.dismiss() }
        tvConfirm.setOnClickListener {
            val enteredPassword = etPass.text.toString()

            if (enteredPassword.isEmpty()) {
                etPass.error = "Enter your password"
                return@setOnClickListener
            }

            confirmPasswordThenDelete(enteredPassword, dialog)
        }

        showDialog(dialog)
    }

    private fun confirmPasswordThenDelete(password: String, dialog: AlertDialog) {
        val firebaseUser = auth.currentUser
        val email = firebaseUser?.email

        if (firebaseUser == null || email == null) {
            Toast.makeText(this, "No signed-in account found", Toast.LENGTH_SHORT).show()
            return
        }

        val credential = EmailAuthProvider.getCredential(email, password)
        firebaseUser.reauthenticate(credential)
            .addOnSuccessListener {
                dialog.dismiss()

                if (BiometricHelper.canAuthenticate(this)) {
                    BiometricHelper.authenticate(
                        activity = this,
                        title = "Verify it's you",
                        subtitle = "Confirm your screen lock or biometric to delete your account",
                        onSuccess = { deleteAccountNow() },
                        onError = { message ->
                            Toast.makeText(this, "Verification failed: $message", Toast.LENGTH_SHORT).show()
                        }
                    )
                } else {
                    deleteAccountNow()
                }
            }
            .addOnFailureListener {
                Toast.makeText(this, "Incorrect password", Toast.LENGTH_SHORT).show()
            }
    }

    private fun deleteAccountNow() {
        val firebaseUser = auth.currentUser ?: return
        val uid = firebaseUser.uid

        FirebaseUtils.userDoc(uid).delete()
            .addOnCompleteListener {
                firebaseUser.delete()
                    .addOnSuccessListener {
                        Toast.makeText(this, "Account deleted", Toast.LENGTH_SHORT).show()

                        val intent = Intent(this, WelcomeActivity::class.java)
                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        startActivity(intent)
                        finish()
                    }
                    .addOnFailureListener {
                        Toast.makeText(this, "Failed to delete account: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
    }
}