package com.doroi.plus2.feature.profile

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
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
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.PostAudience
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.doroi.plus2.feature.post.PostAdapter
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import de.hdodenhof.circleimageview.CircleImageView

class UserProfileActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_UID = "extra_uid"
        private const val PROFILE_LINK_BASE = "https://durbar-plus2.vercel.app/user/"

        fun open(context: Context, uid: String) {
            if (uid.isBlank()) return
            val intent = Intent(context, UserProfileActivity::class.java)
            intent.putExtra(EXTRA_UID, uid)
            context.startActivity(intent)
        }
    }

    private var targetUid: String? = null

    private lateinit var ivProfileImage: CircleImageView
    private var profileImageUrl: String = ""
    private var bannerUrl: String = ""
    private lateinit var ivBanner: ImageView
    private lateinit var ivRoleBadge: ImageView
    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileRole: TextView
    private lateinit var tvProfileBio: TextView
    private lateinit var btnMessage: TextView
    private lateinit var rvUserPosts: RecyclerView
    private lateinit var tvUserEmpty: TextView
    private lateinit var statusScrim: View

    private lateinit var postAdapter: PostAdapter

    private var postsRegistration: ListenerRegistration? = null

    private var userPosts: List<Post> = emptyList()
    private var rawUserPosts: List<Post> = emptyList()
    private var viewerSections: Set<String> = emptySet()
    private var viewerLoaded = false
    private var targetSections: Set<String> = emptySet()
    private var targetSectionLoaded = false
    private var statusBarDarkIcons = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        setContentView(R.layout.activity_user_profile)
        setStatusBarDarkIcons(false)

        statusScrim = findViewById(R.id.statusScrim)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.menu_user_profile)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_share) {
                shareProfileLink()
                true
            } else {
                false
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

        val scrollThreshold = (140 * resources.displayMetrics.density)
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
        ivRoleBadge = findViewById(R.id.ivRoleBadge)
        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileRole = findViewById(R.id.tvProfileRole)
        tvProfileBio = findViewById(R.id.tvProfileBio)
        btnMessage = findViewById(R.id.btnMessage)
        rvUserPosts = findViewById(R.id.rvUserPosts)
        tvUserEmpty = findViewById(R.id.tvUserEmpty)

        targetUid = intent.getStringExtra(EXTRA_UID)

        if (targetUid.isNullOrBlank()) {
            finish()
            return
        }

        btnMessage.visibility =
            if (targetUid == FirebaseAuth.getInstance().currentUser?.uid) View.GONE else View.VISIBLE

        postAdapter = PostAdapter(photoSource = PhotoActivity.SOURCE_USER_PROFILE)
        postAdapter.setOnAuthorClickListener { }
        rvUserPosts.layoutManager = LinearLayoutManager(this)
        rvUserPosts.adapter = postAdapter

        ivProfileImage.setOnClickListener {
            if (profileImageUrl.isNotBlank()) {
                PhotoActivity.start(
                    this,
                    listOf(profileImageUrl),
                    0,
                    PhotoActivity.SOURCE_USER_PROFILE
                )
            }
        }

        ivBanner.setOnClickListener {
            if (bannerUrl.isNotBlank()) {
                PhotoActivity.start(
                    this,
                    listOf(bannerUrl),
                    0,
                    PhotoActivity.SOURCE_USER_PROFILE
                )
            }
        }

        btnMessage.setOnClickListener { openChat() }

        renderContent()
        loadUser()
        loadUserPosts()
    }

    private fun setStatusBarDarkIcons(dark: Boolean) {
        if (statusBarDarkIcons == dark && window.decorView.isAttachedToWindow) return
        statusBarDarkIcons = dark
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = dark
    }

    private fun renderContent() {
        rvUserPosts.visibility = if (userPosts.isEmpty()) View.GONE else View.VISIBLE
        tvUserEmpty.text = "No posts yet"
        tvUserEmpty.visibility = if (userPosts.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadUser() {
        val uid = targetUid ?: return
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java)
                targetSections = SectionSet.parse(user?.section)
                targetSectionLoaded = true
                if (user != null) bindUser(user)
                applyPostFilter()
            }
            .addOnFailureListener {
                targetSectionLoaded = true
                applyPostFilter()
            }
    }

    private fun loadViewer() {
        val viewerUid = FirebaseAuth.getInstance().currentUser?.uid
        if (viewerUid == null) {
            viewerLoaded = true
            applyPostFilter()
            return
        }
        FirebaseUtils.userDoc(viewerUid).get()
            .addOnSuccessListener { snapshot ->
                viewerSections = SectionSet.parse(snapshot.toObject(User::class.java)?.section)
                viewerLoaded = true
                applyPostFilter()
            }
            .addOnFailureListener {
                viewerLoaded = true
                applyPostFilter()
            }
    }

    private fun applyPostFilter() {
        if (isFinishing || !viewerLoaded || !targetSectionLoaded) return
        val viewerUid = FirebaseAuth.getInstance().currentUser?.uid
        val list = rawUserPosts.filter {
            PostAudience.isVisible(
                it.privacy,
                it.authorUid,
                viewerUid,
                viewerSections,
                targetSections
            )
        }
        userPosts = list
        postAdapter.submitList(list)
        renderContent()
    }

    private fun loadUserPosts() {
        val uid = targetUid ?: return
        loadViewer()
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
                rawUserPosts = list
                applyPostFilter()
            }
    }

    private fun roleLabel(role: String): String {
        return when (role) {
            Constants.ROLE_CAPTAIN -> "Captain"
            Constants.ROLE_MODERATOR -> "Moderator"
            Constants.ROLE_PROFESSOR -> "Professor"
            else -> "Student"
        }
    }

    private fun bindUser(user: User) {
        val role = user.role.ifBlank { Constants.ROLE_STUDENT }

        val defaultName = when (role) {
            Constants.ROLE_PROFESSOR, Constants.ROLE_MODERATOR -> "Professor"
            else -> "Student"
        }

        tvProfileName.text = user.fullName.ifBlank { defaultName }
        tvProfileRole.text = roleLabel(role)

        BadgeRepository.bind(ivRoleBadge, role)

        tvProfileBio.text = user.bio
        tvProfileBio.visibility = if (user.bio.isBlank()) View.GONE else View.VISIBLE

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
    }

    private fun openChat() {
        val uid = targetUid ?: return
        ChatActivity.open(this, uid)
    }

    private fun shareProfileLink() {
        val uid = targetUid
        if (uid.isNullOrBlank()) {
            Toast.makeText(this, "Unable to share profile right now", Toast.LENGTH_SHORT).show()
            return
        }

        val shareLink = PROFILE_LINK_BASE + uid

        ShareBottomSheet.show(supportFragmentManager, shareLink)
    }

    override fun onDestroy() {
        super.onDestroy()
        postsRegistration?.remove()
        postsRegistration = null
    }
}