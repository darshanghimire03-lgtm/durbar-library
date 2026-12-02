package com.doroi.plus2.feature.chat.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.GroupRules
import com.doroi.plus2.data.model.User
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.FieldValue
import de.hdodenhof.circleimageview.CircleImageView
import kotlin.random.Random

class CreateGroupActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PRESELECT_UID = "extra_preselect_uid"
        private const val EXTRA_GROUP_ID = "extra_group_id"
        private const val NAME_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun start(context: Context, preselectUid: String = "") {
            context.startActivity(
                Intent(context, CreateGroupActivity::class.java)
                    .putExtra(EXTRA_PRESELECT_UID, preselectUid)
            )
        }

        fun addTo(context: Context, groupId: String) {
            context.startActivity(
                Intent(context, CreateGroupActivity::class.java)
                    .putExtra(EXTRA_GROUP_ID, groupId)
            )
        }
    }

    private lateinit var adapter: MemberAdapter
    private lateinit var tvTitle: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvSelected: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var btnCreate: MaterialButton

    private var me = ""
    private var preselectUid = ""
    private var groupId = ""
    private var existing: Set<String> = emptySet()
    private var query = ""
    private var allUsers: List<User> = emptyList()
    private var usersReady = false
    private var allowed = false
    private var creating = false
    private val selected = LinkedHashSet<String>()

    private val adding: Boolean get() = groupId.isNotBlank()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_create_group)

        me = FirebaseUtils.currentUserId().orEmpty()
        if (me.isBlank()) {
            finish()
            return
        }

        groupId = intent.getStringExtra(EXTRA_GROUP_ID).orEmpty()
        preselectUid = intent.getStringExtra(EXTRA_PRESELECT_UID).orEmpty()
        if (!adding && preselectUid.isNotBlank() && preselectUid != me) selected.add(preselectUid)

        tvTitle = findViewById(R.id.tvGroupTitle)
        tvCount = findViewById(R.id.tvGroupCount)
        tvSelected = findViewById(R.id.tvGroupSelected)
        tvEmpty = findViewById(R.id.tvGroupEmpty)
        btnCreate = findViewById(R.id.btnGroupCreate)
        val search = findViewById<EditText>(R.id.etGroupSearch)
        val recycler = findViewById<RecyclerView>(R.id.rvGroupUsers)

        if (adding) {
            tvTitle.text = "Add members"
            btnCreate.text = "Add"
        }

        adapter = MemberAdapter(
            isSelected = { it in selected },
            onToggle = { toggle(it) }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<View>(R.id.btnGroupBack).setOnClickListener { finish() }
        btnCreate.setOnClickListener { submit() }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                refresh()
            }
        })

        updateBar()
        if (adding) verifyMember() else verifyCreator()
    }

    private fun verifyMember() {
        FirebaseUtils.groupDoc(groupId).get()
            .addOnSuccessListener { snap ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val group = snap.toObject(Group::class.java)
                if (group == null || me !in group.uid) {
                    Toast.makeText(this, "Only group members can add members", Toast.LENGTH_SHORT).show()
                    finish()
                    return@addOnSuccessListener
                }
                existing = group.uid.toSet()
                allowed = true
                loadUsers()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                Toast.makeText(this, "Failed to load group", Toast.LENGTH_SHORT).show()
                finish()
            }
    }

    private fun verifyCreator() {
        FirebaseUtils.userDoc(me).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val role = snapshot.toObject(User::class.java)?.role.orEmpty()
                if (!GroupRules.canCreate(role)) {
                    Toast.makeText(this, "You can't create groups", Toast.LENGTH_SHORT).show()
                    finish()
                    return@addOnSuccessListener
                }
                allowed = true
                loadUsers()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                Toast.makeText(this, "Failed to verify account", Toast.LENGTH_SHORT).show()
                finish()
            }
    }

    private fun loadUsers() {
        FirebaseUtils.usersCol().get()
            .addOnSuccessListener { snap ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                allUsers = snap.documents.mapNotNull { d ->
                    d.toObject(User::class.java)?.let { u ->
                        if (u.uid.isBlank()) u.copy(uid = d.id) else u
                    }
                }.filter { it.uid.isNotBlank() && it.uid != me && it.uid !in existing }
                usersReady = true
                refresh()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                usersReady = true
                Toast.makeText(this, "Failed to load users", Toast.LENGTH_SHORT).show()
                refresh()
            }
    }

    private fun refresh() {
        if (!::adapter.isInitialized) return
        val rows = allUsers
            .filter { user ->
                query.isEmpty() ||
                    user.fullName.contains(query, ignoreCase = true) ||
                    user.role.contains(query, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<User> { it.uid == preselectUid }
                    .thenBy { it.fullName.lowercase() }
            )
        adapter.submitList(rows)
        tvEmpty.text = "No people found"
        tvEmpty.visibility = if (rows.isEmpty() && usersReady) View.VISIBLE else View.GONE
        updateBar()
    }

    private fun toggle(uid: String) {
        if (creating) return
        if (uid in selected) selected.remove(uid) else selected.add(uid)
        val index = adapter.currentList.indexOfFirst { it.uid == uid }
        if (index >= 0) adapter.notifyItemChanged(index)
        updateBar()
    }

    private fun updateBar() {
        val count = selected.size
        tvCount.text = if (count == 0) "Select members" else "$count selected"
        tvSelected.text = if (count == 0) {
            "No one selected"
        } else {
            selected.map { uid ->
                allUsers.firstOrNull { it.uid == uid }?.fullName?.ifBlank { "User" } ?: "User"
            }.joinToString(", ")
        }
        val enabled = count > 0 && allowed && usersReady && !creating
        btnCreate.isEnabled = enabled
        btnCreate.alpha = if (enabled) 1f else 0.5f
    }

    private fun randomName(): String {
        val code = (1..5).map { NAME_CHARS[Random.nextInt(NAME_CHARS.length)] }.joinToString("")
        return "Group $code"
    }

    private fun submit() {
        if (adding) addMembers() else createGroup()
    }

    private fun addMembers() {
        if (creating || !allowed || !usersReady || selected.isEmpty()) return

        creating = true
        btnCreate.text = "Adding"
        updateBar()

        FirebaseUtils.groupDoc(groupId)
            .update("uid", FieldValue.arrayUnion(*selected.toTypedArray()))
            .addOnSuccessListener {
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                Toast.makeText(this, "Members added", Toast.LENGTH_SHORT).show()
                finish()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                creating = false
                btnCreate.text = "Add"
                updateBar()
                Toast.makeText(this, "Failed to add members", Toast.LENGTH_SHORT).show()
            }
    }

    private fun createGroup() {
        if (creating || !allowed || !usersReady || selected.isEmpty()) return

        creating = true
        btnCreate.text = "Creating"
        updateBar()

        val newId = FirebaseUtils.groupsCol().document().id
        val members = LinkedHashSet<String>().apply {
            add(me)
            addAll(selected)
        }.toList()

        val data = hashMapOf<String, Any>(
            "groupId" to newId,
            "name" to randomName(),
            "profileUrl" to "",
            "uid" to members,
            "admin" to listOf(me),
            "createdBy" to me,
            "createdAt" to System.currentTimeMillis()
        )

        FirebaseUtils.groupDoc(newId).set(data)
            .addOnSuccessListener {
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                startActivity(DetailActivity.groupIntent(this, newId))
                finish()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                creating = false
                btnCreate.text = "Create group"
                updateBar()
                Toast.makeText(this, "Failed to create group", Toast.LENGTH_SHORT).show()
            }
    }

    private class MemberAdapter(
        private val isSelected: (String) -> Boolean,
        private val onToggle: (String) -> Unit
    ) : ListAdapter<User, MemberAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<User>() {
            override fun areItemsTheSame(a: User, b: User) = a.uid == b.uid
            override fun areContentsTheSame(a: User, b: User) = a == b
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
            val user = getItem(position)
            val context = holder.itemView.context

            holder.name.text = user.fullName.ifBlank { "User" }

            val parts = ArrayList<String>()
            if (user.role.isNotBlank()) parts.add(user.role.replaceFirstChar { it.uppercase() })
            if (user.section.isNotBlank()) parts.add(user.section)
            holder.sub.text = parts.joinToString("  •  ")
            holder.sub.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE

            if (user.profileImageUrl.isBlank()) {
                holder.photo.setImageResource(R.drawable.ic_default_profile)
            } else {
                Glide.with(holder.itemView)
                    .load(user.profileImageUrl)
                    .placeholder(R.drawable.ic_default_profile)
                    .error(R.drawable.ic_default_profile)
                    .into(holder.photo)
            }

            val on = isSelected(user.uid)
            holder.check.setImageResource(if (on) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
            holder.check.setColorFilter(context.getColor(if (on) R.color.satin_blue else R.color.text_hint))

            holder.itemView.setOnClickListener { onToggle(user.uid) }
        }
    }
}