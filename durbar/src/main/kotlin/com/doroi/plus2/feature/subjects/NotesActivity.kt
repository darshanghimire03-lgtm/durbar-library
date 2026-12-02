package com.doroi.plus2.feature.subjects

import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Note
import com.doroi.plus2.data.model.UnitModel
import com.doroi.plus2.data.model.User
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import kotlin.math.abs

class NotesActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvComingSoon: TextView
    private lateinit var btnAddNote: FrameLayout
    private lateinit var tabAll: TextView
    private lateinit var tabAssets: TextView
    private lateinit var tabVideos: TextView

    private lateinit var unitId: String
    private lateinit var unitName: String
    private lateinit var subjectName: String
    private lateinit var subjectKey: String

    private val allNotes = mutableListOf<Note>()
    private val notes = mutableListOf<Note>()
    private lateinit var adapter: NoteAdapter

    private var canManageNotes = false
    private var currentTab = NoteAdapter.MODE_ALL

    private val swipeDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                val minDistance = 90 * resources.displayMetrics.density
                if (abs(dx) > minDistance && abs(dx) > abs(dy) * 1.5f && abs(velocityX) > 500f) {
                    if (dx < 0) selectTab(currentTab + 1) else selectTab(currentTab - 1)
                    return true
                }
                return false
            }
        })
    }

    companion object {
        private const val EXTRA_UNIT_ID = "unitId"
        private const val EXTRA_UNIT_NAME = "unitName"
        private const val EXTRA_SUBJECT_NAME = "subjectName"
        private const val EXTRA_SUBJECT_KEY = "subjectKey"

        fun open(
            context: android.content.Context,
            unitId: String,
            unitName: String,
            subjectName: String,
            subjectKey: String
        ) {
            val intent = android.content.Intent(context, NotesActivity::class.java)
            intent.putExtra(EXTRA_UNIT_ID, unitId)
            intent.putExtra(EXTRA_UNIT_NAME, unitName)
            intent.putExtra(EXTRA_SUBJECT_NAME, subjectName)
            intent.putExtra(EXTRA_SUBJECT_KEY, subjectKey)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notes)

        unitId = intent.getStringExtra(EXTRA_UNIT_ID) ?: ""
        unitName = intent.getStringExtra(EXTRA_UNIT_NAME) ?: "Unit"
        subjectName = intent.getStringExtra(EXTRA_SUBJECT_NAME) ?: ""
        subjectKey = intent.getStringExtra(EXTRA_SUBJECT_KEY)
            ?: FirebaseUtils.sanitizeKey(subjectName.lowercase().replace(" ", "_"))

        findViewById<TextView>(R.id.tvNotesUnitName).text = unitName
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        recyclerView = findViewById(R.id.rvNotes)
        tvComingSoon = findViewById(R.id.tvComingSoon)
        btnAddNote = findViewById(R.id.btnAddNote)
        tabAll = findViewById(R.id.tabAll)
        tabAssets = findViewById(R.id.tabAssets)
        tabVideos = findViewById(R.id.tabVideos)

        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = NoteAdapter(notes, unitId, subjectKey) { note ->
            if (canManageNotes) {
                showLongPressDialog(note)
            }
        }
        recyclerView.adapter = adapter

        tabAll.setOnClickListener { selectTab(NoteAdapter.MODE_ALL) }
        tabAssets.setOnClickListener { selectTab(NoteAdapter.MODE_ASSETS) }
        tabVideos.setOnClickListener { selectTab(NoteAdapter.MODE_VIDEOS) }

        btnAddNote.setOnClickListener {
            AddNotesActivity.start(this, unitId, subjectKey)
        }

        updateTabUi()
        checkAddNotePermission()
        loadNotes()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        swipeDetector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        checkAddNotePermission()
        loadNotes()
    }

    private fun selectTab(tab: Int) {
        if (tab < NoteAdapter.MODE_ALL || tab > NoteAdapter.MODE_VIDEOS) return
        if (tab == currentTab) return
        currentTab = tab
        applyFilter()
    }

    private fun updateTabUi() {
        val tabs = listOf(tabAll, tabAssets, tabVideos)
        tabs.forEachIndexed { index, tv ->
            if (index == currentTab) {
                tv.setBackgroundResource(R.drawable.bg_notes_tab_selected)
                tv.setTextColor(0xFFFFFFFF.toInt())
            } else {
                tv.background = null
                tv.setTextColor(0xFF5B6784.toInt())
            }
        }
    }

    private fun applyFilter() {
        notes.clear()
        notes.addAll(
            allNotes.filter {
                when (currentTab) {
                    NoteAdapter.MODE_ASSETS -> it.pdfs.isNotEmpty() || it.photos.isNotEmpty()
                    NoteAdapter.MODE_VIDEOS -> it.youtubeLinks.isNotEmpty()
                    else -> true
                }
            }
        )
        adapter.mode = currentTab
        adapter.notifyDataSetChanged()
        recyclerView.scrollToPosition(0)
        updateTabUi()
        updateEmptyState()
    }

    private fun checkAddNotePermission() {
        val uid = FirebaseUtils.currentUserId() ?: run {
            btnAddNote.visibility = View.GONE
            canManageNotes = false
            return
        }
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java)
                val allowed = UnitModel.canManageSubject(user, null, subjectName)
                canManageNotes = allowed
                btnAddNote.visibility = if (allowed) View.VISIBLE else View.GONE
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                val allowed = UnitModel.canManageSubject(null, null, subjectName)
                canManageNotes = allowed
                btnAddNote.visibility = if (allowed) View.VISIBLE else View.GONE
            }
    }

    private fun unitDoc() = FirebaseUtils.unitDoc(subjectKey, unitId)

    private fun loadNotes() {
        unitDoc().get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val unit = snapshot.toObject(UnitModel::class.java)
                allNotes.clear()
                unit?.notes?.forEach { (key, note) ->
                    allNotes.add(note.copy(id = note.id.ifBlank { key }))
                }
                allNotes.sortBy { it.createdAt }
                applyFilter()
            }
            .addOnFailureListener {
                if (isFinishing || isDestroyed) return@addOnFailureListener
                updateEmptyState()
            }
    }

    private fun updateEmptyState() {
        if (notes.isEmpty()) {
            recyclerView.visibility = View.GONE
            tvComingSoon.visibility = View.VISIBLE
            tvComingSoon.text = when (currentTab) {
                NoteAdapter.MODE_ASSETS -> "No assets yet"
                NoteAdapter.MODE_VIDEOS -> "No videos yet"
                else -> "No notes yet"
            }
        } else {
            recyclerView.visibility = View.VISIBLE
            tvComingSoon.visibility = View.GONE
        }
    }

    private fun showLongPressDialog(note: Note) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_long_press, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Note Options"
        dialogView.findViewById<TextView>(R.id.btnRename).text = "Edit"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnRename).setOnClickListener {
            dialog.dismiss()
            AddNotesActivity.start(this, unitId, subjectKey, note.id)
        }

        dialogView.findViewById<View>(R.id.btnDelete).setOnClickListener {
            dialog.dismiss()
            showDeleteNoteDialog(note)
        }

        dialog.show()
    }

    private fun showDeleteNoteDialog(note: Note) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_delete, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Delete Note"
        dialogView.findViewById<TextView>(R.id.tvDeleteMessage).text =
            "Are you sure you want to delete this note?"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnDeleteConfirm).setOnClickListener {
            deleteNote(note)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun deleteNote(note: Note) {
        unitDoc().update(FieldPath.of("notes", note.id), FieldValue.delete())
            .addOnSuccessListener {
                Toast.makeText(this, "Note deleted", Toast.LENGTH_SHORT).show()
                loadNotes()
            }
            .addOnFailureListener {
                Toast.makeText(this, "Failed to delete: ${it.message}", Toast.LENGTH_SHORT).show()
            }
    }
}