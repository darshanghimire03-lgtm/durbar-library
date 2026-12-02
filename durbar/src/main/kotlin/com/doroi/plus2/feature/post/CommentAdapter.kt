package com.doroi.plus2.feature.post

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.Comment
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.BadgeRepository
import de.hdodenhof.circleimageview.CircleImageView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class CommentAdapter(
    private val comments: MutableList<Comment> = mutableListOf()
) : RecyclerView.Adapter<CommentAdapter.CommentViewHolder>() {

    private val userCache = HashMap<String, User?>()
    private var currentUserUid: String? = null
    private var onUserClick: ((String) -> Unit)? = null
    private var onCommentLongClick: ((Comment) -> Unit)? = null

    fun submitList(newComments: List<Comment>) {
        comments.clear()
        comments.addAll(newComments)
        notifyDataSetChanged()
    }

    fun setCurrentUserUid(uid: String?) {
        currentUserUid = uid
    }

    fun setOnUserClickListener(listener: (String) -> Unit) {
        onUserClick = listener
    }

    fun setOnCommentLongClickListener(listener: (Comment) -> Unit) {
        onCommentLongClick = listener
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CommentViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_comment, parent, false)
        return CommentViewHolder(view)
    }

    override fun onBindViewHolder(holder: CommentViewHolder, position: Int) {
        holder.bind(
            comments[position],
            userCache,
            currentUserUid,
            onUserClick,
            onCommentLongClick
        ) { uid, user ->
            userCache[uid] = user
        }
    }

    override fun getItemCount(): Int = comments.size

    class CommentViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivAvatar: CircleImageView = itemView.findViewById(R.id.ivCommentAvatar)
        private val content: View = itemView.findViewById(R.id.llCommentBubble)
        private val tvAuthor: TextView = itemView.findViewById(R.id.tvCommentAuthor)
        private val ivBadge: ImageView = itemView.findViewById(R.id.ivCommentBadge)
        private val tvTime: TextView = itemView.findViewById(R.id.tvCommentTime)
        private val tvText: TextView = itemView.findViewById(R.id.tvCommentText)

        fun bind(
            comment: Comment,
            userCache: HashMap<String, User?>,
            currentUid: String?,
            onUserClick: ((String) -> Unit)?,
            onCommentLongClick: ((Comment) -> Unit)?,
            onUserFetched: (String, User?) -> Unit
        ) {
            val context = itemView.context

            if (comment.text.isBlank()) {
                tvText.visibility = View.GONE
            } else {
                tvText.visibility = View.VISIBLE
                tvText.text = comment.text
            }

            if (comment.createdAt > 0) {
                tvTime.visibility = View.VISIBLE
                tvTime.text = "· ${formatTime(comment.createdAt)}"
            } else {
                tvTime.visibility = View.GONE
                tvTime.text = ""
            }

            val uid = comment.uid
            val userClickListener = if (uid.isNotBlank() && onUserClick != null) {
                View.OnClickListener { onUserClick.invoke(uid) }
            } else {
                null
            }
            tvAuthor.setOnClickListener(userClickListener)
            ivAvatar.setOnClickListener(userClickListener)

            val isOwner = currentUid != null && uid == currentUid && onCommentLongClick != null
            val longClickTargets = listOf(itemView, content, tvAuthor, ivAvatar, tvText)
            longClickTargets.forEach { target ->
                if (isOwner) {
                    target.setOnLongClickListener {
                        onCommentLongClick?.invoke(comment)
                        true
                    }
                } else {
                    target.setOnLongClickListener(null)
                    target.isLongClickable = false
                }
            }

            fun applyUser(user: User?) {
                tvAuthor.text = user?.fullName?.takeIf { it.isNotBlank() } ?: "User"

                BadgeRepository.bind(ivBadge, user?.role)

                val photoUrl = user?.profileImageUrl
                if (photoUrl.isNullOrBlank()) {
                    ivAvatar.setImageResource(R.drawable.ic_default_profile)
                } else {
                    Glide.with(context)
                        .load(photoUrl)
                        .placeholder(R.drawable.ic_default_profile)
                        .error(R.drawable.ic_default_profile)
                        .into(ivAvatar)
                }
            }

            if (uid.isBlank()) {
                applyUser(null)
            } else if (userCache.containsKey(uid)) {
                applyUser(userCache[uid])
            } else {
                applyUser(null)
                FirebaseUtils.userDoc(uid).get()
                    .addOnSuccessListener { snapshot ->
                        val user = snapshot.toObject(User::class.java)
                        onUserFetched(uid, user)
                        if (bindingAdapterPosition != RecyclerView.NO_POSITION) {
                            applyUser(user)
                        }
                    }
                    .addOnFailureListener {
                        onUserFetched(uid, null)
                    }
            }
        }

        private fun formatTime(createdAt: Long): String {
            val now = System.currentTimeMillis()
            val diff = (now - createdAt).coerceAtLeast(0L)

            return when {
                diff < MINUTE_MS -> "just now"
                diff < HOUR_MS -> "${diff / MINUTE_MS} min ago"
                diff < DAY_MS -> {
                    val hours = diff / HOUR_MS
                    if (hours == 1L) "1 hr ago" else "$hours hrs ago"
                }
                diff < 7 * DAY_MS -> "${diff / DAY_MS}d ago"
                else -> {
                    val calendar = Calendar.getInstance()
                    calendar.timeInMillis = createdAt
                    val commentYear = calendar.get(Calendar.YEAR)
                    calendar.timeInMillis = now
                    val currentYear = calendar.get(Calendar.YEAR)

                    val pattern = if (commentYear == currentYear) "MMMM dd" else "MMMM dd yyyy"
                    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(createdAt))
                }
            }
        }
    }

    companion object {
        private const val MINUTE_MS = 60L * 1000L
        private const val HOUR_MS = 60L * MINUTE_MS
        private const val DAY_MS = 24L * HOUR_MS
    }
}