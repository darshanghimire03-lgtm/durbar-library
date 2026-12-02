package com.doroi.plus2.feature.chat.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.feature.chat.helpers.ChatInput
import com.doroi.plus2.feature.chat.helpers.ChatWallpaperDrawable
import com.doroi.plus2.feature.chat.helpers.MediaPanel
import com.doroi.plus2.feature.chat.helpers.SwipeToReplyCallback
import de.hdodenhof.circleimageview.CircleImageView

class ChatActivity : AppCompatActivity() {

    enum class Mode { DIRECT, GROUP, AI }

    companion object {
        const val EXPIRY_MILLIS = 24L * 60L * 60L * 1000L
        const val EDIT_WINDOW_MILLIS = 30L * 60L * 1000L
        const val DELETE_WINDOW_MILLIS = 24L * 60L * 60L * 1000L
        private const val EXTRA_UID = "extra_uid"
        private const val EXTRA_MODE = "extra_mode"

        @Volatile
        var activeOtherUid: String = ""

        fun intent(context: Context, uid: String): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_UID, uid)
                .putExtra(EXTRA_MODE, Mode.DIRECT.name)

        fun groupIntent(context: Context, groupId: String): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_UID, groupId)
                .putExtra(EXTRA_MODE, Mode.GROUP.name)

        fun aiIntent(context: Context): Intent =
            Intent(context, ChatActivity::class.java)
                .putExtra(EXTRA_MODE, Mode.AI.name)

        private fun launch(context: Context, intent: Intent) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }

        fun open(context: Context, uid: String) {
            if (uid.isBlank()) return
            launch(context, intent(context, uid))
        }

        fun openGroup(context: Context, groupId: String) {
            if (groupId.isBlank()) return
            launch(context, groupIntent(context, groupId))
        }

        fun openAi(context: Context) {
            launch(context, aiIntent(context))
        }
    }

    internal lateinit var ivPhoto: CircleImageView
    internal lateinit var tvName: TextView
    internal lateinit var tvSub: TextView
    internal lateinit var rvMessages: RecyclerView
    internal lateinit var etMessage: EditText
    internal lateinit var btnCall: ImageView
    internal lateinit var input: ChatInput

    private lateinit var mode: Mode
    private lateinit var modeAdapter: ModeAdapter
    private lateinit var mediaPanel: MediaPanel
    private lateinit var ivSend: ImageView
    private lateinit var ivAttach: ImageView
    private lateinit var btnMenu: ImageView
    private lateinit var previewBar: View
    private lateinit var ivPreview: ImageView
    private lateinit var tvPreviewCount: TextView
    private lateinit var replyBar: View
    private lateinit var tvReplyBarName: TextView
    private lateinit var tvReplyBarText: TextView

    internal var me = ""
    internal var targetId = ""
    internal var active = false
    internal var sending = false
        private set
    internal var pendingUris: List<Uri> = emptyList()
    internal var replyingTo: Message? = null
    internal var editing: Message? = null

    private var defaultHint: CharSequence? = null

    private val pickMany = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty() && editing == null) {
            setPending((pendingUris + uris).distinct().take(modeAdapter.maxPhotos))
        }
    }

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == DetailActivity.RESULT_DELETED) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat)

        mode = runCatching { Mode.valueOf(intent.getStringExtra(EXTRA_MODE).orEmpty()) }
            .getOrDefault(Mode.DIRECT)
        me = FirebaseUtils.currentUserId().orEmpty()
        targetId = intent.getStringExtra(EXTRA_UID).orEmpty()

        val invalid = me.isBlank() ||
            (mode == Mode.DIRECT && (targetId.isBlank() || me == targetId)) ||
            (mode == Mode.GROUP && targetId.isBlank())
        if (invalid) {
            finish()
            return
        }

        findViewById<View>(R.id.chatRoot).background = ChatWallpaperDrawable(this)

        ivPhoto = findViewById(R.id.ivChatPhoto)
        tvName = findViewById(R.id.tvChatName)
        tvSub = findViewById(R.id.tvChatSub)
        rvMessages = findViewById(R.id.rvMessages)
        etMessage = findViewById(R.id.etMessage)
        ivSend = findViewById(R.id.ivSend)
        ivAttach = findViewById(R.id.ivAttach)
        btnCall = findViewById(R.id.btnChatCall)
        btnMenu = findViewById(R.id.btnChatMenu)
        previewBar = findViewById(R.id.flImagePreview)
        ivPreview = findViewById(R.id.ivImagePreview)
        tvPreviewCount = findViewById(R.id.tvPreviewCount)
        replyBar = findViewById(R.id.replyBar)
        tvReplyBarName = findViewById(R.id.tvReplyBarName)
        tvReplyBarText = findViewById(R.id.tvReplyBarText)

        rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        input = ChatInput(this, etMessage, ivSend) { modeAdapter.send() }

        findViewById<View>(R.id.btnChatBack).setOnClickListener { finish() }
        findViewById<View>(R.id.ivRemovePreview).setOnClickListener { clearPending() }
        findViewById<View>(R.id.ivReplyBarClose).setOnClickListener { clearReply() }
        ivAttach.setOnClickListener { toggleMedia() }
        etMessage.setOnClickListener { showKeyboard() }
        btnMenu.setOnClickListener { showMenu(it) }
        ivPhoto.setOnClickListener { modeAdapter.onHeaderClick() }
        tvName.setOnClickListener { modeAdapter.onHeaderClick() }

        modeAdapter = when (mode) {
            Mode.DIRECT -> ChatModeAdapter(this)
            Mode.GROUP -> GroupModeAdapter(this)
            Mode.AI -> AiModeAdapter(this)
        }
        modeAdapter.setup()

        mediaPanel = MediaPanel(
            activity = this,
            maxSelect = modeAdapter.maxPhotos,
            onSend = { uris -> sendPhotos(uris) },
            onBrowse = { pickMany.launch("image/*") }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (mediaPanel.isShowing) {
                    mediaPanel.hide()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        defaultHint = etMessage.hint
    }

    override fun onResume() {
        super.onResume()
        active = true
        if (::modeAdapter.isInitialized) modeAdapter.onResume()
    }

    override fun onPause() {
        super.onPause()
        active = false
        if (::modeAdapter.isInitialized) modeAdapter.onPause()
    }

    override fun onDestroy() {
        if (::mediaPanel.isInitialized) mediaPanel.release()
        if (::modeAdapter.isInitialized) modeAdapter.onDestroy()
        super.onDestroy()
    }

    private fun showMenu(anchor: View) {
        val items = modeAdapter.menuItems()
        val menu = PopupMenu(this, anchor)
        items.forEachIndexed { index, item -> menu.menu.add(0, index, index, item.first) }
        menu.setOnMenuItemClickListener { item ->
            items.getOrNull(item.itemId)?.second?.invoke()
            true
        }
        menu.show()
    }

    private fun toggleMedia() {
        if (editing != null) return
        if (mediaPanel.isShowing) {
            mediaPanel.hide()
            showKeyboard()
        } else {
            mediaPanel.show()
        }
    }

    private fun sendPhotos(uris: List<Uri>) {
        if (uris.isEmpty() || sending || modeAdapter.isBusy) return
        setPending(uris)
        modeAdapter.send()
    }

    internal fun setPending(uris: List<Uri>) {
        if (uris.isEmpty()) return
        pendingUris = uris
        Glide.with(this).load(uris.first()).centerCrop().into(ivPreview)
        previewBar.visibility = View.VISIBLE
        val count = uris.size
        tvPreviewCount.visibility = if (count > 1) View.VISIBLE else View.GONE
        tvPreviewCount.text = "$count photos"
        if (modeAdapter.maxPhotos > 1) {
            etMessage.hint = if (count == 1) "Add a caption" else "$count photos • add a caption"
        }
        input.setExtra(true)
    }

    internal fun clearPending() {
        pendingUris = emptyList()
        previewBar.visibility = View.GONE
        tvPreviewCount.visibility = View.GONE
        etMessage.hint = defaultHint
        if (::input.isInitialized) input.setExtra(false)
    }

    internal fun setSending(value: Boolean) {
        sending = value
        ivSend.isEnabled = !value
        ivSend.alpha = if (value) 0.5f else 1f
    }

    internal fun startReply(message: Message, who: String) {
        if (editing != null) {
            editing = null
            etMessage.setText("")
        }
        if (::mediaPanel.isInitialized) mediaPanel.hide()
        replyingTo = message
        tvReplyBarName.text = who
        tvReplyBarText.text = message.text.ifBlank { "Photo" }
        replyBar.visibility = View.VISIBLE
        showKeyboard()
    }

    internal fun beginEdit(message: Message) {
        if (::mediaPanel.isInitialized) mediaPanel.hide()
        replyingTo = null
        clearPending()
        editing = message
        tvReplyBarName.text = "Edit message"
        tvReplyBarText.text = message.text
        replyBar.visibility = View.VISIBLE
        etMessage.setText(message.text)
        etMessage.setSelection(etMessage.text.length)
        showKeyboard()
    }

    internal fun clearReply() {
        replyingTo = null
        if (editing != null) {
            editing = null
            etMessage.setText("")
        }
        replyBar.visibility = View.GONE
    }

    internal fun showKeyboard() {
        etMessage.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etMessage, InputMethodManager.SHOW_IMPLICIT)
    }

    internal fun copyText(text: String, label: String = "message", done: String = "Copied") {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(done)
    }

    internal fun toast(message: String, long: Boolean = false) {
        Toast.makeText(
            this,
            message,
            if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        ).show()
    }

    internal fun attachSwipe(onReply: (Int) -> Unit, onForward: (Int) -> Unit) {
        ItemTouchHelper(SwipeToReplyCallback(this, onReply, onForward))
            .attachToRecyclerView(rvMessages)
    }

    internal fun launchDetail(intent: Intent) {
        detailLauncher.launch(intent)
    }
}