package com.doroi.plus2.feature.chat.ui

import android.net.Uri
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.Message
import com.google.firebase.database.FirebaseDatabase

const val MAX_PHOTOS = 10

abstract class ModeAdapter(protected val host: ChatActivity) {

    class Outgoing(var message: Message) {
        var cancelled = false
    }

    protected val me: String get() = host.me
    protected val targetId: String get() = host.targetId

    protected val outgoing = ArrayList<Outgoing>()

    open val maxPhotos: Int = MAX_PHOTOS
    open val isBusy: Boolean get() = false

    abstract val delete: DeleteAdapter

    abstract fun setup()
    abstract fun send()
    abstract fun menuItems(): List<Pair<String, () -> Unit>>

    open fun onHeaderClick() {}
    open fun onResume() {}
    open fun onPause() {}
    open fun onDestroy() {}

    protected open fun renderOutgoing() {}

    protected fun closeItem(): Pair<String, () -> Unit> = "Close chat" to { host.finish() }

    protected fun newMessageId(): String =
        FirebaseDatabase.getInstance().reference.push().key ?: System.currentTimeMillis().toString()

    protected fun cancelOutgoing(messageId: String) {
        val entry = outgoing.firstOrNull { it.message.id == messageId } ?: return
        entry.cancelled = true
        outgoing.remove(entry)
        renderOutgoing()
    }

    protected fun dropOutgoing(entry: Outgoing) {
        if (outgoing.remove(entry)) renderOutgoing()
    }

    protected fun dropOutgoingLater(entry: Outgoing) {
        host.rvMessages.postDelayed({
            if (host.isDestroyed) return@postDelayed
            dropOutgoing(entry)
        }, 3000L)
    }

    protected fun uploadAll(
        uris: List<Uri>,
        entry: Outgoing,
        onFail: (String) -> Unit,
        onDone: (List<String>) -> Unit,
        index: Int = 0,
        out: ArrayList<String> = ArrayList()
    ) {
        if (entry.cancelled || host.isDestroyed) return
        if (index >= uris.size) {
            onDone(out)
            return
        }
        UploadHelper.uploadImage(host, uris[index], object : UploadHelper.UploadCallback {
            override fun onSuccess(url: String) {
                host.runOnUiThread {
                    if (entry.cancelled || host.isDestroyed) return@runOnUiThread
                    out.add(url)
                    uploadAll(uris, entry, onFail, onDone, index + 1, out)
                }
            }

            override fun onFailure(error: String) {
                host.runOnUiThread {
                    if (entry.cancelled || host.isDestroyed) return@runOnUiThread
                    onFail(error)
                }
            }
        })
    }
}