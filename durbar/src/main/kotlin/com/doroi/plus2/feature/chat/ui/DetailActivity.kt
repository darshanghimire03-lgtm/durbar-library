package com.doroi.plus2.feature.chat.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.GroupRules
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.helpers.ChatActions
import com.doroi.plus2.feature.chat.helpers.ChatPrefs
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import de.hdodenhof.circleimageview.CircleImageView

class DetailActivity : AppCompatActivity() {

    companion object {
        const val RESULT_DELETED = 1001
        private const val EXTRA_ID = "extra_id"
        private const val EXTRA_CHAT_ID = "extra_chat_id"
        private const val EXTRA_GROUP = "extra_group"
        private const val CHUNK_SIZE = 10
        private const val NAME_MAX = 50
        private const val PREVIEW_COUNT = 4
        private const val PROFILE_LINK_BASE = "https://durbar-plus2.vercel.app/user/"

        fun directIntent(context: Context, uid: String, chatId: String): Intent =
            Intent(context, DetailActivity::class.java)
                .putExtra(EXTRA_ID, uid)
                .putExtra(EXTRA_CHAT_ID, chatId)
                .putExtra(EXTRA_GROUP, false)

        fun groupIntent(context: Context, groupId: String): Intent =
            Intent(context, DetailActivity::class.java)
                .putExtra(EXTRA_ID, groupId)
                .putExtra(EXTRA_GROUP, true)
    }

    private lateinit var ivPhoto: CircleImageView
    private lateinit var tvName: TextView
    private lateinit var tvSub: TextView
    private lateinit var tvEditHint: TextView
    private lateinit var actionPrimary: View
    private lateinit var ivPrimaryIcon: ImageView
    private lateinit var tvPrimaryLabel: TextView
    private lateinit var actionCall: View
    private lateinit var ivNotifyIcon: ImageView
    private lateinit var tvNotifyLabel: TextView
    private lateinit var rowCreateGroup: View
    private lateinit var tvCreateGroup: TextView
    private lateinit var rowShare: View
    private lateinit var sectionMembers: View
    private lateinit var tvMembersTitle: TextView
    private lateinit var rowAddMembers: View
    private lateinit var rvMembers: RecyclerView
    private lateinit var btnSeeAll: View
    private lateinit var rowLeave: View
    private lateinit var rowDelete: View
    private lateinit var rowClear: View
    private lateinit var memberAdapter: MemberAdapter

    private var me = ""
    private var id = ""
    private var isGroup = false
    private var chatId = ""
    private var otherPhone = ""
    private var otherName = ""
    private var canCreateGroup = false
    private var group: Group? = null
    private var uploading = false
    private var leaving = false
    private val users = HashMap<String, User>()
    private val loadingUsers = HashSet<String>()
    private var groupReg: ListenerRegistration? = null

    private val pickPhoto = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) uploadPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        setContentView(R.layout.activity_detail)

        me = FirebaseUtils.currentUserId().orEmpty()
        id = intent.getStringExtra(EXTRA_ID).orEmpty()
        chatId = intent.getStringExtra(EXTRA_CHAT_ID).orEmpty()
        isGroup = intent.getBooleanExtra(EXTRA_GROUP, false)
        if (me.isBlank() || id.isBlank()) {
            finish()
            return
        }

        ivPhoto = findViewById(R.id.ivDetailPhoto)
        tvName = findViewById(R.id.tvDetailName)
        tvSub = findViewById(R.id.tvDetailSub)
        tvEditHint = findViewById(R.id.tvDetailEditHint)
        actionPrimary = findViewById(R.id.actionPrimary)
        ivPrimaryIcon = findViewById(R.id.ivPrimaryIcon)
        tvPrimaryLabel = findViewById(R.id.tvPrimaryLabel)
        actionCall = findViewById(R.id.actionCall)
        ivNotifyIcon = findViewById(R.id.ivNotifyIcon)
        tvNotifyLabel = findViewById(R.id.tvNotifyLabel)
        rowCreateGroup = findViewById(R.id.rowCreateGroup)
        tvCreateGroup = findViewById(R.id.tvCreateGroup)
        rowShare = findViewById(R.id.rowShare)
        sectionMembers = findViewById(R.id.sectionMembers)
        tvMembersTitle = findViewById(R.id.tvMembersTitle)
        rowAddMembers = findViewById(R.id.rowAddMembers)
        rvMembers = findViewById(R.id.rvMembers)
        btnSeeAll = findViewById(R.id.btnSeeAll)
        rowLeave = findViewById(R.id.rowLeave)
        rowDelete = findViewById(R.id.rowDelete)
        rowClear = findViewById(R.id.rowClear)

        memberAdapter = MemberAdapter { member ->
            group?.let { UserBottomSheet.show(supportFragmentManager, member, it, me) }
        }
        rvMembers.layoutManager = LinearLayoutManager(this)
        rvMembers.adapter = memberAdapter
        rvMembers.isNestedScrollingEnabled = false

        findViewById<View>(R.id.btnDetailBack).setOnClickListener { finish() }
        actionPrimary.setOnClickListener { onPrimaryClick() }
        actionCall.setOnClickListener { callOther() }
        findViewById<View>(R.id.actionNotify).setOnClickListener { toggleMute() }
        rowShare.setOnClickListener { shareProfile() }
        rowAddMembers.setOnClickListener { addMembers() }
        btnSeeAll.setOnClickListener { startActivity(MembersActivity.intent(this, id)) }
        rowDelete.setOnClickListener { confirmDelete() }
        rowClear.setOnClickListener { confirmClear() }
        rowLeave.setOnClickListener { confirmLeave() }
        rowCreateGroup.setOnClickListener {
            if (canCreateGroup) CreateGroupActivity.start(this, id)
        }
        ivPhoto.setOnClickListener { onPhotoClick() }
        tvName.setOnClickListener { showRename() }

        renderMute()

        if (isGroup) {
            setupGroup()
        } else {
            setupDirect()
        }
    }

    override fun onDestroy() {
        groupReg?.remove()
        groupReg = null
        super.onDestroy()
    }

    private fun setupDirect() {
        actionCall.visibility = View.VISIBLE
        sectionMembers.visibility = View.GONE
        rowShare.visibility = View.VISIBLE
        rowLeave.visibility = View.GONE
        tvEditHint.visibility = View.GONE
        ivPrimaryIcon.setImageResource(R.drawable.ic_cd_profile)
        tvPrimaryLabel.text = "Profile"
        actionPrimary.visibility = View.VISIBLE
        renderCreateGroup()
        loadMyRole()
        loadOtherUser()
    }

    private fun setupGroup() {
        actionCall.visibility = View.GONE
        rowCreateGroup.visibility = View.GONE
        rowShare.visibility = View.GONE
        sectionMembers.visibility = View.VISIBLE
        rowLeave.visibility = View.VISIBLE
        ivPrimaryIcon.setImageResource(R.drawable.ic_person_add)
        tvPrimaryLabel.text = "Add user"
        actionPrimary.visibility = View.GONE
        rowAddMembers.visibility = View.GONE
        btnSeeAll.visibility = View.GONE
        ivPhoto.setImageResource(R.drawable.ic_default_group)
        listenGroup()
    }

    private fun onPrimaryClick() {
        if (isGroup) {
            addMembers()
        } else {
            UserProfileActivity.open(this, id)
        }
    }

    private fun isAdmin(): Boolean {
        val g = group ?: return false
        return me in g.admin || g.createdBy == me
    }

    private fun toast(message: String, long: Boolean = false) {
        Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    private fun loadMyRole() {
        FirebaseUtils.userDoc(me).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val role = snapshot.toObject(User::class.java)?.role.orEmpty()
                canCreateGroup = GroupRules.canCreate(role)
                renderCreateGroup()
            }
    }

    private fun renderCreateGroup() {
        if (isGroup) return
        rowCreateGroup.visibility = if (canCreateGroup) View.VISIBLE else View.GONE
        tvCreateGroup.text = "Create group with " + otherName.ifBlank { "user" }
    }

    private fun loadOtherUser() {
        FirebaseUtils.userDoc(id).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java) ?: return@addOnSuccessListener
                otherPhone = user.phone
                otherName = user.fullName
                tvName.text = user.fullName.ifBlank { "User" }
                tvSub.text = memberRoleLabel(user.role)
                renderCreateGroup()
                if (user.profileImageUrl.isBlank()) {
                    ivPhoto.setImageResource(R.drawable.ic_default_profile)
                } else {
                    Glide.with(this)
                        .load(user.profileImageUrl)
                        .placeholder(R.drawable.ic_default_profile)
                        .error(R.drawable.ic_default_profile)
                        .into(ivPhoto)
                }
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                toast("Failed to load details")
            }
    }

    private fun callOther() {
        val phone = otherPhone.trim()
        if (phone.isEmpty()) {
            toast("No phone number available")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))))
        } catch (e: ActivityNotFoundException) {
            toast("No dialer app found")
        }
    }

    private fun renderMute() {
        val muted = ChatPrefs.isMuted(this, id)
        ivNotifyIcon.setImageResource(if (muted) R.drawable.ic_cd_bell_off else R.drawable.ic_cd_bell)
        tvNotifyLabel.text = if (muted) "Muted" else "Notifications"
    }

    private fun toggleMute() {
        val muted = !ChatPrefs.isMuted(this, id)
        ChatPrefs.setMuted(this, id, muted)
        renderMute()
        toast(if (muted) "Notifications muted" else "Notifications turned on")
    }

    private fun shareProfile() {
        ShareBottomSheet.show(supportFragmentManager, PROFILE_LINK_BASE + id)
    }

    private fun listenGroup() {
        groupReg = FirebaseUtils.groupDoc(id).addSnapshotListener { snap, error ->
            if (error != null || snap == null || isDestroyed || leaving) return@addSnapshotListener
            val loaded = snap.toObject(Group::class.java)
            if (loaded == null || me !in loaded.uid) {
                toast("You are not in this group")
                finish()
                return@addSnapshotListener
            }
            group = loaded.copy(groupId = loaded.groupId.ifBlank { snap.id })
            bindGroup()
        }
    }

    private fun bindGroup() {
        val g = group ?: return
        tvName.text = g.name.ifBlank { "Group" }
        val count = g.uid.size
        tvSub.text = if (count == 1) "Group  •  1 member" else "Group  •  $count members"

        tvEditHint.visibility = if (isAdmin()) View.VISIBLE else View.GONE
        actionPrimary.visibility = View.VISIBLE
        rowAddMembers.visibility = View.VISIBLE

        if (g.profileUrl.isBlank()) {
            ivPhoto.setImageResource(R.drawable.ic_default_group)
        } else {
            Glide.with(this)
                .load(g.profileUrl)
                .placeholder(R.drawable.ic_default_group)
                .error(R.drawable.ic_default_group)
                .into(ivPhoto)
        }

        loadMembers()
        renderMembers()
    }

    private fun loadMembers() {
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
                    renderMembers()
                }
                .addOnFailureListener {
                    loadingUsers.removeAll(chunk.toSet())
                }
        }
    }

    private fun renderMembers() {
        val g = group ?: return
        val members = buildMembers(g, users, me, "")
        val total = g.uid.filter { it.isNotBlank() }.distinct().size
        tvMembersTitle.text = if (total == 1) "1 member" else "$total members"
        memberAdapter.submitList(members.take(PREVIEW_COUNT))
        btnSeeAll.visibility = if (total > PREVIEW_COUNT) View.VISIBLE else View.GONE
    }

    private fun addMembers() {
        if (group == null) return
        CreateGroupActivity.addTo(this, id)
    }

    private fun onPhotoClick() {
        if (!isGroup) return
        if (!isAdmin()) {
            toast("Only admins can change the group photo")
            return
        }
        if (uploading) return
        pickPhoto.launch("image/*")
    }

    private fun uploadPhoto(uri: Uri) {
        if (!isGroup || !isAdmin() || uploading) return
        uploading = true
        ivPhoto.alpha = 0.5f
        Glide.with(this).load(uri).into(ivPhoto)

        UploadHelper.uploadProfileImage(this, uri, id, object : UploadHelper.UploadCallback {
            override fun onSuccess(url: String) {
                runOnUiThread {
                    FirebaseUtils.groupDoc(id).update("profileUrl", url)
                        .addOnSuccessListener {
                            uploading = false
                            ivPhoto.alpha = 1f
                            toast("Group photo updated")
                        }
                        .addOnFailureListener {
                            uploading = false
                            ivPhoto.alpha = 1f
                            bindGroup()
                            toast("Failed to update photo")
                        }
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    uploading = false
                    ivPhoto.alpha = 1f
                    bindGroup()
                    toast("Upload failed: $error", true)
                }
            }
        })
    }

    private fun showRename() {
        if (!isGroup) return
        if (!isAdmin()) {
            toast("Only admins can rename the group")
            return
        }
        val density = resources.displayMetrics.density
        val horizontal = (20 * density).toInt()
        val top = (8 * density).toInt()

        val input = EditText(this).apply {
            setText(group?.name.orEmpty())
            setSelection(text.length)
            hint = "Group name"
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(NAME_MAX))
        }
        val box = FrameLayout(this).apply {
            setPadding(horizontal, top, horizontal, 0)
            addView(input)
        }

        AlertDialog.Builder(this)
            .setTitle("Rename group")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ -> saveName(input.text.toString().trim()) }
            .show()
    }

    private fun saveName(name: String) {
        if (!isAdmin()) return
        if (name.isEmpty()) {
            toast("Name can't be empty")
            return
        }
        if (name == group?.name) return
        FirebaseUtils.groupDoc(id).update("name", name)
            .addOnSuccessListener { toast("Group renamed") }
            .addOnFailureListener { toast("Failed to rename group") }
    }

    private fun confirmClear() {
        if (!isGroup && chatId.isBlank()) {
            toast("No conversation to clear")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Clear chat?")
            .setMessage("All messages will be removed from this device only. Others keep their copy.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> clearChat() }
            .show()
    }

    private fun clearChat() {
        if (isGroup) {
            ChatActions.wipeGroup(this, me, id, false)
            toast("Chat cleared")
            finish()
        } else {
            ChatActions.wipeDirect(this, me, chatId, id, false) {
                toast("Chat cleared")
                finish()
            }
        }
    }

    private fun confirmDelete() {
        if (!isGroup && chatId.isBlank()) {
            toast("No conversation to delete")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Delete conversation?")
            .setMessage(
                if (isGroup) {
                    "The conversation will be deleted from this device only. You will stay in the group."
                } else {
                    "The conversation will be deleted from this device only. The other person keeps their copy."
                }
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteConversation() }
            .show()
    }

    private fun deleteConversation() {
        if (isGroup) {
            ChatActions.wipeGroup(this, me, id, true)
            toast("Conversation deleted")
            setResult(RESULT_DELETED)
            finish()
        } else {
            ChatActions.wipeDirect(this, me, chatId, id, true) {
                toast("Conversation deleted")
                setResult(RESULT_DELETED)
                finish()
            }
        }
    }

    private fun confirmLeave() {
        val name = group?.name.orEmpty().ifBlank { "this group" }
        AlertDialog.Builder(this)
            .setTitle("Leave group?")
            .setMessage("You will no longer receive messages from \"$name\".")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Leave") { _, _ -> leaveGroup() }
            .show()
    }

    private fun leaveGroup() {
        val g = group
        if (g == null) {
            toast("Group not found")
            return
        }
        val remaining = g.uid.filter { it != me }
        val ref = FirebaseUtils.groupDoc(id)

        leaving = true
        val task = if (remaining.isEmpty()) {
            ref.delete()
        } else {
            val admins = g.admin.filter { it != me }
            val updates = HashMap<String, Any>()
            updates["uid"] = FieldValue.arrayRemove(me)
            updates["admin"] = if (admins.isEmpty()) listOf(remaining.first()) else FieldValue.arrayRemove(me)
            ref.update(updates)
        }

        task
            .addOnSuccessListener {
                LocalChatStore.get(this, me).deleteGroupMessages(id)
                ChatPrefs.forget(this, id)
                toast("You left the group")
                setResult(RESULT_DELETED)
                finish()
            }
            .addOnFailureListener {
                leaving = false
                toast("Failed to leave group")
            }
    }
}