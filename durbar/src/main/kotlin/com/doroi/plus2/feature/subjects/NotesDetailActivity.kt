package com.doroi.plus2.feature.subjects

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.DocumentUtils
import com.doroi.plus2.core.util.FileSizeUtils
import com.doroi.plus2.core.util.YoutubeUtils
import com.doroi.plus2.data.model.Note
import com.doroi.plus2.data.model.NotePhoto
import com.doroi.plus2.data.model.UnitModel
import com.doroi.plus2.feature.viewer.PdfActivity
import com.doroi.plus2.feature.viewer.PhotoActivity

class NotesDetailActivity : AppCompatActivity() {

    private lateinit var progressBar: ProgressBar
    private lateinit var scrollContent: View
    private lateinit var tvTitle: TextView
    private lateinit var tvDescription: TextView
    private lateinit var containerPhotos: LinearLayout
    private lateinit var containerPdfs: LinearLayout
    private lateinit var containerYoutubeLinks: LinearLayout

    private lateinit var unitId: String
    private lateinit var subjectKey: String
    private lateinit var noteId: String
    private var notePosition: Int = 0

    companion object {
        private const val EXTRA_UNIT_ID = "unitId"
        private const val EXTRA_SUBJECT_KEY = "subjectKey"
        private const val EXTRA_NOTE_ID = "noteId"
        private const val EXTRA_NOTE_POSITION = "notePosition"

        fun open(
            context: Context,
            unitId: String,
            subjectKey: String,
            noteId: String,
            notePosition: Int
        ) {
            val intent = Intent(context, NotesDetailActivity::class.java)
            intent.putExtra(EXTRA_UNIT_ID, unitId)
            intent.putExtra(EXTRA_SUBJECT_KEY, subjectKey)
            intent.putExtra(EXTRA_NOTE_ID, noteId)
            intent.putExtra(EXTRA_NOTE_POSITION, notePosition)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notes_detail)

        unitId = intent.getStringExtra(EXTRA_UNIT_ID) ?: ""
        subjectKey = intent.getStringExtra(EXTRA_SUBJECT_KEY) ?: ""
        noteId = intent.getStringExtra(EXTRA_NOTE_ID) ?: ""
        notePosition = intent.getIntExtra(EXTRA_NOTE_POSITION, 0)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        progressBar = findViewById(R.id.progressBarDetail)
        scrollContent = findViewById(R.id.scrollDetailContent)
        tvTitle = findViewById(R.id.tvDetailTitle)
        tvDescription = findViewById(R.id.tvDetailDescription)
        containerPhotos = findViewById(R.id.containerDetailPhotos)
        containerPdfs = findViewById(R.id.containerDetailPdfs)
        containerYoutubeLinks = findViewById(R.id.containerDetailYoutubeLinks)

        loadNote()
    }

    private fun loadNote() {
        progressBar.visibility = View.VISIBLE
        scrollContent.visibility = View.GONE

        FirebaseUtils.unitDoc(subjectKey, unitId).get()
            .addOnSuccessListener { snapshot ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val note = snapshot.toObject(UnitModel::class.java)?.notes?.get(noteId)
                progressBar.visibility = View.GONE
                scrollContent.visibility = View.VISIBLE
                if (note != null) {
                    bindNote(note.copy(id = note.id.ifBlank { noteId }))
                } else {
                    Toast.makeText(this, "Note not found", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            .addOnFailureListener { error ->
                if (isFinishing || isDestroyed) return@addOnFailureListener
                progressBar.visibility = View.GONE
                scrollContent.visibility = View.VISIBLE
                Toast.makeText(this, "Failed to load note: ${error.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun bindNote(note: Note) {
        tvTitle.text = "${notePosition + 1}. ${note.title}"

        if (note.description.isBlank()) {
            tvDescription.visibility = View.GONE
        } else {
            tvDescription.visibility = View.VISIBLE
            tvDescription.maxLines = Int.MAX_VALUE
            tvDescription.ellipsize = null
            tvDescription.text = note.description
        }

        bindYoutubeLinks(note)
        bindPhotoGrid(note.photos)
        bindPdfs(note)
    }

    private fun bindYoutubeLinks(note: Note) {
        containerYoutubeLinks.removeAllViews()

        if (note.youtubeLinks.isEmpty()) {
            containerYoutubeLinks.visibility = View.GONE
            return
        }
        containerYoutubeLinks.visibility = View.VISIBLE

        note.youtubeLinks.forEach { yt ->
            val thumbView = LayoutInflater.from(this)
                .inflate(R.layout.item_youtube_thumbnail, containerYoutubeLinks, false)
            val ivThumb = thumbView.findViewById<ImageView>(R.id.ivYoutubeThumb)
            val tvBadge = thumbView.findViewById<TextView>(R.id.tvVideoBadge)

            tvBadge.text = if (yt.videoNumber > 0) "VIDEO ${yt.videoNumber}" else "VIDEO"

            val videoId = yt.videoId.ifBlank { YoutubeUtils.extractVideoId(yt.url).orEmpty() }
            val cornerRadiusPx = dp(18)
            if (videoId.isNotBlank()) {
                Glide.with(this)
                    .load(YoutubeUtils.thumbnailUrl(videoId))
                    .transform(CenterCrop(), RoundedCorners(cornerRadiusPx))
                    .placeholder(R.drawable.youtube_thumb_placeholder_bg)
                    .error(R.drawable.youtube_thumb_placeholder_bg)
                    .into(ivThumb)
            }

            thumbView.setOnClickListener {
                if (videoId.isNotBlank()) {
                    YoutubeUtils.openInYoutube(this, videoId)
                } else {
                    openUrl(yt.url)
                }
            }
            containerYoutubeLinks.addView(thumbView)
        }
    }

    private fun bindPdfs(note: Note) {
        containerPdfs.removeAllViews()

        if (note.pdfs.isEmpty()) {
            containerPdfs.visibility = View.GONE
            return
        }
        containerPdfs.visibility = View.VISIBLE

        note.pdfs.forEach { pdf ->
            val row = LayoutInflater.from(this)
                .inflate(R.layout.item_note_pdf_row, containerPdfs, false)
            val tvName = row.findViewById<TextView>(R.id.tvPdfName)
            val tvMeta = row.findViewById<TextView>(R.id.tvPdfMeta)
            val clickableRow = row.findViewById<View>(R.id.pdfRowClickable)

            val rawName = pdf.name.ifBlank { "document" }
            val cleanTitle = DocumentUtils.cleanTitle(rawName)
            val typeLabel = DocumentUtils.labelFor(rawName)
            tvName.text = cleanTitle

            val sizeText = if (pdf.sizeBytes > 0) FileSizeUtils.format(pdf.sizeBytes) else null
            tvMeta.text = if (sizeText != null) "$sizeText  •  $typeLabel" else typeLabel

            clickableRow.setOnClickListener {
                openPdf(pdf.url, cleanTitle, rawName)
            }

            containerPdfs.addView(row)
        }
    }

    private fun bindPhotoGrid(photos: List<NotePhoto>) {
        containerPhotos.removeAllViews()

        if (photos.isEmpty()) {
            containerPhotos.visibility = View.GONE
            return
        }
        containerPhotos.visibility = View.VISIBLE
        containerPhotos.orientation = LinearLayout.VERTICAL

        val spacing = dp(4)
        val cornerRadius = dp(10)

        when (photos.size) {
            1 -> {
                containerPhotos.addView(
                    makeSquareTile(photos[0].url, cornerRadius) { openPhoto(photos, 0) },
                    matchWidthWrap()
                )
            }
            2 -> {
                val row = makeRow()
                row.addView(makeSquareTile(photos[0].url, cornerRadius) { openPhoto(photos, 0) }, rowChild(spacing / 2, 0))
                row.addView(makeSquareTile(photos[1].url, cornerRadius) { openPhoto(photos, 1) }, rowChild(0, spacing / 2))
                containerPhotos.addView(row, matchWidthWrap())
            }
            3 -> {
                val row = makeRow()
                row.addView(makeSquareTile(photos[0].url, cornerRadius) { openPhoto(photos, 0) }, rowChild(spacing / 2, 0))

                val rightCol = LinearLayout(this)
                rightCol.orientation = LinearLayout.VERTICAL
                val rightLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                rightLp.marginStart = spacing / 2
                rightCol.addView(makeSquareTile(photos[1].url, cornerRadius) { openPhoto(photos, 1) }, colChild(0, spacing / 2))
                rightCol.addView(makeSquareTile(photos[2].url, cornerRadius) { openPhoto(photos, 2) }, colChild(spacing / 2, 0))
                row.addView(rightCol, rightLp)

                containerPhotos.addView(row, matchWidthWrap())
            }
            else -> {
                val extraCount = photos.size - 4
                val row1 = makeRow()
                row1.addView(makeSquareTile(photos[0].url, cornerRadius) { openPhoto(photos, 0) }, rowChild(spacing / 2, 0))
                row1.addView(makeSquareTile(photos[1].url, cornerRadius) { openPhoto(photos, 1) }, rowChild(0, spacing / 2))
                containerPhotos.addView(row1, matchWidthWrapMarginBottom(spacing))

                val row2 = makeRow()
                row2.addView(makeSquareTile(photos[2].url, cornerRadius) { openPhoto(photos, 2) }, rowChild(spacing / 2, 0))

                val lastTile = if (extraCount > 0) {
                    makeSquareTileWithOverlay(photos[3].url, extraCount, cornerRadius) { openPhoto(photos, 3) }
                } else {
                    makeSquareTile(photos[3].url, cornerRadius) { openPhoto(photos, 3) }
                }
                row2.addView(lastTile, rowChild(0, spacing / 2))
                containerPhotos.addView(row2, matchWidthWrap())
            }
        }
    }

    private fun openPhoto(photos: List<NotePhoto>, index: Int) {
        PhotoActivity.start(
            this,
            photos.map { it.url },
            index,
            PhotoActivity.SOURCE_NOTES
        )
    }

    private fun openPdf(url: String, title: String, rawName: String) {
        if (url.isBlank()) {
            Toast.makeText(this, "File link is not available", Toast.LENGTH_SHORT).show()
            return
        }

        val isPdf = rawName.endsWith(".pdf", ignoreCase = true) ||
            Uri.parse(url).lastPathSegment?.endsWith(".pdf", ignoreCase = true) == true

        if (isPdf) {
            val intent = Intent(this, PdfActivity::class.java)
            intent.putExtra(PdfActivity.EXTRA_PDF_URL, url)
            intent.putExtra(PdfActivity.EXTRA_PDF_TITLE, title)
            startActivity(intent)
        } else {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(this, "No app found to open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openUrl(url: String) {
        if (url.isBlank()) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun makeRow(): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        return row
    }

    private fun matchWidthWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun matchWidthWrapMarginBottom(bottom: Int): LinearLayout.LayoutParams {
        val lp = matchWidthWrap()
        lp.bottomMargin = bottom
        return lp
    }

    private fun rowChild(marginEnd: Int, marginStart: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginEnd = marginEnd
        lp.marginStart = marginStart
        return lp
    }

    private fun colChild(marginBottom: Int, marginTop: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        lp.bottomMargin = marginBottom
        lp.topMargin = marginTop
        return lp
    }

    private fun makeSquareTile(url: String, cornerRadius: Int, onClick: (() -> Unit)? = null): View {
        val frame = FrameLayout(this)
        val imageView = ImageView(this)
        imageView.scaleType = ImageView.ScaleType.CENTER_CROP
        imageView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        Glide.with(this)
            .load(url)
            .transform(CenterCrop(), RoundedCorners(cornerRadius))
            .into(imageView)
        frame.addView(imageView)
        frame.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                val width = frame.width
                if (width > 0) {
                    val lp = frame.layoutParams
                    lp.height = width
                    frame.layoutParams = lp
                    frame.viewTreeObserver.removeOnGlobalLayoutListener(this)
                }
            }
        })
        if (onClick != null) {
            frame.isClickable = true
            frame.isFocusable = true
            val typedValue = android.util.TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, typedValue, true)
            if (typedValue.resourceId != 0) {
                frame.foreground = androidx.core.content.ContextCompat.getDrawable(this, typedValue.resourceId)
            }
            frame.setOnClickListener { onClick() }
        }
        return frame
    }

    private fun makeSquareTileWithOverlay(url: String, extraCount: Int, cornerRadius: Int, onClick: (() -> Unit)? = null): View {
        val frame = makeSquareTile(url, cornerRadius, onClick) as FrameLayout

        val overlay = FrameLayout(this)
        overlay.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        overlay.setBackgroundColor(0x99000000.toInt())

        val label = TextView(this)
        label.text = "+$extraCount"
        label.setTextColor(0xFFFFFFFF.toInt())
        label.textSize = 20f
        label.gravity = android.view.Gravity.CENTER
        val labelLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        labelLp.gravity = android.view.Gravity.CENTER
        overlay.addView(label, labelLp)

        frame.addView(overlay)
        return frame
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}