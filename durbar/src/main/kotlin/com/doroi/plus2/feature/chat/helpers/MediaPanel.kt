package com.doroi.plus2.feature.chat.helpers

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.feature.chat.adapter.MediaItem
import com.doroi.plus2.feature.chat.adapter.PhotoAdapter
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MediaPanel(
    private val activity: AppCompatActivity,
    private val maxSelect: Int,
    private val onSend: (List<Uri>) -> Unit,
    private val onBrowse: () -> Unit
) {

    private companion object {
        const val PREFS = "chat_media_panel"
        const val KEY_KEYBOARD = "keyboard_height"
        const val LOAD_LIMIT = 300
        const val DEFAULT_RATIO = 0.42f
        const val MAX_RATIO = 0.6f
        const val MIN_HEIGHT_DP = 280
        const val MIN_KEYBOARD_DP = 200
        const val PERM_IMAGES = "android.permission.READ_MEDIA_IMAGES"
        const val PERM_PARTIAL = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        const val PERM_LEGACY = "android.permission.READ_EXTERNAL_STORAGE"
    }

    private val density = activity.resources.displayMetrics.density
    private val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val decor: View = activity.window.decorView

    private val panel: View = activity.findViewById(R.id.mediaPanel)
    private val recycler: RecyclerView = activity.findViewById(R.id.rvMedia)
    private val progress: ProgressBar = activity.findViewById(R.id.pbMedia)
    private val emptyBox: View = activity.findViewById(R.id.llMediaEmpty)
    private val emptyText: TextView = activity.findViewById(R.id.tvMediaEmpty)
    private val sendBar: View = activity.findViewById(R.id.mediaSendBar)
    private val sendButton: MaterialButton = activity.findViewById(R.id.btnMediaSend)
    private val clearButton: View = activity.findViewById(R.id.ivMediaClear)

    private var keyboardHeight = prefs.getInt(KEY_KEYBOARD, 0)
    private var keyboardOpen = false
    private var waitingKeyboardClose = false
    private var loaded = false

    val isShowing: Boolean get() = panel.visibility == View.VISIBLE

    private val adapter = PhotoAdapter(
        maxSelect = maxSelect,
        onSelectionChanged = { count -> bindSelection(count) },
        onLimitReached = {
            Toast.makeText(
                activity,
                "You can send $maxSelect photos at most",
                Toast.LENGTH_SHORT
            ).show()
        }
    )

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (hasAccess()) {
            loadPhotos()
        } else {
            showEmpty("Allow photo access to see your photos here")
        }
    }

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        val frame = Rect()
        decor.getWindowVisibleDisplayFrame(frame)
        val screen = decor.rootView.height
        if (screen <= 0) return@OnGlobalLayoutListener

        val covered = screen - frame.bottom
        val open = covered > screen * 0.15f

        if (open) {
            val nav = ViewCompat.getRootWindowInsets(decor)
                ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            val height = (covered - nav).coerceAtLeast(0)
            if (height > MIN_KEYBOARD_DP * density && height != keyboardHeight) {
                keyboardHeight = height
                prefs.edit().putInt(KEY_KEYBOARD, height).apply()
            }
            keyboardOpen = true
            if (isShowing && !waitingKeyboardClose) hide()
        } else {
            keyboardOpen = false
            waitingKeyboardClose = false
        }
    }

    init {
        recycler.layoutManager = GridLayoutManager(activity, PhotoAdapter.SPAN)
        recycler.adapter = adapter
        recycler.setHasFixedSize(true)

        activity.findViewById<View>(R.id.ivMediaGallery).setOnClickListener { browse() }
        activity.findViewById<View>(R.id.btnMediaBrowse).setOnClickListener { browse() }
        clearButton.setOnClickListener { adapter.clearSelection() }
        sendButton.setOnClickListener { sendSelected() }

        decor.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        bindSelection(0)
    }

    fun show() {
        applyHeight()
        waitingKeyboardClose = keyboardOpen
        hideKeyboard()
        panel.visibility = View.VISIBLE
        if (!loaded) start()
    }

    fun hide() {
        if (!isShowing) return
        panel.visibility = View.GONE
        adapter.clearSelection()
    }

    fun release() {
        val observer = decor.viewTreeObserver
        if (observer.isAlive) observer.removeOnGlobalLayoutListener(layoutListener)
    }

    private fun browse() {
        hide()
        onBrowse()
    }

    private fun sendSelected() {
        val uris = adapter.selectedUris()
        if (uris.isEmpty()) return
        hide()
        onSend(uris)
    }

    private fun applyHeight() {
        val screen = activity.resources.displayMetrics.heightPixels
        val base = if (keyboardHeight > 0) keyboardHeight else (screen * DEFAULT_RATIO).toInt()
        val height = base.coerceIn((MIN_HEIGHT_DP * density).toInt(), (screen * MAX_RATIO).toInt())
        panel.layoutParams = panel.layoutParams.apply { this.height = height }
        panel.requestLayout()
    }

    private fun hideKeyboard() {
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(decor.windowToken, 0)
    }

    private fun bindSelection(count: Int) {
        sendBar.visibility = if (count > 0) View.VISIBLE else View.GONE
        sendButton.text = "SEND $count"
    }

    private fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(PERM_IMAGES, PERM_PARTIAL)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(PERM_IMAGES)
        else -> arrayOf(PERM_LEGACY)
    }

    private fun hasAccess(): Boolean = permissions().any {
        ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun start() {
        if (hasAccess()) {
            loadPhotos()
        } else {
            permissionLauncher.launch(permissions())
        }
    }

    private fun showEmpty(message: String) {
        progress.visibility = View.GONE
        recycler.visibility = View.GONE
        emptyText.text = message
        emptyBox.visibility = View.VISIBLE
    }

    private fun loadPhotos() {
        val appContext = activity.applicationContext
        progress.visibility = View.VISIBLE
        emptyBox.visibility = View.GONE

        activity.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { queryImages(appContext) }
            if (activity.isDestroyed) return@launch
            progress.visibility = View.GONE
            if (items.isEmpty()) {
                showEmpty("No photos found")
            } else {
                loaded = true
                recycler.visibility = View.VISIBLE
                emptyBox.visibility = View.GONE
                adapter.submitList(items)
            }
        }
    }

    private fun queryImages(context: Context): List<MediaItem> {
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Images.Media._ID)

        return try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val args = Bundle().apply {
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.Images.Media.DATE_ADDED)
                    )
                    putInt(
                        ContentResolver.QUERY_ARG_SORT_DIRECTION,
                        ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                    )
                    putInt(ContentResolver.QUERY_ARG_LIMIT, LOAD_LIMIT)
                }
                resolver.query(collection, projection, args, null)
            } else {
                resolver.query(
                    collection,
                    projection,
                    null,
                    null,
                    "${MediaStore.Images.Media.DATE_ADDED} DESC LIMIT $LOAD_LIMIT"
                )
            }

            val out = ArrayList<MediaItem>()
            cursor?.use { c ->
                val idColumn = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (c.moveToNext()) {
                    val id = c.getLong(idColumn)
                    out.add(MediaItem(id, ContentUris.withAppendedId(collection, id)))
                }
            }
            out
        } catch (e: SecurityException) {
            emptyList()
        }
    }
}