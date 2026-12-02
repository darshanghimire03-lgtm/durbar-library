package com.doroi.plus2.feature.subjects

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.UnitModel
import com.doroi.plus2.data.model.User
import com.google.firebase.firestore.CollectionReference

class UnitActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvComingSoon: TextView
    private lateinit var tvUnitSubjectName: TextView
    private lateinit var btnUnitMenu: View

    private lateinit var subjectName: String
    private var subjectKeyFromLink: String? = null
    private val units = mutableListOf<UnitModel>()
    private lateinit var adapter: UnitAdapter
    private var canManageUnits = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_unit)

        handleIncomingIntent(intent)

        tvUnitSubjectName = findViewById(R.id.tvUnitSubjectName)
        tvUnitSubjectName.text = subjectName

        recyclerView = findViewById(R.id.rvUnits)
        tvComingSoon = findViewById(R.id.tvComingSoon)
        btnUnitMenu = findViewById(R.id.btnUnitMenu)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = UnitAdapter(units,
            onClick = { unit -> openNotes(unit) },
            onLongPress = { unit -> showUnitLongPressMenu(unit) }
        )
        recyclerView.adapter = adapter

        btnUnitMenu.setOnClickListener { showUnitMenu() }

        Log.d("UnitActivity", "auth uid = ${FirebaseUtils.currentUserId()}, subjectName = $subjectName, subjectKey = ${subjectKey()}")

        checkManagePermission()
        loadUnits()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        if (::tvUnitSubjectName.isInitialized) {
            tvUnitSubjectName.text = subjectName
        }
        loadUnits()
    }

    private fun handleIncomingIntent(incoming: Intent) {
        val data = incoming.data
        if (data != null) {
            subjectName = data.getQueryParameter("subjectName")?.let {
                java.net.URLDecoder.decode(it, "UTF-8")
            } ?: "Subject"
            subjectKeyFromLink = data.getQueryParameter("subjectKey")
        } else {
            subjectName = incoming.getStringExtra("subjectName") ?: "Subject"
            subjectKeyFromLink = incoming.getStringExtra("subjectKey")
        }
    }

    private fun subjectKey(): String =
        subjectKeyFromLink ?: FirebaseUtils.sanitizeKey(subjectName)

    private fun checkManagePermission() {
        val uid = FirebaseUtils.currentUserId() ?: return
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                val user = snapshot.toObject(User::class.java)
                canManageUnits = UnitModel.canManageSubject(user, null, subjectName)
            }
            .addOnFailureListener { error ->
                Log.e("UnitActivity", "checkManagePermission failed: ${error.message}")
            }
    }

    private fun unitsCol(): CollectionReference = FirebaseUtils.unitsCol(subjectKey())

    private fun loadUnits() {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            Log.w("UnitActivity", "loadUnits called with no signed-in user")
            Toast.makeText(this, "You're not signed in, so units can't load.", Toast.LENGTH_SHORT).show()
            updateEmptyState()
            return
        }

        unitsCol().get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                units.clear()
                for (doc in snapshot.documents) {
                    doc.toObject(UnitModel::class.java)?.let {
                        units.add(it.copy(id = it.id.ifBlank { doc.id }))
                    }
                }
                Log.d("UnitActivity", "loadUnits success at units/${subjectKey()}, count = ${units.size}")
                adapter.notifyDataSetChanged()
                updateEmptyState()
            }
            .addOnFailureListener { error ->
                Log.e("UnitActivity", "loadUnits failed at units/${subjectKey()}: ${error.message}")
                if (isFinishing || isDestroyed) return@addOnFailureListener
                Toast.makeText(
                    this@UnitActivity,
                    "Couldn't load units: ${error.message.orEmpty()}",
                    Toast.LENGTH_LONG
                ).show()
                updateEmptyState()
            }
    }

    private fun showUnitMenu() {
        val popup = PopupMenu(this, btnUnitMenu)
        popup.menuInflater.inflate(R.menu.menu_unit, popup.menu)
        popup.menu.findItem(R.id.action_create_unit)?.isVisible = canManageUnits

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_manage_unit -> {
                    showManagementDialog()
                    true
                }
                R.id.action_create_unit -> {
                    showCreateUnitDialog()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showManagementDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_management_team, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "$subjectName Management"

        val rvProfessors = dialogView.findViewById<RecyclerView>(R.id.rvProfessors)
        val rvModerators = dialogView.findViewById<RecyclerView>(R.id.rvModerators)
        val tvNoProfessors = dialogView.findViewById<TextView>(R.id.tvNoProfessors)
        val tvNoModerator = dialogView.findViewById<TextView>(R.id.tvNoModerator)

        rvProfessors.layoutManager = LinearLayoutManager(this)
        rvModerators.layoutManager = LinearLayoutManager(this)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCloseManagement).setOnClickListener { dialog.dismiss() }

        FirebaseUtils.usersCol().get()
            .addOnSuccessListener { snapshot ->
                val professors = mutableListOf<User>()
                val moderators = mutableListOf<User>()

                for (doc in snapshot.documents) {
                    val user = doc.toObject(User::class.java) ?: continue
                    val role = user.role.trim().lowercase()
                    val matchesSubject = user.assignedSubject.trim().equals(subjectName.trim(), ignoreCase = true)
                    when {
                        role == "professor" && matchesSubject -> professors.add(user)
                        (role == "moderator" || role == "subject_moderator") && matchesSubject -> {
                            moderators.add(user)
                        }
                    }
                }

                rvProfessors.adapter = ManagementMemberAdapter(professors)
                rvModerators.adapter = ManagementMemberAdapter(moderators)

                rvProfessors.visibility = if (professors.isEmpty()) View.GONE else View.VISIBLE
                tvNoProfessors.visibility = if (professors.isEmpty()) View.VISIBLE else View.GONE

                rvModerators.visibility = if (moderators.isEmpty()) View.GONE else View.VISIBLE
                tvNoModerator.visibility = if (moderators.isEmpty()) View.VISIBLE else View.GONE
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                Toast.makeText(this@UnitActivity, "Failed to load management team: ${error.message.orEmpty()}", Toast.LENGTH_SHORT).show()
            }

        dialog.show()
    }

    private fun updateEmptyState() {
        if (units.isEmpty()) {
            recyclerView.visibility = View.GONE
            tvComingSoon.visibility = View.VISIBLE
        } else {
            recyclerView.visibility = View.VISIBLE
            tvComingSoon.visibility = View.GONE
        }
    }

    private fun showCreateUnitDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_create_unit, null)
        val etUnitName = dialogView.findViewById<EditText>(R.id.etUnitName)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnCreate).setOnClickListener {
            val name = etUnitName.text.toString().trim()
            if (name.isEmpty()) {
                etUnitName.error = "Enter a unit name"
                return@setOnClickListener
            }
            createUnit(name)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun createUnit(name: String) {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            Toast.makeText(this, "You must be signed in", Toast.LENGTH_SHORT).show()
            return
        }

        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                val user = snapshot.toObject(User::class.java)
                val role = UnitModel.resolveCreatorRole(user, null)
                persistUnit(name, role)
            }
            .addOnFailureListener {
                val role = UnitModel.resolveCreatorRole(null, null)
                persistUnit(name, role)
            }
    }

    private fun persistUnit(name: String, role: String) {
        val id = FirebaseUtils.newId()
        val unit = UnitModel(id = id, name = name, createdByRole = role)
        unitsCol().document(id).set(unit)
            .addOnSuccessListener {
                Toast.makeText(this, "Unit created", Toast.LENGTH_SHORT).show()
                loadUnits()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to create unit: ${it.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun showUnitLongPressMenu(unit: UnitModel) {
        if (!canManageUnits) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_long_press, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Unit Options"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnRename).setOnClickListener {
            dialog.dismiss()
            showRenameUnitDialog(unit)
        }

        dialogView.findViewById<View>(R.id.btnDelete).setOnClickListener {
            dialog.dismiss()
            showDeleteUnitDialog(unit)
        }

        dialog.show()
    }

    private fun showRenameUnitDialog(unit: UnitModel) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_rename, null)
        val etNewName = dialogView.findViewById<EditText>(R.id.etRenameUnit)
        etNewName.setText(unit.name)
        etNewName.setSelection(etNewName.text.length)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnRenameConfirm).setOnClickListener {
            val newName = etNewName.text.toString().trim()
            if (newName.isEmpty()) {
                etNewName.error = "Enter a name"
                return@setOnClickListener
            }
            FirebaseUtils.unitDoc(subjectKey(), unit.id).update("name", newName)
                .addOnSuccessListener {
                    Toast.makeText(this, "Unit renamed", Toast.LENGTH_SHORT).show()
                    loadUnits()
                }
                .addOnFailureListener {
                    Toast.makeText(this, "Failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showDeleteUnitDialog(unit: UnitModel) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_delete, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Delete Unit"
        dialogView.findViewById<TextView>(R.id.tvDeleteMessage).text =
            "Are you sure you want to delete this unit and all its notes?"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnDeleteConfirm).setOnClickListener {
            FirebaseUtils.unitDoc(subjectKey(), unit.id).delete()
                .addOnSuccessListener {
                    Toast.makeText(this, "Unit deleted", Toast.LENGTH_SHORT).show()
                    loadUnits()
                }
                .addOnFailureListener {
                    Toast.makeText(this, "Failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun openNotes(unit: UnitModel) {
        NotesActivity.open(this, unit.id, unit.name, subjectName, subjectKey())
    }
}

class UnitAdapter(
    private val units: List<UnitModel>,
    private val onClick: (UnitModel) -> Unit,
    private val onLongPress: ((UnitModel) -> Unit)? = null
) : RecyclerView.Adapter<UnitAdapter.UnitViewHolder>() {

    class UnitViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvUnitName: TextView = view.findViewById(R.id.tvSubjectName)
        val tvUnitSubtitle: TextView = view.findViewById(R.id.tvSubjectSubtitle)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UnitViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_subject_card, parent, false)
        return UnitViewHolder(view)
    }

    override fun onBindViewHolder(holder: UnitViewHolder, position: Int) {
        val unit = units[position]
        holder.tvUnitName.text = unit.name
        val noteCount = unit.notes.size
        holder.tvUnitSubtitle.visibility = View.VISIBLE
        holder.tvUnitSubtitle.text = if (noteCount == 1) "1 note" else "$noteCount notes"

        holder.itemView.setOnClickListener { onClick(unit) }
        holder.itemView.setOnLongClickListener {
            onLongPress?.invoke(unit)
            onLongPress != null
        }
    }

    override fun getItemCount(): Int = units.size
}

class ManagementMemberAdapter(
    private val members: List<User>
) : RecyclerView.Adapter<ManagementMemberAdapter.MemberViewHolder>() {

    class MemberViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPhoto: ImageView = view.findViewById(R.id.ivMemberPhoto)
        val tvName: TextView = view.findViewById(R.id.tvMemberName)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemberViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_management_member, parent, false)
        return MemberViewHolder(view)
    }

    override fun onBindViewHolder(holder: MemberViewHolder, position: Int) {
        val user = members[position]
        holder.tvName.text = user.fullName.ifBlank { user.email.ifBlank { "Unnamed" } }

        if (user.profileImageUrl.isNotBlank()) {
            Glide.with(holder.itemView.context)
                .load(user.profileImageUrl)
                .placeholder(R.drawable.ic_default_profile)
                .into(holder.ivPhoto)
        } else {
            holder.ivPhoto.setImageResource(R.drawable.ic_default_profile)
        }
    }

    override fun getItemCount(): Int = members.size
}