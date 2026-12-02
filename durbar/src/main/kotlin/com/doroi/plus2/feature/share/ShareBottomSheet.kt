package com.doroi.plus2.feature.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.ChatSender
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.ui.ForwardActivity
import com.doroi.plus2.feature.post.PostActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import de.hdodenhof.circleimageview.CircleImageView

class ShareBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "ShareBottomSheet"
        private const val ARG_TEXT = "arg_text"
        private const val MAX_SELECTED = 10
        private const val MAX_FALLBACK_USERS = 20

        fun show(fragmentManager: FragmentManager, shareText: String) {
            if (shareText.isBlank() || fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            ShareBottomSheet().apply {
                arguments = Bundle().apply { putString(ARG_TEXT, shareText) }
            }.show(fragmentManager, TAG)
        }
    }

    private data class Row(
        val id: String,
        val name: String,
        val photoUrl: String,
        val isGroup: Boolean
    )

    private lateinit var rowAdapter: ShareRowAdapter
    private lateinit var tvShareEmpty: TextView
    private lateinit var btnShareSend: MaterialButton

    private var shareText = ""
    private var me = ""
    private var query = ""
    private var allUsers: List<User> = emptyList()
    private var allGroups: List<Group> = emptyList()
    private var usersFromServer = false
    private var usersReady = false
    private var groupsReady = false
    private var sending = false
    private var usersReg: ListenerRegistration? = null
    private var groupsReg: ListenerRegistration? = null
    private val selected = LinkedHashSet<String>()

    override fun getTheme(): Int = R.style.AppBottomSheetDialogTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.bottom_sheet_share, container, false)
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val behavior = (dialog as? BottomSheetDialog)?.behavior ?: return
        behavior.setShouldRemoveExpandedCorners(false)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        shareText = arguments?.getString(ARG_TEXT).orEmpty()

        view.findViewById<View>(R.id.actionShareCopyLink).setOnClickListener {
            copyToClipboard()
            dismiss()
        }

        view.findViewById<View>(R.id.actionShareAddToPost).setOnClickListener {
            addToPost()
            dismiss()
        }

        view.findViewById<View>(R.id.actionShareForward).setOnClickListener {
            ForwardActivity.start(requireContext(), shareText, "")
            dismiss()
        }

        view.findViewById<View>(R.id.actionShareMore).setOnClickListener {
            shareMore()
            dismiss()
        }

        setupUsers(view)
    }

    override fun onDestroyView() {
        usersReg?.remove()
        usersReg = null
        groupsReg?.remove()
        groupsReg = null
        super.onDestroyView()
    }

    private fun setupUsers(view: View) {
        val group: View = view.findViewById(R.id.groupShareUsers)
        me = FirebaseUtils.currentUserId().orEmpty()

        if (me.isBlank()) {
            group.visibility = View.GONE
            return
        }

        tvShareEmpty = view.findViewById(R.id.tvShareEmpty)
        btnShareSend = view.findViewById(R.id.btnShareSend)
        val recycler: RecyclerView = view.findViewById(R.id.rvShareUsers)
        val ivSearch: ImageView = view.findViewById(R.id.ivShareSearch)
        val etSearch: EditText = view.findViewById(R.id.etShareSearch)

        tvShareEmpty.text = "No people or groups found"

        rowAdapter = ShareRowAdapter(
            isSelected = { it in selected },
            onToggle = { toggle(it) }
        )
        recycler.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        recycler.adapter = rowAdapter

        btnShareSend.setOnClickListener { sendToSelected() }

        ivSearch.setOnClickListener {
            val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            if (etSearch.visibility != View.VISIBLE) {
                etSearch.visibility = View.VISIBLE
                etSearch.requestFocus()
                imm?.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
            } else {
                etSearch.setText("")
                etSearch.visibility = View.GONE
                imm?.hideSoftInputFromWindow(etSearch.windowToken, 0)
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                refreshRows()
            }
        })

        val store = LocalChatStore.get(requireContext(), me)
        store.loadUsers { cached ->
            if (!isAdded || view.parent == null || usersFromServer) return@loadUsers
            allUsers = cached
            usersReady = cached.isNotEmpty()
            refreshRows()
        }

        usersReg = FirebaseUtils.usersCol().addSnapshotListener { snap, error ->
            if (error != null || snap == null || !isAdded) return@addSnapshotListener
            val list = snap.documents.mapNotNull { d ->
                d.toObject(User::class.java)?.let { u ->
                    if (u.uid.isBlank()) u.copy(uid = d.id) else u
                }
            }
            usersFromServer = true
            usersReady = true
            allUsers = list
            store.saveUsers(list)
            refreshRows()
        }

        groupsReg = FirebaseUtils.groupsCol()
            .whereArrayContains("uid", me)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null || !isAdded) return@addSnapshotListener
                allGroups = snap.documents.mapNotNull { d -> parseGroup(d) }
                groupsReady = true
                selected.removeAll { id ->
                    allGroups.none { it.groupId == id } && allUsers.none { it.uid == id } && usersReady
                }
                refreshRows()
            }

        updateSendButton()
    }

    private fun parseGroup(d: DocumentSnapshot): Group? {
        return try {
            val members = (d.get("uid") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val admins = (d.get("admin") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            Group(
                groupId = (d.getString("groupId") ?: "").ifBlank { d.id },
                name = d.getString("name").orEmpty(),
                profileUrl = d.getString("profileUrl").orEmpty(),
                uid = members,
                admin = admins,
                createdBy = d.getString("createdBy").orEmpty(),
                createdAt = (d.get("createdAt") as? Number)?.toLong() ?: 0L
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun isGroupId(id: String): Boolean = allGroups.any { it.groupId == id }

    private fun needsUsers(): Boolean = selected.any { !isGroupId(it) }

    private fun refreshRows() {
        if (!::rowAdapter.isInitialized) return
        val myChats = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty().toSet()
        val others = allUsers.filter { it.uid.isNotBlank() && it.uid != me }

        val groupRows = allGroups
            .filter { query.isEmpty() || it.name.contains(query, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .map { Row(it.groupId, it.name.ifBlank { "Group" }, it.profileUrl, true) }

        val userList = if (query.isNotEmpty()) {
            others
                .filter { it.fullName.contains(query, ignoreCase = true) }
                .sortedBy { it.fullName.lowercase() }
        } else {
            val recent = others
                .filter { user -> user.chats.any { it in myChats } }
                .sortedBy { it.fullName.lowercase() }
            if (recent.isNotEmpty()) {
                recent
            } else {
                others.sortedBy { it.fullName.lowercase() }.take(MAX_FALLBACK_USERS)
            }
        }

        val userRows = userList.map {
            Row(it.uid, it.fullName.ifBlank { "User" }, it.profileImageUrl, false)
        }

        val rows = groupRows + userRows

        rowAdapter.submitList(rows)
        tvShareEmpty.visibility =
            if (rows.isEmpty() && (usersReady || groupsReady)) View.VISIBLE else View.GONE
        updateSendButton()
    }

    private fun toggle(id: String) {
        if (sending) return
        if (id in selected) {
            selected.remove(id)
        } else {
            if (selected.size >= MAX_SELECTED) {
                Toast.makeText(
                    requireContext(),
                    "You can send to $MAX_SELECTED chats at most",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
            selected.add(id)
        }
        val index = rowAdapter.currentList.indexOfFirst { it.id == id }
        if (index >= 0) rowAdapter.notifyItemChanged(index)
        updateSendButton()
    }

    private fun updateSendButton() {
        if (!::btnShareSend.isInitialized) return
        btnShareSend.visibility = if (selected.isEmpty()) View.GONE else View.VISIBLE
        btnShareSend.isEnabled = !sending && (usersReady || !needsUsers())
        btnShareSend.text = when {
            sending -> "Sending"
            selected.size == 1 -> "Send"
            else -> "Send to ${selected.size}"
        }
    }

    private fun sendToSelected() {
        if (sending || selected.isEmpty() || shareText.isBlank()) return
        if (needsUsers() && !usersReady) return
        sending = true
        updateSendButton()

        val app = requireContext().applicationContext
        val myChats = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty().toSet()
        val targets = selected.toList()

        targets.forEach { id ->
            val group = allGroups.firstOrNull { it.groupId == id }
            if (group != null) {
                ChatSender.sendGroupTexts(app, me, group, listOf(shareText))
            } else {
                val other = allUsers.firstOrNull { it.uid == id } ?: return@forEach
                ChatSender.sendTexts(app, me, other, myChats, listOf(shareText))
            }
        }

        Toast.makeText(
            app,
            if (targets.size == 1) "Sent" else "Sent to ${targets.size} chats",
            Toast.LENGTH_SHORT
        ).show()
        dismiss()
    }

    private fun copyToClipboard() {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Share link", shareText))
        Toast.makeText(requireContext(), "Link copied", Toast.LENGTH_SHORT).show()
    }

    private fun addToPost() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            setClass(requireContext(), PostActivity::class.java)
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(intent)
    }

    private fun shareMore() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        startActivity(Intent.createChooser(intent, "Share via"))
    }

    private class ShareRowAdapter(
        private val isSelected: (String) -> Boolean,
        private val onToggle: (String) -> Unit
    ) : ListAdapter<Row, ShareRowAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
            override fun areContentsTheSame(a: Row, b: Row) = a == b
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val photo: CircleImageView = v.findViewById(R.id.ivShareUserPhoto)
            val name: TextView = v.findViewById(R.id.tvShareUserName)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_share_user, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = getItem(position)
            val context = holder.itemView.context
            val density = context.resources.displayMetrics.density
            val on = isSelected(row.id)
            val fallback = if (row.isGroup) R.drawable.ic_default_group else R.drawable.ic_default_profile

            holder.name.text = row.name
            holder.name.setTextColor(context.getColor(if (on) R.color.satin_blue else R.color.navy_blue))

            holder.photo.borderWidth = ((if (on) 3f else 1f) * density).toInt()
            holder.photo.borderColor = context.getColor(if (on) R.color.satin_blue else R.color.field_border)

            if (row.photoUrl.isBlank()) {
                Glide.with(holder.itemView).clear(holder.photo)
                holder.photo.setImageResource(fallback)
            } else {
                Glide.with(holder.itemView)
                    .load(row.photoUrl)
                    .placeholder(fallback)
                    .error(fallback)
                    .into(holder.photo)
            }

            holder.itemView.setOnClickListener { onToggle(row.id) }
        }
    }
}