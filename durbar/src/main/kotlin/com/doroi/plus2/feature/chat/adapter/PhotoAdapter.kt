package com.doroi.plus2.feature.chat.adapter

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R

data class MediaItem(val id: Long, val uri: Uri)

class PhotoAdapter(
    private val maxSelect: Int,
    private val onSelectionChanged: (Int) -> Unit,
    private val onLimitReached: () -> Unit
) : ListAdapter<MediaItem, PhotoAdapter.VH>(Diff) {

    companion object {
        const val SPAN = 4
    }

    object Diff : DiffUtil.ItemCallback<MediaItem>() {
        override fun areItemsTheSame(a: MediaItem, b: MediaItem) = a.id == b.id
        override fun areContentsTheSame(a: MediaItem, b: MediaItem) = a == b
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.ivMediaThumb)
        val dim: View = v.findViewById(R.id.vMediaDim)
        val badge: TextView = v.findViewById(R.id.tvMediaBadge)
    }

    private val order = ArrayList<Long>()

    fun selectedCount(): Int = order.size

    fun selectedUris(): List<Uri> {
        val byId = currentList.associateBy { it.id }
        return order.mapNotNull { byId[it]?.uri }
    }

    fun clearSelection() {
        if (order.isEmpty()) return
        val before = order.toList()
        order.clear()
        before.forEach { id ->
            val pos = currentList.indexOfFirst { it.id == id }
            if (pos >= 0) notifyItemChanged(pos)
        }
        onSelectionChanged(0)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_media_photo, parent, false)
        val width = if (parent.width > 0) parent.width else parent.resources.displayMetrics.widthPixels
        view.layoutParams = view.layoutParams.apply { height = width / SPAN }
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val index = order.indexOf(item.id)
        val selected = index >= 0
        val density = holder.itemView.resources.displayMetrics.density

        Glide.with(holder.itemView)
            .load(item.uri)
            .centerCrop()
            .into(holder.thumb)

        holder.dim.visibility = if (selected) View.VISIBLE else View.GONE

        holder.badge.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                if (selected) ContextCompat.getColor(holder.itemView.context, R.color.satin_blue)
                else 0x33000000
            )
            setStroke((2 * density).toInt(), Color.WHITE)
        }
        holder.badge.text = when {
            !selected -> ""
            maxSelect > 1 -> (index + 1).toString()
            else -> "✓"
        }

        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) toggle(getItem(pos).id)
        }
    }

    private fun toggle(id: Long) {
        val before = order.toList()

        when {
            id in order -> order.remove(id)
            maxSelect == 1 -> {
                order.clear()
                order.add(id)
            }
            order.size >= maxSelect -> {
                onLimitReached()
                return
            }
            else -> order.add(id)
        }

        (before + order).distinct().forEach { changed ->
            val pos = currentList.indexOfFirst { it.id == changed }
            if (pos >= 0) notifyItemChanged(pos)
        }
        onSelectionChanged(order.size)
    }
}