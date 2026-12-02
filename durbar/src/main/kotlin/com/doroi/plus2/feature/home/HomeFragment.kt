package com.doroi.plus2.feature.home

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.Post
import com.doroi.plus2.data.model.PostAudience
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.doroi.plus2.feature.post.PostActivity
import com.doroi.plus2.feature.profile.ProfileActivity
import com.doroi.plus2.feature.profile.UserProfileActivity
import com.doroi.plus2.feature.settings.SettingsActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import de.hdodenhof.circleimageview.CircleImageView

class HomeFragment : Fragment(R.layout.fragment_home) {

    private lateinit var auth: FirebaseAuth
    private lateinit var homeAdapter: HomeAdapter
    private var rvPosts: RecyclerView? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    private var postsRegistration: ListenerRegistration? = null
    private var userRegistration: ListenerRegistration? = null
    private var currentUserRole: String = "student"
    private var currentUserSection: String = ""
    private var viewerLoaded = false
    private var isRefreshing = false
    private var allPosts: List<Post> = emptyList()
    private var selectedRole: String? = null

    private val authorSections = HashMap<String, Set<String>>()
    private val authorRoles = HashMap<String, String>()
    private val pendingAuthorLookups = HashSet<String>()
    private val chips = LinkedHashMap<TextView, String?>()

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        auth = FirebaseAuth.getInstance()

        val ivMenuIcon = view.findViewById<ImageView>(R.id.ivMenuIcon)
        val ivAddPostIcon = view.findViewById<ImageView>(R.id.ivAddPostIcon)
        val ivTopProfileIcon = view.findViewById<CircleImageView>(R.id.ivTopProfileIcon)
        val tvGreeting = view.findViewById<TextView>(R.id.tvGreeting)
        val rv = view.findViewById<RecyclerView>(R.id.rvPosts)
        val swipe = view.findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
        rvPosts = rv
        swipeRefresh = swipe

        swipe.setColorSchemeResources(R.color.satin_blue)
        swipe.setOnRefreshListener { refreshFeed() }

        val doubleTapDetector = GestureDetector(
            requireContext(),
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    rv.scrollToPosition(0)
                    refreshFeed()
                    return false
                }
            }
        )

        rv.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                doubleTapDetector.onTouchEvent(e)
                return false
            }
        })

        tvGreeting.setOnTouchListener { _, event ->
            doubleTapDetector.onTouchEvent(event)
            true
        }

        chips.clear()
        chips[view.findViewById(R.id.chipAll)] = null
        chips[view.findViewById(R.id.chipProfessor)] = Constants.ROLE_PROFESSOR
        chips[view.findViewById(R.id.chipCaptain)] = Constants.ROLE_CAPTAIN
        chips[view.findViewById(R.id.chipModerator)] = Constants.ROLE_MODERATOR

        chips.forEach { (chip, role) ->
            chip.setOnClickListener {
                if (selectedRole == role) return@setOnClickListener
                selectedRole = role
                updateChips()
                renderFeed()
                rv.scrollToPosition(0)
            }
        }
        updateChips()

        val currentUser = auth.currentUser
        if (currentUser != null) {
            loadTopProfileIcon(currentUser.uid, ivTopProfileIcon, tvGreeting)
        } else {
            viewerLoaded = true
        }

        ivMenuIcon.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }

        ivTopProfileIcon.setOnClickListener {
            ProfileActivity.open(requireContext())
        }

        ivAddPostIcon.setOnClickListener {
            startActivity(Intent(requireContext(), PostActivity::class.java))
        }

        homeAdapter = HomeAdapter()
        homeAdapter.setCurrentUserUid(auth.currentUser?.uid)
        homeAdapter.setOnAuthorClickListener { authorUid ->
            UserProfileActivity.open(requireContext(), authorUid)
        }
        rv.layoutManager = LinearLayoutManager(requireContext())
        rv.adapter = homeAdapter

        loadPosts()
    }

    private fun updateChips() {
        chips.forEach { (chip, role) ->
            val selected = role == selectedRole
            chip.setBackgroundResource(
                if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected
            )
            chip.setTextColor(
                if (selected) Color.WHITE else ContextCompat.getColor(requireContext(), R.color.satin_blue)
            )
        }
    }

    private fun isVisibleToViewer(privacy: String, authorUid: String, viewerUid: String?): Boolean {
        val viewerSections = SectionSet.parse(currentUserSection)
        val authorSet = if (PostAudience.needsAuthorLookup(privacy)) {
            authorSections[authorUid]
        } else {
            null
        }
        return PostAudience.isVisible(
            privacy,
            authorUid,
            viewerUid,
            viewerSections,
            authorSet
        )
    }

    private fun matchesRoleFilter(authorUid: String, viewerUid: String?): Boolean {
        val filter = selectedRole ?: return true
        val role = if (authorUid == viewerUid) {
            currentUserRole
        } else {
            authorRoles[authorUid]
        }
        return role?.trim()?.lowercase() == filter
    }

    private fun fetchAuthorIfNeeded(authorUid: String) {
        if (authorUid.isBlank()) return
        if (authorRoles.containsKey(authorUid)) return
        if (!pendingAuthorLookups.add(authorUid)) return

        FirebaseUtils.userDoc(authorUid).get()
            .addOnSuccessListener { snapshot ->
                pendingAuthorLookups.remove(authorUid)
                authorSections[authorUid] = SectionSet.parse(snapshot.getString("section"))
                authorRoles[authorUid] = snapshot.getString("role").orEmpty()
                if (isAdded) renderFeed()
            }
            .addOnFailureListener {
                pendingAuthorLookups.remove(authorUid)
                authorSections[authorUid] = emptySet()
                authorRoles[authorUid] = ""
                if (isAdded) renderFeed()
            }
    }

    private fun lookupAuthorFor(privacy: String, authorUid: String, viewerUid: String?) {
        if (authorUid == viewerUid) return
        if (PostAudience.needsAuthorLookup(privacy) || selectedRole != null) {
            fetchAuthorIfNeeded(authorUid)
        }
    }

    private fun renderFeed() {
        if (!viewerLoaded) return
        val viewerUid = auth.currentUser?.uid

        allPosts.forEach { lookupAuthorFor(it.privacy, it.authorUid, viewerUid) }

        val items = ArrayList<FeedItem>()

        allPosts
            .filter {
                isVisibleToViewer(it.privacy, it.authorUid, viewerUid) &&
                    matchesRoleFilter(it.authorUid, viewerUid)
            }
            .forEach { items.add(FeedItem.PostItem(it)) }

        items.sortByDescending { it.createdAt }

        homeAdapter.submitList(items)
    }

    private fun parsePosts(snapshot: QuerySnapshot): List<Post> {
        val posts = mutableListOf<Post>()
        for (doc in snapshot.documents) {
            val post = doc.toObject(Post::class.java) ?: continue
            posts.add(post.copy(postId = post.postId.ifBlank { doc.id }))
        }
        return posts
    }

    private fun refreshFeed() {
        val swipe = swipeRefresh ?: return
        if (isRefreshing) {
            swipe.isRefreshing = false
            return
        }
        isRefreshing = true
        swipe.isRefreshing = true

        FirebaseUtils.postsCol().get(Source.SERVER)
            .addOnSuccessListener { snapshot ->
                if (isAdded) {
                    allPosts = parsePosts(snapshot)
                    renderFeed()
                }
                isRefreshing = false
                if (isAdded) swipe.isRefreshing = false
            }
            .addOnFailureListener {
                isRefreshing = false
                if (isAdded) {
                    swipe.isRefreshing = false
                    Toast.makeText(requireContext(), "Could not refresh", Toast.LENGTH_SHORT).show()
                }
            }
    }

    private fun loadTopProfileIcon(
        uid: String,
        ivTopProfileIcon: CircleImageView,
        tvGreeting: TextView
    ) {
        userRegistration = FirebaseUtils.userDoc(uid).addSnapshotListener { snapshot, error ->
            if (!isAdded) return@addSnapshotListener

            if (error != null || snapshot == null) {
                viewerLoaded = true
                renderFeed()
                ivTopProfileIcon.setImageResource(R.drawable.ic_default_profile)
                return@addSnapshotListener
            }

            val user = snapshot.toObject(User::class.java)
            currentUserRole = user?.role?.ifBlank { "student" } ?: "student"
            currentUserSection = user?.section.orEmpty()
            viewerLoaded = true
            renderFeed()

            val firstName = user?.fullName?.trim()?.substringBefore(" ").orEmpty()
            tvGreeting.text = if (firstName.isBlank()) "Hi!" else "Hi! $firstName"

            val photoUrl = user?.profileImageUrl
            if (photoUrl.isNullOrBlank()) {
                ivTopProfileIcon.setImageResource(R.drawable.ic_default_profile)
            } else {
                Glide.with(this@HomeFragment)
                    .load(photoUrl)
                    .placeholder(R.drawable.ic_default_profile)
                    .error(R.drawable.ic_default_profile)
                    .into(ivTopProfileIcon)
            }
        }
    }

    private fun loadPosts() {
        postsRegistration = FirebaseUtils.postsCol().addSnapshotListener { snapshot, error ->
            if (!isAdded) return@addSnapshotListener
            if (error != null || snapshot == null) return@addSnapshotListener

            allPosts = parsePosts(snapshot)
            renderFeed()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        postsRegistration?.remove()
        postsRegistration = null
        userRegistration?.remove()
        userRegistration = null
        rvPosts = null
        swipeRefresh = null
        isRefreshing = false
    }
}