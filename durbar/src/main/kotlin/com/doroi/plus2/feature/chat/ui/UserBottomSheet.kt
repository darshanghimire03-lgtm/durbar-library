package com.doroi.plus2.feature.chat.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentManager
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.feature.share.ShareBottomSheet
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.firebase.firestore.FieldValue
import de.hdodenhof.circleimageview.CircleImageView

class UserBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "UserBottomSheet"
        private const val PROFILE_LINK_BASE = "https://durbar-plus2.vercel.app/user/"
        private const val ARG_UID = "arg_uid"
        private const val ARG_NAME = "arg_name"
        private const val ARG_PHOTO = "arg_photo"
        private const val ARG_ROLE = "arg_role"
        private const val ARG_PHONE = "arg_phone"
        private const val ARG_GROUP_ID = "arg_group_id"
        private const val ARG_IS_ME = "arg_is_me"
        private const val ARG_IS_ADMIN = "arg_is_admin"
        private const val ARG_CAN_MANAGE = "arg_can_manage"

        fun show(fragmentManager: FragmentManager, member: Member, group: Group, me: String) {
            if (fragmentManager.isStateSaved) return
            if (fragmentManager.findFragmentByTag(TAG) != null) return

            val viewerIsAdmin = me in group.admin || group.createdBy == me
            val canManage = viewerIsAdmin && !member.isMe && member.user.uid != group.createdBy

            UserBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_UID, member.user.uid)
                    putString(ARG_NAME, member.user.fullName)
                    putString(ARG_PHOTO, member.user.profileImageUrl)
                    putString(ARG_ROLE, member.user.role)
                    putString(ARG_PHONE, member.user.phone)
                    putString(ARG_GROUP_ID, group.groupId)
                    putBoolean(ARG_IS_ME, member.isMe)
                    putBoolean(ARG_IS_ADMIN, member.isAdmin)
                    putBoolean(ARG_CAN_MANAGE, canManage)
                }
            }.show(fragmentManager, TAG)
        }
    }

    override fun getTheme(): Int = R.style.AppBottomSheetDialogTheme

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.bottom_sheet_user, container, false)

    override fun onStart() {
        super.onStart()
        val behavior = (dialog as? BottomSheetDialog)?.behavior ?: return
        behavior.setShouldRemoveExpandedCorners(false)
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val args = arguments
        if (args == null) {
            dismissAllowingStateLoss()
            return
        }

        val uid = args.getString(ARG_UID).orEmpty()
        val name = args.getString(ARG_NAME).orEmpty().ifBlank { "User" }
        val photo = args.getString(ARG_PHOTO).orEmpty()
        val role = args.getString(ARG_ROLE).orEmpty()
        val phone = args.getString(ARG_PHONE).orEmpty()
        val groupId = args.getString(ARG_GROUP_ID).orEmpty()
        val isMe = args.getBoolean(ARG_IS_ME)
        val isAdmin = args.getBoolean(ARG_IS_ADMIN)
        val canManage = args.getBoolean(ARG_CAN_MANAGE)

        val ivPhoto = view.findViewById<CircleImageView>(R.id.ivUserSheetPhoto)
        val tvName = view.findViewById<TextView>(R.id.tvUserSheetName)
        val tvRole = view.findViewById<TextView>(R.id.tvUserSheetRole)
        val ivBadge = view.findViewById<ImageView>(R.id.ivUserSheetBadge)
        val actionMessage = view.findViewById<View>(R.id.actionUserMessage)
        val actionCall = view.findViewById<View>(R.id.actionUserCall)
        val actionShare = view.findViewById<View>(R.id.actionUserShare)
        val cardAdmin = view.findViewById<View>(R.id.cardUserAdmin)
        val rowAdmin = view.findViewById<View>(R.id.rowUserAdmin)
        val tvAdminLabel = view.findViewById<TextView>(R.id.tvUserAdminLabel)
        val rowRemove = view.findViewById<View>(R.id.rowUserRemove)

        tvName.text = if (isMe) "$name (You)" else name
        tvRole.text = memberRoleLabel(role)
        BadgeRepository.bind(ivBadge, role)

        if (photo.isBlank()) {
            ivPhoto.setImageResource(R.drawable.ic_default_profile)
        } else {
            Glide.with(this)
                .load(photo)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(ivPhoto)
        }

        val openProfile = View.OnClickListener {
            UserProfileActivity.open(requireContext(), uid)
            dismiss()
        }
        ivPhoto.setOnClickListener(openProfile)
        tvName.setOnClickListener(openProfile)

        actionMessage.visibility = if (isMe) View.GONE else View.VISIBLE
        actionCall.visibility = if (isMe) View.GONE else View.VISIBLE

        actionMessage.setOnClickListener {
            ChatActivity.open(requireContext(), uid)
            dismiss()
        }

        actionCall.setOnClickListener {
            val number = phone.trim()
            if (number.isEmpty()) {
                toast("No phone number available")
                return@setOnClickListener
            }
            try {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
            } catch (e: ActivityNotFoundException) {
                toast("No dialer app found")
            }
        }

        actionShare.setOnClickListener {
            val manager = requireActivity().supportFragmentManager
            dismiss()
            ShareBottomSheet.show(manager, PROFILE_LINK_BASE + uid)
        }

        cardAdmin.visibility = if (canManage && groupId.isNotBlank()) View.VISIBLE else View.GONE
        tvAdminLabel.text = if (isAdmin) "Remove admin" else "Make admin"

        rowAdmin.setOnClickListener { toggleAdmin(groupId, uid, isAdmin) }
        rowRemove.setOnClickListener { confirmRemove(groupId, uid, name) }
    }

    private fun toast(message: String) {
        val ctx = context ?: return
        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
    }

    private fun toggleAdmin(groupId: String, uid: String, isAdmin: Boolean) {
        val appContext = requireContext().applicationContext
        val change = if (isAdmin) FieldValue.arrayRemove(uid) else FieldValue.arrayUnion(uid)
        FirebaseUtils.groupDoc(groupId).update("admin", change)
            .addOnSuccessListener {
                Toast.makeText(
                    appContext,
                    if (isAdmin) "Admin removed" else "Made admin",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .addOnFailureListener {
                Toast.makeText(appContext, "Failed to update admin", Toast.LENGTH_SHORT).show()
            }
        dismiss()
    }

    private fun confirmRemove(groupId: String, uid: String, name: String) {
        AlertDialog.Builder(requireContext())
            .setTitle("Remove from group?")
            .setMessage("$name will be removed from this group.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ -> removeFromGroup(groupId, uid) }
            .show()
    }

    private fun removeFromGroup(groupId: String, uid: String) {
        val appContext = requireContext().applicationContext
        val updates = HashMap<String, Any>()
        updates["uid"] = FieldValue.arrayRemove(uid)
        updates["admin"] = FieldValue.arrayRemove(uid)
        FirebaseUtils.groupDoc(groupId).update(updates)
            .addOnSuccessListener {
                Toast.makeText(appContext, "Removed from group", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener {
                Toast.makeText(appContext, "Failed to remove member", Toast.LENGTH_SHORT).show()
            }
        dismiss()
    }
}