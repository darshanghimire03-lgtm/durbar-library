package com.doroi.plus2.feature.calendar

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.BsDate
import com.doroi.plus2.data.model.CalendarEvent
import com.doroi.plus2.data.model.CalendarType
import com.doroi.plus2.data.model.dpPx
import com.doroi.plus2.data.model.rangeText
import com.doroi.plus2.data.model.timeText

data class DayCell(
    val day: Int,
    val key: Int,
    val eng: Int?,
    val isToday: Boolean,
    val isSaturday: Boolean,
    val events: List<CalendarEvent>,
    val isSunday: Boolean = false
)

class CalendarDayAdapter(
    private val onClick: (DayCell) -> Unit
) : RecyclerView.Adapter<CalendarDayAdapter.DayHolder>() {

    private val cells = mutableListOf<DayCell>()

    fun submit(newCells: List<DayCell>) {
        cells.clear()
        cells.addAll(newCells)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DayHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_calendar_day, parent, false)
        return DayHolder(view)
    }

    override fun onBindViewHolder(holder: DayHolder, position: Int) {
        holder.bind(cells[position])
    }

    override fun getItemCount(): Int = cells.size

    inner class DayHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDay: TextView = view.findViewById(R.id.tvCalDay)
        private val tvEng: TextView = view.findViewById(R.id.tvCalEng)
        private val ivPhoto: ImageView = view.findViewById(R.id.ivCalPhoto)
        private val viewBorder: View = view.findViewById(R.id.viewCalBorder)
        private val viewDot: View = view.findViewById(R.id.viewCalDot)
        private val ivExam: ImageView = view.findViewById(R.id.ivCalExam)

        init {
            val radius = view.context.dpPx(16).toFloat()

            ivPhoto.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(target: View, outline: Outline) {
                    outline.setRoundRect(0, 0, target.width, target.height, radius)
                }
            }
            ivPhoto.clipToOutline = true

            itemView.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(target: View, outline: Outline) {
                    outline.setRoundRect(0, 0, target.width, target.height, radius)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                itemView.outlineSpotShadowColor = Color.parseColor("#2F6BFF")
                itemView.outlineAmbientShadowColor = Color.parseColor("#2F6BFF")
            }
        }

        private fun resetOverlays() {
            Glide.with(ivPhoto).clear(ivPhoto)
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            viewBorder.visibility = View.GONE
            viewDot.visibility = View.GONE
            ivExam.visibility = View.GONE
            tvDay.setShadowLayer(0f, 0f, 0f, 0)
            itemView.elevation = 0f
            (itemView as FrameLayout).foreground = null
        }

        fun bind(cell: DayCell) {
            val context = itemView.context
            resetOverlays()

            if (cell.day == 0) {
                tvDay.text = ""
                tvEng.text = ""
                itemView.background = null
                itemView.isClickable = false
                itemView.setOnClickListener(null)
                return
            }

            val density = context.resources.displayMetrics.density
            val navy = Color.parseColor("#14224A")
            val todayFill = Color.parseColor("#1F3F7F")
            val todayBlue = Color.parseColor("#2F6BFF")
            val regularFill = Color.parseColor("#EEF3FD")
            val holidayFill = Color.parseColor("#FDECEE")
            val holidayText = Color.parseColor("#E5484D")
            val mutedEng = Color.parseColor("#9AA3B5")

            val isWeekend = cell.isSaturday || cell.isSunday

            val shown = cell.events.filter {
                !(isWeekend && it.resolveType() == CalendarType.VACATION)
            }
            val hasExam = cell.events.any { it.resolveType() == CalendarType.EXAM }
            val styled = shown.filter { it.resolveType() != CalendarType.EXAM }
            val top = styled.firstOrNull()?.resolveType()
            val photoUrl = styled.firstOrNull { it.photoUrl.isNotBlank() }?.photoUrl.orEmpty()
            val hasPhoto = photoUrl.isNotEmpty() && top != null

            val fill: Int
            val dayColor: Int
            val engColor: Int
            var strokeColor: Int? = null
            var strokeWidth = (1.5f * density).toInt().coerceAtLeast(1)
            var dotColor: Int? = null

            when {
                hasPhoto && top != null -> {
                    fill = Color.TRANSPARENT
                    dayColor = Color.WHITE
                    engColor = ColorUtils.setAlphaComponent(Color.WHITE, 0xD9)
                    strokeColor = if (cell.isToday) todayBlue else top.color
                    strokeWidth = (2f * density).toInt().coerceAtLeast(1)
                    dotColor = if (cell.isToday) Color.WHITE else top.color
                }
                cell.isToday -> {
                    fill = todayFill
                    dayColor = Color.WHITE
                    engColor = ColorUtils.setAlphaComponent(Color.WHITE, 0xB3)
                }
                top != null -> {
                    fill = ColorUtils.setAlphaComponent(top.color, 0x24)
                    dayColor = top.color
                    engColor = ColorUtils.setAlphaComponent(top.color, 0x99)
                    strokeColor = top.color
                    dotColor = top.color
                }
                isWeekend -> {
                    fill = holidayFill
                    dayColor = holidayText
                    engColor = ColorUtils.setAlphaComponent(holidayText, 0x99)
                    strokeColor = holidayText
                }
                else -> {
                    fill = regularFill
                    dayColor = navy
                    engColor = mutedEng
                }
            }

            val radius = context.dpPx(16).toFloat()

            val shape = GradientDrawable()
            shape.cornerRadius = radius
            shape.setColor(fill)
            itemView.background = shape

            val mask = GradientDrawable()
            mask.cornerRadius = radius
            mask.setColor(Color.WHITE)
            (itemView as FrameLayout).foreground = RippleDrawable(
                ColorStateList.valueOf(0x1A0A1A3D),
                null,
                mask
            )
            itemView.isClickable = true

            if (hasPhoto) {
                ivPhoto.visibility = View.VISIBLE
                ivPhoto.setColorFilter(Color.argb(95, 0, 0, 0), PorterDuff.Mode.SRC_ATOP)
                Glide.with(ivPhoto).load(photoUrl).centerCrop().into(ivPhoto)
                tvDay.setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
            }

            if (strokeColor != null) {
                val border = GradientDrawable()
                border.cornerRadius = radius
                border.setColor(Color.TRANSPARENT)
                border.setStroke(strokeWidth, strokeColor)
                viewBorder.background = border
                viewBorder.visibility = View.VISIBLE
            }

            if (dotColor != null) {
                val dot = GradientDrawable()
                dot.shape = GradientDrawable.OVAL
                dot.setColor(dotColor)
                viewDot.background = dot
                viewDot.visibility = View.VISIBLE
            }

            if (hasExam) {
                val badge = GradientDrawable()
                badge.shape = GradientDrawable.OVAL
                badge.setColor(CalendarType.EXAM.color)
                badge.setStroke(context.dpPx(2), Color.WHITE)
                ivExam.background = badge
                ivExam.visibility = View.VISIBLE
            }

            if (cell.isToday) {
                itemView.elevation = context.dpPx(6).toFloat()
            }

            tvDay.text = cell.day.toString()
            tvDay.setTextColor(dayColor)
            tvEng.text = cell.eng?.toString().orEmpty()
            tvEng.setTextColor(engColor)

            itemView.setOnClickListener { onClick(cell) }
        }
    }
}

class CalendarEventAdapter(
    private val onClick: (CalendarEvent) -> Unit
) : RecyclerView.Adapter<CalendarEventAdapter.EventHolder>() {

    private val items = mutableListOf<CalendarEvent>()

    var todayKey: Int? = null

    fun submit(newItems: List<CalendarEvent>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_calendar_event, parent, false)
        return EventHolder(view)
    }

    override fun onBindViewHolder(holder: EventHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class EventHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvBadge: TextView = view.findViewById(R.id.tvEventBadge)
        private val ivPhoto: ImageView = view.findViewById(R.id.ivEventPhoto)
        private val tvTitle: TextView = view.findViewById(R.id.tvEventTitle)
        private val tvSub: TextView = view.findViewById(R.id.tvEventSub)
        private val tvDay: TextView = view.findViewById(R.id.tvEventDay)

        init {
            ivPhoto.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(
                        0,
                        0,
                        view.width,
                        view.height,
                        view.context.dpPx(14).toFloat()
                    )
                }
            }
            ivPhoto.clipToOutline = true
        }

        fun bind(event: CalendarEvent) {
            val context = itemView.context
            val type = event.resolveType()

            val badgeBg = GradientDrawable()
            badgeBg.cornerRadius = context.dpPx(14).toFloat()
            badgeBg.setColor(type.color)
            tvBadge.background = badgeBg

            if (event.photoUrl.isNotBlank()) {
                tvBadge.text = ""
                ivPhoto.visibility = View.VISIBLE
                Glide.with(ivPhoto).load(event.photoUrl).centerCrop().into(ivPhoto)
            } else {
                Glide.with(ivPhoto).clear(ivPhoto)
                ivPhoto.setImageDrawable(null)
                ivPhoto.visibility = View.GONE
                tvBadge.text = type.label.take(1).uppercase()
            }

            tvTitle.text = event.title

            val time = event.timeText()
            val base = "${type.label} · ${event.rangeText()}"
            tvSub.text = if (type == CalendarType.EXAM && time.isNotBlank()) "$base · $time" else base

            val start = BsDate.fromKey(event.startKey)
            val end = BsDate.fromKey(maxOf(event.startKey, event.endKey))
            val today = todayKey

            if (type == CalendarType.VACATION && today != null) {
                val label = when (today) {
                    start.key() -> "Start"
                    end.key() -> "End"
                    else -> null
                }
                if (label == null) {
                    tvDay.visibility = View.GONE
                } else {
                    tvDay.visibility = View.VISIBLE
                    tvDay.text = label
                }
            } else {
                tvDay.visibility = View.VISIBLE
                tvDay.text =
                    if (end.key() != start.key() && end.month == start.month && end.year == start.year) {
                        "${start.day}-${end.day}"
                    } else {
                        start.day.toString()
                    }
            }

            val dayBg = GradientDrawable()
            dayBg.cornerRadius = context.dpPx(12).toFloat()
            dayBg.setColor(ColorUtils.setAlphaComponent(type.color, 0x1F))
            tvDay.background = dayBg
            tvDay.setTextColor(type.color)

            itemView.setOnClickListener { onClick(event) }
        }
    }
}