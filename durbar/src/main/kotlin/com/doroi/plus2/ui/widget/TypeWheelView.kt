package com.doroi.plus2.ui.widget

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

class TypeWheelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val density = resources.displayMetrics.density
    private val itemHeight = (36 * density).toInt()
    private val visibleRows = 3

    private val highlight = View(context)
    private val recycler = RecyclerView(context)
    private val wheelLayoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
    private val snapHelper = LinearSnapHelper()
    private val wheelAdapter = WheelAdapter()

    private var items: List<String> = emptyList()
    private var centerPosition = 0

    var selectedIndex = 0
        private set

    var onSelected: ((Int) -> Unit)? = null

    init {
        val highlightParams = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            itemHeight,
            Gravity.CENTER_VERTICAL
        )
        addView(highlight, highlightParams)
        setAccent(Color.parseColor("#1E3A8A"))

        recycler.layoutManager = wheelLayoutManager
        recycler.adapter = wheelAdapter
        recycler.clipToPadding = false
        recycler.setPadding(0, itemHeight, 0, itemHeight)
        recycler.overScrollMode = OVER_SCROLL_NEVER
        recycler.itemAnimator = null
        recycler.isNestedScrollingEnabled = false
        snapHelper.attachToRecyclerView(recycler)
        addView(
            recycler,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updateAppearance()
                val position = currentCenter()
                if (position != RecyclerView.NO_POSITION && position != centerPosition) {
                    centerPosition = position
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) commitSelection()
            }
        })

        recycler.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateAppearance() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val height = if (mode == MeasureSpec.EXACTLY) size else itemHeight * visibleRows
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pad = ((h - itemHeight) / 2).coerceAtLeast(0)
        recycler.setPadding(0, pad, 0, pad)
        wheelLayoutManager.scrollToPositionWithOffset(selectedIndex, 0)
        recycler.post { updateAppearance() }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return false
    }

    fun setAccent(color: Int) {
        val background = GradientDrawable()
        background.cornerRadius = 12 * density
        background.setColor(ColorUtils.setAlphaComponent(color, 0x24))
        highlight.background = background
    }

    fun setItems(newItems: List<String>, selected: Int) {
        items = newItems
        selectedIndex = selected.coerceIn(0, (newItems.size - 1).coerceAtLeast(0))
        centerPosition = selectedIndex
        wheelAdapter.notifyDataSetChanged()
        wheelLayoutManager.scrollToPositionWithOffset(selectedIndex, 0)
        recycler.post { updateAppearance() }
    }

    private fun currentCenter(): Int {
        val snapView = snapHelper.findSnapView(wheelLayoutManager) ?: return RecyclerView.NO_POSITION
        return recycler.getChildAdapterPosition(snapView)
    }

    private fun commitSelection() {
        val position = currentCenter()
        if (position == RecyclerView.NO_POSITION) return
        centerPosition = position
        if (position != selectedIndex) {
            selectedIndex = position
            onSelected?.invoke(position)
        }
    }

    private fun smoothTo(position: Int) {
        val scroller = object : LinearSmoothScroller(context) {
            override fun getVerticalSnapPreference(): Int = SNAP_TO_START
        }
        scroller.targetPosition = position
        wheelLayoutManager.startSmoothScroll(scroller)
    }

    private fun updateAppearance() {
        val centerY = recycler.paddingTop +
            (recycler.height - recycler.paddingTop - recycler.paddingBottom) / 2f
        for (i in 0 until recycler.childCount) {
            val child = recycler.getChildAt(i)
            val childCenter = (child.top + child.bottom) / 2f
            val distance = (abs(childCenter - centerY) / itemHeight).coerceAtMost(1f)
            child.alpha = 1f - 0.65f * distance
            val scale = 1f - 0.1f * distance
            child.scaleX = scale
            child.scaleY = scale
        }
    }

    private class WheelHolder(view: TextView) : RecyclerView.ViewHolder(view) {
        val label: TextView = view
    }

    private inner class WheelAdapter : RecyclerView.Adapter<WheelHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WheelHolder {
            val label = TextView(parent.context)
            label.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                itemHeight
            )
            label.gravity = Gravity.CENTER
            label.textSize = 15f
            label.maxLines = 1
            label.setTypeface(label.typeface, Typeface.BOLD)
            label.setTextColor(Color.parseColor("#0A1A3D"))
            return WheelHolder(label)
        }

        override fun onBindViewHolder(holder: WheelHolder, position: Int) {
            holder.label.text = items[position]
            holder.itemView.setOnClickListener { smoothTo(position) }
        }

        override fun getItemCount(): Int = items.size
    }
}