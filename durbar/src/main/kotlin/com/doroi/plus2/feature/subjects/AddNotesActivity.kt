package com.doroi.plus2.feature.subjects

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.core.util.DocumentUtils
import com.doroi.plus2.data.model.Note
import com.doroi.plus2.data.model.NotePdf
import com.doroi.plus2.data.model.NotePhoto
import com.doroi.plus2.data.model.NoteYoutubeLink
import com.doroi.plus2.data.model.UnitModel
import com.doroi.plus2.data.model.User
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.SetOptions
import java.util.regex.Pattern

class AddNotesActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_UNIT_ID = "unitId"
        private const val EXTRA_SUBJECT_KEY = "subjectKey"
        private const val EXTRA_EDIT_NOTE_ID = "editNoteId"
        private const val MAX_PHOTOS = 6

        fun start(context: Context, unitId: String, subjectKey: String, editNoteId: String? = null) {
            val intent = Intent(context, AddNotesActivity::class.java)
            intent.putExtra(EXTRA_UNIT_ID, unitId)
            intent.putExtra(EXTRA_SUBJECT_KEY, subjectKey)
            if (editNoteId != null) {
                intent.putExtra(EXTRA_EDIT_NOTE_ID, editNoteId)
            }
            context.startActivity(intent)
        }
    }

    private data class PhotoItem(val uri: Uri? = null, val url: String? = null)

    private data class DocItem(val name: String, val uri: Uri? = null, val pdf: NotePdf? = null)

    private lateinit var ivBack: ImageView
    private lateinit var tvHeaderTitle: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var etTitle: EditText
    private lateinit var tvTitleError: TextView
    private lateinit var etDescription: EditText
    private lateinit var tvPhotoCount: TextView
    private lateinit var rvPhotos: RecyclerView
    private lateinit var btnAddPhotos: View
    private lateinit var llDocs: LinearLayout
    private lateinit var btnAddDoc: View
    private lateinit var llLinks: LinearLayout
    private lateinit var etYoutube: EditText
    private lateinit var tvLinkError: TextView
    private lateinit var btnSave: MaterialButton
    private lateinit var progress: ProgressBar
    private lateinit var photoAdapter: PhotoThumbAdapter

    private lateinit var unitId: String
    private lateinit var subjectKey: String
    private var editNoteId: String? = null
    private var existingNote: Note? = null
    private var isBusy = false

    private val photos = mutableListOf<PhotoItem>()
    private val docs = mutableListOf<DocItem>()
    private val existingLinks = mutableListOf<String>()

    private val pickPhotosLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        val remaining = MAX_PHOTOS - photos.size
        if (remaining <= 0) {
            toast("You can only add up to $MAX_PHOTOS photos")
            return@registerForActivityResult
        }
        if (uris.size > remaining) {
            toast("Only $remaining more photo(s) allowed")
        }
        uris.take(remaining).forEach { photos.add(PhotoItem(uri = it)) }
        renderPhotos()
    }

    private val pickDocLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            docs.add(DocItem(name = UploadHelper.getFileName(this, uri), uri = uri))
            renderDocs()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_notes)

        unitId = intent.getStringExtra(EXTRA_UNIT_ID) ?: ""
        subjectKey = intent.getStringExtra(EXTRA_SUBJECT_KEY) ?: ""
        editNoteId = intent.getStringExtra(EXTRA_EDIT_NOTE_ID)

        bindViews()

        photoAdapter = PhotoThumbAdapter()
        rvPhotos.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvPhotos.adapter = photoAdapter

        val editing = editNoteId != null
        tvHeaderTitle.text = if (editing) "Edit note" else "Add note"
        btnSave.text = if (editing) "Update note" else "Save note"

        setupListeners()
        renderPhotos()
        renderDocs()
        renderLinks()

        if (editing) loadExistingNote()
    }

    private fun bindViews() {
        ivBack = findViewById(R.id.ivAddNoteBack)
        tvHeaderTitle = findViewById(R.id.tvAddNoteTitle)
        scrollView = findViewById(R.id.scrollAddNote)
        etTitle = findViewById(R.id.etNoteTitle)
        tvTitleError = findViewById(R.id.tvNoteTitleError)
        etDescription = findViewById(R.id.etNoteDescription)
        tvPhotoCount = findViewById(R.id.tvNotePhotoCount)
        rvPhotos = findViewById(R.id.rvNotePhotos)
        btnAddPhotos = findViewById(R.id.btnNoteAddPhotos)
        llDocs = findViewById(R.id.llNoteDocs)
        btnAddDoc = findViewById(R.id.btnNoteAddDoc)
        llLinks = findViewById(R.id.llNoteLinks)
        etYoutube = findViewById(R.id.etNoteYoutube)
        tvLinkError = findViewById(R.id.tvNoteLinkError)
        btnSave = findViewById(R.id.btnNoteSave)
        progress = findViewById(R.id.progressAddNote)
    }

    private fun setupListeners() {
        ivBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }

        btnAddPhotos.setOnClickListener {
            if (isBusy) return@setOnClickListener
            if (photos.size >= MAX_PHOTOS) {
                toast("You can only add up to $MAX_PHOTOS photos")
            } else {
                pickPhotosLauncher.launch("image/*")
            }
        }

        btnAddDoc.setOnClickListener {
            if (!isBusy) launchDocumentPicker()
        }

        btnSave.setOnClickListener { attemptSave() }

        etTitle.doAfterTextChanged { tvTitleError.visibility = View.GONE }
        etYoutube.doAfterTextChanged { tvLinkError.visibility = View.GONE }
    }

    private fun launchDocumentPicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT)
        intent.type = "*/*"
        intent.putExtra(Intent.EXTRA_MIME_TYPES, DocumentUtils.PICKER_MIME_TYPES)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        pickDocLauncher.launch(Intent.createChooser(intent, "Select document"))
    }

    private fun renderPhotos() {
        photoAdapter.notifyDataSetChanged()
        rvPhotos.visibility = if (photos.isEmpty()) View.GONE else View.VISIBLE
        tvPhotoCount.text = "${photos.size}/$MAX_PHOTOS"
        btnAddPhotos.visibility = if (photos.size >= MAX_PHOTOS) View.GONE else View.VISIBLE
    }

    private fun renderDocs() {
        llDocs.removeAllViews()
        docs.forEachIndexed { index, doc ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_add_note_file, llDocs, false)
            fillFileRow(row, extensionBadge(doc.name), doc.name) {
                if (!isBusy && index < docs.size) {
                    docs.removeAt(index)
                    renderDocs()
                }
            }
            llDocs.addView(row)
        }
    }

    private fun renderLinks() {
        llLinks.removeAllViews()
        existingLinks.forEachIndexed { index, link ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_add_note_file, llLinks, false)
            fillFileRow(row, "YT", link) {
                if (!isBusy && index < existingLinks.size) {
                    existingLinks.removeAt(index)
                    renderLinks()
                }
            }
            llLinks.addView(row)
        }
    }

    private fun fillFileRow(row: View, badge: String, name: String, onRemove: () -> Unit) {
        val color = ContextCompat.getColor(this, R.color.satin_blue)
        val radius = 8 * resources.displayMetrics.density
        val tvBadge = row.findViewById<TextView>(R.id.tvFileBadge)
        tvBadge.text = badge
        tvBadge.background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }
        row.findViewById<TextView>(R.id.tvFileName).text = name
        row.findViewById<View>(R.id.ivFileRemove).setOnClickListener { onRemove() }
    }

    private fun extensionBadge(name: String): String {
        return name.substringAfterLast('.', "FILE").take(4).uppercase()
    }

    private fun loadExistingNote() {
        val noteId = editNoteId ?: return
        unitDoc().get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val stored = snapshot.toObject(UnitModel::class.java)?.notes?.get(noteId)
                    ?: return@addOnSuccessListener
                val note = stored.copy(id = stored.id.ifBlank { noteId })
                existingNote = note

                etTitle.setText(note.title)
                etDescription.setText(note.description)

                photos.clear()
                note.photos.forEach { photos.add(PhotoItem(url = it.url)) }
                renderPhotos()

                docs.clear()
                note.pdfs.forEach { docs.add(DocItem(name = it.name, pdf = it)) }
                renderDocs()

                existingLinks.clear()
                existingLinks.addAll(note.youtubeLinks.map { it.url })
                renderLinks()
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                toast("Failed to load note: ${error.message}")
            }
    }

    private fun unitDoc() = FirebaseUtils.unitDoc(subjectKey, unitId)

    private fun extractYoutubeVideoId(url: String): String? {
        val pattern = Pattern.compile(
            "(?:youtube\\.com/(?:[^/]+/.+/|(?:v|e(?:mbed)?)/|.*[?&]v=)|youtu\\.be/)([^\"&?/\\s]{11})"
        )
        val matcher = pattern.matcher(url)
        return if (matcher.find()) matcher.group(1) else null
    }

    private fun attemptSave() {
        if (isBusy) return

        val title = etTitle.text.toString().trim()
        if (title.isEmpty()) {
            tvTitleError.visibility = View.VISIBLE
            scrollView.post { scrollView.fullScroll(View.FOCUS_UP) }
            return
        }

        val typedLinks = etYoutube.text.toString()
            .split(Regex("[\\s,]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (typedLinks.any { extractYoutubeVideoId(it) == null }) {
            tvLinkError.visibility = View.VISIBLE
            return
        }

        val links = (existingLinks + typedLinks).distinct()
        val description = etDescription.text.toString().trim()

        setLoading(true)
        uploadPhotos(photos.toList(), 0, mutableListOf()) { photoUrls ->
            uploadDocs(docs.toList(), 0, mutableListOf()) { pdfs ->
                finalizeSave(title, description, photoUrls, pdfs, links)
            }
        }
    }

    private fun uploadPhotos(
        items: List<PhotoItem>,
        index: Int,
        uploaded: MutableList<String>,
        onDone: (List<String>) -> Unit
    ) {
        if (index >= items.size) {
            onDone(uploaded)
            return
        }

        val item = items[index]
        val existingUrl = item.url
        if (existingUrl != null) {
            uploaded.add(existingUrl)
            uploadPhotos(items, index + 1, uploaded, onDone)
            return
        }

        val uri = item.uri
        if (uri == null) {
            uploadPhotos(items, index + 1, uploaded, onDone)
            return
        }

        UploadHelper.uploadImage(this, uri, object : UploadHelper.UploadCallback {
            override fun onSuccess(imageUrl: String) {
                runOnUiThread {
                    uploaded.add(imageUrl)
                    uploadPhotos(items, index + 1, uploaded, onDone)
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    setLoading(false)
                    toast("Photo upload failed: $error", true)
                }
            }
        })
    }

    private fun uploadDocs(
        items: List<DocItem>,
        index: Int,
        uploaded: MutableList<NotePdf>,
        onDone: (List<NotePdf>) -> Unit
    ) {
        if (index >= items.size) {
            onDone(uploaded)
            return
        }

        val item = items[index]
        val existingPdf = item.pdf
        if (existingPdf != null) {
            uploaded.add(existingPdf)
            uploadDocs(items, index + 1, uploaded, onDone)
            return
        }

        val uri = item.uri
        if (uri == null) {
            uploadDocs(items, index + 1, uploaded, onDone)
            return
        }

        val fileSize = UploadHelper.getFileSize(this, uri)
        UploadHelper.uploadDocument(this, uri, item.name, object : UploadHelper.UploadCallback {
            override fun onSuccess(fileUrl: String) {
                runOnUiThread {
                    uploaded.add(NotePdf(url = fileUrl, name = item.name, sizeBytes = fileSize))
                    uploadDocs(items, index + 1, uploaded, onDone)
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread {
                    setLoading(false)
                    toast("File upload failed: $error", true)
                }
            }
        })
    }

    private fun finalizeSave(
        title: String,
        description: String,
        photoUrls: List<String>,
        pdfs: List<NotePdf>,
        links: List<String>
    ) {
        val uid = FirebaseUtils.currentUserId()
        if (uid == null) {
            setLoading(false)
            toast("You must be signed in")
            return
        }

        val photoList = photoUrls.map { NotePhoto(url = it) }
        val youtubeList = links.mapIndexedNotNull { index, link ->
            val videoId = extractYoutubeVideoId(link) ?: return@mapIndexedNotNull null
            NoteYoutubeLink(url = link, videoId = videoId, videoNumber = index + 1)
        }

        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                val user = snapshot.toObject(User::class.java)
                val role = UnitModel.resolveCreatorRole(user, null)
                persistNote(title, description, photoList, pdfs, youtubeList, role)
            }
            .addOnFailureListener {
                val role = UnitModel.resolveCreatorRole(null, null)
                persistNote(title, description, photoList, pdfs, youtubeList, role)
            }
    }

    private fun persistNote(
        title: String,
        description: String,
        photoList: List<NotePhoto>,
        pdfs: List<NotePdf>,
        youtubeList: List<NoteYoutubeLink>,
        creatorRole: String
    ) {
        val noteId = editNoteId ?: FirebaseUtils.newId()
        val isNewNote = editNoteId == null
        val note = Note(
            id = noteId,
            title = title,
            description = description,
            pdfs = pdfs,
            photos = photoList,
            youtubeLinks = youtubeList,
            createdBy = if (editNoteId != null) (existingNote?.createdBy ?: creatorRole) else creatorRole,
            createdAt = existingNote?.createdAt ?: System.currentTimeMillis()
        )

        val save = if (isNewNote) {
            unitDoc().set(mapOf("notes" to mapOf(noteId to note)), SetOptions.merge())
        } else {
            unitDoc().update(FieldPath.of("notes", noteId), note)
        }

        save
            .addOnSuccessListener {
                if (isNewNote) {
                    NotifyClient.notifyNote(subjectKey, unitId, noteId)
                }
                setLoading(false)
                toast(if (isNewNote) "Note added" else "Note updated")
                finish()
            }
            .addOnFailureListener {
                setLoading(false)
                toast("Failed to save note: ${it.message}")
            }
    }

    private fun setLoading(loading: Boolean) {
        isBusy = loading
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        btnSave.isEnabled = !loading
        ivBack.isEnabled = !loading
        etTitle.isEnabled = !loading
        etDescription.isEnabled = !loading
        etYoutube.isEnabled = !loading
        btnAddPhotos.isEnabled = !loading
        btnAddDoc.isEnabled = !loading
    }

    private fun toast(message: String, long: Boolean = false) {
        Toast.makeText(this, message, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    private inner class PhotoThumbAdapter : RecyclerView.Adapter<PhotoThumbAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val image: ImageView = view.findViewById(R.id.ivThumb)
            val remove: View = view.findViewById(R.id.btnThumbRemove)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_post_photo_thumb, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = photos[position]
            val uri = item.uri
            if (uri != null) {
                Glide.with(holder.image).load(uri).centerCrop().into(holder.image)
            } else {
                Glide.with(holder.image).load(item.url).centerCrop().into(holder.image)
            }

            holder.remove.setOnClickListener {
                if (isBusy) return@setOnClickListener
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos < photos.size) {
                    photos.removeAt(pos)
                    renderPhotos()
                }
            }
        }

        override fun getItemCount(): Int = photos.size
    }
}