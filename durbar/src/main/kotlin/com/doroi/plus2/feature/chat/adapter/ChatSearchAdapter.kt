package com.doroi.plus2.feature.chat.adapter

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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

sealed class SearchRow {
    data class Header(val title: String) : SearchRow()
    data class Item(val item: ChatItem, val query: String) : SearchRow()
}

class ChatSearchAdapter(
    private val onClick: (ChatItem) -> Unit
) : ListAdapter<SearchRow, RecyclerView.ViewHolder>(Diff) {

    object Diff : DiffUtil.ItemCallback<SearchRow>() {
        override fun areItemsTheSame(a: SearchRow, b: SearchRow): Boolean = when {
            a is SearchRow.Header && b is SearchRow.Header -> a.title == b.title
            a is SearchRow.Item && b is SearchRow.Item -> a.item.uid == b.item.uid
            else -> false
        }

        override fun areContentsTheSame(a: SearchRow, b: SearchRow): Boolean = a == b
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1
    }

    class HeaderVH(val title: TextView) : RecyclerView.ViewHolder(title)

    class ItemVH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.chatPhoto)
        val title: TextView = v.findViewById(R.id.chatTitle)
        val subtitle: TextView = v.findViewById(R.id.chatSubtitle)
        val time: TextView = v.findViewById(R.id.chatTime)
        val badge: TextView = v.findViewById(R.id.chatBadge)
        val tick: ImageView = v.findViewById(R.id.chatTick)
        val mute: ImageView = v.findViewById(R.id.chatMute)
    }

    override fun getItemViewType(position: Int): Int =
        if (getItem(position) is SearchRow.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(
                inflater.inflate(R.layout.item_chat_search_header, parent, false) as TextView
            )
        } else {
            ItemVH(inflater.inflate(R.layout.item_conversation, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is SearchRow.Header -> (holder as HeaderVH).title.text = row.title
            is SearchRow.Item -> bindItem(holder as ItemVH, row)
        }
    }

    private fun bindItem(holder: ItemVH, row: SearchRow.Item) {
        val item = row.item
        val context = holder.itemView.context
        val fallback = if (item.isGroup) R.drawable.ic_default_group else R.drawable.ic_default_profile
        val accent = context.getColor(R.color.satin_blue)

        holder.title.text = highlight(item.name, row.query, accent)
        holder.subtitle.text = item.subtitle
        holder.subtitle.visibility = if (item.subtitle.isBlank()) View.GONE else View.VISIBLE
        holder.subtitle.setTypeface(null, Typeface.NORMAL)
        holder.subtitle.setTextColor(context.getColor(R.color.text_hint))

        holder.time.visibility = View.GONE
        holder.badge.visibility = View.GONE
        holder.tick.visibility = View.GONE
        holder.mute.visibility = View.GONE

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

        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnLongClickListener(null)
        holder.itemView.isLongClickable = false
    }

    private fun highlight(text: String, query: String, color: Int): CharSequence {
        if (query.isBlank()) return text
        val start = text.lowercase().indexOf(query.lowercase())
        val end = start + query.length
        if (start < 0 || end > text.length) return text
        val span = SpannableString(text)
        span.setSpan(ForegroundColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        span.setSpan(StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return span
    }
}