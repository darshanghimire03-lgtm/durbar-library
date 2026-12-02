package com.doroi.plus2.feature.chat.adapter

import android.graphics.Color
import android.util.TypedValue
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
import com.doroi.plus2.core.util.EmojiUtils
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.feature.chat.helpers.LinkText
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.android.material.card.MaterialCardView
import de.hdodenhof.circleimageview.CircleImageView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MessageRow(
    val message: Message,
    val mine: Boolean,
    val replied: Message? = null,
    val repliedName: String = "",
    val header: String? = null,
    val senderPhoto: String = ""
)

class MessageAdapter(
    private val onLongClick: (MessageRow) -> Unit = {},
    private val onCancel: (MessageRow) -> Unit = {},
    private val onAvatarClick: () -> Unit = {}
) : ListAdapter<MessageRow, RecyclerView.ViewHolder>(Diff) {

    companion object {
        const val TYPE_RECEIVED_TEXT = 0
        const val TYPE_SENT_TEXT = 1
        const val TYPE_RECEIVED_IMAGE = 2
        const val TYPE_SENT_IMAGE = 3
        const val TYPE_DATE_HEADER = 4

        private const val SEEN_COLOR = "#FF53BDEB"
        private const val GREY_COLOR = "#FF667781"
        private const val WHITE_COLOR = "#FFFFFFFF"

        fun isSentType(viewType: Int): Boolean = viewType == TYPE_SENT_TEXT || viewType == TYPE_SENT_IMAGE
    }

    object Diff : DiffUtil.ItemCallback<MessageRow>() {
        override fun areItemsTheSame(a: MessageRow, b: MessageRow) = a.message.id == b.message.id
        override fun areContentsTheSame(a: MessageRow, b: MessageRow) = a == b
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val root: LinearLayout? = v.findViewById(R.id.imgRoot)
        val card: MaterialCardView? = v.findViewById(R.id.cardImg)
        val bubble: View? = v.findViewById(R.id.bubble)
        val photo: CircleImageView? = v.findViewById(R.id.ivSenderPhoto)
        val image: ImageView? = v.findViewById(R.id.ivMsgImage)
        val collage: View? = v.findViewById(R.id.llCollage)
        val c1: ImageView? = v.findViewById(R.id.ivC1)
        val c2: ImageView? = v.findViewById(R.id.ivC2)
        val c3: ImageView? = v.findViewById(R.id.ivC3)
        val frC3: View? = v.findViewById(R.id.frC3)
        val more: TextView? = v.findViewById(R.id.tvMore)
        val upload: View? = v.findViewById(R.id.flUpload)
        val cancel: View? = v.findViewById(R.id.ivCancelUpload)
        val text: TextView = v.findViewById(R.id.tvMsgText)
        val time: TextView = v.findViewById(R.id.tvMsgTime)
        val tick: ImageView? = v.findViewById(R.id.ivMsgTick)
        val replyBlock: View = v.findViewById(R.id.replyBlock)
        val replyName: TextView = v.findViewById(R.id.tvReplyName)
        val replyText: TextView = v.findViewById(R.id.tvReplyText)
    }

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        val label: TextView = v.findViewById(R.id.tvDateHeader)
    }

    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    override fun getItemViewType(position: Int): Int {
        val row = getItem(position)
        if (row.header != null) return TYPE_DATE_HEADER
        val hasImage = row.message.imgUrl.isNotBlank()
        return when {
            hasImage && row.mine -> TYPE_SENT_IMAGE
            hasImage -> TYPE_RECEIVED_IMAGE
            row.mine -> TYPE_SENT_TEXT
            else -> TYPE_RECEIVED_TEXT
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        if (viewType == TYPE_DATE_HEADER) {
            return HeaderVH(inflater.inflate(R.layout.item_date_header, parent, false))
        }
        val layout = when (viewType) {
            TYPE_SENT_TEXT -> R.layout.item_message_sent
            TYPE_RECEIVED_TEXT -> R.layout.item_message_received
            else -> R.layout.item_img
        }
        return VH(inflater.inflate(layout, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        when (holder) {
            is HeaderVH -> holder.label.text = row.header.orEmpty()
            is VH -> bindMessage(holder, row)
        }
    }

    private fun bindAvatar(holder: VH, row: MessageRow) {
        val photo = holder.photo ?: return
        if (row.mine) {
            Glide.with(holder.itemView).clear(photo)
            photo.visibility = View.GONE
            return
        }
        photo.visibility = View.VISIBLE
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
        photo.setOnClickListener { onAvatarClick() }
    }

    private fun bindMessage(holder: VH, row: MessageRow) {
        val message = row.message
        val mine = row.mine
        val context = holder.itemView.context
        val density = context.resources.displayMetrics.density
        val isImage = holder.card != null

        val longClick = View.OnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                getItem(pos)?.let { onLongClick(it) }
            }
            true
        }
        holder.itemView.setOnLongClickListener(longClick)
        holder.bubble?.setOnLongClickListener(longClick)
        holder.card?.setOnLongClickListener(longClick)

        bindAvatar(holder, row)

        if (isImage) {
            val side = (10 * density).toInt()
            val far = (56 * density).toInt()
            val top = (2 * density).toInt()
            holder.root?.gravity = if (mine) Gravity.END else Gravity.START
            holder.root?.setPadding(
                if (mine) far else side,
                top,
                if (mine) side else far,
                top
            )
            holder.card?.setCardBackgroundColor(
                ContextCompat.getColor(context, if (mine) R.color.icon_bg_light else R.color.white)
            )
        }

        val emojiCount = if (!isImage && message.replyTo.isBlank()) {
            EmojiUtils.bigEmojiCount(message.text)
        } else {
            0
        }

        val bubble = holder.bubble
        if (bubble != null) {
            if (emojiCount > 0) {
                bubble.background = null
                bubble.setPadding(
                    (4 * density).toInt(),
                    (2 * density).toInt(),
                    (4 * density).toInt(),
                    (2 * density).toInt()
                )
                holder.text.setTextSize(TypedValue.COMPLEX_UNIT_SP, EmojiUtils.sizeSp(emojiCount))
            } else {
                bubble.setBackgroundResource(
                    if (mine) R.drawable.bg_chat_sent_bubble else R.drawable.bg_chat_received_bubble
                )
                bubble.setPadding(
                    (10 * density).toInt(),
                    (6 * density).toInt(),
                    (8 * density).toInt(),
                    (4 * density).toInt()
                )
                holder.text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            }
        }

        if (message.text.isBlank()) {
            holder.text.visibility = View.GONE
        } else {
            holder.text.visibility = View.VISIBLE
            LinkText.bind(holder.text, message.text, longClick)
        }

        val image = holder.image
        if (image != null) {
            val urls = message.img.filter { it.isNotBlank() }
            val open: (Int) -> Unit = open@{ index ->
                if (message.uploading) return@open
                PhotoActivity.start(
                    holder.itemView.context,
                    urls,
                    index,
                    PhotoActivity.SOURCE_POST
                )
            }
            if (urls.size <= 1) {
                holder.collage?.visibility = View.GONE
                image.visibility = View.VISIBLE
                Glide.with(holder.itemView).load(message.imgUrl).dontTransform().into(image)
                image.setOnLongClickListener(longClick)
                image.setOnClickListener { open(0) }
            } else {
                image.visibility = View.GONE
                Glide.with(holder.itemView).clear(image)
                holder.collage?.visibility = View.VISIBLE
                val slots = listOfNotNull(holder.c1, holder.c2, holder.c3)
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
                holder.frC3?.visibility = if (urls.size >= 3) View.VISIBLE else View.GONE
                val extra = urls.size - 3
                val more = holder.more
                if (more != null) {
                    if (extra > 0) {
                        more.visibility = View.VISIBLE
                        more.text = "+$extra"
                        more.setOnClickListener { open(2) }
                        more.setOnLongClickListener(longClick)
                    } else {
                        more.visibility = View.GONE
                    }
                }
            }
        }

        val upload = holder.upload
        if (upload != null) {
            upload.visibility = if (message.uploading) View.VISIBLE else View.GONE
            holder.cancel?.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    getItem(pos)?.let { onCancel(it) }
                }
            }
        }

        if (message.replyTo.isBlank()) {
            holder.replyBlock.visibility = View.GONE
        } else {
            holder.replyBlock.visibility = View.VISIBLE
            val replied = row.replied
            if (replied == null) {
                holder.replyName.text = "Reply"
                holder.replyText.text = "Message unavailable"
            } else {
                holder.replyName.text = row.repliedName
                holder.replyText.text = replied.text.ifBlank { "Photo" }
            }
        }

        val clock = timeFormat.format(Date(message.sentAt))
        holder.time.text = if (message.editedAt > 0L) "edited $clock" else clock

        val tick = holder.tick
        if (tick != null) {
            if (!mine) {
                tick.visibility = View.GONE
            } else {
                tick.visibility = View.VISIBLE
                val idle = Color.parseColor(if (isImage) WHITE_COLOR else GREY_COLOR)
                when {
                    message.uploading -> {
                        tick.setImageResource(R.drawable.ic_msg_pending)
                        tick.setColorFilter(idle)
                    }
                    message.isSeen -> {
                        tick.setImageResource(R.drawable.ic_tick_double)
                        tick.setColorFilter(Color.parseColor(SEEN_COLOR))
                    }
                    message.isDelivered -> {
                        tick.setImageResource(R.drawable.ic_tick_double)
                        tick.setColorFilter(idle)
                    }
                    else -> {
                        tick.setImageResource(R.drawable.ic_tick_single)
                        tick.setColorFilter(idle)
                    }
                }
            }
        }
    }
}