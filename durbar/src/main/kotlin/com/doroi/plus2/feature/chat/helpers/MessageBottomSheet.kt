package com.doroi.plus2.feature.chat.helpers

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import de.hdodenhof.circleimageview.CircleImageView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MessageBottomSheet : BottomSheetDialogFragment() {

    class Actions(
        val onReply: (() -> Unit)? = null,
        val onForward: (() -> Unit)? = null,
        val onCopy: (() -> Unit)? = null,
        val onEdit: (() -> Unit)? = null,
        val onDeleteForMe: (() -> Unit)? = null,
        val onDeleteEveryone: (() -> Unit)? = null,
        val deleteLabel: String = "Delete for you",
        val seenPhotos: List<String>? = null,
        val seenCount: Int = 0,
        val onSeeAll: (() -> Unit)? = null
    )

    companion object {
        private const val TAG = "MessageBottomSheet"
        private const val ARG_WHO = "arg_who"
        private const val ARG_TEXT = "arg_text"
        private const val ARG_IMG = "arg_img"
        private const val ARG_COUNT = "arg_count"
        private const val ARG_TIME = "arg_time"

        fun show(
            fragmentManager: FragmentManager,
            who: String,
            text: String,
            imgUrl: String,
            sentAt: Long,
            photoCount: Int = 1,
            actions: Actions
        ) {
            if (fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            val sheet = MessageBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_WHO, who)
                    putString(ARG_TEXT, text)
                    putString(ARG_IMG, imgUrl)
                    putInt(ARG_COUNT, photoCount)
                    putLong(ARG_TIME, sentAt)
                }
                this.actions = actions
            }
            sheet.show(fragmentManager, TAG)
        }
    }

    private var actions: Actions? = null

    override fun getTheme(): Int = R.style.AppBottomSheetDialogTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.bottom_sheet_message, container, false)

    override fun onStart() {
        super.onStart()
        val behavior = (dialog as? BottomSheetDialog)?.behavior ?: return
        behavior.setShouldRemoveExpandedCorners(false)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val current = actions
        if (current == null) {
            dismissAllowingStateLoss()
            return
        }

        val who = arguments?.getString(ARG_WHO).orEmpty()
        val text = arguments?.getString(ARG_TEXT).orEmpty()
        val imgUrl = arguments?.getString(ARG_IMG).orEmpty()
        val photoCount = arguments?.getInt(ARG_COUNT) ?: 1
        val sentAt = arguments?.getLong(ARG_TIME) ?: 0L

        val meta = view.findViewById<TextView>(R.id.tvMsgSheetMeta)
        val body = view.findViewById<TextView>(R.id.tvMsgSheetText)
        val photoCard = view.findViewById<View>(R.id.cardMsgSheetPhoto)
        val photo = view.findViewById<ImageView>(R.id.ivMsgSheetPhoto)

        val time = if (sentAt > 0L) {
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(sentAt))
        } else {
            ""
        }
        meta.text = if (time.isBlank()) who else "$who  •  $time"
        body.text = text.ifBlank { if (photoCount > 1) "$photoCount photos" else "Photo" }

        if (imgUrl.isBlank()) {
            photoCard.visibility = View.GONE
        } else {
            photoCard.visibility = View.VISIBLE
            Glide.with(this).load(imgUrl).centerCrop().into(photo)
        }

        bindSeen(view, current)

        val rowReply = view.findViewById<View>(R.id.rowMsgReply)
        val rowForward = view.findViewById<View>(R.id.rowMsgForward)
        val rowCopy = view.findViewById<View>(R.id.rowMsgCopy)
        val rowEdit = view.findViewById<View>(R.id.rowMsgEdit)
        val rowDeleteMe = view.findViewById<View>(R.id.rowMsgDeleteMe)
        val rowDeleteAll = view.findViewById<View>(R.id.rowMsgDeleteAll)
        val dividerA = view.findViewById<View>(R.id.dividerMsgA)
        val dividerB = view.findViewById<View>(R.id.dividerMsgB)
        val groupQuick = view.findViewById<View>(R.id.groupMsgQuick)
        val groupManage = view.findViewById<View>(R.id.groupMsgManage)
        val deleteLabel = view.findViewById<TextView>(R.id.tvMsgDeleteMeLabel)
        val cancel = view.findViewById<View>(R.id.btnMsgCancel)

        deleteLabel.text = current.deleteLabel
        cancel.setOnClickListener { dismiss() }

        bindRow(rowReply, current.onReply)
        bindRow(rowForward, current.onForward)
        bindRow(rowCopy, current.onCopy)
        bindRow(rowEdit, current.onEdit)
        bindRow(rowDeleteMe, current.onDeleteForMe)
        bindRow(rowDeleteAll, current.onDeleteEveryone)

        val hasQuick = current.onReply != null || current.onForward != null || current.onCopy != null
        val hasManage = current.onEdit != null || current.onDeleteForMe != null || current.onDeleteEveryone != null

        groupQuick.visibility = if (hasQuick) View.VISIBLE else View.GONE
        groupManage.visibility = if (hasManage) View.VISIBLE else View.GONE
        dividerA.visibility =
            if (current.onEdit != null && (current.onDeleteForMe != null || current.onDeleteEveryone != null)) View.VISIBLE else View.GONE
        dividerB.visibility =
            if (current.onDeleteForMe != null && current.onDeleteEveryone != null) View.VISIBLE else View.GONE
    }

    private fun bindSeen(view: View, current: Actions) {
        val card = view.findViewById<View>(R.id.cardMsgSeen)
        val photos = current.seenPhotos
        val seeAll = current.onSeeAll

        if (photos == null || seeAll == null) {
            card.visibility = View.GONE
            return
        }

        card.visibility = View.VISIBLE

        val label = view.findViewById<TextView>(R.id.tvMsgSeenLabel)
        val avatarA = view.findViewById<CircleImageView>(R.id.ivMsgSeenA)
        val avatarB = view.findViewById<CircleImageView>(R.id.ivMsgSeenB)

        label.text = if (current.seenCount > 0) "Seen by ${current.seenCount}" else "Not seen yet"
        bindAvatar(avatarA, photos.getOrNull(0))
        bindAvatar(avatarB, photos.getOrNull(1))

        card.setOnClickListener {
            dismiss()
            seeAll()
        }
    }

    private fun bindAvatar(target: CircleImageView, url: String?) {
        if (url == null) {
            target.visibility = View.GONE
            return
        }
        target.visibility = View.VISIBLE
        if (url.isBlank()) {
            Glide.with(this).clear(target)
            target.setImageResource(R.drawable.ic_default_profile)
        } else {
            Glide.with(this)
                .load(url)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(target)
        }
    }

    private fun bindRow(row: View, action: (() -> Unit)?) {
        if (action == null) {
            row.visibility = View.GONE
            return
        }
        row.visibility = View.VISIBLE
        row.setOnClickListener {
            dismiss()
            action()
        }
    }
}