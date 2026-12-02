package com.doroi.plus2.ui.widget

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.doroi.plus2.R

class CountedInputLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    companion object {
        const val MAX_LENGTH = 200
    }

    override fun onFinishInflate() {
        super.onFinishInflate()

        val input = findViewById<EditText>(R.id.etEventDescription) ?: return
        val counter = findViewById<TextView>(R.id.tvDescCount) ?: return

        counter.text = "${input.text?.length ?: 0}/$MAX_LENGTH"

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                counter.text = "${s?.length ?: 0}/$MAX_LENGTH"
            }
        })
    }
}