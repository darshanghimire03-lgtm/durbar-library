package com.doroi.plus2.feature.chat

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.ChatItem
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.ChatSync
import com.doroi.plus2.data.repository.GroupLocalStore
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.adapter.ChatAdapter
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.doroi.plus2.feature.chat.helpers.ChatActions
import com.doroi.plus2.feature.chat.helpers.ChatPrefs
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.chip.ChipGroup
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ChatFragment : Fragment(R.layout.fragment_chat) {

    private class GroupWatch(val query: Query, val listener: ValueEventListener)

    companion object {
        private const val GROUP_WINDOW = 50
    }

    private lateinit var adapter: ChatAdapter
    private lateinit var emptyView: TextView
    private lateinit var chipGroup: ChipGroup

    private var store: LocalChatStore? = null
    private var usersReg: ListenerRegistration? = null
    private var groupsReg: ListenerRegistration? = null
    private var allUsers: List<User> = emptyList()
    private var usersFromServer = false
    private var summaries: Map<String, LocalChatStore.Summary> = emptyMap()

    private var groups: List<Group> = emptyList()
    private val groupWatches = HashMap<String, GroupWatch>()
    private val groupLast = HashMap<String, Message>()
    private val groupUnread = HashMap<String, Int>()
    private val groupFromServer = HashSet<String>()
    private var groupLocal: Map<String, GroupLocalStore.Summary> = emptyMap()

    private val me: String get() = FirebaseUtils.currentUserId().orEmpty()

    private val myChats: List<String>
        get() = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty()

    private val onStoreChanged: () -> Unit = { reload() }

    private fun alive(): Boolean = view != null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = ChatAdapter(
            onClick = { item -> openChat(item) },
            onLongClick = { item -> showActions(item) }
        )
        emptyView = view.findViewById(R.id.chatEmpty)
        chipGroup = view.findViewById(R.id.chatChipGroup)

        view.findViewById<RecyclerView>(R.id.chatRecycler).apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ChatFragment.adapter
            setHasFixedSize(true)
        }

        chipGroup.setOnCheckedStateChangeListener { _, _ -> refresh() }

        view.findViewById<View>(R.id.chatSearchBar).setOnClickListener { openSearch() }

        val uid = me
        if (uid.isNotBlank()) {
            val localStore = LocalChatStore.get(requireContext(), uid)
            store = localStore
            localStore.addListener(onStoreChanged)
            ChatSync.start(requireContext())

            localStore.loadUsers { cached ->
                if (!alive() || usersFromServer) return@loadUsers
                allUsers = cached
                refresh()
            }

            usersReg = FirebaseUtils.usersCol().addSnapshotListener { snap, error ->
                if (error != null || snap == null || !alive()) return@addSnapshotListener
                val list = snap.documents.mapNotNull { d ->
                    d.toObject(User::class.java)?.let { u ->
                        if (u.uid.isBlank()) u.copy(uid = d.id) else u
                    }
                }
                usersFromServer = true
                allUsers = list
                localStore.saveUsers(list)
                refresh()
            }

            loadGroupLocal()
            listenGroups(uid)

            reload()
        }

        refresh()
    }

    private fun openSearch() {
        val container = (view?.parent as? ViewGroup)?.id ?: return
        val manager = parentFragmentManager
        if (manager.findFragmentByTag(ChatSearchFragment.TAG) != null) return
        manager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(
                android.R.anim.fade_in,
                android.R.anim.fade_out,
                android.R.anim.fade_in,
                android.R.anim.fade_out
            )
            .add(container, ChatSearchFragment(), ChatSearchFragment.TAG)
            .addToBackStack(ChatSearchFragment.TAG)
            .commit()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) {
            parentFragmentManager.popBackStack(
                ChatSearchFragment.TAG,
                FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
    }

    private fun openChat(item: ChatItem) {
        val ctx = requireContext()
        if (item.markedUnread) {
            ChatPrefs.setMarkedUnread(ctx, item.uid, false)
            refresh()
        }
        when {
            item.isAi -> ChatActivity.openAi(ctx)
            item.isGroup -> ChatActivity.openGroup(ctx, item.uid)
            else -> ChatActivity.open(ctx, item.uid)
        }
    }

    private fun showActions(item: ChatItem) {
        val ctx = context ?: return
        val group = if (item.isGroup) groups.firstOrNull { it.groupId == item.uid } else null
        ChatActions.show(ctx, item, group, me) { afterAction() }
    }

    private fun afterAction() {
        if (!alive()) return
        loadGroupLocal()
        reload()
        refresh()
    }

    private fun loadGroupLocal() {
        val localStore = store ?: return
        val appContext = context?.applicationContext ?: return
        GroupLocalStore.loadSummaries(
            localStore,
            me,
            { id -> ChatPrefs.hiddenAt(appContext, id) }
        ) { result ->
            if (!alive()) return@loadSummaries
            groupLocal = result
            refresh()
        }
    }

    private fun listenGroups(uid: String) {
        groupsReg?.remove()
        groupsReg = FirebaseUtils.groupsCol()
            .whereArrayContains("uid", uid)
            .addSnapshotListener { snap, error ->
                if (!alive()) return@addSnapshotListener
                if (error != null || snap == null) {
                    view?.postDelayed({ if (alive()) listenGroups(uid) }, 3000)
                    return@addSnapshotListener
                }
                groups = snap.documents.mapNotNull { d -> parseGroup(d) }
                syncGroupWatches(groups)
                refresh()
            }
    }

    private fun parseGroup(d: DocumentSnapshot): Group? {
        return try {
            val members = (d.get("uid") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            val admins = (d.get("admin") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            Group(
                groupId = (d.getString("groupId") ?: "").ifBlank { d.id },
                name = d.getString("name").orEmpty(),
                profileUrl = d.getString("profileUrl").orEmpty(),
                uid = members,
                admin = admins,
                createdBy = d.getString("createdBy").orEmpty(),
                createdAt = (d.get("createdAt") as? Number)?.toLong() ?: 0L
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun onResume() {
        super.onResume()
        if (view != null) refresh()
    }

    override fun onDestroyView() {
        store?.removeListener(onStoreChanged)
        store = null
        usersReg?.remove()
        usersReg = null
        groupsReg?.remove()
        groupsReg = null
        groupWatches.values.forEach { it.query.removeEventListener(it.listener) }
        groupWatches.clear()
        groupLast.clear()
        groupUnread.clear()
        groupFromServer.clear()
        groupLocal = emptyMap()
        super.onDestroyView()
    }

    private fun syncGroupWatches(list: List<Group>) {
        val ids = list.map { it.groupId }.toSet()

        groupWatches.keys.filter { it !in ids }.forEach { id ->
            groupWatches.remove(id)?.let { it.query.removeEventListener(it.listener) }
            groupLast.remove(id)
            groupUnread.remove(id)
            groupFromServer.remove(id)
        }

        list.forEach { g ->
            val id = g.groupId
            if (id.isBlank() || groupWatches.containsKey(id)) return@forEach

            val q = FirebaseDatabase.getInstance()
                .getReference("groupChats")
                .child(id)
                .orderByChild("createdAt")
                .limitToLast(GROUP_WINDOW)

            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!alive()) return
                    val ctx = context ?: return
                    val localStore = store ?: return
                    val messages = snapshot.children.map { Message.from(it) }

                    GroupLocalStore.merge(localStore, id, messages, GROUP_WINDOW)

                    val hiddenAt = ChatPrefs.hiddenAt(ctx, id)
                    val visible = messages.filter { it.sentAt > hiddenAt }
                    val last = visible.maxByOrNull { it.sentAt }
                    if (last == null) groupLast.remove(id) else groupLast[id] = last
                    groupUnread[id] = visible.count { it.senderId != me && me !in it.seenBy }
                    groupFromServer.add(id)
                    refresh()
                }

                override fun onCancelled(error: DatabaseError) {}
            }

            groupWatches[id] = GroupWatch(q, listener)
            q.addValueEventListener(listener)
        }
    }

    private fun lastOfGroup(id: String): Message? = groupLast[id] ?: groupLocal[id]?.last

    private fun unreadOfGroup(id: String): Int =
        if (id in groupFromServer) groupUnread[id] ?: 0 else groupLocal[id]?.unread ?: 0

    private fun reload() {
        val localStore = store ?: return
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS
        localStore.loadSummaries(me, cutoff) { result ->
            if (!alive()) return@loadSummaries
            summaries = result
            refresh()
        }
    }

    private fun refresh() {
        if (!alive()) return
        val tab = chipGroup.checkedChipId
        val base = chatItems()
        updateTabBadge(base.sumOf { it.badgeValue })

        val items = when (tab) {
            R.id.chipGroups -> groupEntries()
                .sortedByDescending { it.first }
                .map { it.second }
            R.id.chipUnread -> base.filter { it.hasUnread }
            else -> base
        }
        adapter.submitList(items)
        emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = when (tab) {
            R.id.chipGroups -> "No groups yet"
            R.id.chipUnread -> "No unread messages"
            else -> "No chats yet. Tap search to start one."
        }
    }

    private fun updateTabBadge(total: Int) {
        val nav = activity?.findViewById<BottomNavigationView>(R.id.bottomNav) ?: return
        if (total <= 0) {
            nav.removeBadge(R.id.nav_chat)
            return
        }
        nav.getOrCreateBadge(R.id.nav_chat).apply {
            isVisible = true
            maxCharacterCount = 2
            number = total
        }
    }

    private fun tickOf(message: Message): Int = when {
        message.isSeen -> ChatItem.TICK_SEEN
        message.isDelivered -> ChatItem.TICK_DELIVERED
        else -> ChatItem.TICK_SENT
    }

    private fun previewOf(m: Message): String {
        val body = m.text.replace("\n", " ").trim()
        val count = m.img.size
        return when {
            count > 1 -> "📷 $count photos" + if (body.isBlank()) "" else " • $body"
            count == 1 -> "📷 " + body.ifBlank { "Photo" }
            else -> body.ifBlank { "Message" }
        }
    }

    private fun cleanPreview(raw: String): String {
        val plain = raw
            .replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("[*`#>~]+"), "")
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (plain.length > 80) plain.take(80) + "…" else plain
    }

    private fun aiItem(last: Pair<String, Long>?): ChatItem {
        val subtitle = last?.first?.let { cleanPreview(it) }
            ?.takeIf { it.isNotBlank() }
            ?: "Ask me anything"
        return ChatItem(
            uid = AiChatStore.UID,
            name = "Durbar AI",
            photoUrl = "",
            subtitle = subtitle,
            time = last?.second?.let { formatTime(it) }.orEmpty(),
            unreadCount = 0,
            isAi = true
        )
    }

    private fun aiEntry(): Pair<Long, ChatItem>? {
        val last = AiChatStore.preview(requireContext(), me)
        return last?.let { it.second to aiItem(it) }
    }

    private fun groupEntries(): List<Pair<Long, ChatItem>> {
        val ctx = requireContext()
        return groups.mapNotNull { g ->
            val name = g.name.ifBlank { "Group" }

            val last = lastOfGroup(g.groupId)
            val hiddenAt = ChatPrefs.hiddenAt(ctx, g.groupId)
            val clearedAt = ChatPrefs.clearedAt(ctx, g.groupId)
            if (hiddenAt > 0L && last == null && clearedAt <= 0L) return@mapNotNull null

            val subtitle = when {
                last != null -> {
                    val who = if (last.senderId == me) {
                        "You"
                    } else {
                        allUsers.firstOrNull { it.uid == last.senderId }
                            ?.fullName?.trim()?.substringBefore(' ').orEmpty()
                            .ifBlank { "Someone" }
                    }
                    "$who: ${previewOf(last)}"
                }
                g.groupId in groupFromServer && hiddenAt <= 0L -> "Group created"
                else -> ""
            }
            val stamp = last?.sentAt ?: maxOf(g.createdAt, clearedAt)

            stamp to ChatItem(
                uid = g.groupId,
                name = name,
                photoUrl = g.profileUrl,
                subtitle = subtitle,
                time = formatTime(stamp),
                unreadCount = unreadOfGroup(g.groupId),
                isGroup = true,
                chatId = g.groupId,
                muted = ChatPrefs.isMuted(ctx, g.groupId)
            )
        }
    }

    private fun chatItems(): List<ChatItem> {
        val ctx = requireContext()
        val others = allUsers.filter { it.uid != me }
        val entries = ArrayList<Pair<Long, ChatItem>>()
        myChats.forEach { id ->
            val user = others.firstOrNull { id in it.chats } ?: return@forEach
            val name = user.fullName.ifBlank { "User" }
            val muted = ChatPrefs.isMuted(ctx, user.uid)
            val marked = ChatPrefs.isMarkedUnread(ctx, user.uid)
            val summary = summaries[id]

            if (summary == null) {
                val clearedAt = ChatPrefs.clearedAt(ctx, id)
                if (clearedAt <= 0L) return@forEach
                entries.add(
                    clearedAt to ChatItem(
                        uid = user.uid,
                        name = name,
                        photoUrl = user.profileImageUrl,
                        subtitle = "",
                        time = formatTime(clearedAt),
                        unreadCount = 0,
                        chatId = id,
                        muted = muted,
                        markedUnread = marked
                    )
                )
                return@forEach
            }

            val last = summary.last
            val mine = last.senderId == me
            entries.add(
                last.sentAt to ChatItem(
                    uid = user.uid,
                    name = name,
                    photoUrl = user.profileImageUrl,
                    subtitle = (if (mine) "You: " else "") + previewOf(last),
                    time = formatTime(last.sentAt),
                    unreadCount = summary.unread,
                    tick = if (mine) tickOf(last) else ChatItem.TICK_NONE,
                    chatId = id,
                    muted = muted,
                    markedUnread = marked
                )
            )
        }
        entries.addAll(groupEntries())
        aiEntry()?.let { entries.add(it) }
        return entries
            .sortedByDescending { it.first }
            .map { it.second }
            .distinctBy { it.uid }
    }

    private fun formatTime(ts: Long): String {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startToday = cal.timeInMillis
        val day = 86_400_000L
        val date = Date(ts)
        return when {
            ts >= startToday -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
            ts >= startToday - day -> "Yesterday"
            ts >= startToday - 6 * day -> SimpleDateFormat("EEE", Locale.getDefault()).format(date)
            else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(date)
        }
    }
}