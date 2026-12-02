package com.doroi.plus2.feature.chat

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.ChatItem
import com.doroi.plus2.data.model.Group
import com.doroi.plus2.data.model.Message
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.LocalChatStore
import com.doroi.plus2.feature.chat.adapter.ChatSearchAdapter
import com.doroi.plus2.feature.chat.adapter.SearchRow
import com.doroi.plus2.feature.chat.helpers.AiChatStore
import com.doroi.plus2.feature.chat.ui.ChatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.chip.ChipGroup
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration

class ChatSearchFragment : Fragment(R.layout.fragment_chat_search) {

    companion object {
        const val TAG = "CHAT_SEARCH"
    }

    private enum class Scope { ALL, CHATS, GROUPS, PEOPLE }

    private lateinit var etSearch: EditText
    private lateinit var btnClear: View
    private lateinit var chipGroup: ChipGroup
    private lateinit var emptyView: TextView
    private lateinit var adapter: ChatSearchAdapter

    private var store: LocalChatStore? = null
    private var usersReg: ListenerRegistration? = null
    private var groupsReg: ListenerRegistration? = null
    private var allUsers: List<User> = emptyList()
    private var usersFromServer = false
    private var groups: List<Group> = emptyList()
    private var summaries: Map<String, LocalChatStore.Summary> = emptyMap()
    private var matched: Set<String> = emptySet()
    private var query = ""

    private val me: String get() = FirebaseUtils.currentUserId().orEmpty()

    private val myChats: List<String>
        get() = allUsers.firstOrNull { it.uid == me }?.chats.orEmpty()

    private val onStoreChanged: () -> Unit = { reload() }

    private fun alive(): Boolean = view != null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        activity?.findViewById<BottomNavigationView>(R.id.bottomNav)?.visibility = View.GONE

        etSearch = view.findViewById(R.id.etChatSearch)
        btnClear = view.findViewById(R.id.btnSearchClear)
        chipGroup = view.findViewById(R.id.searchChipGroup)
        emptyView = view.findViewById(R.id.searchEmpty)

        adapter = ChatSearchAdapter { item -> openChat(item) }
        view.findViewById<RecyclerView>(R.id.searchRecycler).apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ChatSearchFragment.adapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            })
        }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    close()
                }
            }
        )

        view.findViewById<View>(R.id.btnSearchBack).setOnClickListener { close() }
        btnClear.setOnClickListener { etSearch.setText("") }
        chipGroup.setOnCheckedStateChangeListener { _, _ -> refresh() }

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                true
            } else {
                false
            }
        }

        etSearch.doAfterTextChanged {
            query = it?.toString()?.trim().orEmpty()
            btnClear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
            reload()
            refresh()
        }

        val uid = me
        if (uid.isNotBlank()) {
            val localStore = LocalChatStore.get(requireContext(), uid)
            store = localStore
            localStore.addListener(onStoreChanged)

            localStore.loadUsers { cached ->
                if (!alive() || usersFromServer) return@loadUsers
                allUsers = cached
                refresh()
            }

            usersReg = FirebaseUtils.usersCol().addSnapshotListener { snap, error ->
                if (error != null || snap == null || !alive()) return@addSnapshotListener
                allUsers = snap.documents.mapNotNull { d ->
                    d.toObject(User::class.java)?.let { u ->
                        if (u.uid.isBlank()) u.copy(uid = d.id) else u
                    }
                }
                usersFromServer = true
                refresh()
            }

            groupsReg = FirebaseUtils.groupsCol()
                .whereArrayContains("uid", uid)
                .addSnapshotListener { snap, error ->
                    if (error != null || snap == null || !alive()) return@addSnapshotListener
                    groups = snap.documents.mapNotNull { d -> parseGroup(d) }
                    refresh()
                }

            reload()
        }

        refresh()

        etSearch.requestFocus()
        etSearch.post {
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onDestroyView() {
        hideKeyboard()
        activity?.findViewById<BottomNavigationView>(R.id.bottomNav)?.visibility = View.VISIBLE
        store?.removeListener(onStoreChanged)
        store = null
        usersReg?.remove()
        usersReg = null
        groupsReg?.remove()
        groupsReg = null
        super.onDestroyView()
    }

    private fun close() {
        hideKeyboard()
        parentFragmentManager.popBackStack(TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE)
    }

    private fun hideKeyboard() {
        if (!::etSearch.isInitialized) return
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(etSearch.windowToken, 0)
    }

    private fun openChat(item: ChatItem) {
        val ctx = context ?: return
        hideKeyboard()
        when {
            item.isAi -> ChatActivity.openAi(ctx)
            item.isGroup -> ChatActivity.openGroup(ctx, item.uid)
            else -> ChatActivity.open(ctx, item.uid)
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

    private fun reload() {
        val localStore = store ?: return
        val cutoff = System.currentTimeMillis() - ChatActivity.EXPIRY_MILLIS
        val asked = query
        localStore.loadSummaries(me, cutoff) { result ->
            if (!alive()) return@loadSummaries
            summaries = result
            if (asked.isBlank()) {
                matched = emptySet()
                refresh()
            } else {
                localStore.searchChats(asked, cutoff) { ids ->
                    if (!alive() || asked != query) return@searchChats
                    matched = ids
                    refresh()
                }
            }
        }
    }

    private fun currentScope(): Scope = when (chipGroup.checkedChipId) {
        R.id.chipSearchChats -> Scope.CHATS
        R.id.chipSearchGroups -> Scope.GROUPS
        R.id.chipSearchPeople -> Scope.PEOPLE
        else -> Scope.ALL
    }

    private fun refresh() {
        if (!alive()) return
        val q = query.lowercase()
        val scope = currentScope()
        val browsing = q.isNotEmpty() || scope != Scope.ALL
        val rows = ArrayList<SearchRow>()

        if (browsing) {
            val chats = if (scope == Scope.ALL || scope == Scope.CHATS) chatResults(q) else emptyList()
            val groupList = if (scope == Scope.ALL || scope == Scope.GROUPS) groupResults(q) else emptyList()
            val exclude = if (scope == Scope.ALL) chats.map { it.uid }.toSet() else emptySet()
            val people = if (scope == Scope.ALL || scope == Scope.PEOPLE) peopleResults(q, exclude) else emptyList()

            if (chats.isNotEmpty()) {
                rows.add(SearchRow.Header("Chats"))
                chats.forEach { rows.add(SearchRow.Item(it, query)) }
            }
            if (groupList.isNotEmpty()) {
                rows.add(SearchRow.Header("Groups"))
                groupList.forEach { rows.add(SearchRow.Item(it, query)) }
            }
            if (people.isNotEmpty()) {
                rows.add(SearchRow.Header("People"))
                people.forEach { rows.add(SearchRow.Item(it, query)) }
            }
        }

        adapter.submitList(rows)
        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = when {
            !browsing -> "Search chats, groups or people"
            q.isNotEmpty() -> "No results for \"$query\""
            else -> "Nothing here yet"
        }
    }

    private fun chatResults(q: String): List<ChatItem> {
        val others = allUsers.filter { it.uid != me }
        val entries = ArrayList<Pair<Long, ChatItem>>()

        myChats.forEach { id ->
            val user = others.firstOrNull { id in it.chats } ?: return@forEach
            val summary = summaries[id] ?: return@forEach
            val name = user.fullName.ifBlank { "User" }
            if (q.isNotEmpty() && !name.lowercase().contains(q) && id !in matched) return@forEach

            val last = summary.last
            val mine = last.senderId == me
            entries.add(
                last.sentAt to ChatItem(
                    uid = user.uid,
                    name = name,
                    photoUrl = user.profileImageUrl,
                    subtitle = (if (mine) "You: " else "") + previewOf(last),
                    time = "",
                    unreadCount = 0,
                    chatId = id
                )
            )
        }

        if (q.isEmpty() || aiMatches(q)) {
            val last = AiChatStore.preview(requireContext(), me)
            val subtitle = last?.first?.let { cleanPreview(it) }
                ?.takeIf { it.isNotBlank() }
                ?: "Ask me anything"
            entries.add(
                (last?.second ?: Long.MAX_VALUE) to ChatItem(
                    uid = AiChatStore.UID,
                    name = "Durbar AI",
                    photoUrl = "",
                    subtitle = subtitle,
                    time = "",
                    unreadCount = 0,
                    isAi = true
                )
            )
        }

        return entries
            .sortedByDescending { it.first }
            .map { it.second }
            .distinctBy { it.uid }
    }

    private fun groupResults(q: String): List<ChatItem> =
        groups
            .filter { q.isEmpty() || it.name.ifBlank { "Group" }.lowercase().contains(q) }
            .sortedBy { it.name.lowercase() }
            .map { g ->
                val count = g.uid.size
                ChatItem(
                    uid = g.groupId,
                    name = g.name.ifBlank { "Group" },
                    photoUrl = g.profileUrl,
                    subtitle = "Group • " + if (count == 1) "1 member" else "$count members",
                    time = "",
                    unreadCount = 0,
                    isGroup = true,
                    chatId = g.groupId
                )
            }

    private fun peopleResults(q: String, exclude: Set<String>): List<ChatItem> =
        allUsers
            .filter { it.uid != me && it.uid !in exclude }
            .filter {
                q.isEmpty() ||
                    "${it.fullName} ${roleLabel(it)} ${it.email}".lowercase().contains(q)
            }
            .sortedBy { it.fullName.lowercase() }
            .map { u ->
                ChatItem(
                    uid = u.uid,
                    name = u.fullName.ifBlank { "User" },
                    photoUrl = u.profileImageUrl,
                    subtitle = roleLabel(u),
                    time = "",
                    unreadCount = 0
                )
            }

    private fun aiMatches(q: String): Boolean =
        q.length >= 2 && (q == "ai" || "durbar ai".startsWith(q))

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

    private fun roleLabel(u: User): String {
        val role = when (u.role.trim().lowercase()) {
            Constants.ROLE_CAPTAIN -> "Captain"
            Constants.ROLE_MODERATOR -> "Moderator"
            Constants.ROLE_PROFESSOR -> "Professor"
            else -> "Student"
        }
        return if (u.section.isBlank()) role else "$role • Section ${u.section.trim().uppercase()}"
    }
}