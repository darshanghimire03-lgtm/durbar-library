package com.doroi.plus2.feature.profile

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.feature.account.AccountCenterActivity
import com.doroi.plus2.feature.post.PostAdapter
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import de.hdodenhof.circleimageview.CircleImageView

class ProfileActivity : AppCompatActivity() {

    companion object {
        fun open(context: Context) {
            context.startActivity(Intent(context, ProfileActivity::class.java))
        }
    }

    private var currentUid: String? = null

    private lateinit var ivProfileImage: CircleImageView
    private var profileImageUrl: String = ""
    private var bannerUrl: String = ""
    private var bio: String = ""
    private lateinit var ivBanner: ImageView
    private lateinit var btnChangeBanner: ImageView
    private lateinit var progressBanner: ProgressBar
    private lateinit var tvProfileBio: TextView
    private lateinit var ivRoleBadge: ImageView
    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileRole: TextView
    private lateinit var btnChangeProfile: ImageView
    private lateinit var rvUserPosts: RecyclerView
    private lateinit var tvUserEmpty: TextView
    private lateinit var statusScrim: View

    private lateinit var postAdapter: PostAdapter

    private var postsRegistration: ListenerRegistration? = null

    private var userPosts: List<Post> = emptyList()

    private var isUploadingPhoto = false
    private var isUploadingBanner = false
    private var statusBarDarkIcons = false

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            uploadProfileImage(uri)
        }
    }

    private val pickBannerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            uploadBanner(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        setContentView(R.layout.activity_profile)
        setStatusBarDarkIcons(false)

        statusScrim = findViewById(R.id.statusScrim)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.menu_profile)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_edit -> {
                    startActivity(Intent(this, AccountCenterActivity::class.java))
                    true
                }
                R.id.action_share -> {
                    shareProfileLink()
                    true
                }
                else -> false
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.profileRoot)) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val scrimParams = statusScrim.layoutParams
            scrimParams.height = top
            statusScrim.layoutParams = scrimParams
            val toolbarParams = toolbar.layoutParams as FrameLayout.LayoutParams
            toolbarParams.topMargin = top
            toolbar.layoutParams = toolbarParams
            insets
        }

        val scrollThreshold = dp(140).toFloat()
        findViewById<NestedScrollView>(R.id.profileScroll).setOnScrollChangeListener(
            NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                val progress = (scrollY / scrollThreshold).coerceIn(0f, 1f)
                statusScrim.alpha = progress
                statusScrim.visibility = if (progress > 0f) View.VISIBLE else View.INVISIBLE
                setStatusBarDarkIcons(progress > 0.5f)
            }
        )

        ivProfileImage = findViewById(R.id.ivProfileImage)
        ivBanner = findViewById(R.id.ivBanner)
        btnChangeBanner = findViewById(R.id.btnChangeBanner)
        progressBanner = findViewById(R.id.progressBanner)
        tvProfileBio = findViewById(R.id.tvProfileBio)
        ivRoleBadge = findViewById(R.id.ivRoleBadge)
        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileRole = findViewById(R.id.tvProfileRole)
        btnChangeProfile = findViewById(R.id.btnChangeProfile)
        rvUserPosts = findViewById(R.id.rvUserPosts)
        tvUserEmpty = findViewById(R.id.tvUserEmpty)

        currentUid = FirebaseAuth.getInstance().currentUser?.uid

        if (currentUid.isNullOrBlank()) {
            finish()
            return
        }

        postAdapter = PostAdapter()
        postAdapter.setOnAuthorClickListener { }
        rvUserPosts.layoutManager = LinearLayoutManager(this)
        rvUserPosts.adapter = postAdapter

        ivProfileImage.setOnClickListener {
            if (profileImageUrl.isNotBlank()) {
                PhotoActivity.start(
                    this,
                    listOf(profileImageUrl),
                    0,
                    PhotoActivity.SOURCE_PROFILE
                )
            }
        }

        ivBanner.setOnClickListener {
            if (bannerUrl.isNotBlank()) {
                PhotoActivity.start(
                    this,
                    listOf(bannerUrl),
                    0,
                    PhotoActivity.SOURCE_PROFILE
                )
            }
        }

        btnChangeBanner.setOnClickListener {
            if (!isUploadingBanner) {
                pickBannerLauncher.launch("image/*")
            }
        }

        btnChangeProfile.setOnClickListener {
            if (!isUploadingPhoto) {
                pickImageLauncher.launch("image/*")
            }
        }

        tvProfileName.text = FirebaseAuth.getInstance().currentUser?.displayName ?: "User"

        renderBio()
        renderContent()
        loadUserPosts()
    }

    override fun onResume() {
        super.onResume()
        if (!isUploadingPhoto && !isUploadingBanner) {
            loadUser()
        }
    }

    private fun setStatusBarDarkIcons(dark: Boolean) {
        if (statusBarDarkIcons == dark && window.decorView.isAttachedToWindow) return
        statusBarDarkIcons = dark
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = dark
    }

    private fun uploadProfileImage(uri: Uri) {
        val uid = currentUid ?: return
        if (isUploadingPhoto) return

        setUploading(true)
        Glide.with(this).load(uri).into(ivProfileImage)

        UploadHelper.uploadProfileImage(this, uri, uid, object : UploadHelper.UploadCallback {
            override fun onSuccess(imageUrl: String) {
                FirebaseUtils.userDoc(uid).update("profileImageUrl", imageUrl)
                    .addOnSuccessListener {
                        if (isFinishing || isDestroyed) return@addOnSuccessListener
                        profileImageUrl = imageUrl
                        setUploading(false)
                        Toast.makeText(
                            this@ProfileActivity,
                            "Profile picture updated",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener {
                        if (isFinishing || isDestroyed) return@addOnFailureListener
                        setUploading(false)
                        Toast.makeText(
                            this@ProfileActivity,
                            "Failed to save: ${it.message}",
                            Toast.LENGTH_LONG
                        ).show()
                        loadUser()
                    }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setUploading(false)
                    Toast.makeText(
                        this@ProfileActivity,
                        "Image upload failed: $error",
                        Toast.LENGTH_LONG
                    ).show()
                    loadUser()
                }
            }
        })
    }

    private fun uploadBanner(uri: Uri) {
        val uid = currentUid ?: return
        if (isUploadingBanner) return

        setBannerUploading(true)
        Glide.with(this).load(uri).centerCrop().into(ivBanner)

        UploadHelper.uploadImage(this, uri, object : UploadHelper.UploadCallback {
            override fun onSuccess(url: String) {
                FirebaseUtils.userDoc(uid).update("bannerUrl", url)
                    .addOnSuccessListener {
                        if (isFinishing || isDestroyed) return@addOnSuccessListener
                        bannerUrl = url
                        setBannerUploading(false)
                        Toast.makeText(
                            this@ProfileActivity,
                            "Banner updated",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .addOnFailureListener {
                        if (isFinishing || isDestroyed) return@addOnFailureListener
                        setBannerUploading(false)
                        Toast.makeText(
                            this@ProfileActivity,
                            "Failed to save: ${it.message}",
                            Toast.LENGTH_LONG
                        ).show()
                        loadUser()
                    }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    setBannerUploading(false)
                    Toast.makeText(
                        this@ProfileActivity,
                        "Banner upload failed: $error",
                        Toast.LENGTH_LONG
                    ).show()
                    loadUser()
                }
            }
        })
    }

    private fun setUploading(uploading: Boolean) {
        isUploadingPhoto = uploading
        btnChangeProfile.isEnabled = !uploading
        btnChangeProfile.alpha = if (uploading) 0.5f else 1f
        ivProfileImage.alpha = if (uploading) 0.7f else 1f
    }

    private fun setBannerUploading(uploading: Boolean) {
        isUploadingBanner = uploading
        btnChangeBanner.isEnabled = !uploading
        btnChangeBanner.alpha = if (uploading) 0.6f else 1f
        progressBanner.visibility = if (uploading) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun renderBio() {
        tvProfileBio.text = bio
        tvProfileBio.visibility = if (bio.isBlank()) View.GONE else View.VISIBLE
    }

    private fun renderContent() {
        rvUserPosts.visibility = if (userPosts.isEmpty()) View.GONE else View.VISIBLE
        tvUserEmpty.text = "No posts yet"
        tvUserEmpty.visibility = if (userPosts.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadUser() {
        val uid = currentUid ?: return
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java) ?: return@addOnSuccessListener
                bindUser(user)
            }
    }

    private fun loadUserPosts() {
        val uid = currentUid ?: return
        postsRegistration?.remove()
        postsRegistration = FirebaseUtils.postsCol()
            .whereEqualTo("authorUid", uid)
            .addSnapshotListener { snapshot, error ->
                if (isFinishing || isDestroyed) return@addSnapshotListener
                if (error != null || snapshot == null) return@addSnapshotListener
                val list = mutableListOf<Post>()
                for (doc in snapshot.documents) {
                    val post = doc.toObject(Post::class.java) ?: continue
                    list.add(post.copy(postId = post.postId.ifBlank { doc.id }))
                }
                list.sortByDescending { it.createdAt }
                userPosts = list
                postAdapter.submitList(list)
                renderContent()
            }
    }

    private fun bindUser(user: User) {
        val role = user.role.ifBlank { Constants.ROLE_STUDENT }

        val defaultName = when (role) {
            Constants.ROLE_PROFESSOR, Constants.ROLE_MODERATOR -> "Professor"
            else -> "Student"
        }

        tvProfileName.text = user.fullName.ifBlank { defaultName }

        tvProfileRole.text = when (role) {
            Constants.ROLE_CAPTAIN -> "Captain"
            Constants.ROLE_MODERATOR -> "Moderator"
            Constants.ROLE_PROFESSOR -> "Professor"
            else -> "Student"
        }

        BadgeRepository.bind(ivRoleBadge, role)

        profileImageUrl = user.profileImageUrl
        if (user.profileImageUrl.isNotBlank()) {
            Glide.with(this)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(ivProfileImage)
        } else {
            ivProfileImage.setImageResource(R.drawable.ic_default_profile)
        }

        bannerUrl = user.bannerUrl
        if (user.bannerUrl.isNotBlank()) {
            Glide.with(this)
                .load(user.bannerUrl)
                .centerCrop()
                .into(ivBanner)
        } else {
            ivBanner.setImageDrawable(null)
        }

        bio = user.bio
        renderBio()
    }

    private fun shareProfileLink() {
        val uid = currentUid
        if (uid.isNullOrBlank()) {
            Toast.makeText(this, "Unable to share profile right now", Toast.LENGTH_SHORT).show()
            return
        }

        val shareLink = "https://durbar-plus2.vercel.app/user/$uid"

        ShareBottomSheet.show(supportFragmentManager, shareLink)
    }

    override fun onDestroy() {
        super.onDestroy()
        postsRegistration?.remove()
        postsRegistration = null
    }
}