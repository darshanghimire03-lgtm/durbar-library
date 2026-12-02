package com.doroi.plus2.feature.chat.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.User
import de.hdodenhof.circleimageview.CircleImageView

data class Member(val user: User, val isAdmin: Boolean, val isMe: Boolean)

fun memberRoleLabel(role: String): String {
    return when (role.trim().lowercase()) {
        Constants.ROLE_CAPTAIN -> "Captain"
        Constants.ROLE_MODERATOR -> "Moderator"
        Constants.ROLE_PROFESSOR -> "Professor"
        else -> "Student"
    }
}

fun buildMembers(group: Group, users: Map<String, User>, me: String, query: String): List<Member> {
    val admins = group.admin.toSet() + group.createdBy
    return group.uid
        .filter { it.isNotBlank() }
        .distinct()
        .mapNotNull { uid -> users[uid]?.let { Member(it, uid in admins, uid == me) } }
        .filter { member ->
            query.isEmpty() ||
                member.user.fullName.contains(query, ignoreCase = true) ||
                memberRoleLabel(member.user.role).contains(query, ignoreCase = true) ||
                (member.isMe && "you".contains(query, ignoreCase = true))
        }
        .sortedWith(
            compareByDescending<Member> { it.isMe }
                .thenByDescending { it.isAdmin }
                .thenBy { it.user.fullName.lowercase() }
        )
}

class MemberAdapter(
    private val onClick: (Member) -> Unit
) : ListAdapter<Member, MemberAdapter.VH>(Diff) {

    object Diff : DiffUtil.ItemCallback<Member>() {
        override fun areItemsTheSame(a: Member, b: Member) = a.user.uid == b.user.uid
        override fun areContentsTheSame(a: Member, b: Member) = a == b
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.ivMemberPhoto)
        val name: TextView = v.findViewById(R.id.tvMemberName)
        val sub: TextView = v.findViewById(R.id.tvMemberSub)
        val admin: TextView = v.findViewById(R.id.tvMemberAdmin)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_detail_member, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val member = getItem(position)
        val user = member.user

        holder.name.text = if (member.isMe) "You" else user.fullName.ifBlank { "User" }
        holder.sub.text = memberRoleLabel(user.role)
        holder.admin.visibility = if (member.isAdmin) View.VISIBLE else View.GONE

        if (user.profileImageUrl.isBlank()) {
            holder.photo.setImageResource(R.drawable.ic_default_profile)
        } else {
            Glide.with(holder.itemView)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(holder.photo)
        }

        holder.itemView.setOnClickListener { onClick(member) }
    }
}