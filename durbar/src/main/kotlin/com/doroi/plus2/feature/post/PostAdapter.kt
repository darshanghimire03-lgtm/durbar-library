package com.doroi.plus2.feature.post

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.StaticLayout
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.text.util.LinkifyCompat
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.bumptech.glide.load.resource.bitmap.GranularRoundedCorners
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.core.util.YoutubeUtils
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

class PostAdapter(
    private val posts: MutableList<Post> = mutableListOf(),
    private val photoSource: String = PhotoActivity.SOURCE_POST
) : RecyclerView.Adapter<PostAdapter.PostViewHolder>() {

    private val authorInfoCache = HashMap<String, User?>()
    private val expandedPostIds = HashSet<String>()

    private var currentUserUid: String? = null
    private var onEditClick: ((Post) -> Unit)? = null
    private var onDeleteClick: ((Post) -> Unit)? = null
    private var onAuthorClick: ((String) -> Unit)? = null
    private var onCommentClick: ((Post) -> Unit)? = null

    fun submitList(newPosts: List<Post>) {
        posts.clear()
        posts.addAll(newPosts)
        notifyDataSetChanged()
    }

    fun setCurrentUserUid(uid: String?) {
        currentUserUid = uid
    }

    fun setOnEditClickListener(listener: (Post) -> Unit) {
        onEditClick = listener
    }

    fun setOnDeleteClickListener(listener: (Post) -> Unit) {
        onDeleteClick = listener
    }

    fun setOnAuthorClickListener(listener: (String) -> Unit) {
        onAuthorClick = listener
    }

    fun setOnCommentClickListener(listener: (Post) -> Unit) {
        onCommentClick = listener
    }

    private fun toggleLike(post: Post) {
        val uid = currentUserUid ?: FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (post.postId.isBlank()) return

        val index = posts.indexOfFirst { it.postId == post.postId }
        if (index == -1) return

        val current = posts[index]
        val alreadyLiked = current.likes.containsKey(uid)
        val updatedLikes = current.likes.toMutableMap()
        val postDoc = FirebaseUtils.postDoc(post.postId)
        val likePath = FieldPath.of("likes", uid)

        if (alreadyLiked) {
            updatedLikes.remove(uid)
            postDoc.update(likePath, FieldValue.delete())
        } else {
            updatedLikes[uid] = true
            postDoc.update(likePath, true)
        }

        posts[index] = current.copy(likes = updatedLikes)
        notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PostViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_post, parent, false)
        return PostViewHolder(view)
    }

    override fun onBindViewHolder(holder: PostViewHolder, position: Int) {
        val likerUid = currentUserUid ?: FirebaseAuth.getInstance().currentUser?.uid
        holder.bind(
            posts[position],
            authorInfoCache,
            expandedPostIds,
            likerUid,
            onEditClick,
            onDeleteClick,
            onAuthorClick,
            onCommentClick,
            photoSource,
            { post -> toggleLike(post) }
        ) { uid, user ->
            authorInfoCache[uid] = user
        }
    }

    override fun getItemCount(): Int = posts.size

    class PostViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivPostAuthorIcon: ImageView = itemView.findViewById(R.id.ivPostAuthorIcon)
        private val tvPostAuthorEmail: TextView = itemView.findViewById(R.id.tvPostAuthorEmail)
        private val ivPostAuthorVerifiedBadge: ImageView = itemView.findViewById(R.id.ivPostAuthorVerifiedBadge)
        private val tvPostAuthorRole: TextView = itemView.findViewById(R.id.tvPostAuthorRole)
        private val tvPostText: TextView = itemView.findViewById(R.id.tvPostText)
        private val tvPostSeeMore: TextView = itemView.findViewById(R.id.tvPostSeeMore)
        private val ivPostImage: ImageView = itemView.findViewById(R.id.ivPostImage)
        private val flPostGallery: View = itemView.findViewById(R.id.flPostGallery)
        private val ivCollage1: ImageView = itemView.findViewById(R.id.ivCollage1)
        private val ivCollage2: ImageView = itemView.findViewById(R.id.ivCollage2)
        private val ivCollage3: ImageView = itemView.findViewById(R.id.ivCollage3)
        private val flCollage3: View = itemView.findViewById(R.id.flCollage3)
        private val llCollageRight: View = itemView.findViewById(R.id.llCollageRight)
        private val tvCollageMore: TextView = itemView.findViewById(R.id.tvCollageMore)
        private val tvPostCreatedAt: TextView = itemView.findViewById(R.id.tvPostCreatedAt)
        private val ivPostMenu: ImageView = itemView.findViewById(R.id.ivPostMenu)
        private val ivPostShare: ImageView = itemView.findViewById(R.id.ivPostShare)
        private val ivPostComment: ImageView = itemView.findViewById(R.id.ivPostComment)
        private val ivPostLike: ImageView = itemView.findViewById(R.id.ivPostLike)
        private val tvPostLikeCount: TextView = itemView.findViewById(R.id.tvPostLikeCount)
        private val youtubePreviewCard: View = itemView.findViewById(R.id.youtubePreviewCard)
        private val ivYoutubeThumb: ImageView = itemView.findViewById(R.id.ivYoutubeThumb)

        fun bind(
            post: Post,
            authorInfoCache: HashMap<String, User?>,
            expandedPostIds: HashSet<String>,
            currentUid: String?,
            onEditClick: ((Post) -> Unit)?,
            onDeleteClick: ((Post) -> Unit)?,
            onAuthorClick: ((String) -> Unit)?,
            onCommentClick: ((Post) -> Unit)?,
            photoSource: String,
            onLikeClick: (Post) -> Unit,
            onAuthorFetched: (String, User?) -> Unit
        ) {
            val context = itemView.context
            val photos = post.photos

            val isLiked = currentUid != null && post.likes.containsKey(currentUid)
            if (isLiked) {
                ivPostLike.setImageResource(R.drawable.ic_favorite_filled)
                ImageViewCompat.setImageTintList(ivPostLike, ColorStateList.valueOf(Color.parseColor("#E53935")))
            } else {
                ivPostLike.setImageResource(R.drawable.ic_favorite_border)
                ImageViewCompat.setImageTintList(
                    ivPostLike,
                    ColorStateList.valueOf(ContextCompat.getColor(context, R.color.navy_blue))
                )
            }

            val likeCount = post.likes.size
            if (likeCount > 0) {
                tvPostLikeCount.visibility = View.VISIBLE
                tvPostLikeCount.text = likeCount.toString()
            } else {
                tvPostLikeCount.visibility = View.GONE
            }

            ivPostLike.setOnClickListener { onLikeClick(post) }

            ivPostComment.setOnClickListener {
                if (onCommentClick != null) {
                    onCommentClick.invoke(post)
                } else {
                    CommentActivity.open(context, post.postId)
                }
            }

            val authorUid = post.authorUid
            val authorClickListener = if (authorUid.isNotBlank() && onAuthorClick != null) {
                View.OnClickListener { onAuthorClick.invoke(authorUid) }
            } else {
                null
            }
            ivPostAuthorIcon.setOnClickListener(authorClickListener)
            tvPostAuthorEmail.setOnClickListener(authorClickListener)
            tvPostAuthorRole.setOnClickListener(authorClickListener)

            ivPostMenu.visibility = View.VISIBLE
            ivPostMenu.setOnClickListener {
                val activity = findFragmentActivity(context) ?: return@setOnClickListener
                val isOwner = currentUid != null && currentUid == post.authorUid
                val canEdit = isOwner && canEditPost(post.createdAt)
                PostOptionsBottomSheet.show(
                    activity.supportFragmentManager,
                    post.postId,
                    "$POST_SHARE_BASE_URL${post.postId}",
                    post.text,
                    isOwner,
                    canEdit,
                    {
                        if (!canEditPost(post.createdAt)) {
                            Toast.makeText(activity, "Posts can only be edited within 24 hours", Toast.LENGTH_SHORT).show()
                        } else if (onEditClick != null) {
                            onEditClick.invoke(post)
                        } else {
                            editPost(activity, post)
                        }
                    },
                    {
                        if (onDeleteClick != null) {
                            onDeleteClick.invoke(post)
                        } else {
                            confirmAndDeletePost(activity, post)
                        }
                    }
                )
            }

            ivPostShare.setOnClickListener {
                val activity = findFragmentActivity(context) ?: return@setOnClickListener
                ShareBottomSheet.show(
                    activity.supportFragmentManager,
                    "$POST_SHARE_BASE_URL${post.postId}"
                )
            }

            tvPostCreatedAt.text = if (post.createdAt > 0) {
                "• " + formatPostTime(post.createdAt)
            } else {
                ""
            }

            fun applyAuthor(user: User?) {
                val displayName = user?.fullName?.takeIf { it.isNotBlank() } ?: "Unknown"
                tvPostAuthorEmail.text = displayName

                tvPostAuthorRole.text = when {
                    user == null -> ""
                    user.role == Constants.ROLE_CAPTAIN -> "Captain"
                    user.role == Constants.ROLE_MODERATOR -> "Moderator"
                    user.role == Constants.ROLE_PROFESSOR -> "Professor"
                    else -> "Student"
                }

                BadgeRepository.bind(ivPostAuthorVerifiedBadge, user?.role)

                val photoUrl = user?.profileImageUrl
                if (photoUrl.isNullOrBlank()) {
                    ivPostAuthorIcon.setImageResource(R.drawable.ic_default_profile)
                } else {
                    Glide.with(context)
                        .load(photoUrl)
                        .transform(CircleCrop())
                        .placeholder(R.drawable.ic_default_profile)
                        .error(R.drawable.ic_default_profile)
                        .into(ivPostAuthorIcon)
                }
            }

            val uid = post.authorUid
            if (uid.isBlank()) {
                applyAuthor(null)
            } else if (authorInfoCache.containsKey(uid)) {
                applyAuthor(authorInfoCache[uid])
            } else {
                applyAuthor(null)
                FirebaseUtils.userDoc(uid).get()
                    .addOnSuccessListener { snapshot ->
                        val user = snapshot.toObject(User::class.java)
                        onAuthorFetched(uid, user)
                        if (bindingAdapterPosition != RecyclerView.NO_POSITION) {
                            applyAuthor(user)
                        }
                    }
                    .addOnFailureListener {
                        onAuthorFetched(uid, null)
                    }
            }

            val youtubeUrl = findFirstUrl(post.text)?.takeIf { YoutubeUtils.isValidYoutubeUrl(it) }
            val videoId = youtubeUrl?.let { YoutubeUtils.extractVideoId(it) }

            val displayText = if (youtubeUrl != null) {
                post.text.replace(youtubeUrl, "").trim()
            } else {
                post.text
            }

            if (displayText.isBlank()) {
                tvPostText.visibility = View.GONE
                tvPostSeeMore.visibility = View.GONE
                tvPostSeeMore.setOnClickListener(null)
            } else {
                tvPostText.visibility = View.VISIBLE

                val hasMedia = photos.isNotEmpty() || videoId != null
                val density = context.resources.displayMetrics.density
                val cardWidthPx = if (itemView.width > 0) {
                    itemView.width
                } else {
                    context.resources.displayMetrics.widthPixels - (32 * density).toInt()
                }
                val textWidthPx = (cardWidthPx - (28 * density).toInt()).coerceAtLeast(1)
                val lineHeightPx = tvPostText.lineHeight.coerceAtLeast(1)
                val allowedLines = if (hasMedia) {
                    MEDIA_MAX_LINES
                } else {
                    val overheadPx = (SQUARE_OVERHEAD_DP * density).toInt()
                    ((cardWidthPx - overheadPx) / lineHeightPx).coerceAtLeast(MIN_TEXT_LINES)
                }

                val measuredLines = StaticLayout.Builder
                    .obtain(displayText, 0, displayText.length, tvPostText.paint, textWidthPx)
                    .setLineSpacing(tvPostText.lineSpacingExtra, tvPostText.lineSpacingMultiplier)
                    .build()
                    .lineCount

                val isLong = measuredLines > allowedLines

                fun showText() {
                    val expanded = expandedPostIds.contains(post.postId)
                    tvPostText.text = displayText
                    tvPostText.autoLinkMask = 0
                    LinkifyCompat.addLinks(tvPostText, Linkify.WEB_URLS)
                    tvPostText.movementMethod = LinkMovementMethod.getInstance()
                    tvPostText.setLinkTextColor(context.resources.getColor(R.color.satin_blue))

                    if (isLong && !expanded) {
                        tvPostText.maxLines = allowedLines
                        tvPostText.ellipsize = TextUtils.TruncateAt.END
                    } else {
                        tvPostText.maxLines = Int.MAX_VALUE
                        tvPostText.ellipsize = null
                    }
                    tvPostSeeMore.text = if (expanded) "See less" else "See more"
                }

                if (isLong) {
                    tvPostSeeMore.visibility = View.VISIBLE
                    tvPostSeeMore.setOnClickListener {
                        if (expandedPostIds.contains(post.postId)) {
                            expandedPostIds.remove(post.postId)
                        } else {
                            expandedPostIds.add(post.postId)
                        }
                        showText()
                    }
                } else {
                    tvPostSeeMore.visibility = View.GONE
                    tvPostSeeMore.setOnClickListener(null)
                }

                showText()
            }

            when {
                photos.isEmpty() -> {
                    ivPostImage.visibility = View.GONE
                    ivPostImage.setOnClickListener(null)
                    flPostGallery.visibility = View.GONE
                }
                photos.size == 1 -> {
                    flPostGallery.visibility = View.GONE
                    ivPostImage.visibility = View.VISIBLE
                    bindPostImageWithSnappedRatio(ivPostImage, photos[0], context)
                    ivPostImage.isClickable = true
                    ivPostImage.setOnClickListener {
                        PhotoActivity.start(context, photos, 0, photoSource)
                    }
                }
                else -> {
                    ivPostImage.visibility = View.GONE
                    ivPostImage.setOnClickListener(null)
                    flPostGallery.visibility = View.VISIBLE
                    bindCollage(photos, photoSource, context)
                }
            }

            if (videoId == null) {
                youtubePreviewCard.visibility = View.GONE
                youtubePreviewCard.setOnClickListener(null)
            } else {
                youtubePreviewCard.visibility = View.VISIBLE
                val topCornerRadiusPx = YOUTUBE_THUMB_CORNER_RADIUS_DP.dp(context)
                Glide.with(context)
                    .load(YoutubeUtils.thumbnailUrl(videoId))
                    .apply(
                        RequestOptions.bitmapTransform(
                            GranularRoundedCorners(
                                topCornerRadiusPx.toFloat(),
                                topCornerRadiusPx.toFloat(),
                                0f,
                                0f
                            )
                        )
                    )
                    .placeholder(R.drawable.youtube_thumb_top_rounded_bg)
                    .into(ivYoutubeThumb)

                youtubePreviewCard.setOnClickListener {
                    YoutubeUtils.openInYoutube(context, videoId)
                }
            }
        }

        private fun bindCollage(photos: List<String>, photoSource: String, context: Context) {
            val hasThird = photos.size >= 3

            (ivCollage1.layoutParams as LinearLayout.LayoutParams).weight = if (hasThird) 3f else 1f
            (llCollageRight.layoutParams as LinearLayout.LayoutParams).weight = if (hasThird) 2f else 1f
            ivCollage1.requestLayout()
            llCollageRight.requestLayout()

            Glide.with(context).load(photos[0]).into(ivCollage1)
            Glide.with(context).load(photos[1]).into(ivCollage2)

            ivCollage1.setOnClickListener {
                PhotoActivity.start(context, photos, 0, photoSource)
            }
            ivCollage2.setOnClickListener {
                PhotoActivity.start(context, photos, 1, photoSource)
            }

            if (hasThird) {
                flCollage3.visibility = View.VISIBLE
                Glide.with(context).load(photos[2]).into(ivCollage3)

                val extra = photos.size - 3
                if (extra > 0) {
                    tvCollageMore.visibility = View.VISIBLE
                    tvCollageMore.text = "+$extra"
                } else {
                    tvCollageMore.visibility = View.GONE
                }

                flCollage3.setOnClickListener {
                    PhotoActivity.start(context, photos, 2, photoSource)
                }
            } else {
                Glide.with(context).clear(ivCollage3)
                flCollage3.visibility = View.GONE
                tvCollageMore.visibility = View.GONE
                flCollage3.setOnClickListener(null)
            }
        }

        private fun editPost(activity: FragmentActivity, post: Post) {
            if (post.postId.isBlank()) {
                Toast.makeText(activity, "Could not edit post", Toast.LENGTH_SHORT).show()
                return
            }
            PostActivity.openForEdit(activity, post)
        }

        private fun confirmAndDeletePost(activity: FragmentActivity, post: Post) {
            if (activity.isFinishing || activity.isDestroyed) return

            val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_delete, null)
            dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Delete Post"
            dialogView.findViewById<TextView>(R.id.tvDeleteMessage).text =
                "Are you sure you want to delete this post? This cannot be undone."

            val dialog = AlertDialog.Builder(activity)
                .setView(dialogView)
                .create()

            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

            dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
            dialogView.findViewById<View>(R.id.btnDeleteConfirm).setOnClickListener {
                dialog.dismiss()
                deletePost(activity, post)
            }

            dialog.show()
        }

        private fun deletePost(activity: FragmentActivity, post: Post) {
            if (post.postId.isBlank()) {
                Toast.makeText(activity, "Could not delete post", Toast.LENGTH_SHORT).show()
                return
            }

            val appContext = activity.applicationContext
            FirebaseUtils.postDoc(post.postId).delete()
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        Toast.makeText(appContext, "Post deleted", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(
                            appContext,
                            task.exception?.message ?: "Failed to delete post",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        }

        private fun findFragmentActivity(context: Context): FragmentActivity? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is FragmentActivity) return current
                current = current.baseContext
            }
            return null
        }

        private fun formatPostTime(createdAt: Long): String {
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
                    val postYear = calendar.get(Calendar.YEAR)
                    calendar.timeInMillis = now
                    val currentYear = calendar.get(Calendar.YEAR)

                    val pattern = if (postYear == currentYear) "MMMM dd" else "MMMM dd yyyy"
                    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(createdAt))
                }
            }
        }

        private fun bindPostImageWithSnappedRatio(imageView: ImageView, imageUrl: String, context: Context) {
            val cornerRadiusPx = POST_IMAGE_CORNER_RADIUS_DP.dp(context)

            Glide.with(context)
                .asBitmap()
                .load(imageUrl)
                .apply(RequestOptions.bitmapTransform(RoundedCorners(cornerRadiusPx)))
                .into(object : CustomTarget<android.graphics.Bitmap>() {
                    override fun onResourceReady(
                        resource: android.graphics.Bitmap,
                        transition: Transition<in android.graphics.Bitmap>?
                    ) {
                        applySnappedRatio(imageView, resource.width, resource.height)
                        imageView.setImageBitmap(resource)
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {
                        imageView.setImageDrawable(placeholder)
                    }

                    override fun onLoadFailed(errorDrawable: Drawable?) {
                        super.onLoadFailed(errorDrawable)
                        applySnappedRatio(imageView, 4, 3)
                        imageView.setImageDrawable(errorDrawable)
                    }
                })
        }

        private fun applySnappedRatio(imageView: ImageView, width: Int, height: Int) {
            val params = imageView.layoutParams as? ConstraintLayout.LayoutParams ?: return
            if (width <= 0 || height <= 0) {
                params.dimensionRatio = "H,4:3"
                imageView.layoutParams = params
                return
            }

            val actualRatio = width.toFloat() / height.toFloat()

            val candidates = listOf(
                Triple("H,1:1", 1f, 1f),
                Triple("H,4:3", 4f, 3f),
                Triple("H,16:9", 16f, 9f)
            )

            val closest = candidates.minByOrNull { (_, w, h) ->
                kotlin.math.abs((w / h) - actualRatio)
            } ?: candidates[1]

            params.dimensionRatio = closest.first
            imageView.layoutParams = params
        }

        private fun Int.dp(context: Context): Int =
            (this * context.resources.displayMetrics.density).toInt()
    }

    companion object {
        private const val POST_IMAGE_CORNER_RADIUS_DP = 14
        private const val YOUTUBE_THUMB_CORNER_RADIUS_DP = 24
        private const val MEDIA_MAX_LINES = 4
        private const val MIN_TEXT_LINES = 6
        private const val SQUARE_OVERHEAD_DP = 152
        private const val MINUTE_MS = 60L * 1000L
        private const val HOUR_MS = 60L * MINUTE_MS
        private const val DAY_MS = 24L * HOUR_MS
        private const val EDIT_WINDOW_MS = 24L * 60L * 60L * 1000L
        private const val POST_SHARE_BASE_URL = "https://durbar-plus2.vercel.app/post/"

        private val URL_PATTERN = Pattern.compile(
            "(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)"
        )

        fun canEditPost(createdAt: Long): Boolean {
            return System.currentTimeMillis() - createdAt <= EDIT_WINDOW_MS
        }

        private fun findFirstUrl(text: String): String? {
            val matcher = URL_PATTERN.matcher(text)
            return if (matcher.find()) matcher.group(1) else null
        }
    }
}