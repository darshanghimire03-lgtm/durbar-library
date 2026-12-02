package com.doroi.plus2.feature.home

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.post.PostAdapter
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue

sealed class FeedItem {
    abstract val key: String
    abstract val createdAt: Long

    data class PostItem(val post: Post) : FeedItem() {
        override val key: String get() = "post:${post.postId}"
        override val createdAt: Long get() = post.createdAt
    }
}

class HomeAdapter(
    private val photoSource: String = PhotoActivity.SOURCE_POST
) : RecyclerView.Adapter<PostAdapter.PostViewHolder>() {

    private val items = mutableListOf<FeedItem>()
    private val authorInfoCache = HashMap<String, User?>()
    private val expandedPostIds = HashSet<String>()

    private var currentUserUid: String? = null
    private var onEditClick: ((Post) -> Unit)? = null
    private var onDeleteClick: ((Post) -> Unit)? = null
    private var onAuthorClick: ((String) -> Unit)? = null
    private var onCommentClick: ((Post) -> Unit)? = null

    fun submitList(newItems: List<FeedItem>) {
        val oldItems = ArrayList(items)
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].key == newItems[newItemPosition].key
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition]
        })
        items.clear()
        items.addAll(newItems)
        diff.dispatchUpdatesTo(this)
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

        val index = items.indexOfFirst { it is FeedItem.PostItem && it.post.postId == post.postId }
        if (index == -1) return

        val current = (items[index] as FeedItem.PostItem).post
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

        items[index] = FeedItem.PostItem(current.copy(likes = updatedLikes))
        notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PostAdapter.PostViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_post, parent, false)
        return PostAdapter.PostViewHolder(view)
    }

    override fun onBindViewHolder(holder: PostAdapter.PostViewHolder, position: Int) {
        val uid = currentUserUid ?: FirebaseAuth.getInstance().currentUser?.uid
        val item = items[position] as? FeedItem.PostItem ?: return

        holder.bind(
            item.post,
            authorInfoCache,
            expandedPostIds,
            uid,
            onEditClick,
            onDeleteClick,
            onAuthorClick,
            onCommentClick,
            photoSource,
            { post -> toggleLike(post) }
        ) { authorUid, user ->
            authorInfoCache[authorUid] = user
        }
    }

    override fun getItemCount(): Int = items.size
}