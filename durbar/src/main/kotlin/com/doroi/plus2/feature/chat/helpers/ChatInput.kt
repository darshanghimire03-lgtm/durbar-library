package com.doroi.plus2.feature.chat.helpers

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import com.doroi.plus2.R

class ChatInput(
    private val activity: ComponentActivity,
    private val input: EditText,
    private val send: ImageView,
    private val onSend: () -> Unit
) {

    var onStop: (() -> Unit)? = null

    private var busy = false
    private var extra = false

    private val speech = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                val current = input.text.toString()
                val joined = if (current.isBlank()) spoken else current.trimEnd() + " " + spoken
                input.setText(joined)
                input.setSelection(joined.length)
            }
        }
    }

    init {
        input.doAfterTextChanged { refresh() }
        send.setOnClickListener { click() }
        refresh()
    }

    fun setBusy(value: Boolean) {
        busy = value
        refresh()
    }

    fun setExtra(value: Boolean) {
        extra = value
        refresh()
    }

    private fun isEmpty(): Boolean = input.text.isNullOrBlank() && !extra

    private fun click() {
        when {
            busy -> onStop?.invoke()
            isEmpty() -> startVoice()
            else -> onSend()
        }
    }

    private fun startVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now")
        try {
            speech.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, "Voice input isn't available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    fun refresh() {
        when {
            busy -> {
                send.setImageResource(R.drawable.ic_chat_stop)
                send.contentDescription = "Stop"
            }
            isEmpty() -> {
                send.setImageResource(R.drawable.ic_chat_mic)
                send.contentDescription = "Voice input"
            }
            else -> {
                send.setImageResource(R.drawable.ic_chat_send_up)
                send.contentDescription = "Send"
            }
        }
    }
}