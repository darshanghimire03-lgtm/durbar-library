package com.doroi.plus2.feature.chat.adapter

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.ChatItem
import de.hdodenhof.circleimageview.CircleImageView

class ChatAdapter(
    private val onClick: (ChatItem) -> Unit = {},
    private val onLongClick: (ChatItem) -> Unit = {}
) : ListAdapter<ChatItem, ChatAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<ChatItem>() {
        override fun areItemsTheSame(a: ChatItem, b: ChatItem) = a.uid == b.uid
        override fun areContentsTheSame(a: ChatItem, b: ChatItem) = a == b
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.chatPhoto)
        val title: TextView = v.findViewById(R.id.chatTitle)
        val subtitle: TextView = v.findViewById(R.id.chatSubtitle)
        val time: TextView = v.findViewById(R.id.chatTime)
        val badge: TextView = v.findViewById(R.id.chatBadge)
        val tick: ImageView = v.findViewById(R.id.chatTick)
        val mute: ImageView = v.findViewById(R.id.chatMute)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val context = holder.itemView.context
        val unread = item.hasUnread
        val fallback = if (item.isGroup) R.drawable.ic_default_group else R.drawable.ic_default_profile

        holder.title.text = item.name
        holder.subtitle.text = item.subtitle
        holder.subtitle.visibility = if (item.subtitle.isBlank()) View.GONE else View.VISIBLE
        holder.time.text = item.time

        if (item.isAi) {
            Glide.with(holder.itemView).clear(holder.photo)
            holder.photo.setImageResource(R.drawable.durbar_ai)
        } else if (item.photoUrl.isBlank()) {
            Glide.with(holder.itemView).clear(holder.photo)
            holder.photo.setImageResource(fallback)
        } else {
            Glide.with(holder.itemView)
                .load(item.photoUrl)
                .placeholder(fallback)
                .error(fallback)
                .into(holder.photo)
        }

        holder.subtitle.setTypeface(null, if (unread) Typeface.BOLD else Typeface.NORMAL)
        holder.subtitle.setTextColor(context.getColor(if (unread) R.color.navy_blue else R.color.text_hint))
        holder.time.setTextColor(context.getColor(if (unread) R.color.satin_blue else R.color.text_hint))

        holder.mute.visibility = if (item.muted) View.VISIBLE else View.GONE
        holder.mute.setColorFilter(context.getColor(R.color.text_hint))

        holder.badge.visibility = if (unread) View.VISIBLE else View.GONE
        holder.badge.text = when {
            item.unreadCount > 99 -> "99+"
            item.unreadCount > 0 -> item.unreadCount.toString()
            else -> ""
        }

        if (unread || item.tick == ChatItem.TICK_NONE) {
            holder.tick.visibility = View.GONE
        } else {
            holder.tick.visibility = View.VISIBLE
            when (item.tick) {
                ChatItem.TICK_SEEN -> {
                    holder.tick.setImageResource(R.drawable.ic_tick_double)
                    holder.tick.setColorFilter(Color.parseColor("#FF53BDEB"))
                }
                ChatItem.TICK_DELIVERED -> {
                    holder.tick.setImageResource(R.drawable.ic_tick_double)
                    holder.tick.setColorFilter(Color.parseColor("#FF9AA0A6"))
                }
                else -> {
                    holder.tick.setImageResource(R.drawable.ic_tick_single)
                    holder.tick.setColorFilter(Color.parseColor("#FF9AA0A6"))
                }
            }
        }

        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener {
            onLongClick(item)
            true
        }
    }
}