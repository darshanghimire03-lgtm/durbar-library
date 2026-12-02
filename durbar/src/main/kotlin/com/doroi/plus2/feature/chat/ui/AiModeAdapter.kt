package com.doroi.plus2.feature.chat.ui

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.work.WorkManager
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.chat.adapter.AiAdapter
import com.doroi.plus2.feature.chat.adapter.MessageRow
import com.doroi.plus2.feature.chat.api.AiClient
import com.doroi.plus2.feature.chat.api.AiEvent
import com.doroi.plus2.feature.chat.api.AiProfile
import com.doroi.plus2.feature.chat.api.AiReplyWorker
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.doroi.plus2.feature.chat.helpers.ChatDates
import com.doroi.plus2.feature.chat.helpers.MessageBottomSheet
import com.doroi.plus2.feature.chat.helpers.SourceParser
import com.doroi.plus2.notifications.MessageNotificationHelper
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class AiModeAdapter(host: ChatActivity) : ModeAdapter(host) {

    private companion object {
        const val WELCOME_ID = "ai_welcome"
        const val LIVE_ID = "ai_live"
        const val FLUSH_MILLIS = 70L
        const val THINKING = "Thinking…"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val flush = Runnable {
        flushScheduled = false
        render(false)
    }

    private val messages = ArrayList<AiChatStore.Msg>()
    private val buffer = StringBuilder()
    private var aiAdapter: AiAdapter? = null
    private var firstName = ""
    private var profile: AiProfile? = null
    private var status = THINKING
    private var busy = false
    private var discardReply = false
    private var handedOff = false
    private var observing = false
    private var sendJob: Job? = null
    private var flushScheduled = false
    private var welcomeAt = 0L
    private var liveAt = 0L

    override val isBusy: Boolean get() = busy

    override val delete: DeleteAdapter = AiDeleteAdapter(
        host,
        messages,
        { busy },
        { clearChat() },
        {
            persist()
            render(false)
        }
    )

    override fun setup() {
        host.btnCall.visibility = View.GONE
        host.ivPhoto.setImageResource(R.drawable.ic_ai_avatar)
        host.tvName.text = "Durbar AI"
        host.tvSub.text = "AI assistant"
        host.tvSub.visibility = View.VISIBLE
        host.etMessage.hint = "Ask anything…"

        val adapter = AiAdapter { row -> showActions(row) }
        aiAdapter = adapter
        host.rvMessages.adapter = adapter
        (host.rvMessages.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        host.input.onStop = { stopRequest() }

        welcomeAt = System.currentTimeMillis()
        messages.addAll(AiChatStore.load(host, me))
        loadProfile()
        resumeHandoff()
        render(true)
    }

    override fun onResume() {
        ChatActivity.activeOtherUid = AiChatStore.UID
        MessageNotificationHelper.clear(host, AiChatStore.UID)
        if (handedOff) {
            if (AiChatStore.inflight(host, me) == null) finishHandoff() else observeWork()
        }
    }

    override fun onPause() {
        if (ChatActivity.activeOtherUid == AiChatStore.UID) ChatActivity.activeOtherUid = ""
        handOff()
    }

    override fun onDestroy() {
        handler.removeCallbacks(flush)
    }

    override fun menuItems(): List<Pair<String, () -> Unit>> = listOf(
        "Clear chat" to { delete.clearAll() },
        closeItem()
    )

    override fun send() {
        if (busy) return
        val text = host.etMessage.text.toString().trim()
        val uris = host.pendingUris
        if (text.isEmpty() && uris.isEmpty()) return
        host.etMessage.setText("")
        host.clearPending()
        startRequest(text, uris)
    }

    private fun loadProfile() {
        FirebaseUtils.userDoc(me).get().addOnSuccessListener { snap ->
            if (host.isDestroyed) return@addOnSuccessListener
            val user = snap.toObject(User::class.java) ?: return@addOnSuccessListener
            profile = AiProfile(user.fullName, user.role, user.classLevel, user.section)
            firstName = user.fullName.trim().substringBefore(" ")
            if (messages.isEmpty() && !busy) render(false)
        }
    }

    private fun reloadFromStore() {
        messages.clear()
        messages.addAll(AiChatStore.load(host, me))
    }

    private fun stopRequest() {
        if (handedOff) {
            AiReplyWorker.cancel(host, me)
            AiChatStore.clearInflight(host, me)
            handedOff = false
            busy = false
            host.input.setBusy(false)
            reloadFromStore()
            render(true)
        } else {
            sendJob?.cancel()
        }
    }

    private fun handOff() {
        if (!busy || handedOff) return
        val userMessage = messages.lastOrNull { it.isUser } ?: return
        if (userMessage.images.any { !it.startsWith("http") }) return

        persist()
        val p = profile
        AiChatStore.setInflight(
            host,
            me,
            AiChatStore.Inflight(
                text = userMessage.text,
                images = userMessage.images,
                at = userMessage.at,
                fullName = p?.fullName.orEmpty(),
                role = p?.role.orEmpty(),
                classLevel = p?.classLevel.orEmpty(),
                section = p?.section.orEmpty()
            )
        )
        handedOff = true
        handler.removeCallbacks(flush)
        flushScheduled = false
        buffer.setLength(0)
        status = THINKING
        sendJob?.cancel()
        AiReplyWorker.enqueue(host, me)
    }

    private fun resumeHandoff() {
        val inflight = AiChatStore.inflight(host, me) ?: return
        handedOff = true
        busy = true
        status = THINKING
        liveAt = inflight.at
        host.input.setBusy(true)
        observeWork()
    }

    private fun observeWork() {
        if (observing) return
        observing = true
        WorkManager.getInstance(host)
            .getWorkInfosForUniqueWorkLiveData(AiReplyWorker.uniqueName(me))
            .observe(host) { infos ->
                if (!handedOff) return@observe
                val noInflight = AiChatStore.inflight(host, me) == null
                val allFinished = infos.isNotEmpty() && infos.all { it.state.isFinished }
                if (noInflight || allFinished) finishHandoff()
            }
    }

    private fun finishHandoff() {
        if (!handedOff) return
        handedOff = false
        busy = false
        AiChatStore.clearInflight(host, me)
        reloadFromStore()
        host.input.setBusy(false)
        render(true)
    }

    private fun clearChat() {
        if (handedOff) {
            AiReplyWorker.cancel(host, me)
            AiChatStore.clearInflight(host, me)
            handedOff = false
            busy = false
            host.input.setBusy(false)
        } else if (busy) {
            discardReply = true
            sendJob?.cancel()
        }
        messages.clear()
        AiChatStore.clear(host, me)
        render(true)
    }

    private fun showActions(row: MessageRow) {
        if (row.header != null || row.message.id == WELCOME_ID || row.message.id == LIVE_ID) return
        val message = row.message
        val body = SourceParser.split(SourceParser.clean(message.text)).first.trim()
            .ifBlank { message.text.trim() }
        val images = message.img.filter { it.startsWith("http") }
        if (body.isBlank() && images.isEmpty()) return

        val copyAction: (() -> Unit)? = if (body.isBlank()) null else ({ host.copyText(body) })

        MessageBottomSheet.show(
            fragmentManager = host.supportFragmentManager,
            who = if (row.mine) "You" else "Durbar AI",
            text = body,
            imgUrl = images.firstOrNull().orEmpty(),
            sentAt = message.sentAt,
            photoCount = images.size,
            actions = MessageBottomSheet.Actions(
                onForward = { ForwardActivity.start(host, body, images) },
                onCopy = copyAction,
                onDeleteForMe = delete.forMe(message),
                deleteLabel = delete.forMeLabel
            )
        )
    }

    private suspend fun upload(uri: Uri): String = suspendCancellableCoroutine { cont ->
        UploadHelper.uploadImage(host, uri, object : UploadHelper.UploadCallback {
            override fun onSuccess(url: String) {
                if (cont.isActive) cont.resume(url)
            }

            override fun onFailure(error: String) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException("Upload failed: $error"))
            }
        })
    }

    private fun startRequest(text: String, uris: List<Uri>) {
        val history = messages.toList()
        val startedAt = System.currentTimeMillis()
        val userIndex = messages.size

        messages.add(AiChatStore.Msg(text, true, uris.map { it.toString() }, startedAt))
        busy = true
        discardReply = false
        buffer.setLength(0)
        status = when {
            uris.size > 1 -> "Uploading photos…"
            uris.size == 1 -> "Uploading photo…"
            else -> THINKING
        }
        liveAt = startedAt
        host.input.setBusy(true)
        render(true)

        sendJob = host.lifecycleScope.launch {
            var done: AiEvent.Done? = null
            var failure: String? = null
            try {
                var imageUrls: List<String> = emptyList()
                if (uris.isNotEmpty()) {
                    val uploaded = ArrayList<String>()
                    for (uri in uris) uploaded.add(upload(uri))
                    imageUrls = uploaded
                    if (userIndex in messages.indices) {
                        messages[userIndex] = messages[userIndex].copy(images = imageUrls)
                    }
                    status = THINKING
                    render(false)
                }
                persist()

                AiClient.stream(text, history, profile, imageUrls).collect { event ->
                    when (event) {
                        is AiEvent.Delta -> {
                            buffer.append(event.text)
                            scheduleFlush()
                        }
                        is AiEvent.Status -> {
                            if (event.text.isNotBlank()) status = event.text
                            if (buffer.isEmpty()) scheduleFlush()
                        }
                        is AiEvent.Reset -> {
                            buffer.setLength(0)
                            scheduleFlush()
                        }
                        is AiEvent.Done -> done = event
                        is AiEvent.Failure -> failure = event.message
                    }
                }
            } catch (e: CancellationException) {
                if (!handedOff) {
                    withContext(NonCancellable) { complete(null, null, buffer.toString().trim()) }
                }
                throw e
            } catch (e: Exception) {
                failure = e.message ?: "Something went wrong. Please try again."
            }
            complete(done, failure, "")
        }
    }

    private fun scheduleFlush() {
        if (flushScheduled) return
        flushScheduled = true
        handler.postDelayed(flush, FLUSH_MILLIS)
    }

    private fun complete(done: AiEvent.Done?, failure: String?, partial: String) {
        if (handedOff) return

        handler.removeCallbacks(flush)
        flushScheduled = false
        busy = false
        buffer.setLength(0)

        if (discardReply) {
            discardReply = false
            host.input.setBusy(false)
            render(true)
            return
        }

        messages.removeAll { m -> m.isUser && m.images.any { !it.startsWith("http") } }

        val replyText = done?.text?.takeIf { it.isNotBlank() } ?: partial.takeIf { it.isNotBlank() }
        val replyImage = done?.image.orEmpty()

        when {
            replyText != null || replyImage.isNotBlank() -> {
                messages.add(
                    AiChatStore.Msg(
                        replyText.orEmpty(),
                        false,
                        if (replyImage.isBlank()) emptyList() else listOf(replyImage)
                    )
                )
            }
            done != null -> host.toast("No reply. Please try again.")
            !failure.isNullOrBlank() -> host.toast(failure)
        }

        persist()
        host.input.setBusy(false)
        render(true)
    }

    private fun persist() {
        AiChatStore.save(
            host,
            me,
            messages.filter { m -> m.images.all { it.startsWith("http") } }
        )
    }

    private fun render(force: Boolean) {
        val adapter = aiAdapter ?: return
        val follow = force || !host.rvMessages.canScrollVertically(1)

        val rows = ArrayList<MessageRow>()

        if (messages.isEmpty() && !busy) {
            val greeting = if (firstName.isBlank()) {
                "Hi! I'm Durbar AI. Ask me anything."
            } else {
                "Hi $firstName! I'm Durbar AI. Ask me anything."
            }
            rows.add(
                MessageRow(
                    message = Message(
                        id = WELCOME_ID,
                        senderId = AiChatStore.UID,
                        text = greeting,
                        isSeen = true,
                        isDelivered = true,
                        sentAt = welcomeAt
                    ),
                    mine = false
                )
            )
        }

        var lastDay = Long.MIN_VALUE
        messages.forEachIndexed { index, m ->
            val day = ChatDates.dayStart(m.at)
            if (day != lastDay) {
                lastDay = day
                rows.add(
                    MessageRow(
                        message = Message(id = "date_$day"),
                        mine = false,
                        header = ChatDates.dayLabel(day)
                    )
                )
            }
            rows.add(
                MessageRow(
                    message = Message(
                        id = "ai_${m.at}_$index",
                        senderId = if (m.isUser) me else AiChatStore.UID,
                        text = m.text,
                        img = m.images,
                        isSeen = true,
                        isDelivered = true,
                        sentAt = m.at
                    ),
                    mine = m.isUser
                )
            )
        }

        if (busy) {
            val streaming = buffer.isNotEmpty()
            rows.add(
                MessageRow(
                    message = Message(
                        id = LIVE_ID,
                        senderId = AiChatStore.UID,
                        text = if (streaming) buffer.toString() else status,
                        isSeen = true,
                        isDelivered = streaming,
                        sentAt = liveAt
                    ),
                    mine = false
                )
            )
        }

        adapter.submitList(rows) {
            if (follow && rows.isNotEmpty()) {
                (host.rvMessages.layoutManager as LinearLayoutManager)
                    .scrollToPositionWithOffset(rows.size - 1, 0)
            }
        }
    }
}