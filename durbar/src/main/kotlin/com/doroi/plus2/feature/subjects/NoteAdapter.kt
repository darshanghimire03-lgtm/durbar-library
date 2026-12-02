package com.doroi.plus2.feature.subjects

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.doroi.plus2.R
import com.doroi.plus2.core.util.DocumentUtils
import com.doroi.plus2.core.util.FileSizeUtils
import com.doroi.plus2.core.util.YoutubeUtils
import com.doroi.plus2.data.model.Note
import com.doroi.plus2.data.model.NotePhoto
import com.doroi.plus2.feature.viewer.PdfActivity
import com.doroi.plus2.feature.viewer.PhotoActivity

class NoteAdapter(
    private val notes: List<Note>,
    private val unitId: String = "",
    private val subjectKey: String = "",
    private val onLongClick: ((Note) -> Unit)? = null
) : RecyclerView.Adapter<NoteAdapter.NoteViewHolder>() {

    companion object {
        const val MODE_ALL = 0
        const val MODE_ASSETS = 1
        const val MODE_VIDEOS = 2

        private const val MAX_VISIBLE_PHOTOS = 3
        private const val PHOTO_GAP_DP = 6
        private const val PHOTO_RADIUS_DP = 14
    }

    var mode: Int = MODE_ALL

    class NoteViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view.findViewById(R.id.tvNoteTitle)
        val containerDescription: FrameLayout = view.findViewById(R.id.containerNoteDescription)
        val tvDescription: TextView = view.findViewById(R.id.tvNoteDescription)
        val btnExpand: TextView = view.findViewById(R.id.btnExpandNoteDescription)
        val containerPhotos: LinearLayout = view.findViewById(R.id.containerPhotos)
        val containerPdfs: LinearLayout = view.findViewById(R.id.containerPdfs)
        val containerYoutubeLinks: LinearLayout = view.findViewById(R.id.containerYoutubeLinks)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_note_card, parent, false)
        return NoteViewHolder(view)
    }

    override fun onBindViewHolder(holder: NoteViewHolder, position: Int) {
        val note = notes[position]
        val context = holder.itemView.context

        holder.tvTitle.text = "${position + 1}. ${note.title}"

        if (mode == MODE_ALL) {
            bindDescription(holder, note, context, position)
        } else {
            holder.containerDescription.visibility = View.GONE
            holder.btnExpand.visibility = View.GONE
        }

        if (mode == MODE_ALL || mode == MODE_VIDEOS) {
            bindYoutubeLinks(holder, note, context)
        } else {
            holder.containerYoutubeLinks.removeAllViews()
            holder.containerYoutubeLinks.visibility = View.GONE
        }

        if (mode == MODE_ALL || mode == MODE_ASSETS) {
            bindPhotos(holder.containerPhotos, note.photos)
            bindPdfs(holder, note, context)
        } else {
            holder.containerPhotos.removeAllViews()
            holder.containerPhotos.visibility = View.GONE
            holder.containerPdfs.removeAllViews()
            holder.containerPdfs.visibility = View.GONE
        }

        holder.itemView.setOnLongClickListener {
            onLongClick?.invoke(note)
            onLongClick != null
        }
    }

    override fun getItemCount(): Int = notes.size

    private fun bindDescription(holder: NoteViewHolder, note: Note, context: Context, position: Int) {
        if (note.description.isBlank()) {
            holder.containerDescription.visibility = View.GONE
            holder.btnExpand.visibility = View.GONE
            return
        }

        holder.containerDescription.visibility = View.VISIBLE
        holder.tvDescription.visibility = View.VISIBLE
        holder.tvDescription.maxLines = Int.MAX_VALUE
        holder.tvDescription.ellipsize = null
        holder.tvDescription.text = note.description
        holder.btnExpand.visibility = View.GONE

        holder.tvDescription.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                holder.tvDescription.viewTreeObserver.removeOnPreDrawListener(this)

                val widthPx = holder.tvDescription.width
                val naturalHeightPx = holder.tvDescription.layout?.height ?: holder.tvDescription.height

                if (widthPx > 0 && naturalHeightPx > widthPx) {
                    val lineHeight = holder.tvDescription.lineHeight.takeIf { it > 0 } ?: 1
                    val maxLinesForSquare = (widthPx / lineHeight).coerceAtLeast(3)
                    holder.tvDescription.maxLines = maxLinesForSquare
                    holder.tvDescription.ellipsize = android.text.TextUtils.TruncateAt.END
                    holder.btnExpand.visibility = View.VISIBLE
                } else {
                    holder.btnExpand.visibility = View.GONE
                }
                return true
            }
        })

        val openFullNote: (View) -> Unit = {
            NotesDetailActivity.open(context, unitId, subjectKey, note.id, position)
        }
        holder.btnExpand.setOnClickListener(openFullNote)
        holder.tvDescription.setOnClickListener {
            if (holder.btnExpand.visibility == View.VISIBLE) {
                openFullNote(it)
            }
        }
    }

    private fun bindYoutubeLinks(holder: NoteViewHolder, note: Note, context: Context) {
        holder.containerYoutubeLinks.removeAllViews()

        if (note.youtubeLinks.isEmpty()) {
            holder.containerYoutubeLinks.visibility = View.GONE
            return
        }
        holder.containerYoutubeLinks.visibility = View.VISIBLE

        note.youtubeLinks.forEach { yt ->
            val thumbView = LayoutInflater.from(context)
                .inflate(R.layout.item_youtube_thumbnail, holder.containerYoutubeLinks, false)
            val ivThumb = thumbView.findViewById<ImageView>(R.id.ivYoutubeThumb)
            val tvBadge = thumbView.findViewById<TextView>(R.id.tvVideoBadge)

            tvBadge.text = if (yt.videoNumber > 0) "VIDEO ${yt.videoNumber}" else "VIDEO"

            val videoId = yt.videoId.ifBlank { YoutubeUtils.extractVideoId(yt.url).orEmpty() }
            val cornerRadiusPx = dp(context, 18)
            if (videoId.isNotBlank()) {
                Glide.with(context)
                    .load(YoutubeUtils.thumbnailUrl(videoId))
                    .transform(CenterCrop(), RoundedCorners(cornerRadiusPx))
                    .placeholder(R.drawable.youtube_thumb_placeholder_bg)
                    .error(R.drawable.youtube_thumb_placeholder_bg)
                    .into(ivThumb)
            }

            thumbView.setOnClickListener {
                if (videoId.isNotBlank()) {
                    YoutubeUtils.openInYoutube(context, videoId)
                } else {
                    openUrl(context, yt.url)
                }
            }
            holder.containerYoutubeLinks.addView(thumbView)
        }
    }

    private fun bindPdfs(holder: NoteViewHolder, note: Note, context: Context) {
        holder.containerPdfs.removeAllViews()

        if (note.pdfs.isEmpty()) {
            holder.containerPdfs.visibility = View.GONE
            return
        }
        holder.containerPdfs.visibility = View.VISIBLE

        note.pdfs.forEach { pdf ->
            val row = LayoutInflater.from(context)
                .inflate(R.layout.item_note_pdf_row, holder.containerPdfs, false)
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
                openPdf(context, pdf.url, cleanTitle, rawName)
            }

            holder.containerPdfs.addView(row)
        }
    }

    private fun openPdf(context: Context, url: String, title: String, rawName: String) {
        if (url.isBlank()) {
            Toast.makeText(context, "File link is not available", Toast.LENGTH_SHORT).show()
            return
        }

        val isPdf = rawName.endsWith(".pdf", ignoreCase = true) ||
            Uri.parse(url).lastPathSegment?.endsWith(".pdf", ignoreCase = true) == true

        if (isPdf) {
            val intent = Intent(context, PdfActivity::class.java)
            intent.putExtra(PdfActivity.EXTRA_PDF_URL, url)
            intent.putExtra(PdfActivity.EXTRA_PDF_TITLE, title)
            context.startActivity(intent)
        } else {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun bindPhotos(container: LinearLayout, photos: List<NotePhoto>) {
        val urls = photos.map { it.url }.filter { it.isNotBlank() }
        container.removeAllViews()

        if (urls.isEmpty()) {
            container.visibility = View.GONE
            return
        }

        val context = container.context
        container.visibility = View.VISIBLE
        container.orientation = LinearLayout.HORIZONTAL

        val visible = urls.take(MAX_VISIBLE_PHOTOS)
        val extra = urls.size - visible.size

        val cellHeight = when (visible.size) {
            1 -> dp(context, 190)
            2 -> dp(context, 150)
            else -> dp(context, 112)
        }
        val gap = dp(context, PHOTO_GAP_DP)
        val radius = dp(context, PHOTO_RADIUS_DP)

        visible.forEachIndexed { index, url ->
            val cell = FrameLayout(context)
            val params = LinearLayout.LayoutParams(0, cellHeight, 1f)
            if (index > 0) params.marginStart = gap
            cell.layoutParams = params

            val image = ImageView(context)
            image.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.contentDescription = "Note photo ${index + 1}"
            cell.addView(image)

            Glide.with(context)
                .load(url)
                .transform(CenterCrop(), RoundedCorners(radius))
                .placeholder(R.drawable.youtube_thumb_placeholder_bg)
                .error(R.drawable.youtube_thumb_placeholder_bg)
                .into(image)

            val isLastVisible = index == visible.size - 1
            if (isLastVisible && extra > 0) {
                val overlay = FrameLayout(context)
                overlay.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                val shade = GradientDrawable()
                shade.setColor(Color.parseColor("#99000000"))
                shade.cornerRadius = radius.toFloat()
                overlay.background = shade

                val label = TextView(context)
                label.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
                label.text = "+$extra"
                label.setTextColor(Color.WHITE)
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                label.setTypeface(label.typeface, android.graphics.Typeface.BOLD)
                overlay.addView(label)
                cell.addView(overlay)
            }

            cell.setOnClickListener {
                PhotoActivity.start(context, urls, index, PhotoActivity.SOURCE_NOTES)
            }
            container.addView(cell)
        }
    }

    private fun openUrl(context: Context, url: String) {
        if (url.isBlank()) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }
}