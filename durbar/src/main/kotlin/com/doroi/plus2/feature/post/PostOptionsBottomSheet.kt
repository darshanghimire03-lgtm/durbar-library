package com.doroi.plus2.feature.post

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.FragmentManager
import com.doroi.plus2.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class PostOptionsBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "PostOptionsBottomSheet"
        private const val ARG_POST_ID = "arg_post_id"
        private const val ARG_SHARE_URL = "arg_share_url"
        private const val ARG_POST_TEXT = "arg_post_text"
        private const val ARG_IS_OWNER = "arg_is_owner"
        private const val ARG_CAN_EDIT = "arg_can_edit"

        fun show(
            fragmentManager: FragmentManager,
            postId: String,
            shareUrl: String,
            postText: String,
            isOwner: Boolean,
            canEdit: Boolean,
            onEdit: () -> Unit,
            onDelete: () -> Unit
        ) {
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            val sheet = PostOptionsBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_POST_ID, postId)
                    putString(ARG_SHARE_URL, shareUrl)
                    putString(ARG_POST_TEXT, postText)
                    putBoolean(ARG_IS_OWNER, isOwner)
                    putBoolean(ARG_CAN_EDIT, canEdit)
                }
                this.onEdit = onEdit
                this.onDelete = onDelete
            }
            sheet.show(fragmentManager, TAG)
        }
    }

    private var onEdit: (() -> Unit)? = null
    private var onDelete: (() -> Unit)? = null

    override fun getTheme(): Int = R.style.AppBottomSheetDialogTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.bottom_sheet_post_options, container, false)
    }

    override fun onStart() {
        super.onStart()
        val behavior = (dialog as? BottomSheetDialog)?.behavior ?: return
        behavior.setShouldRemoveExpandedCorners(false)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val shareUrl = arguments?.getString(ARG_SHARE_URL).orEmpty()
        val postText = arguments?.getString(ARG_POST_TEXT).orEmpty()
        val isOwner = arguments?.getBoolean(ARG_IS_OWNER) ?: false
        val canEdit = arguments?.getBoolean(ARG_CAN_EDIT) ?: false

        val rowWhatsApp: View = view.findViewById(R.id.rowPostWhatsApp)
        val rowCopyLink: View = view.findViewById(R.id.rowPostCopyLink)
        val rowCopyText: View = view.findViewById(R.id.rowPostCopyText)
        val rowFacebook: View = view.findViewById(R.id.rowPostFacebook)
        val rowShareMore: View = view.findViewById(R.id.rowPostShareMore)
        val groupOwner: View = view.findViewById(R.id.groupPostOwner)
        val rowEdit: View = view.findViewById(R.id.rowPostEdit)
        val rowDelete: View = view.findViewById(R.id.rowPostDelete)

        rowCopyText.visibility = if (postText.isNotBlank()) View.VISIBLE else View.GONE
        groupOwner.visibility = if (isOwner) View.VISIBLE else View.GONE
        rowEdit.visibility = if (canEdit) View.VISIBLE else View.GONE

        rowWhatsApp.setOnClickListener {
            shareToWhatsApp(shareUrl)
            dismiss()
        }

        rowCopyLink.setOnClickListener {
            copyToClipboard("Post link", shareUrl, "Link copied")
            dismiss()
        }

        rowCopyText.setOnClickListener {
            copyToClipboard("Post text", postText, "Text copied")
            dismiss()
        }

        rowFacebook.setOnClickListener {
            shareToFacebook(shareUrl)
            dismiss()
        }

        rowShareMore.setOnClickListener {
            shareMore(shareUrl)
            dismiss()
        }

        rowEdit.setOnClickListener {
            onEdit?.invoke()
            dismiss()
        }

        rowDelete.setOnClickListener {
            onDelete?.invoke()
            dismiss()
        }
    }

    private fun shareToWhatsApp(shareUrl: String) {
        if (shareUrl.isBlank()) return
        val context = requireContext()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareUrl)
            setPackage("com.whatsapp")
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val businessIntent = Intent(intent).apply { setPackage("com.whatsapp.w4b") }
            try {
                context.startActivity(businessIntent)
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(context, "WhatsApp is not installed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareToFacebook(shareUrl: String) {
        if (shareUrl.isBlank()) return
        val context = requireContext()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareUrl)
            setPackage("com.facebook.katana")
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            val webUrl = "https://www.facebook.com/sharer/sharer.php?u=" + Uri.encode(shareUrl)
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(context, "Unable to open Facebook", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareMore(shareUrl: String) {
        if (shareUrl.isBlank()) return
        val context = requireContext()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareUrl)
        }
        context.startActivity(Intent.createChooser(intent, "Share post"))
    }

    private fun copyToClipboard(label: String, value: String, toastMessage: String) {
        if (value.isBlank()) return
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(requireContext(), toastMessage, Toast.LENGTH_SHORT).show()
    }
}