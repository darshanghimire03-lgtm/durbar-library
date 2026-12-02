package com.doroi.plus2.feature.onboarding

import com.doroi.plus2.core.util.GoogleAuthConfig
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.ClassSection
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.Subjects
import com.doroi.plus2.data.model.User
import com.doroi.plus2.ui.main.MainActivity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.database.DatabaseReference
import de.hdodenhof.circleimageview.CircleImageView

class AccountSetupActivity : AppCompatActivity() {

    private lateinit var auth: FirebaseAuth
    private lateinit var googleSignInClient: GoogleSignInClient

    private lateinit var startRoot: View
    private lateinit var formRoot: View
    private lateinit var btnFormBack: View
    private lateinit var tvFormTitle: TextView
    private lateinit var tvFormSubtitle: TextView
    private lateinit var tvInvitedBy: TextView
    private lateinit var detailsRoot: View
    private lateinit var ivProfileImage: CircleImageView
    private lateinit var cameraIconContainer: View
    private lateinit var etFullName: EditText
    private lateinit var etPhone: EditText
    private lateinit var genderContainer: View
    private lateinit var actvGender: AutoCompleteTextView
    private lateinit var subjectContainer: View
    private lateinit var actvSubject: AutoCompleteTextView
    private lateinit var classSectionRoot: View
    private lateinit var cardClassA: MaterialCardView
    private lateinit var cardClassB: MaterialCardView
    private lateinit var btnGoogleContinue: MaterialButton
    private lateinit var btnNext: MaterialButton
    private lateinit var progressBar: ProgressBar

    private var classSectionOnly = false
    private var professorSectionOnly = false
    private var selfSignup = false
    private var inviteToken: String = ""
    private var isProfessorInvite = false
    private var inviterUid: String = ""
    private var inviterName: String = ""
    private var googleName: String = ""
    private var isLoading = false

    private var selectedImageUri: Uri? = null
    private val selectedSections = linkedSetOf<String>()

    private var pendingName = ""
    private var pendingPhone = ""
    private var pendingGender = ""
    private var pendingSubject = ""
    private var pendingSection = ""

    private val genderOptions = listOf("Male", "Female", "Other")
    private val subjectOptions: List<String> get() = Subjects.ALL

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedImageUri = uri
            ivProfileImage.setPadding(0, 0, 0, 0)
            Glide.with(this).load(uri).into(ivProfileImage)
        }
    }

    companion object {
        const val EXTRA_SELF_SIGNUP = "extra_self_signup"
        const val EXTRA_CLASS_SECTION_ONLY = "extra_class_section_only"
        const val EXTRA_PROFESSOR_SECTIONS = "extra_professor_sections"
        private const val RC_GOOGLE_SIGN_IN = 9002
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account_setup)

        auth = FirebaseAuth.getInstance()
        classSectionOnly = intent.getBooleanExtra(EXTRA_CLASS_SECTION_ONLY, false)
        professorSectionOnly = intent.getBooleanExtra(EXTRA_PROFESSOR_SECTIONS, false)
        selfSignup = intent.getBooleanExtra(EXTRA_SELF_SIGNUP, false)

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(GoogleAuthConfig.webClientId(this))
            .requestEmail()
            .build()
        googleSignInClient = GoogleSignIn.getClient(this, gso)

        bindViews()
        setupGenderDropdown()
        setupSubjectDropdown()
        setupClassCards()

        ivProfileImage.setOnClickListener { pickImageLauncher.launch("image/*") }
        cameraIconContainer.setOnClickListener { pickImageLauncher.launch("image/*") }
        btnGoogleContinue.setOnClickListener { startGoogleSignIn() }
        btnNext.setOnClickListener { attemptSubmit() }
        findViewById<View>(R.id.btnStartBack).setOnClickListener { goToWelcome() }
        btnFormBack.setOnClickListener { leaveForm() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (classSectionOnly) {
                    finishAffinity()
                    return
                }
                if (formRoot.visibility == View.VISIBLE) {
                    leaveForm()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (classSectionOnly) {
            beginClassSectionOnly()
            return
        }

        if (selfSignup) {
            beginSelfSignup()
            return
        }

        if (!parseInviteLink(intent)) {
            Toast.makeText(this, "Invalid invite link", Toast.LENGTH_LONG).show()
            goToWelcome()
            return
        }

        val currentUser = auth.currentUser
        if (currentUser != null) {
            setLoading(true)
            FirebaseUtils.userDoc(currentUser.uid).get()
                .addOnSuccessListener { snapshot ->
                    if (snapshot.exists()) {
                        Toast.makeText(this, "You already have an account", Toast.LENGTH_LONG).show()
                        goToMain()
                    } else {
                        auth.signOut()
                        googleSignInClient.signOut().addOnCompleteListener { loadInvite() }
                    }
                }
                .addOnFailureListener {
                    goToWelcome()
                }
        } else {
            loadInvite()
        }
    }

    private fun bindViews() {
        startRoot = findViewById(R.id.startRoot)
        formRoot = findViewById(R.id.formRoot)
        btnFormBack = findViewById(R.id.btnFormBack)
        tvFormTitle = findViewById(R.id.tvFormTitle)
        tvFormSubtitle = findViewById(R.id.tvFormSubtitle)
        tvInvitedBy = findViewById(R.id.tvInvitedBy)
        detailsRoot = findViewById(R.id.detailsRoot)
        ivProfileImage = findViewById(R.id.ivProfileImage)
        cameraIconContainer = findViewById(R.id.cameraIconContainer)
        etFullName = findViewById(R.id.etFullName)
        etPhone = findViewById(R.id.etPhone)
        genderContainer = findViewById(R.id.genderContainer)
        actvGender = findViewById(R.id.actvGender)
        subjectContainer = findViewById(R.id.subjectContainer)
        actvSubject = findViewById(R.id.actvSubject)
        classSectionRoot = findViewById(R.id.classSectionRoot)
        cardClassA = findViewById(R.id.cardClassA)
        cardClassB = findViewById(R.id.cardClassB)
        btnGoogleContinue = findViewById(R.id.btnGoogleContinue)
        btnNext = findViewById(R.id.btnNext)
        progressBar = findViewById(R.id.progressBar)
    }

    private fun setupDropdown(
        container: View,
        field: AutoCompleteTextView,
        options: List<String>
    ) {
        field.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, options))
        field.threshold = 0
        val toggle = {
            if (field.isPopupShowing) field.dismissDropDown() else field.showDropDown()
        }
        field.setOnClickListener { toggle() }
        container.setOnClickListener { toggle() }
    }

    private fun setupGenderDropdown() {
        setupDropdown(genderContainer, actvGender, genderOptions)
    }

    private fun setupSubjectDropdown() {
        setupDropdown(subjectContainer, actvSubject, subjectOptions)
    }

    private fun multiSectionMode(): Boolean = professorSectionOnly || isProfessorInvite

    private fun setupClassCards() {
        cardClassA.setOnClickListener { onSectionTapped("A") }
        cardClassB.setOnClickListener { onSectionTapped("B") }
        selectedSections.clear()
        renderSectionCards()
    }

    private fun onSectionTapped(section: String) {
        if (multiSectionMode()) {
            if (!selectedSections.add(section)) {
                selectedSections.remove(section)
            }
        } else {
            selectedSections.clear()
            selectedSections.add(section)
        }
        renderSectionCards()
    }

    private fun renderSectionCards() {
        styleCard(cardClassA, "A" in selectedSections)
        styleCard(cardClassB, "B" in selectedSections)
    }

    private fun styleCard(card: MaterialCardView, selected: Boolean) {
        val density = resources.displayMetrics.density
        if (selected) {
            card.strokeColor = ContextCompat.getColor(this, R.color.colorPrimary)
            card.strokeWidth = (3 * density).toInt()
            card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.ac_blue_soft))
        } else {
            card.strokeColor = ContextCompat.getColor(this, R.color.field_border)
            card.strokeWidth = (1.5f * density).toInt()
            card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.white))
        }
    }

    private fun beginClassSectionOnly() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            goToWelcome()
            return
        }

        isProfessorInvite = false
        setLoading(true)

        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                val user = snapshot.toObject(User::class.java)
                val alreadyDone = if (professorSectionOnly) {
                    user == null || SectionSet.parse(user.section).isNotEmpty()
                } else {
                    user == null ||
                        !ClassSection.requiresSection(user.role) ||
                        ClassSection.isValid(user.classLevel, user.section)
                }

                if (alreadyDone) {
                    finish()
                    return@addOnSuccessListener
                }

                setLoading(false)
                showClassSectionOnlyForm()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Could not load your profile", Toast.LENGTH_LONG).show()
                finishAffinity()
            }
    }

    private fun showClassSectionOnlyForm() {
        if (professorSectionOnly) {
            tvFormTitle.text = "Choose Your Classes"
            tvFormSubtitle.text = "Select the class you teach. Tap both if you teach both"
        } else {
            tvFormTitle.text = "Choose Your Class"
            tvFormSubtitle.text = "Select your class to continue"
        }
        tvInvitedBy.visibility = View.GONE
        btnFormBack.visibility = View.GONE
        detailsRoot.visibility = View.GONE
        classSectionRoot.visibility = View.VISIBLE
        btnNext.text = "Continue"
        startRoot.visibility = View.GONE
        formRoot.visibility = View.VISIBLE
    }

    private fun saveClassSectionOnly() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            goToWelcome()
            return
        }

        val sectionValue: String
        if (professorSectionOnly) {
            sectionValue = SectionSet.encode(selectedSections)
            if (sectionValue.isEmpty()) {
                Toast.makeText(this, "Select Class 11 A, Class 11 B or both", Toast.LENGTH_SHORT).show()
                return
            }
        } else {
            val single = selectedSections.firstOrNull().orEmpty()
            if (single !in ClassSection.SECTIONS) {
                Toast.makeText(this, "Select Class 11 A or Class 11 B", Toast.LENGTH_SHORT).show()
                return
            }
            sectionValue = single
        }

        setLoading(true)
        FirebaseUtils.userDoc(uid)
            .update(
                mapOf(
                    "classLevel" to ClassSection.DEFAULT_CLASS,
                    "section" to sectionValue
                )
            )
            .addOnCompleteListener { task ->
                setLoading(false)
                if (task.isSuccessful) {
                    finish()
                } else {
                    Toast.makeText(
                        this,
                        task.exception?.message ?: "Failed to save. Try again",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    private fun beginSelfSignup() {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            goToWelcome()
            return
        }

        isProfessorInvite = false
        googleName = firebaseUser.displayName.orEmpty()
        setLoading(true)

        FirebaseUtils.userDoc(firebaseUser.uid).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    goToMain()
                } else {
                    setLoading(false)
                    showForm()
                }
            }
            .addOnFailureListener {
                Toast.makeText(this, "Could not verify account", Toast.LENGTH_LONG).show()
                abandonSelfSignup()
            }
    }

    private fun parseInviteLink(intent: Intent?): Boolean {
        val data: Uri = intent?.data ?: return false
        if (intent.action != Intent.ACTION_VIEW) return false

        val segments = data.pathSegments
        val signupIndex = segments.indexOf("signup")
        if (signupIndex == -1) return false

        val rest = segments.drop(signupIndex + 1).filter { it.isNotBlank() }
        if (rest.isEmpty()) return false

        if (rest[0] == "prof") {
            isProfessorInvite = true
            inviteToken = rest.getOrNull(1).orEmpty()
        } else {
            isProfessorInvite = false
            inviteToken = rest[0]
        }

        inviteToken = FirebaseUtils.sanitizeKey(inviteToken)
        return inviteToken.isNotBlank()
    }

    private fun inviteRef(): DatabaseReference {
        val base = if (isProfessorInvite) FirebaseUtils.profLinksRef() else FirebaseUtils.studentLinksRef()
        return base.child(inviteToken)
    }

    private fun loadInvite() {
        setLoading(true)
        inviteRef().get()
            .addOnSuccessListener { snapshot ->
                val creator = snapshot.child("creatorUid").getValue(String::class.java).orEmpty()
                if (!snapshot.exists() || creator.isBlank()) {
                    Toast.makeText(this, "This invite link is invalid or expired", Toast.LENGTH_LONG).show()
                    goToWelcome()
                    return@addOnSuccessListener
                }
                inviterUid = creator
                loadInviter()
            }
            .addOnFailureListener { error ->
                Toast.makeText(this, "Unable to open invite: ${error.message}", Toast.LENGTH_LONG).show()
                goToWelcome()
            }
    }

    private fun loadInviter() {
        FirebaseUtils.userDoc(inviterUid).get()
            .addOnSuccessListener { snapshot ->
                val inviter = snapshot.toObject(User::class.java)
                if (inviter == null) {
                    Toast.makeText(this, "Inviter not found", Toast.LENGTH_LONG).show()
                    goToWelcome()
                    return@addOnSuccessListener
                }
                inviterName = inviter.fullName
                setLoading(false)
                showStart()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Unable to load inviter", Toast.LENGTH_LONG).show()
                goToWelcome()
            }
    }

    private fun showStart() {
        formRoot.visibility = View.GONE
        startRoot.visibility = View.VISIBLE
    }

    private fun showForm() {
        tvInvitedBy.text = if (selfSignup) "Welcome to Durbar" else "Invited by $inviterName"
        subjectContainer.visibility = if (isProfessorInvite) View.VISIBLE else View.GONE
        classSectionRoot.visibility = View.VISIBLE
        selectedSections.clear()
        renderSectionCards()
        if (etFullName.text.isNullOrBlank() && googleName.isNotBlank()) {
            etFullName.setText(googleName)
            etFullName.setSelection(etFullName.text.length)
        }
        startRoot.visibility = View.GONE
        formRoot.visibility = View.VISIBLE
    }

    private fun startGoogleSignIn() {
        setLoading(true)
        googleSignInClient.signOut().addOnCompleteListener {
            startActivityForResult(googleSignInClient.signInIntent, RC_GOOGLE_SIGN_IN)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != RC_GOOGLE_SIGN_IN) return

        val task = GoogleSignIn.getSignedInAccountFromIntent(data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken
            if (idToken == null) {
                setLoading(false)
                Toast.makeText(this, "Google sign-in failed. Please try again", Toast.LENGTH_LONG).show()
                return
            }
            googleName = account.displayName.orEmpty()
            firebaseAuthWithGoogle(idToken)
        } catch (e: ApiException) {
            setLoading(false)
            Toast.makeText(this, "Google sign-in cancelled", Toast.LENGTH_SHORT).show()
        }
    }

    private fun firebaseAuthWithGoogle(idToken: String) {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential).addOnCompleteListener(this) { task ->
            if (!task.isSuccessful) {
                setLoading(false)
                Toast.makeText(this, "Authentication failed. Please try again", Toast.LENGTH_LONG).show()
                return@addOnCompleteListener
            }
            checkAccountThenShowForm()
        }
    }

    private fun checkAccountThenShowForm() {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            setLoading(false)
            return
        }

        FirebaseUtils.userDoc(firebaseUser.uid).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    auth.signOut()
                    googleSignInClient.signOut().addOnCompleteListener {
                        setLoading(false)
                        Toast.makeText(
                            this,
                            "This Google account is already registered. Please log in",
                            Toast.LENGTH_LONG
                        ).show()
                        goToWelcome()
                    }
                } else {
                    setLoading(false)
                    showForm()
                }
            }
            .addOnFailureListener { error ->
                resetToStart("Could not verify account: ${error.message}")
            }
    }

    private fun attemptSubmit() {
        if (classSectionOnly) {
            saveClassSectionOnly()
            return
        }

        val fullName = etFullName.text.toString().trim()
        val phoneLocal = etPhone.text.toString().trim()
        val gender = actvGender.text.toString().trim()

        if (auth.currentUser == null) {
            resetToStart("Please continue with Google first")
            return
        }
        if (selectedImageUri == null) {
            Toast.makeText(this, "Please select a profile picture", Toast.LENGTH_SHORT).show()
            return
        }
        if (fullName.isEmpty()) {
            Toast.makeText(this, "Enter your full name", Toast.LENGTH_SHORT).show()
            return
        }
        if (phoneLocal.isEmpty()) {
            Toast.makeText(this, "Enter your phone number", Toast.LENGTH_SHORT).show()
            return
        }
        if (phoneLocal.length != 10 || !phoneLocal.all { it.isDigit() }) {
            Toast.makeText(this, "Enter a valid 10-digit phone number", Toast.LENGTH_SHORT).show()
            return
        }
        if (gender.isEmpty() || gender !in genderOptions) {
            Toast.makeText(this, "Select your gender", Toast.LENGTH_SHORT).show()
            return
        }

        var subject = ""
        val section: String

        if (isProfessorInvite) {
            subject = actvSubject.text.toString().trim()
            if (subject.isEmpty() || subject !in subjectOptions) {
                Toast.makeText(this, "Choose your subject", Toast.LENGTH_SHORT).show()
                return
            }
            section = SectionSet.encode(selectedSections)
            if (section.isEmpty()) {
                Toast.makeText(this, "Select Class 11 A, Class 11 B or both", Toast.LENGTH_SHORT).show()
                return
            }
        } else {
            val single = selectedSections.firstOrNull().orEmpty()
            if (single !in ClassSection.SECTIONS) {
                Toast.makeText(this, "Select Class 11 A or Class 11 B", Toast.LENGTH_SHORT).show()
                return
            }
            section = single
        }

        pendingName = fullName
        pendingPhone = "+977$phoneLocal"
        pendingGender = gender
        pendingSubject = subject
        pendingSection = section

        setLoading(true)
        uploadImageAndSave()
    }

    private fun uploadImageAndSave() {
        val uri = selectedImageUri
        val uid = auth.currentUser?.uid
        if (uri == null || uid == null) {
            setLoading(false)
            Toast.makeText(this, "Profile picture missing", Toast.LENGTH_SHORT).show()
            return
        }

        UploadHelper.uploadProfileImage(this, uri, uid, object : UploadHelper.UploadCallback {
            override fun onSuccess(imageUrl: String) {
                runOnUiThread { saveUser(imageUrl) }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    setLoading(false)
                    Toast.makeText(
                        this@AccountSetupActivity,
                        "Image upload failed: $error",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        })
    }

    private fun saveUser(imageUrl: String) {
        val firebaseUser = auth.currentUser
        if (firebaseUser == null) {
            resetToStart("Session expired. Please continue with Google again")
            return
        }

        val user = User(
            uid = firebaseUser.uid,
            email = firebaseUser.email ?: "",
            fullName = pendingName,
            profileImageUrl = imageUrl,
            role = if (isProfessorInvite) Constants.ROLE_PROFESSOR else Constants.ROLE_STUDENT,
            phone = pendingPhone,
            gender = pendingGender,
            assignedSubject = pendingSubject,
            classLevel = ClassSection.DEFAULT_CLASS,
            section = pendingSection
        )

        FirebaseUtils.userDoc(firebaseUser.uid).set(user)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    if (selfSignup) {
                        setLoading(false)
                        goToMain()
                    } else {
                        inviteRef().removeValue().addOnCompleteListener {
                            setLoading(false)
                            goToMain()
                        }
                    }
                } else {
                    resetToStart("${task.exception?.message ?: "Failed to save profile"}. Account not registered")
                }
            }
    }

    private fun leaveForm() {
        if (isLoading || classSectionOnly) return
        if (selfSignup) {
            abandonSelfSignup()
        } else {
            resetToStart(null)
        }
    }

    private fun abandonSelfSignup() {
        val user = auth.currentUser
        val finish = {
            auth.signOut()
            googleSignInClient.signOut().addOnCompleteListener {
                setLoading(false)
                goToWelcome()
            }
        }
        if (user != null) {
            user.delete().addOnCompleteListener { finish() }
        } else {
            finish()
        }
    }

    private fun resetToStart(message: String?) {
        if (selfSignup) {
            if (message != null) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
            abandonSelfSignup()
            return
        }

        val user = auth.currentUser
        val finish = {
            auth.signOut()
            googleSignInClient.signOut().addOnCompleteListener {
                setLoading(false)
                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
                showStart()
            }
        }
        if (user != null) {
            user.delete().addOnCompleteListener { finish() }
        } else {
            finish()
        }
    }

    private fun setLoading(loading: Boolean) {
        isLoading = loading
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
        btnGoogleContinue.isEnabled = !loading
        btnNext.isEnabled = !loading
    }

    private fun goToMain() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }

    private fun goToWelcome() {
        val intent = Intent(this, WelcomeActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }
}