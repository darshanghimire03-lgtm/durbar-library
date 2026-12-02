package com.doroi.plus2.feature.chat.helpers

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.feature.chat.adapter.MediaItem
import com.doroi.plus2.feature.chat.adapter.PhotoAdapter
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MediaBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "MediaBottomSheet"
        private const val ARG_MAX = "arg_max"
        private const val LOAD_LIMIT = 300
        private const val BODY_RATIO = 0.55f
        private const val PERM_IMAGES = "android.permission.READ_MEDIA_IMAGES"
        private const val PERM_PARTIAL = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        private const val PERM_LEGACY = "android.permission.READ_EXTERNAL_STORAGE"

        fun show(
            fragmentManager: FragmentManager,
            maxSelect: Int,
            onSend: (List<Uri>) -> Unit,
            onBrowse: () -> Unit
        ) {
            if (fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            val sheet = MediaBottomSheet().apply {
                arguments = Bundle().apply { putInt(ARG_MAX, maxSelect) }
                this.onSend = onSend
                this.onBrowse = onBrowse
            }
            sheet.show(fragmentManager, TAG)
        }
    }

    private var onSend: ((List<Uri>) -> Unit)? = null
    private var onBrowse: (() -> Unit)? = null
    private var photoAdapter: PhotoAdapter? = null

    private var recycler: RecyclerView? = null
    private var progress: ProgressBar? = null
    private var emptyBox: View? = null
    private var emptyText: TextView? = null
    private var title: TextView? = null
    private var sendButton: MaterialButton? = null
    private var maxSelect = 1

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (view == null) return@registerForActivityResult
        if (hasAccess()) {
            loadPhotos()
        } else {
            showEmpty("Allow photo access to see your photos here")
        }
    }

    override fun getTheme(): Int = R.style.AppBottomSheetDialogTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.bottom_sheet_media, container, false)

    override fun onStart() {
        super.onStart()
        val behavior = (dialog as? BottomSheetDialog)?.behavior ?: return
        behavior.setShouldRemoveExpandedCorners(false)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        if (onSend == null) {
            dismissAllowingStateLoss()
            return
        }

        maxSelect = arguments?.getInt(ARG_MAX) ?: 1

        val body = view.findViewById<View>(R.id.flMediaBody)
        body.layoutParams = body.layoutParams.apply {
            height = (resources.displayMetrics.heightPixels * BODY_RATIO).toInt()
        }

        recycler = view.findViewById(R.id.rvMedia)
        progress = view.findViewById(R.id.pbMedia)
        emptyBox = view.findViewById(R.id.llMediaEmpty)
        emptyText = view.findViewById(R.id.tvMediaEmpty)
        title = view.findViewById(R.id.tvMediaTitle)
        sendButton = view.findViewById(R.id.btnMediaSend)

        view.findViewById<TextView>(R.id.tvMediaSub).text =
            if (maxSelect > 1) "Select up to $maxSelect" else "Select a photo"

        val adapter = PhotoAdapter(
            maxSelect = maxSelect,
            onSelectionChanged = { count -> bindSelection(count) },
            onLimitReached = {
                Toast.makeText(
                    requireContext(),
                    "You can send $maxSelect photos at most",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
        photoAdapter = adapter

        recycler?.apply {
            layoutManager = GridLayoutManager(requireContext(), PhotoAdapter.SPAN)
            this.adapter = adapter
            setHasFixedSize(true)
        }

        view.findViewById<View>(R.id.ivMediaClose).setOnClickListener { dismiss() }

        view.findViewById<View>(R.id.btnMediaBrowse).setOnClickListener {
            val callback = onBrowse
            dismiss()
            callback?.invoke()
        }

        sendButton?.setOnClickListener {
            val uris = adapter.selectedUris()
            if (uris.isEmpty()) return@setOnClickListener
            val callback = onSend
            dismiss()
            callback?.invoke(uris)
        }

        bindSelection(0)

        if (hasAccess()) {
            loadPhotos()
        } else {
            permissionLauncher.launch(permissions())
        }
    }

    override fun onDestroyView() {
        recycler?.adapter = null
        recycler = null
        progress = null
        emptyBox = null
        emptyText = null
        title = null
        sendButton = null
        photoAdapter = null
        super.onDestroyView()
    }

    private fun bindSelection(count: Int) {
        title?.text = if (count == 0) "Photos" else "$count selected"
        sendButton?.apply {
            isEnabled = count > 0
            alpha = if (count > 0) 1f else 0.5f
            text = if (count > 1) "Send ($count)" else "Send"
        }
    }

    private fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(PERM_IMAGES, PERM_PARTIAL)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(PERM_IMAGES)
        else -> arrayOf(PERM_LEGACY)
    }

    private fun hasAccess(): Boolean {
        val context = requireContext()
        return permissions().any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun showEmpty(message: String) {
        progress?.visibility = View.GONE
        recycler?.visibility = View.GONE
        emptyText?.text = message
        emptyBox?.visibility = View.VISIBLE
    }

    private fun loadPhotos() {
        val appContext = requireContext().applicationContext
        progress?.visibility = View.VISIBLE
        emptyBox?.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { queryImages(appContext) }
            if (view == null) return@launch
            progress?.visibility = View.GONE
            if (items.isEmpty()) {
                showEmpty("No photos found")
            } else {
                recycler?.visibility = View.VISIBLE
                emptyBox?.visibility = View.GONE
                photoAdapter?.submitList(items)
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