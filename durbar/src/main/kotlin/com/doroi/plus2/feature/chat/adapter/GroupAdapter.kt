package com.doroi.plus2.feature.chat.adapter

import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.feature.chat.helpers.LinkText
import com.doroi.plus2.feature.chat.helpers.MentionText
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.android.material.card.MaterialCardView
import de.hdodenhof.circleimageview.CircleImageView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GroupRow(
    val message: Message,
    val mine: Boolean,
    val senderName: String = "",
    val senderPhoto: String = "",
    val replied: Message? = null,
    val repliedName: String = "",
    val tick: Int = 0,
    val header: String? = null
)

class GroupAdapter(
    private val onLongClick: (GroupRow) -> Unit = {},
    private val onSenderClick: (String) -> Unit = {},
    private val onTickClick: (GroupRow) -> Unit = {},
    private val onCancel: (GroupRow) -> Unit = {},
    private val mentionNames: () -> List<String> = { emptyList() }
) : ListAdapter<GroupRow, RecyclerView.ViewHolder>(Diff) {

    companion object {
        const val TICK_SENT = 0
        const val TICK_PARTIAL = 1
        const val TICK_ALL = 2

        private const val SEEN_COLOR = "#FF53BDEB"
        private const val GREY_COLOR = "#FF667781"
        private const val WHITE_COLOR = "#FFFFFFFF"

        private val NAME_COLORS = intArrayOf(
            Color.parseColor("#FF1E88E5"),
            Color.parseColor("#FF8E24AA"),
            Color.parseColor("#FF00897B"),
            Color.parseColor("#FFE65100"),
            Color.parseColor("#FFD81B60"),
            Color.parseColor("#FF5E35B1"),
            Color.parseColor("#FF43A047"),
            Color.parseColor("#FFC62828")
        )

        private fun nameColor(senderId: String): Int =
            NAME_COLORS[(senderId.hashCode() and Int.MAX_VALUE) % NAME_COLORS.size]
    }

    object Diff : DiffUtil.ItemCallback<GroupRow>() {
        override fun areItemsTheSame(a: GroupRow, b: GroupRow) = a.message.id == b.message.id
        override fun areContentsTheSame(a: GroupRow, b: GroupRow) = a == b
    }

    class SentVH(v: View) : RecyclerView.ViewHolder(v) {
        val bubble: View = v.findViewById(R.id.bubble)
        val replyBlock: View = v.findViewById(R.id.replyBlock)
        val replyName: TextView = v.findViewById(R.id.tvReplyName)
        val replyText: TextView = v.findViewById(R.id.tvReplyText)
        val text: TextView = v.findViewById(R.id.tvMsgText)
        val time: TextView = v.findViewById(R.id.tvMsgTime)
        val tick: ImageView = v.findViewById(R.id.ivMsgTick)
    }

    class RecvVH(v: View) : RecyclerView.ViewHolder(v) {
        val photo: CircleImageView = v.findViewById(R.id.ivSenderPhoto)
        val bubble: View = v.findViewById(R.id.bubble)
        val sender: TextView = v.findViewById(R.id.tvSenderName)
        val replyBlock: View = v.findViewById(R.id.replyBlock)
        val replyName: TextView = v.findViewById(R.id.tvReplyName)
        val replyText: TextView = v.findViewById(R.id.tvReplyText)
        val text: TextView = v.findViewById(R.id.tvMsgText)
        val time: TextView = v.findViewById(R.id.tvMsgTime)
    }

    class ImgVH(v: View) : RecyclerView.ViewHolder(v) {
        val root: LinearLayout = v.findViewById(R.id.imgRoot)
        val photo: CircleImageView = v.findViewById(R.id.ivSenderPhoto)
        val card: MaterialCardView = v.findViewById(R.id.cardImg)
        val sender: TextView = v.findViewById(R.id.tvSenderName)
        val replyBlock: View = v.findViewById(R.id.replyBlock)
        val replyName: TextView = v.findViewById(R.id.tvReplyName)
        val replyText: TextView = v.findViewById(R.id.tvReplyText)
        val image: ImageView = v.findViewById(R.id.ivMsgImage)
        val collage: View = v.findViewById(R.id.llCollage)
        val c1: ImageView = v.findViewById(R.id.ivC1)
        val c2: ImageView = v.findViewById(R.id.ivC2)
        val c3: ImageView = v.findViewById(R.id.ivC3)
        val frC3: View = v.findViewById(R.id.frC3)
        val more: TextView = v.findViewById(R.id.tvMore)
        val upload: View = v.findViewById(R.id.flUpload)
        val cancel: View = v.findViewById(R.id.ivCancelUpload)
        val text: TextView = v.findViewById(R.id.tvMsgText)
        val time: TextView = v.findViewById(R.id.tvMsgTime)
        val tick: ImageView = v.findViewById(R.id.ivMsgTick)
    }

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        val label: TextView = v.findViewById(R.id.tvDateHeader)
    }

    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    private fun clockOf(message: Message): String {
        val clock = timeFormat.format(Date(message.sentAt))
        return if (message.editedAt > 0L) "edited $clock" else clock
    }

    override fun getItemViewType(position: Int): Int {
        val row = getItem(position)
        if (row.header != null) return MessageAdapter.TYPE_DATE_HEADER
        val hasImage = row.message.img.any { it.isNotBlank() }
        return when {
            hasImage && row.mine -> MessageAdapter.TYPE_SENT_IMAGE
            hasImage -> MessageAdapter.TYPE_RECEIVED_IMAGE
            row.mine -> MessageAdapter.TYPE_SENT_TEXT
            else -> MessageAdapter.TYPE_RECEIVED_TEXT
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            MessageAdapter.TYPE_DATE_HEADER ->
                HeaderVH(inflater.inflate(R.layout.item_date_header, parent, false))
            MessageAdapter.TYPE_SENT_TEXT ->
                SentVH(inflater.inflate(R.layout.item_msg_group_sent, parent, false))
            MessageAdapter.TYPE_RECEIVED_TEXT ->
                RecvVH(inflater.inflate(R.layout.item_msg_group_recv, parent, false))
            else ->
                ImgVH(inflater.inflate(R.layout.item_group_img, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        when (holder) {
            is HeaderVH -> holder.label.text = row.header.orEmpty()
            is SentVH -> bindSent(holder, row)
            is RecvVH -> bindRecv(holder, row)
            is ImgVH -> bindImage(holder, row)
        }
    }

    private fun longClickFor(holder: RecyclerView.ViewHolder) = View.OnLongClickListener {
        val pos = holder.bindingAdapterPosition
        if (pos != RecyclerView.NO_POSITION) {
            getItem(pos)?.let { onLongClick(it) }
        }
        true
    }

    private fun bindReply(row: GroupRow, block: View, name: TextView, text: TextView) {
        if (row.message.replyTo.isBlank()) {
            block.visibility = View.GONE
            return
        }
        block.visibility = View.VISIBLE
        val replied = row.replied
        if (replied == null) {
            name.text = "Reply"
            text.text = "Message unavailable"
        } else {
            name.text = row.repliedName
            text.text = replied.text.ifBlank { "Photo" }
        }
    }

    private fun bindText(text: TextView, message: Message, longClick: View.OnLongClickListener) {
        if (message.text.isBlank()) {
            text.visibility = View.GONE
        } else {
            text.visibility = View.VISIBLE
            LinkText.bind(text, message.text, longClick)
            MentionText.apply(text, mentionNames())
        }
    }

    private fun bindAvatar(photo: CircleImageView, row: GroupRow, holder: RecyclerView.ViewHolder) {
        val senderId = row.message.senderId
        if (row.senderPhoto.isBlank()) {
            Glide.with(holder.itemView).clear(photo)
            photo.setImageResource(R.drawable.ic_default_profile)
        } else {
            Glide.with(holder.itemView)
                .load(row.senderPhoto)
                .placeholder(R.drawable.ic_default_profile)
                .error(R.drawable.ic_default_profile)
                .into(photo)
        }
        photo.setOnClickListener { onSenderClick(senderId) }
    }

    private fun applyTick(tick: ImageView, row: GroupRow, idleColor: String) {
        tick.visibility = View.VISIBLE
        if (row.message.uploading) {
            tick.setImageResource(R.drawable.ic_msg_pending)
            tick.setColorFilter(Color.parseColor(idleColor))
            return
        }
        when (row.tick) {
            TICK_ALL -> {
                tick.setImageResource(R.drawable.ic_tick_double)
                tick.setColorFilter(Color.parseColor(SEEN_COLOR))
            }
            TICK_PARTIAL -> {
                tick.setImageResource(R.drawable.ic_tick_double)
                tick.setColorFilter(Color.parseColor(idleColor))
            }
            else -> {
                tick.setImageResource(R.drawable.ic_tick_single)
                tick.setColorFilter(Color.parseColor(idleColor))
            }
        }
    }

    private fun bindSent(holder: SentVH, row: GroupRow) {
        val longClick = longClickFor(holder)
        holder.itemView.setOnLongClickListener(longClick)
        holder.bubble.setOnLongClickListener(longClick)

        bindText(holder.text, row.message, longClick)
        bindReply(row, holder.replyBlock, holder.replyName, holder.replyText)
        holder.time.text = clockOf(row.message)

        applyTick(holder.tick, row, GREY_COLOR)
        holder.tick.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                getItem(pos)?.let { onTickClick(it) }
            }
        }
    }

    private fun bindRecv(holder: RecvVH, row: GroupRow) {
        val longClick = longClickFor(holder)
        holder.itemView.setOnLongClickListener(longClick)
        holder.bubble.setOnLongClickListener(longClick)

        holder.sender.text = row.senderName.ifBlank { "User" }
        holder.sender.setTextColor(nameColor(row.message.senderId))
        bindAvatar(holder.photo, row, holder)

        bindText(holder.text, row.message, longClick)
        bindReply(row, holder.replyBlock, holder.replyName, holder.replyText)
        holder.time.text = clockOf(row.message)
    }

    private fun bindImage(holder: ImgVH, row: GroupRow) {
        val message = row.message
        val mine = row.mine
        val context = holder.itemView.context
        val density = context.resources.displayMetrics.density
        val longClick = longClickFor(holder)

        holder.itemView.setOnLongClickListener(longClick)
        holder.card.setOnLongClickListener(longClick)

        val side = (10 * density).toInt()
        val far = (56 * density).toInt()
        val top = (2 * density).toInt()
        holder.root.gravity = if (mine) Gravity.END else Gravity.START
        holder.root.setPadding(
            if (mine) far else side,
            top,
            if (mine) side else far,
            top
        )
        holder.card.setCardBackgroundColor(
            ContextCompat.getColor(context, if (mine) R.color.icon_bg_light else R.color.white)
        )

        if (mine) {
            holder.photo.visibility = View.GONE
            holder.sender.visibility = View.GONE
        } else {
            holder.photo.visibility = View.VISIBLE
            holder.sender.visibility = View.VISIBLE
            holder.sender.text = row.senderName.ifBlank { "User" }
            holder.sender.setTextColor(nameColor(message.senderId))
            bindAvatar(holder.photo, row, holder)
        }

        bindReply(row, holder.replyBlock, holder.replyName, holder.replyText)
        bindText(holder.text, message, longClick)

        val urls = message.img.filter { it.isNotBlank() }
        val open: (Int) -> Unit = open@{ index ->
            if (message.uploading) return@open
            PhotoActivity.start(context, urls, index, PhotoActivity.SOURCE_POST)
        }

        if (urls.size <= 1) {
            holder.collage.visibility = View.GONE
            holder.image.visibility = View.VISIBLE
            Glide.with(holder.itemView).load(urls.firstOrNull()).dontTransform().into(holder.image)
            holder.image.setOnLongClickListener(longClick)
            holder.image.setOnClickListener { open(0) }
        } else {
            holder.image.visibility = View.GONE
            Glide.with(holder.itemView).clear(holder.image)
            holder.collage.visibility = View.VISIBLE

            val slots = listOf(holder.c1, holder.c2, holder.c3)
            slots.forEachIndexed { index, view ->
                if (index < urls.size) {
                    view.visibility = View.VISIBLE
                    Glide.with(holder.itemView).load(urls[index]).centerCrop().into(view)
                    view.setOnClickListener { open(index) }
                    view.setOnLongClickListener(longClick)
                } else {
                    view.visibility = View.GONE
                }
            }
            holder.frC3.visibility = if (urls.size >= 3) View.VISIBLE else View.GONE

            val extra = urls.size - 3
            if (extra > 0) {
                holder.more.visibility = View.VISIBLE
                holder.more.text = "+$extra"
                holder.more.setOnClickListener { open(2) }
                holder.more.setOnLongClickListener(longClick)
            } else {
                holder.more.visibility = View.GONE
            }
        }

        holder.upload.visibility = if (message.uploading) View.VISIBLE else View.GONE
        holder.cancel.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                getItem(pos)?.let { onCancel(it) }
            }
        }

        holder.time.text = clockOf(message)

        if (!mine) {
            holder.tick.visibility = View.GONE
        } else {
            applyTick(holder.tick, row, WHITE_COLOR)
            holder.tick.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && !message.uploading) {
                    getItem(pos)?.let { onTickClick(it) }
                }
            }
        }
    }
}