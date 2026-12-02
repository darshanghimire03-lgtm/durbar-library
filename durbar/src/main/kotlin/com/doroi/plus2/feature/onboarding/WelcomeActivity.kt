package com.doroi.plus2.feature.onboarding

import com.doroi.plus2.core.util.GoogleAuthConfig
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.Patterns
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.AppUpdate
import com.doroi.plus2.feature.account.ContinueAsManager
import com.doroi.plus2.feature.account.ContinueProfile
import com.doroi.plus2.feature.update.UpdateAvailableBottomSheet
import com.doroi.plus2.ui.main.MainActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import de.hdodenhof.circleimageview.CircleImageView

class WelcomeActivity : AppCompatActivity() {

    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var ivTogglePassword: ImageView
    private lateinit var btnLogin: MaterialButton
    private lateinit var btnGoogleSignIn: MaterialButton
    private lateinit var progressBar: ProgressBar
    private lateinit var continueCard: LinearLayout
    private lateinit var ivContinueAvatar: CircleImageView
    private lateinit var tvContinueAs: TextView

    private lateinit var auth: FirebaseAuth
    private lateinit var googleSignInClient: GoogleSignInClient

    private var isPasswordVisible = false
    private var pendingUpdate: AppUpdate? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    companion object {
        private const val RC_GOOGLE_SIGN_IN = 9001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_welcome)

        window.statusBarColor = Color.parseColor("#DCEAFC")
        window.navigationBarColor = Color.parseColor("#F8FBFF")
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = true
        insetsController.isAppearanceLightNavigationBars = true

        auth = FirebaseAuth.getInstance()

        etEmail = findViewById(R.id.etEmail)
        etPassword = findViewById(R.id.etPassword)
        ivTogglePassword = findViewById(R.id.ivTogglePassword)
        btnLogin = findViewById(R.id.btnLogin)
        btnGoogleSignIn = findViewById(R.id.btnGoogleSignIn)
        progressBar = findViewById(R.id.progressBar)
        continueCard = findViewById(R.id.continueCard)
        ivContinueAvatar = findViewById(R.id.ivContinueAvatar)
        tvContinueAs = findViewById(R.id.tvContinueAs)

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(GoogleAuthConfig.webClientId(this))
            .requestEmail()
            .build()
        googleSignInClient = GoogleSignIn.getClient(this, gso)

        ivTogglePassword.setOnClickListener { togglePasswordVisibility() }
        btnLogin.setOnClickListener { attemptLogin() }
        btnGoogleSignIn.setOnClickListener {
            googleSignInClient.signOut().addOnCompleteListener {
                startActivityForResult(googleSignInClient.signInIntent, RC_GOOGLE_SIGN_IN)
            }
        }

        continueCard.setOnClickListener { continueWithSavedAccount() }

        if (auth.currentUser != null) {
            goToMainIfAccountExists(false)
        } else {
            requestNotificationPermissionIfNeeded()
            checkForUpdate()
            loadContinueAs()
        }
    }

    private fun loadContinueAs() {
        val profile = ContinueAsManager.savedProfile(this)
        if (profile == null) {
            hideContinueAs()
        } else {
            showContinueAs(profile)
        }
    }

    private fun showContinueAs(profile: ContinueProfile) {
        tvContinueAs.text = "Continue as ${profile.firstName}"
        if (profile.photo.isNotBlank()) {
            Glide.with(this)
                .load(profile.photo)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(ivContinueAvatar)
        } else {
            ivContinueAvatar.setImageResource(R.drawable.ic_default_profile)
        }
        continueCard.visibility = View.VISIBLE
    }

    private fun hideContinueAs() {
        continueCard.visibility = View.GONE
    }

    private fun continueWithSavedAccount() {
        setLoading(true)
        ContinueAsManager.signIn(
            this,
            onSuccess = { goToMainIfAccountExists(false) },
            onError = { message ->
                setLoading(false)
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                if (!ContinueAsManager.hasSavedAccount(this)) hideContinueAs()
            }
        )
    }

    override fun onResume() {
        super.onResume()
        showPendingUpdateIfReady()
    }

    private fun checkForUpdate() {
        val installedVersion = currentVersionCode()

        FirebaseUtils.appUpdateRef().get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val update = snapshot.getValue(AppUpdate::class.java) ?: return@addOnSuccessListener
                if (update.downloadUrl.isNotBlank() && installedVersion < update.versionCode) {
                    pendingUpdate = update
                    showPendingUpdateIfReady()
                }
            }
    }

    private fun showPendingUpdateIfReady() {
        if (isFinishing || isDestroyed) return
        val update = pendingUpdate ?: return
        if (supportFragmentManager.isStateSaved) return

        pendingUpdate = null

        val whatsNewItems = update.whatsNew
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        UpdateAvailableBottomSheet.showIfNeeded(
            supportFragmentManager,
            update.versionName,
            update.versionCode,
            update.downloadUrl,
            whatsNewItems
        )
    }

    private fun currentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (e: Exception) {
            0L
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun togglePasswordVisibility() {
        isPasswordVisible = !isPasswordVisible
        if (isPasswordVisible) {
            etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            ivTogglePassword.setImageResource(R.drawable.ic_eye_open)
        } else {
            etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            ivTogglePassword.setImageResource(R.drawable.ic_eye_closed)
        }
        etPassword.setSelection(etPassword.text.length)
    }

    private fun attemptLogin() {
        val email = etEmail.text.toString().trim()
        val password = etPassword.text.toString().trim()

        if (!validateInputs(email, password)) return

        setLoading(true)
        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    goToMainIfAccountExists(false)
                } else {
                    setLoading(false)
                    Toast.makeText(this, task.exception?.message ?: "Login failed", Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun validateInputs(email: String, password: String): Boolean {
        if (email.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            Toast.makeText(this, "Enter a valid email", Toast.LENGTH_SHORT).show()
            return false
        }
        if (password.isEmpty()) {
            Toast.makeText(this, "Enter your password", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun setLoading(loading: Boolean) {
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        btnLogin.isEnabled = !loading
        btnGoogleSignIn.isEnabled = !loading
        continueCard.isEnabled = !loading
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_GOOGLE_SIGN_IN) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            try {
                val account = task.getResult(ApiException::class.java)
                val idToken = account.idToken
                if (idToken == null) {
                    Toast.makeText(this, "Google sign-in failed", Toast.LENGTH_LONG).show()
                    return
                }
                firebaseAuthWithGoogle(idToken)
            } catch (e: ApiException) {
                Toast.makeText(this, "Google sign-in failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun firebaseAuthWithGoogle(idToken: String) {
        setLoading(true)
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential)
            .addOnCompleteListener(this) { task ->
                if (!task.isSuccessful) {
                    setLoading(false)
                    Toast.makeText(this, "Authentication failed: ${task.exception?.message}", Toast.LENGTH_LONG).show()
                    return@addOnCompleteListener
                }

                val isNewUser = task.result?.additionalUserInfo?.isNewUser == true
                if (isNewUser) {
                    startStudentSignup()
                } else {
                    goToMainIfAccountExists(true)
                }
            }
    }

    private fun startStudentSignup() {
        setLoading(false)
        val intent = Intent(this, AccountSetupActivity::class.java)
        intent.putExtra(AccountSetupActivity.EXTRA_SELF_SIGNUP, true)
        startActivity(intent)
        finish()
    }

    private fun goToMainIfAccountExists(googleFlow: Boolean) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            setLoading(false)
            return
        }

        setLoading(true)
        FirebaseUtils.userDoc(firebaseUser.uid).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    setLoading(false)
                    val intent = Intent(this@WelcomeActivity, MainActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finish()
                } else if (googleFlow) {
                    startStudentSignup()
                } else {
                    rejectUnregisteredAccount(deleteAuthUser = false)
                }
            }
            .addOnFailureListener {
                auth.signOut()
                googleSignInClient.signOut()
                setLoading(false)
                Toast.makeText(this@WelcomeActivity, "Could not verify your account. Try again.", Toast.LENGTH_LONG).show()
            }
    }

    private fun rejectUnregisteredAccount(deleteAuthUser: Boolean) {
        val finish = {
            auth.signOut()
            googleSignInClient.signOut().addOnCompleteListener {
                setLoading(false)
                Toast.makeText(
                    this,
                    "No account found for this login. Please use a registered account.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        val user = auth.currentUser
        if (deleteAuthUser && user != null) {
            user.delete().addOnCompleteListener { finish() }
        } else {
            finish()
        }
    }
}