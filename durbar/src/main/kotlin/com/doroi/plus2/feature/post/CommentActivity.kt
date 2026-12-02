package com.doroi.plus2.feature.post

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Comment
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.ui.main.MainActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import de.hdodenhof.circleimageview.CircleImageView

private class AlreadyCommentedException : Exception()

class CommentActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_POST_ID = "extra_post_id"

        fun open(context: Context, postId: String) {
            if (postId.isBlank()) return
            val intent = Intent(context, CommentActivity::class.java)
            intent.putExtra(EXTRA_POST_ID, postId)
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var auth: FirebaseAuth
    private lateinit var tvTitle: TextView
    private lateinit var rvComments: RecyclerView
    private lateinit var llCommentInput: View
    private lateinit var llEditingBar: View
    private lateinit var ivCancelEdit: ImageView
    private lateinit var etComment: EditText
    private lateinit var ivSendComment: ImageView
    private lateinit var ivMyAvatar: CircleImageView
    private lateinit var tvCommentedNote: TextView

    private lateinit var postAdapter: PostAdapter
    private lateinit var headerAdapter: CommentsHeaderAdapter
    private lateinit var commentAdapter: CommentAdapter

    private var postId: String = ""
    private var postRegistration: ListenerRegistration? = null
    private var titleAuthorUid: String? = null
    private var deleting = false
    private var sending = false
    private var editingUid: String? = null
    private var currentComments: List<Comment> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_comment)

        auth = FirebaseAuth.getInstance()

        postId = intent.getStringExtra(EXTRA_POST_ID)
            ?: intent.data?.lastPathSegment
            ?: ""

        if (postId.isBlank()) {
            finish()
            return
        }

        tvTitle = findViewById(R.id.tvCommentTitle)
        rvComments = findViewById(R.id.rvComments)
        llCommentInput = findViewById(R.id.llCommentInput)
        llEditingBar = findViewById(R.id.llEditingBar)
        ivCancelEdit = findViewById(R.id.ivCancelEdit)
        etComment = findViewById(R.id.etComment)
        ivSendComment = findViewById(R.id.ivSendComment)
        ivMyAvatar = findViewById(R.id.ivMyAvatar)
        tvCommentedNote = findViewById(R.id.tvCommentedNote)

        findViewById<View>(R.id.btnCommentBack).setOnClickListener { goBack() }
        onBackPressedDispatcher.addCallback(this) { goBack() }

        postAdapter = PostAdapter()
        postAdapter.setCurrentUserUid(auth.currentUser?.uid)
        postAdapter.setOnAuthorClickListener { authorUid -> UserProfileActivity.open(this, authorUid) }
        postAdapter.setOnEditClickListener { post -> PostActivity.openForEdit(this, post) }
        postAdapter.setOnDeleteClickListener { post -> confirmDelete(post) }
        postAdapter.setOnCommentClickListener { focusCommentInput() }

        headerAdapter = CommentsHeaderAdapter()

        commentAdapter = CommentAdapter()
        commentAdapter.setCurrentUserUid(auth.currentUser?.uid)
        commentAdapter.setOnUserClickListener { uid -> UserProfileActivity.open(this, uid) }
        commentAdapter.setOnCommentLongClickListener { comment -> showCommentOptions(comment) }

        rvComments.layoutManager = LinearLayoutManager(this)
        rvComments.adapter = ConcatAdapter(postAdapter, headerAdapter, commentAdapter)

        ivSendComment.setOnClickListener { submitComment() }
        ivCancelEdit.setOnClickListener { cancelEditing() }

        loadMyAvatar()
        loadPost()
    }

    private fun loadMyAvatar() {
        val uid = auth.currentUser?.uid ?: return
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java)
                val url = user?.profileImageUrl.orEmpty()
                if (url.isBlank()) {
                    ivMyAvatar.setImageResource(R.drawable.ic_default_profile)
                } else {
                    Glide.with(this@CommentActivity)
                        .load(url)
                        .placeholder(R.drawable.ic_default_profile)
                        .error(R.drawable.ic_default_profile)
                        .into(ivMyAvatar)
                }
            }
    }

    private fun goBack() {
        if (editingUid != null) {
            cancelEditing()
            return
        }
        if (isTaskRoot) {
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }

    private fun loadPost() {
        postRegistration = FirebaseUtils.postDoc(postId).addSnapshotListener { snapshot, error ->
            if (isFinishing) return@addSnapshotListener
            if (error != null || snapshot == null) return@addSnapshotListener

            if (!snapshot.exists()) {
                if (!deleting) {
                    Toast.makeText(this@CommentActivity, "Post not found", Toast.LENGTH_SHORT).show()
                }
                finish()
                return@addSnapshotListener
            }

            val post = snapshot.toObject(Post::class.java) ?: return@addSnapshotListener
            val fixedPost = post.copy(postId = post.postId.ifBlank { snapshot.id })

            val commentList = fixedPost.comments
                .map { (key, comment) -> comment.copy(uid = comment.uid.ifBlank { key }) }
                .filter { it.text.isNotBlank() }
                .sortedBy { it.createdAt }

            postAdapter.submitList(listOf(fixedPost))
            headerAdapter.setCount(commentList.size)
            commentAdapter.submitList(commentList)
            updateTitle(fixedPost)
            updateInputState(commentList)
        }
    }

    private fun updateTitle(post: Post) {
        val authorUid = post.authorUid
        if (authorUid.isBlank()) {
            tvTitle.text = "User's post"
            return
        }
        if (titleAuthorUid == authorUid) return
        titleAuthorUid = authorUid

        FirebaseUtils.userDoc(authorUid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java)
                val name = user?.fullName?.takeIf { it.isNotBlank() } ?: "User"
                tvTitle.text = "$name's post"
            }
            .addOnFailureListener {
                if (isFinishing) return@addOnFailureListener
                tvTitle.text = "User's post"
            }
    }

    private fun updateInputState(comments: List<Comment>) {
        currentComments = comments

        val uid = auth.currentUser?.uid
        if (uid == null) {
            llCommentInput.visibility = View.GONE
            tvCommentedNote.visibility = View.GONE
            llEditingBar.visibility = View.GONE
            return
        }

        val alreadyCommented = comments.any { it.uid == uid }

        if (editingUid != null) {
            if (alreadyCommented) {
                llCommentInput.visibility = View.VISIBLE
                tvCommentedNote.visibility = View.GONE
                llEditingBar.visibility = View.VISIBLE
                return
            }
            editingUid = null
            llEditingBar.visibility = View.GONE
            etComment.text.clear()
        }

        if (alreadyCommented) {
            llCommentInput.visibility = View.GONE
            tvCommentedNote.visibility = View.VISIBLE
        } else {
            llCommentInput.visibility = View.VISIBLE
            tvCommentedNote.visibility = View.GONE
        }
    }

    private fun focusCommentInput() {
        if (llCommentInput.visibility != View.VISIBLE) return
        etComment.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(etComment, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun showCommentOptions(comment: Comment) {
        if (isFinishing || isDestroyed) return
        if (comment.uid.isBlank() || comment.uid != auth.currentUser?.uid) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_comment_options, null)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialogView.findViewById<View>(R.id.rowCommentEdit).setOnClickListener {
            dialog.dismiss()
            startEditing(comment)
        }

        dialogView.findViewById<View>(R.id.rowCommentDelete).setOnClickListener {
            dialog.dismiss()
            confirmDeleteComment(comment)
        }

        dialog.show()
    }

    private fun startEditing(comment: Comment) {
        editingUid = comment.uid
        llEditingBar.visibility = View.VISIBLE
        llCommentInput.visibility = View.VISIBLE
        tvCommentedNote.visibility = View.GONE
        etComment.setText(comment.text)
        etComment.setSelection(etComment.text.length)
        focusCommentInput()
    }

    private fun cancelEditing() {
        if (editingUid == null) return
        editingUid = null
        llEditingBar.visibility = View.GONE
        etComment.text.clear()
        hideKeyboard()
        updateInputState(currentComments)
    }

    private fun submitComment() {
        if (sending) return

        val uid = auth.currentUser?.uid
        if (uid == null) {
            Toast.makeText(this, "Not signed in", Toast.LENGTH_SHORT).show()
            return
        }

        val text = etComment.text.toString().trim()

        if (text.isEmpty()) {
            Toast.makeText(this, "Write a comment", Toast.LENGTH_SHORT).show()
            return
        }

        setSending(true)

        if (editingUid != null) {
            saveEditedComment(uid, text)
        } else {
            postComment(uid, text)
        }
    }

    private fun postComment(uid: String, text: String) {
        val postDoc = FirebaseUtils.postDoc(postId)
        val data = hashMapOf<String, Any>(
            "uid" to uid,
            "text" to text,
            "createdAt" to System.currentTimeMillis()
        )

        FirebaseUtils.db().runTransaction { transaction ->
            val snapshot = transaction.get(postDoc)
            val existing = (snapshot.get("comments") as? Map<*, *>)?.get(uid)
            if (existing != null) throw AlreadyCommentedException()
            transaction.update(postDoc, FieldPath.of("comments", uid), data)
            null
        }.addOnSuccessListener {
            setSending(false)
            if (isFinishing) return@addOnSuccessListener
            etComment.text.clear()
            hideKeyboard()
        }.addOnFailureListener { error ->
            setSending(false)
            if (isFinishing) return@addOnFailureListener
            if (error is AlreadyCommentedException) {
                Toast.makeText(
                    this@CommentActivity,
                    "You have already commented on this post",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    this@CommentActivity,
                    error.message.orEmpty(),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun saveEditedComment(uid: String, text: String) {
        val original = currentComments.firstOrNull { it.uid == uid }
        if (original == null || original.text == text) {
            setSending(false)
            cancelEditing()
            return
        }

        FirebaseUtils.postDoc(postId)
            .update(FieldPath.of("comments", uid, "text"), text)
            .addOnCompleteListener { task ->
                setSending(false)
                if (isFinishing || isDestroyed) return@addOnCompleteListener
                if (task.isSuccessful) {
                    cancelEditing()
                    Toast.makeText(this, "Comment updated", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        task.exception?.message ?: "Failed to update comment",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    private fun confirmDeleteComment(comment: Comment) {
        showDeleteDialog(
            "Delete Comment",
            "Are you sure you want to delete your comment?"
        ) {
            deleteComment(comment)
        }
    }

    private fun deleteComment(comment: Comment) {
        val uid = auth.currentUser?.uid
        if (uid == null || comment.uid != uid) {
            Toast.makeText(this, "Could not delete comment", Toast.LENGTH_SHORT).show()
            return
        }

        FirebaseUtils.postDoc(postId)
            .update(FieldPath.of("comments", uid), FieldValue.delete())
            .addOnCompleteListener { task ->
                if (isFinishing || isDestroyed) return@addOnCompleteListener
                if (task.isSuccessful) {
                    if (editingUid != null) {
                        editingUid = null
                        llEditingBar.visibility = View.GONE
                        etComment.text.clear()
                        hideKeyboard()
                    }
                    Toast.makeText(this, "Comment deleted", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(
                        this,
                        task.exception?.message ?: "Failed to delete comment",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    private fun setSending(value: Boolean) {
        sending = value
        ivSendComment.isEnabled = !value
        ivSendComment.alpha = if (value) 0.5f else 1f
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(etComment.windowToken, 0)
        etComment.clearFocus()
    }

    private fun showDeleteDialog(title: String, message: String, onConfirm: () -> Unit) {
        if (isFinishing || isDestroyed) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_delete, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = title
        dialogView.findViewById<TextView>(R.id.tvDeleteMessage).text = message

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnDeleteConfirm).setOnClickListener {
            dialog.dismiss()
            onConfirm()
        }

        dialog.show()
    }

    private fun confirmDelete(post: Post) {
        showDeleteDialog(
            "Delete Post",
            "Are you sure you want to delete this post? This cannot be undone."
        ) {
            deletePost(post)
        }
    }

    private fun deletePost(post: Post) {
        if (post.postId.isBlank()) {
            Toast.makeText(this, "Could not delete post", Toast.LENGTH_SHORT).show()
            return
        }

        deleting = true
        FirebaseUtils.postDoc(post.postId).delete()
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    Toast.makeText(this, "Post deleted", Toast.LENGTH_SHORT).show()
                } else {
                    deleting = false
                    Toast.makeText(
                        this,
                        task.exception?.message ?: "Failed to delete post",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        postRegistration?.remove()
        postRegistration = null
    }
}

private class CommentsHeaderAdapter :
    RecyclerView.Adapter<CommentsHeaderAdapter.HeaderViewHolder>() {

    private var count = 0

    class HeaderViewHolder(val title: TextView) : RecyclerView.ViewHolder(title)

    fun setCount(value: Int) {
        if (count == value) return
        count = value
        notifyItemChanged(0)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HeaderViewHolder {
        val context = parent.context
        val density = context.resources.displayMetrics.density

        val title = TextView(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(
                (20 * density).toInt(),
                (16 * density).toInt(),
                (20 * density).toInt(),
                (8 * density).toInt()
            )
            setTextColor(ContextCompat.getColor(context, R.color.navy_blue))
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        }

        return HeaderViewHolder(title)
    }

    override fun onBindViewHolder(holder: HeaderViewHolder, position: Int) {
        holder.title.text = if (count > 0) "Comments ($count)" else "Comments"
    }

    override fun getItemCount(): Int = 1
}