package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog

object MessageActionSheet {

    class Option(
        val label: String,
        val destructive: Boolean = false,
        val action: () -> Unit
    )

    fun show(context: Context, options: List<Option>) {
        if (options.isEmpty()) return

        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val dialog = BottomSheetDialog(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(12))
        }

        val ripple = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)

        fun row(label: String, color: Int, bold: Boolean, onClick: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                setTextColor(color)
                textSize = 16f
                if (bold) setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(24), 0, dp(24), 0)
                minHeight = dp(52)
                setBackgroundResource(ripple.resourceId)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    onClick()
                }
            }

        options.forEach { option ->
            val color = if (option.destructive) Color.parseColor("#FFD93025") else Color.parseColor("#FF0A1A3D")
            root.addView(
                row(option.label, color, false, option.action),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            )
        }

        val divider = View(context).apply { setBackgroundColor(Color.parseColor("#FFE6E8EB")) }
        root.addView(
            divider,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        )

        root.addView(
            row("Cancel", Color.parseColor("#FF54656F"), true) {},
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        dialog.setContentView(root)
        dialog.show()
    }
}