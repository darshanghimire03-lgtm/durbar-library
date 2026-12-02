package com.doroi.plus2.feature.post

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.ClassSection
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.PostAudience
import com.doroi.plus2.data.model.PostPrivacy
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.onboarding.WelcomeActivity
import com.doroi.plus2.feature.share.ShareContent
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth

class PostActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_EDIT_POST_ID = "extra_edit_post_id"
        private const val EXTRA_EDIT_POST_TEXT = "extra_edit_post_text"
        private const val EXTRA_EDIT_POST_IMAGE_URLS = "extra_edit_post_image_urls"
        private const val EXTRA_EDIT_POST_CREATED_AT = "extra_edit_post_created_at"
        private const val EXTRA_EDIT_POST_PRIVACY = "extra_edit_post_privacy"
        private const val MAX_POST_CHARS = 2000
        private const val MAX_PHOTOS = 8

        fun open(context: Context) {
            context.startActivity(Intent(context, PostActivity::class.java))
        }

        fun openForEdit(context: Context, post: Post) {
            val intent = Intent(context, PostActivity::class.java)
            intent.putExtra(EXTRA_EDIT_POST_ID, post.postId)
            intent.putExtra(EXTRA_EDIT_POST_TEXT, post.text)
            intent.putStringArrayListExtra(EXTRA_EDIT_POST_IMAGE_URLS, ArrayList(post.photos))
            intent.putExtra(EXTRA_EDIT_POST_CREATED_AT, post.createdAt)
            intent.putExtra(EXTRA_EDIT_POST_PRIVACY, post.privacy)
            context.startActivity(intent)
        }
    }

    private data class PhotoItem(val uri: Uri? = null, val url: String? = null)

    private data class PrivacyChoice(val label: String, val value: String)

    private lateinit var ivCreatePostClose: ImageView
    private lateinit var tvCreatePostHeaderTitle: TextView
    private lateinit var btnCreatePostShare: MaterialButton
    private lateinit var progressCreatePost: ProgressBar
    private lateinit var ivAuthorAvatar: ImageView
    private lateinit var tvAuthorName: TextView
    private lateinit var etPostText: EditText
    private lateinit var rvPhotoPreview: RecyclerView
    private lateinit var tvPhotoCount: TextView
    private lateinit var pillPrivacy: LinearLayout
    private lateinit var pillPhoto: LinearLayout
    private lateinit var tvPrivacyLabel: TextView
    private lateinit var ivPrivacyIcon: ImageView
    private lateinit var rowTargetSection: LinearLayout

    private lateinit var auth: FirebaseAuth
    private lateinit var photoAdapter: PhotoThumbAdapter

    private val photos = mutableListOf<PhotoItem>()
    private var currentUserModel: User? = null
    private var isBusy = false

    private var selectedPrivacy: String = PostPrivacy.EVERYONE

    private var editPostId: String? = null
    private var editPostCreatedAt: Long = 0L

    private val pickImagesLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri>? ->
        if (!uris.isNullOrEmpty()) {
            addPhotos(uris)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        auth = FirebaseAuth.getInstance()

        val fromShare = ShareContent.isShare(intent)
        if (fromShare && auth.currentUser == null) {
            Toast.makeText(this, "Please sign in to Durbar first", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, WelcomeActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_create_post)

        bindViews()

        photoAdapter = PhotoThumbAdapter()
        rvPhotoPreview.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvPhotoPreview.adapter = photoAdapter

        etPostText.hint = "What's on your mind ......"
        etPostText.filters = arrayOf(InputFilter.LengthFilter(MAX_POST_CHARS))

        editPostId = if (fromShare) null else intent.getStringExtra(EXTRA_EDIT_POST_ID)
        val isEditMode = editPostId != null

        btnCreatePostShare.text = if (isEditMode) "Update" else "Post"
        tvCreatePostHeaderTitle.text = if (isEditMode) "Edit post" else "New post"

        if (isEditMode) {
            editPostCreatedAt = intent.getLongExtra(EXTRA_EDIT_POST_CREATED_AT, System.currentTimeMillis())

            if (!PostAdapter.canEditPost(editPostCreatedAt)) {
                Toast.makeText(this, "Posts can only be edited within 24 hours", Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            intent.getStringArrayListExtra(EXTRA_EDIT_POST_IMAGE_URLS)
                ?.filter { it.isNotBlank() }
                ?.take(MAX_PHOTOS)
                ?.forEach { photos.add(PhotoItem(url = it)) }
            etPostText.setText(intent.getStringExtra(EXTRA_EDIT_POST_TEXT) ?: "")
            etPostText.setSelection(etPostText.text.length)

            selectedPrivacy = PostAudience.normalize(intent.getStringExtra(EXTRA_EDIT_POST_PRIVACY).orEmpty())
        } else if (fromShare) {
            applyShared()
        }

        renderPreview()
        updatePrivacyUi()
        setupListeners()
        loadCurrentUser()
    }

    private fun applyShared() {
        val sharedText = ShareContent.textFrom(intent)
        if (sharedText.isNotBlank()) {
            etPostText.setText(sharedText.take(MAX_POST_CHARS))
            etPostText.setSelection(etPostText.text.length)
        }

        val all = ShareContent.streamUrisFrom(intent)
        val images = all.filter { ShareContent.kindOf(this, it) == ShareContent.Kind.IMAGE }
        if (images.size < all.size) {
            Toast.makeText(this, "Only photos can be added to a post", Toast.LENGTH_SHORT).show()
        }
        if (images.isNotEmpty()) addPhotos(images)
    }

    private fun bindViews() {
        ivCreatePostClose = findViewById(R.id.ivCreatePostClose)
        tvCreatePostHeaderTitle = findViewById(R.id.tvCreatePostHeaderTitle)
        btnCreatePostShare = findViewById(R.id.btnCreatePostShare)
        progressCreatePost = findViewById(R.id.progressCreatePost)
        ivAuthorAvatar = findViewById(R.id.ivAuthorAvatar)
        tvAuthorName = findViewById(R.id.tvAuthorName)
        etPostText = findViewById(R.id.etPostText)
        rvPhotoPreview = findViewById(R.id.rvPhotoPreview)
        tvPhotoCount = findViewById(R.id.tvPhotoCount)
        pillPrivacy = findViewById(R.id.pillPrivacy)
        pillPhoto = findViewById(R.id.pillPhoto)
        tvPrivacyLabel = findViewById(R.id.tvPrivacyLabel)
        ivPrivacyIcon = findViewById(R.id.ivPrivacyIcon)
        rowTargetSection = findViewById(R.id.rowTargetSection)
    }

    private fun setupListeners() {
        ivCreatePostClose.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        btnCreatePostShare.setOnClickListener {
            attemptPublish(etPostText.text.toString().trim())
        }

        pillPhoto.setOnClickListener {
            if (photos.size >= MAX_PHOTOS) {
                Toast.makeText(this, "You can add up to $MAX_PHOTOS photos", Toast.LENGTH_SHORT).show()
            } else {
                pickImagesLauncher.launch("image/*")
            }
        }

        pillPrivacy.setOnClickListener { showPrivacyMenu() }
    }

    private fun addPhotos(uris: List<Uri>) {
        val remaining = MAX_PHOTOS - photos.size
        if (remaining <= 0) {
            Toast.makeText(this, "You can add up to $MAX_PHOTOS photos", Toast.LENGTH_SHORT).show()
            return
        }
        if (uris.size > remaining) {
            Toast.makeText(this, "Only $MAX_PHOTOS photos allowed, extra photos were skipped", Toast.LENGTH_SHORT).show()
        }
        uris.take(remaining).forEach { photos.add(PhotoItem(uri = it)) }
        renderPreview()
    }

    private fun isProfessorUser(): Boolean {
        return currentUserModel?.role?.trim()?.lowercase() == Constants.ROLE_PROFESSOR
    }

    private fun privacyChoices(): List<PrivacyChoice> {
        val list = mutableListOf(PrivacyChoice("Everyone", PostPrivacy.EVERYONE))
        if (isProfessorUser()) {
            ClassSection.SECTIONS.forEach {
                list.add(PrivacyChoice(ClassSection.label(it), PostAudience.forSection(it)))
            }
        } else {
            val sections = SectionSet.parse(currentUserModel?.section)
            if (sections.isEmpty()) {
                list.add(PrivacyChoice("My section", PostPrivacy.SECTION))
            } else {
                sections.sorted().forEach {
                    list.add(PrivacyChoice(ClassSection.label(it), PostAudience.forSection(it)))
                }
            }
        }
        return list
    }

    private fun privacyLabel(): String {
        val value = PostAudience.normalize(selectedPrivacy)
        if (!PostAudience.isSectionOnly(value)) return "Everyone"
        val targets = PostAudience.targetSections(value)
        if (targets.isEmpty()) return "My section"
        return targets.sorted().joinToString(" & ") { ClassSection.label(it) }
    }

    private fun showPrivacyMenu() {
        val choices = privacyChoices()
        val menu = PopupMenu(this, pillPrivacy)
        choices.forEachIndexed { index, choice ->
            menu.menu.add(0, index, index, choice.label)
        }
        menu.setOnMenuItemClickListener { item ->
            val chosen = choices.getOrNull(item.itemId)
            if (chosen != null) {
                selectedPrivacy = PostAudience.normalize(chosen.value)
                updatePrivacyUi()
            }
            true
        }
        menu.show()
    }

    private fun updatePrivacyUi() {
        rowTargetSection.visibility = View.GONE

        val isEveryone = !PostAudience.isSectionOnly(PostAudience.normalize(selectedPrivacy))
        tvPrivacyLabel.text = privacyLabel()
        ivPrivacyIcon.setImageResource(if (isEveryone) R.drawable.ic_post_public else R.drawable.ic_post_people)
    }

    private fun renderPreview() {
        photoAdapter.notifyDataSetChanged()
        if (photos.isEmpty()) {
            rvPhotoPreview.visibility = View.GONE
            tvPhotoCount.visibility = View.GONE
        } else {
            rvPhotoPreview.visibility = View.VISIBLE
            tvPhotoCount.visibility = View.VISIBLE
            tvPhotoCount.text = "${photos.size} / $MAX_PHOTOS photos"
        }
    }

    private fun applyAuthor() {
        val user = currentUserModel
        val displayName = user?.fullName?.ifBlank {
            auth.currentUser?.displayName ?: auth.currentUser?.email ?: "User"
        } ?: (auth.currentUser?.displayName ?: auth.currentUser?.email ?: "User")
        val iconUrl = user?.profileImageUrl ?: ""

        tvAuthorName.text = displayName

        if (iconUrl.isNotBlank()) {
            Glide.with(this)
                .load(iconUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(ivAuthorAvatar)
        } else {
            ivAuthorAvatar.setImageResource(R.drawable.ic_default_profile)
        }
    }

    private fun loadCurrentUser() {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            Toast.makeText(this, "Not signed in", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        applyAuthor()

        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                currentUserModel = snapshot.toObject(User::class.java)
                applyAuthor()
                updatePrivacyUi()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                applyAuthor()
                updatePrivacyUi()
            }
    }

    private fun attemptPublish(text: String) {
        if (text.isEmpty() && photos.isEmpty()) {
            Toast.makeText(this, "Write something or add a photo", Toast.LENGTH_SHORT).show()
            return
        }

        setLoading(true)

        if (photos.isEmpty()) {
            savePost(text, emptyList())
        } else {
            uploadPhotos(photos.toList(), 0, mutableListOf()) { urls ->
                savePost(text, urls)
            }
        }
    }

    private fun uploadPhotos(
        items: List<PhotoItem>,
        index: Int,
        uploaded: MutableList<String>,
        onDone: (List<String>) -> Unit
    ) {
        if (index >= items.size) {
            onDone(uploaded)
            return
        }

        val item = items[index]
        val existingUrl = item.url
        val uri = item.uri

        if (existingUrl != null) {
            uploaded.add(existingUrl)
            uploadPhotos(items, index + 1, uploaded, onDone)
            return
        }

        if (uri == null) {
            uploadPhotos(items, index + 1, uploaded, onDone)
            return
        }

        UploadHelper.uploadImage(this, uri, object : UploadHelper.UploadCallback {
            override fun onSuccess(imageUrl: String) {
                runOnUiThread {
                    uploaded.add(imageUrl)
                    uploadPhotos(items, index + 1, uploaded, onDone)
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    setLoading(false)
                    Toast.makeText(
                        this@PostActivity,
                        "Photo ${index + 1} upload failed: $error",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        })
    }

    private fun savePost(text: String, photoUrls: List<String>) {
        val uid = auth.currentUser?.uid
        if (uid == null) {
            setLoading(false)
            Toast.makeText(this, "Not signed in", Toast.LENGTH_SHORT).show()
            return
        }

        val privacy = PostAudience.normalize(selectedPrivacy)
        val existingPostId = editPostId

        if (existingPostId != null) {
            val updates = mapOf<String, Any>(
                "postId" to existingPostId,
                "authorUid" to uid,
                "text" to text,
                "photos" to photoUrls,
                "createdAt" to editPostCreatedAt,
                "privacy" to privacy
            )

            FirebaseUtils.postDoc(existingPostId).update(updates)
                .addOnCompleteListener { task ->
                    setLoading(false)
                    if (task.isSuccessful) {
                        Toast.makeText(this, "Post updated", Toast.LENGTH_SHORT).show()
                        finish()
                    } else {
                        Toast.makeText(this, task.exception?.message ?: "Failed to update post", Toast.LENGTH_LONG).show()
                    }
                }
        } else {
            val postId = FirebaseUtils.newId()

            val post = Post(
                postId = postId,
                authorUid = uid,
                text = text,
                photos = photoUrls,
                createdAt = System.currentTimeMillis(),
                privacy = privacy
            )

            FirebaseUtils.postDoc(postId).set(post)
                .addOnCompleteListener { task ->
                    setLoading(false)
                    if (task.isSuccessful) {
                        NotifyClient.notifyPost(postId)
                        Toast.makeText(this, "Posted", Toast.LENGTH_SHORT).show()
                        finish()
                    } else {
                        Toast.makeText(this, task.exception?.message ?: "Failed to post", Toast.LENGTH_LONG).show()
                    }
                }
        }
    }

    private fun setLoading(loading: Boolean) {
        isBusy = loading
        progressCreatePost.visibility = if (loading) View.VISIBLE else View.GONE
        btnCreatePostShare.isEnabled = !loading
        pillPhoto.isEnabled = !loading
        pillPrivacy.isEnabled = !loading
        etPostText.isEnabled = !loading
        ivCreatePostClose.isEnabled = !loading
    }

    private inner class PhotoThumbAdapter : RecyclerView.Adapter<PhotoThumbAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val image: ImageView = view.findViewById(R.id.ivThumb)
            val remove: View = view.findViewById(R.id.btnThumbRemove)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_post_photo_thumb, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = photos[position]
            val uri = item.uri
            if (uri != null) {
                Glide.with(holder.image).load(uri).centerCrop().into(holder.image)
            } else {
                Glide.with(holder.image).load(item.url).centerCrop().into(holder.image)
            }

            holder.remove.setOnClickListener {
                if (isBusy) return@setOnClickListener
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos < photos.size) {
                    photos.removeAt(pos)
                    renderPreview()
                }
            }
        }

        override fun getItemCount(): Int = photos.size
    }
}