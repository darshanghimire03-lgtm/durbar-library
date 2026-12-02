package com.doroi.plus2.feature.chat.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.chat.ui.memberRoleLabel
import de.hdodenhof.circleimageview.CircleImageView

sealed class SeenItem {
    data class Header(val key: String, val title: String) : SeenItem()
    data class UserRow(val user: User) : SeenItem()
}

class SeenAdapter : ListAdapter<SeenItem, RecyclerView.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<SeenItem>() {
        override fun areItemsTheSame(a: SeenItem, b: SeenItem): Boolean = when {
            a is SeenItem.Header && b is SeenItem.Header -> a.key == b.key
            a is SeenItem.UserRow && b is SeenItem.UserRow -> a.user.uid == b.user.uid
            else -> false
        }

        override fun areContentsTheSame(a: SeenItem, b: SeenItem): Boolean = a == b
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_USER = 1
    }

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.tvSeenHeader)
    }

    class UserVH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.ivSeenPhoto)
        val name: TextView = v.findViewById(R.id.tvSeenName)
        val sub: TextView = v.findViewById(R.id.tvSeenSub)
    }

    override fun getItemViewType(position: Int): Int =
        if (getItem(position) is SeenItem.Header) TYPE_HEADER else TYPE_USER

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(inflater.inflate(R.layout.item_seen_header, parent, false))
        } else {
            UserVH(inflater.inflate(R.layout.item_seen_user, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is SeenItem.Header -> (holder as HeaderVH).title.text = item.title
            is SeenItem.UserRow -> {
                val h = holder as UserVH
                val user = item.user
                h.name.text = user.fullName.ifBlank { "User" }
                h.sub.text = memberRoleLabel(user.role)
                if (user.profileImageUrl.isBlank()) {
                    Glide.with(h.itemView).clear(h.photo)
                    h.photo.setImageResource(R.drawable.ic_default_profile)
                } else {
                    Glide.with(h.itemView)
                        .load(user.profileImageUrl)
                        .placeholder(R.drawable.ic_default_profile)
                        .error(R.drawable.ic_default_profile)
                        .into(h.photo)
                }
            }
        }
    }
}