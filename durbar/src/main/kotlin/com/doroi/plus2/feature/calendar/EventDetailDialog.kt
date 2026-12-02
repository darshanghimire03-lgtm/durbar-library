package com.doroi.plus2.feature.calendar

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.BsDate
import com.doroi.plus2.data.model.CalendarEvent
import com.doroi.plus2.data.model.CalendarType
import com.doroi.plus2.data.model.NepaliMonths
import com.doroi.plus2.data.model.timeText

object EventDetailDialog {

    fun show(
        context: Context,
        event: CalendarEvent,
        canManage: Boolean,
        onEdit: () -> Unit,
        onDelete: () -> Unit,
        isToday: Boolean = false,
        onDismiss: () -> Unit = {}
    ) {
        val eventType = event.resolveType()
        if (isToday && (eventType == CalendarType.FESTIVAL || eventType == CalendarType.NATIONAL_DAY)) {
            showCelebration(context, event, onDismiss)
            return
        }

        val density = context.resources.displayMetrics.density
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_event_detail, null)

        val type = eventType
        val accent = type.color

        val layoutHeader = view.findViewById<View>(R.id.layoutEventHeader)
        val tvBadge = view.findViewById<TextView>(R.id.tvEventBadge)
        val ivBadgePhoto = view.findViewById<ImageView>(R.id.ivEventPhoto)
        val tvCategory = view.findViewById<TextView>(R.id.tvEventCategory)
        val btnClose = view.findViewById<View>(R.id.btnEventClose)
        val tvTitle = view.findViewById<TextView>(R.id.tvEventTitle)
        val tvDate = view.findViewById<TextView>(R.id.tvEventDate)
        val layoutTime = view.findViewById<View>(R.id.layoutEventTime)
        val tvTime = view.findViewById<TextView>(R.id.tvEventTime)
        val layoutSubjects = view.findViewById<View>(R.id.layoutEventSubjects)
        val tvSubjectsLabel = view.findViewById<TextView>(R.id.tvEventSubjectsLabel)
        val tvSubjects = view.findViewById<TextView>(R.id.tvEventSubjects)
        val layoutDesc = view.findViewById<View>(R.id.layoutEventDesc)
        val tvDesc = view.findViewById<TextView>(R.id.tvEventDesc)
        val layoutManage = view.findViewById<View>(R.id.layoutManageButtons)
        val btnDelete = view.findViewById<View>(R.id.btnEventDelete)
        val btnEdit = view.findViewById<View>(R.id.btnEventEdit)
        val btnDone = view.findViewById<View>(R.id.btnEventDone)

        val topRadius = 28 * density
        val headerBackground = GradientDrawable()
        headerBackground.setColor(ColorUtils.setAlphaComponent(accent, 36))
        headerBackground.cornerRadii = floatArrayOf(
            topRadius, topRadius, topRadius, topRadius, 0f, 0f, 0f, 0f
        )
        layoutHeader.background = headerBackground

        val badgeBackground = GradientDrawable()
        badgeBackground.setColor(accent)
        badgeBackground.cornerRadius = 18 * density
        tvBadge.background = badgeBackground

        if (event.photoUrl.isBlank()) {
            ivBadgePhoto.visibility = View.GONE
            tvBadge.text = type.label.take(1).uppercase()
        } else {
            tvBadge.text = ""
            val photoBackground = GradientDrawable()
            photoBackground.setColor(accent)
            photoBackground.cornerRadius = 18 * density
            ivBadgePhoto.background = photoBackground
            ivBadgePhoto.clipToOutline = true
            ivBadgePhoto.visibility = View.VISIBLE
            Glide.with(context).load(event.photoUrl).centerCrop().into(ivBadgePhoto)
        }

        val pillBackground = GradientDrawable()
        pillBackground.setColor(Color.WHITE)
        pillBackground.cornerRadius = 20 * density
        tvCategory.background = pillBackground
        tvCategory.setTextColor(accent)
        tvCategory.text = if (isToday) "Today · ${type.label}" else type.label

        tvTitle.text = event.title

        val dateText = rangeTextWithoutYear(event)
        tvDate.text = if (type == CalendarType.NATIONAL_DAY) {
            "$dateText · every year"
        } else {
            dateText
        }

        val time = event.timeText()
        if (time.isBlank()) {
            layoutTime.visibility = View.GONE
        } else {
            layoutTime.visibility = View.VISIBLE
            tvTime.text = time
        }

        if (event.subjects.isEmpty()) {
            layoutSubjects.visibility = View.GONE
        } else {
            layoutSubjects.visibility = View.VISIBLE
            tvSubjectsLabel.text = if (event.subjects.size == 1) "Subject" else "Subjects"
            tvSubjects.text = event.subjects.joinToString(", ")
        }

        if (event.description.isBlank()) {
            layoutDesc.visibility = View.GONE
        } else {
            layoutDesc.visibility = View.VISIBLE
            tvDesc.text = event.description
        }

        layoutManage.visibility = if (canManage) View.VISIBLE else View.GONE
        btnDone.visibility = if (canManage) View.GONE else View.VISIBLE

        val dialog = AlertDialog.Builder(context).setView(view).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnDismissListener { onDismiss() }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnDone.setOnClickListener { dialog.dismiss() }
        btnEdit.setOnClickListener {
            dialog.dismiss()
            onEdit()
        }
        btnDelete.setOnClickListener {
            dialog.dismiss()
            onDelete()
        }

        dialog.show()

        val screenWidth = context.resources.displayMetrics.widthPixels
        val width = (screenWidth - 48 * density).toInt().coerceAtMost((420 * density).toInt())
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun rangeTextWithoutYear(event: CalendarEvent): String {
        val start = BsDate.fromKey(event.startKey)
        val end = BsDate.fromKey(maxOf(event.startKey, event.endKey))
        fun part(date: BsDate) = "${NepaliMonths.name(date.month)} ${date.day}"
        return if (start.key() == end.key()) {
            part(start)
        } else {
            "${part(start)} - ${part(end)}"
        }
    }

    private fun showCelebration(
        context: Context,
        event: CalendarEvent,
        onDismiss: () -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_event_celebration, null)

        val type = event.resolveType()
        val accent = type.color

        val ivBlur = view.findViewById<ImageView>(R.id.ivCelebrationBlur)
        val viewFade = view.findViewById<View>(R.id.viewCelebrationFade)
        val btnClose = view.findViewById<View>(R.id.btnCelebrationClose)
        val cardPhoto = view.findViewById<FrameLayout>(R.id.cardCelebration)
        val ivPhoto = view.findViewById<ImageView>(R.id.ivCelebrationPhoto)
        val tvLetter = view.findViewById<TextView>(R.id.tvCelebrationLetter)
        val tvMonth = view.findViewById<TextView>(R.id.tvCelebrationMonth)
        val tvDay = view.findViewById<TextView>(R.id.tvCelebrationDay)
        val tvTitle = view.findViewById<TextView>(R.id.tvCelebrationTitle)
        val tvDesc = view.findViewById<TextView>(R.id.tvCelebrationDesc)

        val screenWidth = context.resources.displayMetrics.widthPixels
        val dialogSize = (screenWidth - 48 * density).toInt().coerceAtMost((360 * density).toInt())
        val cardSize = (dialogSize * 0.34f).toInt()

        val cardParams = cardPhoto.layoutParams
        cardParams.width = cardSize
        cardParams.height = cardSize
        cardPhoto.layoutParams = cardParams

        val fade = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                0x40FFFFFF,
                0x1AFFFFFF,
                0x1AFFFFFF,
                0x66FFFFFF,
                0xB3FFFFFF.toInt()
            )
        )
        viewFade.background = fade

        ivPhoto.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(target: View, outline: Outline) {
                outline.setRoundRect(0, 0, target.width, target.height, 22 * density)
            }
        }
        ivPhoto.clipToOutline = true

        if (event.photoUrl.isBlank()) {
            ivPhoto.visibility = View.GONE
            ivBlur.setBackgroundColor(ColorUtils.setAlphaComponent(accent, 0x55))
            val letterBackground = GradientDrawable()
            letterBackground.setColor(accent)
            letterBackground.cornerRadius = 22 * density
            tvLetter.background = letterBackground
            tvLetter.text = type.label.take(1).uppercase()
            tvLetter.visibility = View.VISIBLE
        } else {
            ivPhoto.visibility = View.VISIBLE
            tvLetter.visibility = View.GONE
            Glide.with(context).load(event.photoUrl).centerCrop().into(ivPhoto)
            Glide.with(context).load(event.photoUrl).override(24, 24).centerCrop().into(ivBlur)
            ivBlur.scaleX = 2.2f
            ivBlur.scaleY = 2.2f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ivBlur.setRenderEffect(
                    RenderEffect.createBlurEffect(25f, 25f, Shader.TileMode.CLAMP)
                )
            }
        }

        val start = BsDate.fromKey(event.startKey)
        tvMonth.text = NepaliMonths.name(start.month)
        tvDay.text = start.day.toString()
        tvTitle.text = event.title

        if (event.description.isBlank()) {
            tvDesc.visibility = View.GONE
        } else {
            tvDesc.visibility = View.VISIBLE
            tvDesc.text = event.description
        }

        val dialog = AlertDialog.Builder(context).setView(view).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setOnDismissListener { onDismiss() }
        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
        dialog.window?.setLayout(dialogSize, dialogSize)
        dialog.window?.setGravity(Gravity.CENTER)
    }
}