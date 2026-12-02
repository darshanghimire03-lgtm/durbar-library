package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.PopupWindow
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.User
import de.hdodenhof.circleimageview.CircleImageView

class MentionPopup(
    private val context: Context,
    private val input: EditText,
    private val anchor: View,
    private val candidates: () -> List<User>
) {

    private companion object {
        const val MAX_QUERY = 30
        const val MAX_ROWS = 4
        const val ROW_DP = 56
        const val PAD_DP = 8
        const val GAP_DP = 6
    }

    private val density = context.resources.displayMetrics.density
    private val listAdapter = MentionAdapter { pick(it) }
    private val content: View = LayoutInflater.from(context).inflate(R.layout.popup_mention, null)
    private val window = PopupWindow(
        content,
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        false
    )
    private var tokenStart = -1
    private var applying = false

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

        override fun afterTextChanged(s: Editable?) {
            if (!applying) refresh()
        }
    }

    init {
        content.findViewById<RecyclerView>(R.id.rvMention).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = listAdapter
            itemAnimator = null
        }
        window.isOutsideTouchable = false
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        input.addTextChangedListener(watcher)
    }

    fun dismiss() {
        tokenStart = -1
        if (window.isShowing) window.dismiss()
    }

    fun release() {
        dismiss()
        input.removeTextChangedListener(watcher)
    }

    private fun findToken(text: String, cursor: Int): Pair<Int, String>? {
        if (cursor <= 0 || cursor > text.length) return null
        var i = cursor - 1
        while (i >= 0) {
            val c = text[i]
            if (c == '@') {
                val before = if (i == 0) ' ' else text[i - 1]
                if (!before.isWhitespace()) return null
                return i to text.substring(i + 1, cursor)
            }
            if (c == '\n' || cursor - i > MAX_QUERY) return null
            i--
        }
        return null
    }

    private fun refresh() {
        val text = input.text?.toString().orEmpty()
        val token = findToken(text, input.selectionStart)
        if (token == null) {
            dismiss()
            return
        }

        val query = token.second.lowercase()
        val matches = candidates()
            .filter { query.isEmpty() || it.fullName.lowercase().contains(query) }
            .sortedWith(
                compareByDescending<User> { it.fullName.lowercase().startsWith(query) }
                    .thenBy { it.fullName.lowercase() }
            )

        if (matches.isEmpty()) {
            dismiss()
            return
        }

        tokenStart = token.first
        show(matches)
    }

    private fun show(list: List<User>) {
        listAdapter.submitList(list)
        val height = ((minOf(list.size, MAX_ROWS) * ROW_DP + PAD_DP) * density).toInt()
        val width = anchor.width
        val location = IntArray(2)
        anchor.getLocationInWindow(location)
        val x = location[0]
        val y = maxOf(location[1] - height - (GAP_DP * density).toInt(), 0)

        if (window.isShowing) {
            window.update(x, y, width, height)
        } else if (anchor.windowToken != null) {
            window.width = width
            window.height = height
            window.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
        }
    }

    private fun pick(user: User) {
        val start = tokenStart
        val cursor = input.selectionStart
        if (start < 0 || cursor < start) {
            dismiss()
            return
        }
        val name = user.fullName.trim().ifBlank { "User" }
        val insert = "@$name "
        applying = true
        input.text?.replace(start, cursor, insert)
        input.setSelection(minOf(start + insert.length, input.text?.length ?: 0))
        applying = false
        dismiss()
    }

    private class MentionAdapter(
        private val onPick: (User) -> Unit
    ) : ListAdapter<User, MentionAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<User>() {
            override fun areItemsTheSame(a: User, b: User) = a.uid == b.uid
            override fun areContentsTheSame(a: User, b: User) = a == b
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val photo: CircleImageView = v.findViewById(R.id.ivMentionPhoto)
            val name: TextView = v.findViewById(R.id.tvMentionName)
            val sub: TextView = v.findViewById(R.id.tvMentionSub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_mention, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val user = getItem(position)

            holder.name.text = user.fullName.ifBlank { "User" }

            val parts = ArrayList<String>()
            if (user.role.isNotBlank()) parts.add(user.role.replaceFirstChar { it.uppercase() })
            if (user.section.isNotBlank()) parts.add(user.section)
            holder.sub.text = parts.joinToString("  •  ")
            holder.sub.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

            if (user.profileImageUrl.isBlank()) {
                Glide.with(holder.itemView).clear(holder.photo)
                holder.photo.setImageResource(R.drawable.ic_default_profile)
            } else {
                Glide.with(holder.itemView)
                    .load(user.profileImageUrl)
                    .placeholder(R.drawable.ic_default_profile)
                    .error(R.drawable.ic_default_profile)
                    .into(holder.photo)
            }

            holder.itemView.setOnClickListener { onPick(user) }
        }
    }
}