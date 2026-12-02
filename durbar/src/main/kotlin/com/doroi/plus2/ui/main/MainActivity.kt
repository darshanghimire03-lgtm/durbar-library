package com.doroi.plus2.ui.main

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.fragment.app.Fragment
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.util.Constants
import com.doroi.plus2.data.model.AppUpdate
import com.doroi.plus2.data.model.BsDate
import com.doroi.plus2.data.model.CalendarDb
import com.doroi.plus2.data.model.CalendarEvent
import com.doroi.plus2.data.model.CalendarType
import com.doroi.plus2.data.model.ClassSection
import com.doroi.plus2.data.model.SectionSet
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.repository.CalendarRepository
import com.doroi.plus2.data.repository.ChatSync
import com.doroi.plus2.feature.calendar.CalendarFragment
import com.doroi.plus2.feature.calendar.EventDetailDialog
import com.doroi.plus2.feature.home.HomeFragment
import com.doroi.plus2.feature.mock.MockFragment
import com.doroi.plus2.feature.onboarding.AccountSetupActivity
import com.doroi.plus2.feature.subjects.SubjectFragment
import com.doroi.plus2.feature.update.ApkDownloadService
import com.doroi.plus2.feature.update.UpdateAvailableBottomSheet
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.auth.FirebaseAuth
import java.util.Calendar
import kotlin.math.abs
import com.doroi.plus2.feature.chat.ChatFragment

class MainActivity : AppCompatActivity() {

    private lateinit var homeFragment: Fragment
    private lateinit var chatFragment: Fragment
    private lateinit var subjectFragment: Fragment
    private lateinit var mockFragment: Fragment
    private lateinit var calendarFragment: Fragment

    private lateinit var activeFragment: Fragment
    private var selectedTabId: Int = R.id.nav_home

    private lateinit var bottomNav: BottomNavigationView

    private var backPressedOnce = false
    private val backHandler = Handler(Looper.getMainLooper())
    private val resetBackFlag = Runnable { backPressedOnce = false }
    private var exitToast: Toast? = null

    private var todayKey: Int? = null
    private var todayYearEvents: List<CalendarEvent>? = null
    private var todayNationalEvents: List<CalendarEvent>? = null
    private var todayHandled = false
    private val todayQueue = mutableListOf<CalendarEvent>()

    private var todayPhaseDone = false
    private var pendingUpdate: AppUpdate? = null
    private var versionCheckRunning = false
    private var lastVersionCheckAt = 0L
    private var classSectionCheckRunning = false
    private var classSectionVerified = false

    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeStartTime = 0L
    private var swipeTracking = false

    private val tabOrder = listOf(
        R.id.nav_home,
        R.id.nav_chat,
        R.id.nav_subject,
        R.id.nav_mock,
        R.id.nav_calendar
    )

    private val todayPhaseTimeout = Runnable {
        if (!todayHandled) {
            finishTodayPhase()
        }
    }

    companion object {
        private const val TAG_HOME = "HOME"
        private const val TAG_CHAT = "CHAT"
        private const val TAG_SUBJECT = "SUBJECT"
        private const val TAG_MOCK = "MOCK"
        private const val TAG_CALENDAR = "CALENDAR"
        private const val KEY_SELECTED_TAB = "selected_tab_id"
        private const val BACK_EXIT_INTERVAL = 2000L
        private const val RECHECK_INTERVAL_MS = 5 * 60 * 1000L
        private const val TODAY_PHASE_TIMEOUT_MS = 8000L
        private const val SWIPE_MIN_DISTANCE_DP = 90
        private const val SWIPE_MAX_DURATION_MS = 700L
        private const val SWIPE_DIRECTION_RATIO = 1.8f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                android.R.anim.fade_in,
                android.R.anim.fade_out
            )
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                android.R.anim.fade_in,
                android.R.anim.fade_out
            )
        }

        bottomNav = findViewById(R.id.bottomNav)

        val fm = supportFragmentManager
        homeFragment = fm.findFragmentByTag(TAG_HOME) ?: HomeFragment()
        chatFragment = fm.findFragmentByTag(TAG_CHAT) ?: ChatFragment()
        subjectFragment = fm.findFragmentByTag(TAG_SUBJECT) ?: SubjectFragment()
        mockFragment = fm.findFragmentByTag(TAG_MOCK) ?: MockFragment()
        calendarFragment = fm.findFragmentByTag(TAG_CALENDAR) ?: CalendarFragment()

        selectedTabId = savedInstanceState?.getInt(KEY_SELECTED_TAB, R.id.nav_home) ?: R.id.nav_home
        if (selectedTabId !in tabOrder) selectedTabId = R.id.nav_home
        activeFragment = fragmentForMenuItem(selectedTabId) ?: homeFragment

        val setup = fm.beginTransaction().setReorderingAllowed(true)
        allTabs().forEach { (tag, fragment) ->
            if (!fragment.isAdded) setup.add(R.id.fragmentContainer, fragment, tag)
            if (fragment === activeFragment) setup.show(fragment) else setup.hide(fragment)
        }
        setup.commitNow()

        bottomNav.selectedItemId = selectedTabId

        applySystemBars()

        ChatSync.start(this)

        bottomNav.setOnItemSelectedListener { item ->
            if (fragmentForMenuItem(item.itemId) != null) {
                switchTab(item.itemId)
                true
            } else {
                false
            }
        }

        onBackPressedDispatcher.addCallback(this) {
            handleBackPress()
        }

        handleIncomingIntent(intent)

        if (savedInstanceState == null) {
            todayPhaseDone = false
            backHandler.postDelayed(todayPhaseTimeout, TODAY_PHASE_TIMEOUT_MS)
            loadTodayEvents()
        } else {
            todayPhaseDone = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SELECTED_TAB, selectedTabId)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartX = ev.rawX
                swipeStartY = ev.rawY
                swipeStartTime = ev.eventTime
                val navLocation = IntArray(2)
                bottomNav.getLocationOnScreen(navLocation)
                swipeTracking = ev.rawY < navLocation[1]
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeTracking = false
            }

            MotionEvent.ACTION_CANCEL -> {
                swipeTracking = false
            }

            MotionEvent.ACTION_UP -> {
                if (swipeTracking) {
                    swipeTracking = false
                    handleSwipe(
                        ev.rawX - swipeStartX,
                        ev.rawY - swipeStartY,
                        ev.eventTime - swipeStartTime
                    )
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun handleSwipe(dx: Float, dy: Float, duration: Long) {
        if (duration > SWIPE_MAX_DURATION_MS) return
        val minDistance = SWIPE_MIN_DISTANCE_DP * resources.displayMetrics.density
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        if (abs(dx) < minDistance || abs(dx) < touchSlop) return
        if (abs(dx) < abs(dy) * SWIPE_DIRECTION_RATIO) return

        val currentIndex = tabOrder.indexOf(selectedTabId)
        if (currentIndex == -1) return

        val targetIndex = if (dx < 0) currentIndex + 1 else currentIndex - 1
        if (targetIndex !in tabOrder.indices) return

        bottomNav.selectedItemId = tabOrder[targetIndex]
    }

    override fun onStart() {
        super.onStart()
        showPendingUpdateIfReady()
        runVersionCheck()
    }

    override fun onResume() {
        super.onResume()
        enforceClassSection()
    }

    override fun onDestroy() {
        backHandler.removeCallbacks(todayPhaseTimeout)
        backHandler.removeCallbacks(resetBackFlag)
        exitToast?.cancel()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun enforceClassSection() {
        if (classSectionVerified || classSectionCheckRunning) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return

        classSectionCheckRunning = true
        FirebaseUtils.userDoc(uid).get()
            .addOnSuccessListener { snapshot ->
                classSectionCheckRunning = false
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val user = snapshot.toObject(User::class.java) ?: return@addOnSuccessListener

                val isProfessor = user.role.trim().lowercase() == Constants.ROLE_PROFESSOR

                val needsClassSection = if (isProfessor) {
                    SectionSet.parse(user.section).isEmpty()
                } else {
                    ClassSection.requiresSection(user.role) &&
                        !ClassSection.isValid(user.classLevel, user.section)
                }

                if (needsClassSection) {
                    redirectToClassSectionSetup(isProfessor)
                } else {
                    classSectionVerified = true
                }
            }
            .addOnFailureListener {
                classSectionCheckRunning = false
            }
    }

    private fun redirectToClassSectionSetup(isProfessor: Boolean) {
        val setupIntent = Intent(this, AccountSetupActivity::class.java)
        setupIntent.putExtra(AccountSetupActivity.EXTRA_CLASS_SECTION_ONLY, true)
        if (isProfessor) {
            setupIntent.putExtra(AccountSetupActivity.EXTRA_PROFESSOR_SECTIONS, true)
        }
        startActivity(setupIntent)
    }

    private fun runVersionCheck() {
        if (versionCheckRunning) return

        val now = SystemClock.elapsedRealtime()
        if (lastVersionCheckAt != 0L && now - lastVersionCheckAt < RECHECK_INTERVAL_MS) return

        versionCheckRunning = true
        lastVersionCheckAt = now

        val installedVersion = currentVersionCode()

        fetchLatestUpdate { update ->
            versionCheckRunning = false
            if (isFinishing || isDestroyed) return@fetchLatestUpdate

            val updateRequired = update != null &&
                update.downloadUrl.isNotBlank() &&
                installedVersion < update.versionCode

            if (updateRequired && update != null) {
                startDownloadIfNeeded(update)
                pendingUpdate = update
                showPendingUpdateIfReady()
            }
        }
    }

    private fun fetchLatestUpdate(onResult: (AppUpdate?) -> Unit) {
        FirebaseUtils.appUpdateRef().get()
            .addOnSuccessListener { snapshot ->
                onResult(snapshot.getValue(AppUpdate::class.java))
            }
            .addOnFailureListener {
                onResult(null)
            }
    }

    private fun startDownloadIfNeeded(update: AppUpdate) {
        if (ApkDownloadService.isDownloadedVersion(this, update.versionCode)) return
        if (ApkDownloadService.isDownloadInProgress(this)) return

        ApkDownloadService.start(
            this,
            update.downloadUrl,
            update.versionName,
            update.versionCode
        )
    }

    private fun showPendingUpdateIfReady() {
        if (!todayPhaseDone) return
        if (isFinishing || isDestroyed) return
        val update = pendingUpdate ?: return
        if (supportFragmentManager.isStateSaved) return

        pendingUpdate = null
        showUpdateSheet(update)
    }

    private fun finishTodayPhase() {
        if (todayPhaseDone) return
        todayPhaseDone = true
        backHandler.removeCallbacks(todayPhaseTimeout)
        showPendingUpdateIfReady()
    }

    private fun showUpdateSheet(update: AppUpdate) {
        val whatsNewItems = update.whatsNew
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        UpdateAvailableBottomSheet.showIfNeeded(
            supportFragmentManager,
            update.versionName,
            update.versionCode,
            update.downloadUrl,
            whatsNewItems
        )
    }

    private fun currentVersionCode(): Long {
        return try {
            val info = packageManager.getPackageInfo(packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (e: Exception) {
            0L
        }
    }

    private fun loadTodayEvents() {
        val now = Calendar.getInstance()
        val estimate = now.get(Calendar.YEAR) +
            if (now.get(Calendar.MONTH) >= Calendar.APRIL) 57 else 56

        resolveToday(listOf(estimate, estimate - 1, estimate + 1), 0)
    }

    private fun resolveToday(years: List<Int>, index: Int) {
        if (index >= years.size) {
            finishTodayPhase()
            return
        }
        CalendarRepository.loadYear(years[index]) { data ->
            if (isFinishing || isDestroyed) return@loadYear
            if (data == null) {
                resolveToday(years, index + 1)
                return@loadYear
            }
            val today = CalendarRepository.findToday()
            if (today != null) {
                todayKey = today.key()
                fetchTodayData(today)
            } else {
                resolveToday(years, index + 1)
            }
        }
    }

    private fun fetchTodayData(today: BsDate) {
        FirebaseUtils.calendarDoc(today.year.toString()).get()
            .addOnSuccessListener { snapshot ->
                todayYearEvents = CalendarDb.parseYear(today.year, snapshot.data.orEmpty())
                maybeShowTodayEvents()
            }
            .addOnFailureListener {
                todayYearEvents = emptyList()
                maybeShowTodayEvents()
            }

        FirebaseUtils.calendarDoc(CalendarDb.NATIONAL_NODE).get()
            .addOnSuccessListener { snapshot ->
                todayNationalEvents = CalendarDb.parseNational(snapshot.data.orEmpty())
                    .map { it.toEvent(today.year) }
                maybeShowTodayEvents()
            }
            .addOnFailureListener {
                todayNationalEvents = emptyList()
                maybeShowTodayEvents()
            }
    }

    private fun maybeShowTodayEvents() {
        if (todayHandled) return
        if (isFinishing || isDestroyed) return
        val key = todayKey ?: return
        val yearEvents = todayYearEvents ?: return
        val nationalEvents = todayNationalEvents ?: return

        todayHandled = true

        if (todayPhaseDone) return

        val todays = (yearEvents + nationalEvents)
            .filter { it.covers(key) }
            .filter { event ->
                if (event.resolveType() == CalendarType.VACATION) {
                    key == event.startKey || key == maxOf(event.startKey, event.endKey)
                } else {
                    true
                }
            }
            .sortedBy { it.resolveType().ordinal }

        if (todays.isEmpty()) {
            finishTodayPhase()
            return
        }

        todayQueue.clear()
        todayQueue.addAll(todays)
        showNextTodayEvent()
    }

    private fun showNextTodayEvent() {
        if (isFinishing || isDestroyed) return

        if (todayQueue.isEmpty()) {
            finishTodayPhase()
            return
        }

        val event = todayQueue.removeAt(0)
        EventDetailDialog.show(
            context = this,
            event = event,
            canManage = false,
            onEdit = {},
            onDelete = {},
            isToday = true,
            onDismiss = { showNextTodayEvent() }
        )
    }

    private fun handleBackPress() {
        if (selectedTabId != R.id.nav_home) {
            backPressedOnce = false
            backHandler.removeCallbacks(resetBackFlag)
            exitToast?.cancel()
            bottomNav.selectedItemId = R.id.nav_home
            return
        }

        if (backPressedOnce) {
            backHandler.removeCallbacks(resetBackFlag)
            exitToast?.cancel()
            finish()
            return
        }

        backPressedOnce = true
        exitToast?.cancel()
        exitToast = Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT)
        exitToast?.show()
        backHandler.removeCallbacks(resetBackFlag)
        backHandler.postDelayed(resetBackFlag, BACK_EXIT_INTERVAL)
    }

    private fun allTabs(): List<Pair<String, Fragment>> {
        return listOf(
            TAG_HOME to homeFragment,
            TAG_CHAT to chatFragment,
            TAG_SUBJECT to subjectFragment,
            TAG_MOCK to mockFragment,
            TAG_CALENDAR to calendarFragment
        )
    }

    private fun fragmentForMenuItem(itemId: Int): Fragment? {
        return when (itemId) {
            R.id.nav_home -> homeFragment
            R.id.nav_chat -> chatFragment
            R.id.nav_subject -> subjectFragment
            R.id.nav_mock -> mockFragment
            R.id.nav_calendar -> calendarFragment
            else -> null
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return

        val openPostId = intent.getStringExtra("openPostId")
        if (!openPostId.isNullOrBlank()) {
            bottomNav.selectedItemId = R.id.nav_home
        }
    }

    private fun switchTab(itemId: Int) {
        val target = fragmentForMenuItem(itemId) ?: return
        if (activeFragment === target) return

        val fromIndex = tabOrder.indexOf(selectedTabId)
        val toIndex = tabOrder.indexOf(itemId)
        val forward = toIndex > fromIndex

        val transaction = supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)

        if (forward) {
            transaction.setCustomAnimations(
                R.anim.tab_slide_in_right,
                R.anim.tab_slide_out_left
            )
        } else {
            transaction.setCustomAnimations(
                R.anim.tab_slide_in_left,
                R.anim.tab_slide_out_right
            )
        }

        allTabs().forEach { (_, fragment) ->
            if (fragment === target) transaction.show(fragment) else transaction.hide(fragment)
        }

        transaction.commit()

        activeFragment = target
        selectedTabId = itemId
    }

    private fun applySystemBars() {
        window.statusBarColor = Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        bottomNav.setBackgroundColor(Color.WHITE)
        val tint = ContextCompat.getColorStateList(this, R.color.nav_item_color)
        bottomNav.itemIconTintList = tint
        bottomNav.itemTextColor = tint
    }

}