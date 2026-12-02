package com.doroi.plus2.feature.update

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.doroi.plus2.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class UpdateAvailableBottomSheet : BottomSheetDialogFragment() {

    private lateinit var tvVersion: TextView
    private lateinit var tvWhatsNew: TextView
    private lateinit var btnNotNow: TextView
    private lateinit var btnInstall: TextView

    private var versionName: String = ""
    private var versionCode: Long = 0L
    private var downloadUrl: String = ""
    private var whatsNewItems: List<String> = emptyList()

    companion object {
        private const val TAG = "UpdateAvailableBottomSheet"
        private const val ARG_VERSION_NAME = "arg_version_name"
        private const val ARG_VERSION_CODE = "arg_version_code"
        private const val ARG_DOWNLOAD_URL = "arg_download_url"
        private const val ARG_WHATS_NEW = "arg_whats_new"

        fun showIfNeeded(
            fragmentManager: androidx.fragment.app.FragmentManager,
            versionName: String,
            versionCode: Long,
            downloadUrl: String,
            whatsNew: List<String> = emptyList()
        ) {
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            val sheet = UpdateAvailableBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_VERSION_NAME, versionName)
                    putLong(ARG_VERSION_CODE, versionCode)
                    putString(ARG_DOWNLOAD_URL, downloadUrl)
                    putStringArrayList(ARG_WHATS_NEW, ArrayList(whatsNew))
                }
            }
            sheet.show(fragmentManager, TAG)
        }
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ApkDownloadService.ACTION_PROGRESS -> {
                    val percent = intent.getIntExtra(ApkDownloadService.EXTRA_PROGRESS, 0)
                    showDownloadingState(percent)
                }

                ApkDownloadService.ACTION_COMPLETE -> {
                    showInstallReadyState()
                }

                ApkDownloadService.ACTION_FAILED -> {
                    showRetryState()
                }
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        // Dismissible via back button, outside tap, and the Not now button.
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)

        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (bottomSheet != null) {
                // Clear the default sheet background so our rounded-top drawable shows through.
                bottomSheet.setBackgroundResource(android.R.color.transparent)

                val behavior = BottomSheetBehavior.from(bottomSheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.isDraggable = false
                behavior.skipCollapsed = true
            }
        }

        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.bottom_sheet_update_available, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        isCancelable = true

        versionName = arguments?.getString(ARG_VERSION_NAME).orEmpty()
        versionCode = arguments?.getLong(ARG_VERSION_CODE) ?: 0L
        downloadUrl = arguments?.getString(ARG_DOWNLOAD_URL).orEmpty()
        whatsNewItems = arguments?.getStringArrayList(ARG_WHATS_NEW).orEmpty()

        tvVersion = view.findViewById(R.id.tvUpdateSheetVersion)
        tvWhatsNew = view.findViewById(R.id.tvUpdateSheetWhatsNew)
        btnNotNow = view.findViewById(R.id.btnUpdateSheetNotNow)
        btnInstall = view.findViewById(R.id.btnUpdateSheetInstall)

        tvVersion.text = if (versionName.isNotBlank()) "Version $versionName" else "A new version is ready"
        tvWhatsNew.text = whatsNewItems.joinToString("\n") { "• $it" }

        refreshButtonState()

        btnNotNow.setOnClickListener { dismiss() }
        btnInstall.setOnClickListener { handleInstallClick() }
    }

    override fun onStart() {
        super.onStart()
        val context = requireContext()
        val filter = IntentFilter().apply {
            addAction(ApkDownloadService.ACTION_PROGRESS)
            addAction(ApkDownloadService.ACTION_COMPLETE)
            addAction(ApkDownloadService.ACTION_FAILED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(downloadReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            requireContext().unregisterReceiver(downloadReceiver)
        } catch (ignored: Exception) {
        }
    }

    private fun refreshButtonState() {
        val context = requireContext()
        when {
            ApkDownloadService.isDownloadedVersion(context, versionCode) -> {
                showInstallReadyState()
            }

            ApkDownloadService.isDownloadInProgress(context) -> {
                showDownloadingState(0)
            }

            else -> {
                showDownloadState()
            }
        }
    }

    /** Nothing downloaded yet — plain outlined "Download" button, no fill. */
    private fun showDownloadState() {
        btnInstall.text = "Download"
        btnInstall.isEnabled = true
        btnInstall.background = androidx.core.content.ContextCompat.getDrawable(
            requireContext(), R.drawable.bg_button_outline
        )
    }

    /** Mid-download — outlined button with a sky-blue fill growing to `percent`. */
    private fun showDownloadingState(percent: Int) {
        btnInstall.text = "Downloading $percent%"
        btnInstall.isEnabled = false

        val progressDrawable = androidx.core.content.ContextCompat.getDrawable(
            requireContext(), R.drawable.bg_button_outline_progress
        ) as LayerDrawable

        val clip = progressDrawable.findDrawableByLayerId(android.R.id.progress) as ClipDrawable
        clip.level = percent * 100 // ClipDrawable level is 0-10000 for 0-100%

        btnInstall.background = progressDrawable
    }

    /** Retry state — same outline as Download, different label. */
    private fun showRetryState() {
        btnInstall.text = "Retry download"
        btnInstall.isEnabled = true
        btnInstall.background = androidx.core.content.ContextCompat.getDrawable(
            requireContext(), R.drawable.bg_button_outline
        )
    }

    /** Downloaded and ready — filled primary "Install" button, matches original style. */
    private fun showInstallReadyState() {
        btnInstall.text = "Install"
        btnInstall.isEnabled = true
        btnInstall.setTextColor(0xFFFFFFFF.toInt())
        btnInstall.background = androidx.core.content.ContextCompat.getDrawable(
            requireContext(), R.drawable.bg_button_primary
        )
    }

    private fun handleInstallClick() {
        val context = requireContext()

        if (ApkDownloadService.isDownloadedVersion(context, versionCode)) {
            ApkDownloadService.installApk(context)
            return
        }

        if (ApkDownloadService.isDownloadInProgress(context)) {
            return
        }

        if (downloadUrl.isBlank()) return

        showDownloadingState(0)
        ApkDownloadService.start(context, downloadUrl, versionName, versionCode)
    }
}