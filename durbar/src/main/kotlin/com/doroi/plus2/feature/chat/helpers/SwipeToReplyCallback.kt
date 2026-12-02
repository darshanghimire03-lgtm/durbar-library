package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import kotlin.math.abs
import kotlin.math.min
import com.doroi.plus2.feature.chat.adapter.MessageAdapter

class SwipeToReplyCallback(
    context: Context,
    private val onReply: (Int) -> Unit,
    private val onForward: (Int) -> Unit
) : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {

    private val density = context.resources.displayMetrics.density
    private val maxSwipe = 72f * density
    private val trigger = 56f * density
    private val circleRadius = 16f * density
    private val iconHalf = 9f * density
    private val iconOffset = 28f * density

    private val replyIcon = ContextCompat.getDrawable(context, R.drawable.ic_chat_reply)?.mutate()
    private val forwardIcon = ContextCompat.getDrawable(context, R.drawable.ic_chat_forward)?.mutate()

    private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDDE1E6.toInt()
    }

    private var triggered = false
    private var triggeredDirection = 0

    override fun getSwipeDirs(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ): Int {
        if (viewHolder.itemViewType == MessageAdapter.TYPE_DATE_HEADER) return 0
        return ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
    }

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean = false

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 10f

    override fun getSwipeEscapeVelocity(defaultValue: Float): Float = Float.MAX_VALUE

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            return
        }

        val direction = if (dX >= 0f) 1 else -1
        val distance = min(abs(dX), maxSwipe)
        val clamped = distance * direction
        val sent = MessageAdapter.isSentType(viewHolder.itemViewType)
        val replyDirection = if (sent) -1 else 1

        if (isCurrentlyActive) {
            val reached = distance >= trigger
            if (reached && !triggered) {
                viewHolder.itemView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            triggered = reached
            triggeredDirection = direction
        } else if (triggered) {
            triggered = false
            val position = viewHolder.bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) {
                if (triggeredDirection == replyDirection) onReply(position) else onForward(position)
            }
        }

        val icon = if (direction == replyDirection) replyIcon else forwardIcon
        drawIcon(c, viewHolder.itemView, direction, distance, icon)

        super.onChildDraw(c, recyclerView, viewHolder, clamped, dY, actionState, isCurrentlyActive)
    }

    private fun drawIcon(
        c: Canvas,
        itemView: View,
        direction: Int,
        distance: Float,
        drawable: Drawable?
    ) {
        val progress = (distance / trigger).coerceIn(0f, 1f)
        if (progress <= 0f) return

        val cy = (itemView.top + itemView.bottom) / 2f
        val cx = if (direction > 0) itemView.left + iconOffset else itemView.right - iconOffset

        circlePaint.alpha = (255 * progress).toInt()
        c.drawCircle(cx, cy, circleRadius * progress, circlePaint)

        val icon = drawable ?: return
        val half = (iconHalf * progress).toInt()
        icon.setBounds(
            (cx - half).toInt(),
            (cy - half).toInt(),
            (cx + half).toInt(),
            (cy + half).toInt()
        )
        icon.alpha = (255 * progress).toInt()
        icon.draw(c)
    }
}