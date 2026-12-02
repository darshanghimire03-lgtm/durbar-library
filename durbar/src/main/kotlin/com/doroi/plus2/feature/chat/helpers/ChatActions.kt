package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.ImageViewCompat
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.ChatItem
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.repository.LocalChatStore
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.firestore.FieldValue

object ChatActions {

    private class Option(
        val label: String,
        val icon: Int,
        val danger: Boolean,
        val run: () -> Unit
    )

    fun show(context: Context, item: ChatItem, group: Group?, me: String, onChanged: () -> Unit) {
        val options = ArrayList<Option>()
        when {
            item.isAi -> {
                options.add(
                    Option("Delete conversation", R.drawable.ic_delete, true) {
                        confirmDeleteAi(context, me, onChanged)
                    }
                )
            }
            item.isGroup -> {
                options.add(
                    Option("Delete conversation", R.drawable.ic_delete, true) {
                        confirmDeleteGroup(context, item, me, onChanged)
                    }
                )
                options.add(muteOption(context, item, onChanged))
                options.add(
                    Option("Leave group", R.drawable.ic_logout, true) {
                        confirmLeave(context, item, group, me, onChanged)
                    }
                )
            }
            else -> {
                if (item.chatId.isNotBlank()) {
                    options.add(
                        Option("Delete conversation", R.drawable.ic_delete, true) {
                            confirmDeleteDirect(context, item, me, onChanged)
                        }
                    )
                    if (item.markedUnread) {
                        options.add(
                            Option("Mark as read", R.drawable.ic_check_circle, false) {
                                ChatPrefs.setMarkedUnread(context, item.uid, false)
                                onChanged()
                            }
                        )
                    } else if (item.unreadCount == 0) {
                        options.add(
                            Option("Mark as unread", R.drawable.ic_check_circle, false) {
                                ChatPrefs.setMarkedUnread(context, item.uid, true)
                                onChanged()
                            }
                        )
                    }
                }
                options.add(muteOption(context, item, onChanged))
                if (item.chatId.isNotBlank()) {
                    options.add(
                        Option("Clear chat", R.drawable.ic_delete_trash, true) {
                            confirmClear(context, item, me, onChanged)
                        }
                    )
                }
            }
        }

        present(context, item.name, options)
    }

    private fun present(context: Context, title: String, options: List<Option>) {
        val sheet = BottomSheetDialog(context, R.style.AppBottomSheetDialogTheme)
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.bottom_sheet_chat_actions, null)

        view.findViewById<TextView>(R.id.tvChatActionsTitle).text = title
        view.findViewById<View>(R.id.btnChatActionsCancel).setOnClickListener { sheet.dismiss() }

        val list = view.findViewById<LinearLayout>(R.id.llChatActions)
        options.forEach { option ->
            val row = inflater.inflate(R.layout.item_chat_action, list, false)
            val tile = row.findViewById<View>(R.id.flChatActionIcon)
            val icon = row.findViewById<ImageView>(R.id.ivChatActionIcon)
            val label = row.findViewById<TextView>(R.id.tvChatActionLabel)
            val color = context.getColor(if (option.danger) R.color.brand_red else R.color.navy_blue)

            label.text = option.label
            label.setTextColor(color)
            icon.setImageResource(option.icon)
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(color))
            tile.setBackgroundResource(
                if (option.danger) R.drawable.bg_sheet_icon_tile_red else R.drawable.bg_sheet_icon_tile
            )
            row.setOnClickListener {
                sheet.dismiss()
                option.run()
            }
            list.addView(row)
        }

        sheet.setContentView(view)
        sheet.behavior.setShouldRemoveExpandedCorners(false)
        sheet.behavior.skipCollapsed = true
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    private fun muteOption(context: Context, item: ChatItem, onChanged: () -> Unit): Option =
        Option(
            if (item.muted) "Unmute" else "Mute",
            if (item.muted) R.drawable.ic_cd_bell else R.drawable.ic_cd_bell_off,
            false
        ) {
            val muted = !item.muted
            ChatPrefs.setMuted(context, item.uid, muted)
            toast(context, if (muted) "Notifications muted" else "Notifications turned on")
            onChanged()
        }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun confirmDeleteAi(context: Context, me: String, onChanged: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle("Delete conversation?")
            .setMessage("Your chat with Durbar AI will be deleted from this device.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                AiChatStore.clear(context, me)
                toast(context, "Conversation deleted")
                onChanged()
            }
            .show()
    }

    private fun confirmDeleteGroup(context: Context, item: ChatItem, me: String, onChanged: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle("Delete conversation?")
            .setMessage("Messages in this group will be cleared for you. You will stay in the group.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                wipeGroup(context, me, item.uid, true)
                toast(context, "Conversation deleted")
                onChanged()
            }
            .show()
    }

    private fun confirmLeave(
        context: Context,
        item: ChatItem,
        group: Group?,
        me: String,
        onChanged: () -> Unit
    ) {
        AlertDialog.Builder(context)
            .setTitle("Leave group?")
            .setMessage("You will no longer receive messages from \"${item.name}\".")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Leave") { _, _ -> leaveGroup(context, item, group, me, onChanged) }
            .show()
    }

    private fun leaveGroup(
        context: Context,
        item: ChatItem,
        group: Group?,
        me: String,
        onChanged: () -> Unit
    ) {
        if (group == null) {
            toast(context, "Group not found")
            return
        }
        val remaining = group.uid.filter { it != me }
        val ref = FirebaseUtils.groupDoc(group.groupId)

        val task = if (remaining.isEmpty()) {
            ref.delete()
        } else {
            val admins = group.admin.filter { it != me }
            val updates = HashMap<String, Any>()
            updates["uid"] = FieldValue.arrayRemove(me)
            updates["admin"] = if (admins.isEmpty()) listOf(remaining.first()) else FieldValue.arrayRemove(me)
            ref.update(updates)
        }

        task
            .addOnSuccessListener {
                LocalChatStore.get(context, me).deleteGroupMessages(group.groupId)
                ChatPrefs.forget(context, group.groupId)
                toast(context, "You left the group")
                onChanged()
            }
            .addOnFailureListener {
                toast(context, "Failed to leave group")
            }
    }

    fun wipeDirect(
        context: Context,
        me: String,
        chatId: String,
        otherUid: String,
        removeRow: Boolean,
        onDone: () -> Unit
    ) {
        val store = LocalChatStore.get(context, me)
        store.loadMessages(chatId, 0L) { list ->
            val chat = FirebaseDatabase.getInstance().getReference("chats").child(chatId)
            list.forEach { message ->
                store.hideMessage(message.id)
                if (message.senderId != me && !message.isSeen) {
                    chat.child(message.id).child("isSeen").setValue(true)
                }
            }
            ChatPrefs.setClearedAt(context, chatId, if (removeRow) 0L else System.currentTimeMillis())
            ChatPrefs.setMarkedUnread(context, otherUid, false)
            onDone()
        }
    }

    fun wipeGroup(context: Context, me: String, groupId: String, removeRow: Boolean) {
        val now = System.currentTimeMillis()
        ChatPrefs.setHiddenAt(context, groupId, now)
        ChatPrefs.setClearedAt(context, groupId, if (removeRow) 0L else now)
        LocalChatStore.get(context, me).deleteGroupMessages(groupId)
    }

    private fun confirmDeleteDirect(context: Context, item: ChatItem, me: String, onChanged: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle("Delete conversation?")
            .setMessage("The conversation will be deleted from this device only. The other person keeps their copy.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteDirect(context, item, me, onChanged) }
            .show()
    }

    private fun deleteDirect(context: Context, item: ChatItem, me: String, onChanged: () -> Unit) {
        if (item.chatId.isBlank()) {
            toast(context, "No conversation to delete")
            return
        }
        wipeDirect(context, me, item.chatId, item.uid, true) {
            toast(context, "Conversation deleted")
            onChanged()
        }
    }

    private fun confirmClear(context: Context, item: ChatItem, me: String, onChanged: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle("Clear chat?")
            .setMessage("All messages will be removed from this device. The other person keeps their copy.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ -> clearDirect(context, item, me, onChanged) }
            .show()
    }

    private fun clearDirect(context: Context, item: ChatItem, me: String, onChanged: () -> Unit) {
        wipeDirect(context, me, item.chatId, item.uid, false) {
            toast(context, "Chat cleared")
            onChanged()
        }
    }
}