package com.doroi.plus2.feature.viewer

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.feature.share.ShareBottomSheet
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PDF_URL = "PDF_URL"
        const val EXTRA_PDF_TITLE = "PDF_TITLE"
    }

    private lateinit var recycler: RecyclerView
    private lateinit var progress: ProgressBar
    private lateinit var errorText: TextView
    private lateinit var titleText: TextView
    private lateinit var topBar: View

    private var renderer: PdfRenderer? = null
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var adapter: PdfActivityAdapter? = null
    private var currentFile: File? = null
    private var currentUrl: String? = null
    private var isFullscreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf)

        window.statusBarColor = Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true

        recycler = findViewById(R.id.pdfRecyclerView)
        progress = findViewById(R.id.progressBar)
        errorText = findViewById(R.id.tvError)
        titleText = findViewById(R.id.tvTitle)
        topBar = findViewById(R.id.topBar)

        val container = findViewById<FrameLayout>(R.id.pdfContainer)
        container.removeView(recycler)
        val zoomLayout = ZoomLayout(this)
        zoomLayout.addView(
            recycler,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        container.addView(
            zoomLayout,
            0,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.setHasFixedSize(false)
        recycler.setItemViewCacheSize(2)

        findViewById<ImageButton>(R.id.btnClose).setOnClickListener {
            finish()
        }

        findViewById<ImageButton>(R.id.btnFullscreen).setOnClickListener {
            toggleFullscreen()
        }

        findViewById<ImageButton>(R.id.btnDownload).setOnClickListener {
            downloadPdf()
        }

        findViewById<ImageButton>(R.id.btnShare).setOnClickListener {
            sharePdf()
        }

        titleText.text = intent.getStringExtra(EXTRA_PDF_TITLE) ?: "PDF Viewer"

        val pdfUrl = intent.getStringExtra(EXTRA_PDF_URL)

        if (pdfUrl.isNullOrBlank()) {
            showError("PDF cloud URL is missing.")
            return
        }

        loadFromUrl(pdfUrl)
    }

    private fun loadFromUrl(pdfUrl: String) {
        val uri = Uri.parse(pdfUrl)

        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            showError("Invalid PDF URL.")
            return
        }

        currentUrl = pdfUrl
        showLoading()

        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val connection = URL(pdfUrl).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.instanceFollowRedirects = true
                    connection.requestMethod = "GET"
                    connection.connect()

                    try {
                        if (connection.responseCode !in 200..299) {
                            throw IllegalStateException(
                                "Server returned HTTP ${connection.responseCode}"
                            )
                        }

                        val downloadedFile = File(
                            cacheDir,
                            "pdf_${System.currentTimeMillis()}.pdf"
                        )

                        connection.inputStream.use { input ->
                            FileOutputStream(downloadedFile).use { output ->
                                input.copyTo(output)
                            }
                        }

                        if (downloadedFile.length() == 0L) {
                            downloadedFile.delete()
                            throw IllegalStateException("The downloaded PDF is empty.")
                        }

                        downloadedFile
                    } finally {
                        connection.disconnect()
                    }
                }

                if (isFinishing || isDestroyed) {
                    file.delete()
                    return@launch
                }

                currentFile = file
                openPdfFile(file)
            } catch (e: Exception) {
                showError("Couldn't load PDF. Check the URL and your internet connection.")
            }
        }
    }

    private suspend fun openPdfFile(file: File) {
        try {
            val opened = withContext(Dispatchers.IO) {
                val descriptor = ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_READ_ONLY
                )

                try {
                    val pdfRenderer = PdfRenderer(descriptor)
                    val ratios = FloatArray(pdfRenderer.pageCount)
                    for (i in ratios.indices) {
                        pdfRenderer.openPage(i).use { page ->
                            ratios[i] = page.height.toFloat() / page.width.toFloat()
                        }
                    }
                    Triple(descriptor, pdfRenderer, ratios)
                } catch (e: Exception) {
                    descriptor.close()
                    throw e
                }
            }

            if (isFinishing || isDestroyed) {
                opened.second.close()
                opened.first.close()
                return
            }

            fileDescriptor = opened.first
            renderer = opened.second

            adapter?.close()
            adapter = PdfActivityAdapter(
                context = this,
                pdfRenderer = opened.second,
                ratios = opened.third
            )

            recycler.adapter = adapter
            progress.visibility = View.GONE
            errorText.visibility = View.GONE
            recycler.visibility = View.VISIBLE
        } catch (e: Exception) {
            showError("This file could not be opened as a PDF.")
        }
    }

    private fun showLoading() {
        progress.visibility = View.VISIBLE
        errorText.visibility = View.GONE
        recycler.visibility = View.INVISIBLE
    }

    private fun showError(message: String) {
        progress.visibility = View.GONE
        recycler.visibility = View.GONE
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun pdfFileName(url: String): String {
        val raw = Uri.parse(url).lastPathSegment.orEmpty()
        val clean = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "document" }
        return if (clean.endsWith(".pdf", ignoreCase = true)) clean else "$clean.pdf"
    }

    private fun downloadPdf() {
        val pdfUrl = currentUrl

        if (pdfUrl.isNullOrBlank()) {
            Toast.makeText(this, "No PDF URL available.", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val fileName = pdfFileName(pdfUrl)

            val request = DownloadManager.Request(Uri.parse(pdfUrl))
                .setTitle(fileName)
                .setDescription("Downloading PDF")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    fileName
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)

            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)

            Toast.makeText(this, "PDF download started.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to start download.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sharePdf() {
        val pdfUrl = currentUrl

        if (pdfUrl.isNullOrBlank()) {
            Toast.makeText(this, "No PDF URL available.", Toast.LENGTH_SHORT).show()
            return
        }

        val shareLink = Uri.Builder()
            .scheme("https")
            .authority("durbar-plus2.vercel.app")
            .appendPath("durbar")
            .appendPath("pdf")
            .appendPath(pdfFileName(pdfUrl))
            .appendQueryParameter("u", pdfUrl)
            .build()
            .toString()

        ShareBottomSheet.show(supportFragmentManager, shareLink)
    }

    private fun toggleFullscreen() {
        isFullscreen = !isFullscreen

        val controller = WindowInsetsControllerCompat(window, window.decorView)

        if (isFullscreen) {
            topBar.visibility = View.GONE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            topBar.visibility = View.VISIBLE
        }
    }

    override fun onDestroy() {
        recycler.adapter = null
        adapter?.close()
        adapter = null

        try {
            renderer?.close()
        } catch (_: Exception) {
        }
        renderer = null

        try {
            fileDescriptor?.close()
        } catch (_: Exception) {
        }
        fileDescriptor = null

        currentFile?.delete()
        currentFile = null

        super.onDestroy()
    }
}

private class PdfActivityAdapter(
    private val context: Context,
    private val pdfRenderer: PdfRenderer,
    private val ratios: FloatArray
) : RecyclerView.Adapter<PdfActivityAdapter.PageHolder>() {

    private val executor = Executors.newFixedThreadPool(2)
    private val closed = AtomicBoolean(false)
    private val screenWidth = context.resources.displayMetrics.widthPixels
    private val renderWidth = minOf(screenWidth * 3 / 2, 2200)

    class PageHolder(val image: ImageView) : RecyclerView.ViewHolder(image)

    override fun getItemCount(): Int = ratios.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val image = ImageView(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                screenWidth
            ).apply {
                bottomMargin = dp(6)
            }
            scaleType = ImageView.ScaleType.FIT_XY
            setBackgroundColor(Color.WHITE)
        }

        return PageHolder(image)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        holder.image.setImageDrawable(null)
        holder.image.tag = position

        holder.image.layoutParams.height = (screenWidth * ratios[position]).toInt().coerceAtLeast(1)
        holder.image.requestLayout()

        executor.execute {
            var bitmap: Bitmap? = null

            try {
                if (closed.get() || holder.image.tag != position) return@execute

                synchronized(pdfRenderer) {
                    if (closed.get()) return@synchronized

                    pdfRenderer.openPage(position).use { page ->
                        val ratio = renderWidth.toFloat() / page.width
                        val targetHeight = (page.height * ratio).toInt().coerceAtLeast(1)

                        val created = Bitmap.createBitmap(
                            renderWidth,
                            targetHeight,
                            Bitmap.Config.ARGB_8888
                        )
                        created.eraseColor(Color.WHITE)
                        bitmap = created

                        page.render(
                            created,
                            null,
                            null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        )
                    }
                }

                val result = bitmap ?: return@execute

                holder.image.post {
                    if (!closed.get() && holder.image.tag == position) {
                        holder.image.setImageBitmap(result)
                    } else {
                        result.recycle()
                    }
                }
            } catch (_: Exception) {
                bitmap?.recycle()
            }
        }
    }

    override fun onViewRecycled(holder: PageHolder) {
        holder.image.tag = null
        holder.image.setImageDrawable(null)
        super.onViewRecycled(holder)
    }

    fun close() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdownNow()
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}

private class ZoomLayout(context: Context) : FrameLayout(context) {

    private val minZoom = 1f
    private val maxZoom = 4f
    private var zoom = 1f
    private var panX = 0f
    private var lastX = 0f
    private var scaling = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                applyZoom(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        }
    )

    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoom > minZoom) {
                    applyZoom(minZoom, e.x, e.y)
                } else {
                    applyZoom(2.5f, e.x, e.y)
                }
                return true
            }
        }
    )

    private fun applyZoom(target: Float, focusX: Float, focusY: Float) {
        val content = getChildAt(0) ?: return
        val old = zoom
        val next = target.coerceIn(minZoom, maxZoom)
        if (next == old) return

        val contentX = (focusX - panX) / old
        val scrollDelta = focusY / old - focusY / next

        zoom = next
        panX = clampPan(focusX - contentX * next)

        content.scaleX = zoom
        content.scaleY = zoom
        content.translationX = panX

        (content as? RecyclerView)?.scrollBy(0, scrollDelta.toInt())
        requestLayout()
    }

    private fun clampPan(value: Float): Float {
        val minPan = width * (1f - zoom)
        return value.coerceIn(minOf(minPan, 0f), 0f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)

        getChildAt(0)?.measure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h / zoom).toInt().coerceAtLeast(1), MeasureSpec.EXACTLY)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val content = getChildAt(0) ?: return
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        content.pivotX = 0f
        content.pivotY = 0f
        panX = clampPan(panX)
        content.scaleX = zoom
        content.scaleY = zoom
        content.translationX = panX
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        tapDetector.onTouchEvent(ev)

        if (scaleDetector.isInProgress) {
            if (!scaling) {
                scaling = true
                val cancel = MotionEvent.obtain(ev)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            return true
        }

        if (scaling) {
            if (ev.actionMasked == MotionEvent.ACTION_UP ||
                ev.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                scaling = false
            }
            return true
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = ev.x
            }

            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount == 1 && zoom > minZoom) {
                    panX = clampPan(panX + (ev.x - lastX))
                    getChildAt(0)?.translationX = panX
                }
                lastX = ev.x
            }

            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_POINTER_UP -> {
                lastX = ev.x
            }
        }

        return super.dispatchTouchEvent(ev)
    }
}