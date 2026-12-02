package com.doroi.plus2.feature.settings

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.databinding.ActivityUsersBinding
import com.doroi.plus2.databinding.ItemUsersBinding
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.google.firebase.firestore.ListenerRegistration

private fun User.normalizedRole(): String =
    role.trim().lowercase().ifBlank { Constants.ROLE_STUDENT }

private fun roleLabel(role: String): String = when (role) {
    Constants.ROLE_CAPTAIN -> "Captain"
    Constants.ROLE_MODERATOR -> "Moderator"
    Constants.ROLE_PROFESSOR -> "Professor"
    else -> "Student"
}

private fun roleRank(role: String): Int = when (role) {
    Constants.ROLE_CAPTAIN -> 0
    Constants.ROLE_MODERATOR -> 1
    Constants.ROLE_PROFESSOR -> 2
    else -> 3
}

class UsersActivity : AppCompatActivity() {

    companion object {
        fun open(context: Context) {
            context.startActivity(Intent(context, UsersActivity::class.java))
        }
    }

    private enum class Filter { ALL, SECTION_A, SECTION_B, PROFESSOR, CAPTAIN, MODERATOR }

    private lateinit var binding: ActivityUsersBinding
    private lateinit var chips: List<Pair<TextView, Filter>>

    private val adapter = UsersAdapter { user -> UserProfileActivity.open(this, user.uid) }

    private var allUsers: List<User> = emptyList()
    private var query = ""
    private var filter = Filter.ALL
    private var registration: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUsersBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding.btnUsersBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.rvUsers.layoutManager = LinearLayoutManager(this)
        binding.rvUsers.adapter = adapter

        chips = listOf(
            binding.chipAll to Filter.ALL,
            binding.chipSectionA to Filter.SECTION_A,
            binding.chipSectionB to Filter.SECTION_B,
            binding.chipProfessor to Filter.PROFESSOR,
            binding.chipCaptain to Filter.CAPTAIN,
            binding.chipModerator to Filter.MODERATOR
        )
        chips.forEach { (view, value) ->
            view.setOnClickListener {
                filter = value
                renderChips()
                applyFilter()
            }
        }

        binding.etUsersSearch.doAfterTextChanged {
            query = it?.toString().orEmpty().trim()
            binding.btnUsersClear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
            applyFilter()
        }
        binding.btnUsersClear.setOnClickListener { binding.etUsersSearch.setText("") }

        renderChips()
        loadUsers()
    }

    private fun loadUsers() {
        registration?.remove()
        registration = FirebaseUtils.usersCol().addSnapshotListener { snapshot, error ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (error != null || snapshot == null) return@addSnapshotListener
            allUsers = snapshot.documents
                .mapNotNull { doc -> doc.toObject(User::class.java)?.copy(uid = doc.id) }
                .sortedWith(
                    compareBy<User>({ roleRank(it.normalizedRole()) }, { it.fullName.lowercase() })
                )
            applyFilter()
        }
    }

    private fun renderChips() {
        val white = ContextCompat.getColor(this, R.color.chat_text_white)
        chips.forEach { (view, value) ->
            val selected = value == filter
            view.setBackgroundResource(
                if (selected) R.drawable.bg_users_chip_on else R.drawable.bg_users_chip_off
            )
            view.setTextColor(if (selected) Color.BLACK else white)
        }
    }

    private fun matches(user: User): Boolean {
        val role = user.normalizedRole()
        val sections = SectionSet.parse(user.section)
        val passesChip = when (filter) {
            Filter.ALL -> true
            Filter.SECTION_A -> "A" in sections
            Filter.SECTION_B -> "B" in sections
            Filter.PROFESSOR -> role == Constants.ROLE_PROFESSOR
            Filter.CAPTAIN -> role == Constants.ROLE_CAPTAIN
            Filter.MODERATOR -> role == Constants.ROLE_MODERATOR
        }
        if (!passesChip) return false
        if (query.isEmpty()) return true
        return user.fullName.contains(query, ignoreCase = true) ||
            user.email.contains(query, ignoreCase = true) ||
            roleLabel(role).contains(query, ignoreCase = true)
    }

    private fun applyFilter() {
        val result = allUsers.filter { matches(it) }
        adapter.submitList(result)
        binding.tvUsersCount.text = if (result.size == 1) "1 user" else "${result.size} users"
        val empty = result.isEmpty()
        binding.rvUsers.visibility = if (empty) View.GONE else View.VISIBLE
        binding.tvUsersEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        binding.tvUsersEmpty.text =
            if (query.isEmpty()) "No users found" else "No users found for \"$query\""
    }

    override fun onDestroy() {
        super.onDestroy()
        registration?.remove()
        registration = null
    }
}

class UsersAdapter(
    private val onClick: (User) -> Unit
) : ListAdapter<User, UsersAdapter.Holder>(Diff) {

    object Diff : DiffUtil.ItemCallback<User>() {
        override fun areItemsTheSame(oldItem: User, newItem: User) = oldItem.uid == newItem.uid
        override fun areContentsTheSame(oldItem: User, newItem: User) = oldItem == newItem
    }

    class Holder(val binding: ItemUsersBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemUsersBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val user = getItem(position)
        val b = holder.binding
        val role = user.normalizedRole()

        val defaultName = when (role) {
            Constants.ROLE_PROFESSOR, Constants.ROLE_MODERATOR -> "Professor"
            else -> "Student"
        }
        b.tvUserName.text = user.fullName.ifBlank { defaultName }
        b.tvUserRole.text = roleLabel(role)

        BadgeRepository.bind(b.ivUserBadge, role)

        val sections = SectionSet.parse(user.section)
        b.tvUserSection.text =
            if (sections.isEmpty()) "" else "Section " + sections.sorted().joinToString(", ")

        if (user.profileImageUrl.isNotBlank()) {
            Glide.with(b.ivUserPhoto)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(b.ivUserPhoto)
        } else {
            Glide.with(b.ivUserPhoto).clear(b.ivUserPhoto)
            b.ivUserPhoto.setImageResource(R.drawable.ic_default_profile)
        }

        b.root.setOnClickListener { onClick(user) }
    }
}