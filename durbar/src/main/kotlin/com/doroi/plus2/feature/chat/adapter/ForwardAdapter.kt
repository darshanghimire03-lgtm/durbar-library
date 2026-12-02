package com.doroi.plus2.feature.chat.adapter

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
import de.hdodenhof.circleimageview.CircleImageView

data class ForwardTarget(
    val id: String,
    val name: String,
    val sub: String,
    val photoUrl: String,
    val kind: Kind
) {
    enum class Kind { USER, GROUP, AI }
}

class ForwardAdapter(
    private val isSelected: (String) -> Boolean,
    private val onToggle: (String) -> Unit
) : ListAdapter<ForwardTarget, ForwardAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<ForwardTarget>() {
        override fun areItemsTheSame(a: ForwardTarget, b: ForwardTarget) = a.id == b.id
        override fun areContentsTheSame(a: ForwardTarget, b: ForwardTarget) = a == b
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.ivForwardUserPhoto)
        val name: TextView = v.findViewById(R.id.tvForwardUserName)
        val sub: TextView = v.findViewById(R.id.tvForwardUserSub)
        val check: ImageView = v.findViewById(R.id.ivForwardUserCheck)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_forward_user, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val target = getItem(position)
        val context = holder.itemView.context

        holder.name.text = target.name
        holder.sub.text = target.sub
        holder.sub.visibility = if (target.sub.isBlank()) View.GONE else View.VISIBLE

        if (target.kind == ForwardTarget.Kind.AI) {
            Glide.with(holder.itemView).clear(holder.photo)
            holder.photo.setImageResource(R.drawable.durbar_ai)
        } else {
            val fallback = if (target.kind == ForwardTarget.Kind.GROUP) {
                R.drawable.ic_default_group
            } else {
                R.drawable.ic_default_profile
            }
            if (target.photoUrl.isBlank()) {
                Glide.with(holder.itemView).clear(holder.photo)
                holder.photo.setImageResource(fallback)
            } else {
                Glide.with(holder.itemView)
                    .load(target.photoUrl)
                    .placeholder(fallback)
                    .error(fallback)
                    .into(holder.photo)
            }
        }

        val on = isSelected(target.id)
        holder.check.setImageResource(if (on) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
        holder.check.setColorFilter(context.getColor(if (on) R.color.satin_blue else R.color.text_hint))

        holder.itemView.setOnClickListener { onToggle(target.id) }
    }
}