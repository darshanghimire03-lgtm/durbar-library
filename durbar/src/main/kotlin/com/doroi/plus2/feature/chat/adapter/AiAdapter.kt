package com.doroi.plus2.feature.chat.adapter

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.doroi.plus2.R
import com.doroi.plus2.feature.chat.helpers.AiSource
import com.doroi.plus2.feature.chat.helpers.LinkText
import com.doroi.plus2.feature.chat.helpers.SourceParser
import com.doroi.plus2.feature.chat.markdown.MarkdownRenderer
import com.doroi.plus2.feature.viewer.PhotoActivity
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AiAdapter(
    private val onLongClick: (MessageRow) -> Unit = {}
) : ListAdapter<MessageRow, RecyclerView.ViewHolder>(MessageAdapter.Diff) {

    companion object {
        const val TYPE_AI = 5

        private const val LIVE_ID = "ai_live"
        private const val AI_WIDTH = 0.95f
        private const val MAX_SOURCES = 5
    }

    class BotVH(v: View) : RecyclerView.ViewHolder(v) {
        val body: LinearLayout = v.findViewById(R.id.aiBody)
        val status: TextView = v.findViewById(R.id.tvBotStatus)
        val container: LinearLayout = v.findViewById(R.id.messageContainer)
        val image: ImageView = v.findViewById(R.id.ivAiImage)
        val sources: LinearLayout = v.findViewById(R.id.sourcesContainer)
    }

    class UserVH(v: View) : RecyclerView.ViewHolder(v) {
        val root: LinearLayout? = v.findViewById(R.id.imgRoot)
        val card: MaterialCardView? = v.findViewById(R.id.cardImg)
        val bubble: View? = v.findViewById(R.id.bubble)
        val image: ImageView? = v.findViewById(R.id.ivMsgImage)
        val collage: View? = v.findViewById(R.id.llCollage)
        val c1: ImageView? = v.findViewById(R.id.ivC1)
        val c2: ImageView? = v.findViewById(R.id.ivC2)
        val c3: ImageView? = v.findViewById(R.id.ivC3)
        val frC3: View? = v.findViewById(R.id.frC3)
        val more: TextView? = v.findViewById(R.id.tvMore)
        val text: TextView = v.findViewById(R.id.tvMsgText)
        val time: TextView = v.findViewById(R.id.tvMsgTime)
        val tick: ImageView? = v.findViewById(R.id.ivMsgTick)
        val replyBlock: View? = v.findViewById(R.id.replyBlock)
    }

    class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        val label: TextView = v.findViewById(R.id.tvDateHeader)
    }

    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    override fun getItemViewType(position: Int): Int {
        val row = getItem(position)
        return when {
            row.header != null -> MessageAdapter.TYPE_DATE_HEADER
            !row.mine -> TYPE_AI
            row.message.imgUrl.isNotBlank() -> MessageAdapter.TYPE_SENT_IMAGE
            else -> MessageAdapter.TYPE_SENT_TEXT
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            MessageAdapter.TYPE_DATE_HEADER ->
                HeaderVH(inflater.inflate(R.layout.item_date_header, parent, false))
            TYPE_AI -> {
                val holder = BotVH(inflater.inflate(R.layout.item_ai_message, parent, false))
                val width = (parent.resources.displayMetrics.widthPixels * AI_WIDTH).toInt()
                holder.body.layoutParams = holder.body.layoutParams.apply { this.width = width }
                holder
            }
            MessageAdapter.TYPE_SENT_IMAGE ->
                UserVH(inflater.inflate(R.layout.item_img, parent, false))
            else ->
                UserVH(inflater.inflate(R.layout.item_message_sent, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = getItem(position)
        when (holder) {
            is HeaderVH -> holder.label.text = row.header.orEmpty()
            is BotVH -> bindBot(holder, row)
            is UserVH -> bindUser(holder, row)
        }
    }

    private fun longClickFor(holder: RecyclerView.ViewHolder) = View.OnLongClickListener {
        val pos = holder.bindingAdapterPosition
        if (pos != RecyclerView.NO_POSITION) {
            getItem(pos)?.let { onLongClick(it) }
        }
        true
    }

    private fun bindUser(holder: UserVH, row: MessageRow) {
        val message = row.message
        val context = holder.itemView.context
        val density = context.resources.displayMetrics.density
        val longClick = longClickFor(holder)

        holder.itemView.setOnLongClickListener(longClick)
        holder.bubble?.setOnLongClickListener(longClick)
        holder.card?.setOnLongClickListener(longClick)

        if (holder.card != null) {
            val side = (10 * density).toInt()
            val far = (56 * density).toInt()
            val top = (2 * density).toInt()
            holder.root?.gravity = Gravity.END
            holder.root?.setPadding(far, top, side, top)
            holder.card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.icon_bg_light))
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
            val open: (Int) -> Unit = { index ->
                PhotoActivity.start(context, urls, index, PhotoActivity.SOURCE_POST)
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

        holder.replyBlock?.visibility = View.GONE
        holder.tick?.visibility = View.GONE
        holder.time.text = timeFormat.format(Date(message.sentAt))
    }

    private fun bindBot(holder: BotVH, row: MessageRow) {
        val message = row.message
        val context = holder.itemView.context
        val longClick = longClickFor(holder)
        holder.itemView.setOnLongClickListener(longClick)

        val statusOnly = message.id == LIVE_ID && !message.isDelivered
        if (statusOnly) {
            holder.status.visibility = View.VISIBLE
            holder.status.text = message.text
            MarkdownRenderer.render(holder.container, "")
            holder.container.visibility = View.GONE
            holder.sources.removeAllViews()
            holder.sources.visibility = View.GONE
        } else {
            holder.status.visibility = View.GONE
            val (body, sources) = SourceParser.split(SourceParser.clean(message.text))
            if (body.isBlank()) {
                MarkdownRenderer.render(holder.container, "")
                holder.container.visibility = View.GONE
            } else {
                holder.container.visibility = View.VISIBLE
                MarkdownRenderer.render(holder.container, body)
            }
            bindSources(holder.sources, sources)
        }

        routeLongClicks(holder.body, longClick)

        if (message.imgUrl.isBlank()) {
            holder.image.visibility = View.GONE
        } else {
            holder.image.visibility = View.VISIBLE
            val radius = (14 * context.resources.displayMetrics.density).toInt()
            Glide.with(holder.itemView)
                .load(message.imgUrl)
                .transform(CenterCrop(), RoundedCorners(radius))
                .into(holder.image)
            holder.image.setOnClickListener {
                PhotoActivity.start(context, listOf(message.imgUrl), 0, PhotoActivity.SOURCE_POST)
            }
            holder.image.setOnLongClickListener(longClick)
        }
    }

    private fun routeLongClicks(view: View, listener: View.OnLongClickListener) {
        if (view is TextView) {
            val spanned = view.text as? Spanned
            val hasLinks = spanned != null &&
                spanned.getSpans(0, spanned.length, ClickableSpan::class.java).isNotEmpty()
            view.setTextIsSelectable(false)
            if (hasLinks) view.movementMethod = LinkMovementMethod.getInstance()
        }
        view.setOnLongClickListener(listener)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) routeLongClicks(view.getChildAt(i), listener)
        }
    }

    private fun bindSources(container: LinearLayout, sources: List<AiSource>) {
        container.removeAllViews()
        if (sources.isEmpty()) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        val context = container.context
        val density = context.resources.displayMetrics.density
        val size = (28 * density).toInt()
        val gap = (6 * density).toInt()
        val pad = (4 * density).toInt()

        sources.take(MAX_SOURCES).forEach { source ->
            val icon = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = gap }
                setBackgroundResource(R.drawable.bg_ai_source_icon)
                setPadding(pad, pad, pad, pad)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = SourceParser.host(source.url).ifBlank { "Source" }
                isClickable = true
                isFocusable = true
                setOnClickListener { openUrl(context, source.url) }
            }
            val favicon = SourceParser.faviconUrl(source.url)
            if (favicon == null) {
                icon.setImageResource(R.drawable.ic_ai_web)
            } else {
                Glide.with(context)
                    .load(favicon)
                    .placeholder(R.drawable.ic_ai_web)
                    .error(R.drawable.ic_ai_web)
                    .circleCrop()
                    .dontAnimate()
                    .into(icon)
            }
            container.addView(icon)
        }

        val extra = sources.size - MAX_SOURCES
        if (extra > 0) {
            container.addView(TextView(context).apply {
                text = "+$extra"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.ai_muted))
            })
        }
    }

    private fun openUrl(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app found to open this link", Toast.LENGTH_SHORT).show()
        }
    }
}