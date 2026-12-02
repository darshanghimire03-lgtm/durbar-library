package com.doroi.plus2.feature.chat.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.User
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.ListenerRegistration

class MembersActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_GROUP_ID = "extra_group_id"
        private const val CHUNK_SIZE = 10

        fun intent(context: Context, groupId: String): Intent =
            Intent(context, MembersActivity::class.java)
                .putExtra(EXTRA_GROUP_ID, groupId)
    }

    private lateinit var tvCount: TextView
    private lateinit var etSearch: EditText
    private lateinit var rowAdd: View
    private lateinit var rvMembers: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: MemberAdapter

    private var me = ""
    private var groupId = ""
    private var group: Group? = null
    private var query = ""
    private val users = HashMap<String, User>()
    private val loadingUsers = HashSet<String>()
    private var groupReg: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        setContentView(R.layout.activity_members)

        me = FirebaseUtils.currentUserId().orEmpty()
        groupId = intent.getStringExtra(EXTRA_GROUP_ID).orEmpty()
        if (me.isBlank() || groupId.isBlank()) {
            finish()
            return
        }

        tvCount = findViewById(R.id.tvMembersCount)
        etSearch = findViewById(R.id.etMembersSearch)
        rowAdd = findViewById(R.id.rowMembersAdd)
        rvMembers = findViewById(R.id.rvAllMembers)
        tvEmpty = findViewById(R.id.tvMembersEmpty)

        adapter = MemberAdapter { member ->
            group?.let { UserBottomSheet.show(supportFragmentManager, member, it, me) }
        }
        rvMembers.layoutManager = LinearLayoutManager(this)
        rvMembers.adapter = adapter

        findViewById<View>(R.id.btnMembersBack).setOnClickListener { finish() }
        rowAdd.setOnClickListener { CreateGroupActivity.addTo(this, groupId) }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                render()
            }
        })

        listenGroup()
    }

    override fun onDestroy() {
        groupReg?.remove()
        groupReg = null
        super.onDestroy()
    }

    private fun listenGroup() {
        groupReg = FirebaseUtils.groupDoc(groupId).addSnapshotListener { snap, error ->
            if (error != null || snap == null || isDestroyed) return@addSnapshotListener
            val loaded = snap.toObject(Group::class.java)
            if (loaded == null || me !in loaded.uid) {
                finish()
                return@addSnapshotListener
            }
            group = loaded.copy(groupId = loaded.groupId.ifBlank { snap.id })
            rowAdd.visibility = View.VISIBLE
            loadUsers()
            render()
        }
    }

    private fun loadUsers() {
        val g = group ?: return
        val missing = g.uid
            .filter { it.isNotBlank() && it !in users && it !in loadingUsers }
            .distinct()
        if (missing.isEmpty()) return
        loadingUsers.addAll(missing)
        missing.chunked(CHUNK_SIZE).forEach { chunk ->
            FirebaseUtils.usersCol().whereIn(FieldPath.documentId(), chunk).get()
                .addOnSuccessListener { snap ->
                    loadingUsers.removeAll(chunk.toSet())
                    if (isFinishing || isDestroyed) return@addOnSuccessListener
                    snap.documents.forEach { d ->
                        d.toObject(User::class.java)?.let { u ->
                            users[d.id] = if (u.uid.isBlank()) u.copy(uid = d.id) else u
                        }
                    }
                    render()
                }
                .addOnFailureListener {
                    loadingUsers.removeAll(chunk.toSet())
                }
        }
    }

    private fun render() {
        val g = group ?: return
        val members = buildMembers(g, users, me, query)
        val total = g.uid.filter { it.isNotBlank() }.distinct().size
        tvCount.text = if (total == 1) "1 member" else "$total members"
        adapter.submitList(members)
        tvEmpty.visibility = if (members.isEmpty() && query.isNotEmpty()) View.VISIBLE else View.GONE
    }
}