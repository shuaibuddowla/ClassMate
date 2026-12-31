// C:/Users/USER/AndroidStudioProjects/ClassMate/app/src/main/java/com/shuaib/classmate/activities/MainActivity.kt
package com.shuaib.classmate.activities

import androidx.activity.enableEdgeToEdge

import android.Manifest
import android.content.res.Configuration
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import dagger.hilt.android.AndroidEntryPoint
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.recyclerview.widget.RecyclerView
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.shuaib.classmate.R
import com.shuaib.classmate.BuildConfig
import com.shuaib.classmate.chat.ChatNotificationHelper
import com.shuaib.classmate.chat.ChatRepository
import com.shuaib.classmate.databinding.ActivityMainBinding
import com.shuaib.classmate.fragments.FriendsFragment
import com.shuaib.classmate.fragments.NoticeFragment
import com.shuaib.classmate.fragments.PdfLibraryFragment
import com.shuaib.classmate.fragments.ProfileFragment
import com.shuaib.classmate.fragments.TimetableFragment
import com.shuaib.classmate.models.User
import com.shuaib.classmate.domain.auth.SessionRepository
import com.shuaib.classmate.notices.NoticeReminderManager
import com.shuaib.classmate.ui.BottomNavAnimator
import com.shuaib.classmate.utils.HapticHelper
import com.shuaib.classmate.utils.NoticeReadTracker
import com.shuaib.classmate.utils.NotificationRouter
import com.shuaib.classmate.utils.ThemeColors
import com.shuaib.classmate.utils.WidgetUpdater
import com.shuaib.classmate.workers.TimetableResetWorker
import java.util.Calendar
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.launch
import android.hardware.Sensor
import android.hardware.SensorManager
import android.content.Context
import com.shuaib.classmate.utils.ShakeDetector
import com.shuaib.classmate.utils.TorchManager
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.utils.AppContextManager

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var sessionRepository: SessionRepository

    private lateinit var binding: ActivityMainBinding
    private lateinit var auth: FirebaseAuth
    private lateinit var firestore: FirebaseFirestore
    private lateinit var navController: NavController
    private lateinit var appPrefs: AppPreferences

    private val mainTabs = listOf(
        R.id.nav_timetable,
        R.id.nav_notices,
        R.id.nav_upcoming,
        R.id.nav_pdf,
        R.id.nav_profile
    )
    private var isAdmin = false
    var isViewingRoutineInTimetable = true
    private var noticeBadgeListener: ListenerRegistration? = null
    private val startupHandler = Handler(Looper.getMainLooper())
    private var firstResumeHandled = false
    private var updatingBottomSelection = false
    private var bottomSystemInset = 0
    private var statusBarHeight = 0
    private var bottomChromeAllowed = true
    private var bottomChromeHiddenByScroll = false
    private var activeScrollRoot: View? = null
    private var childParentTabId: Int? = null
    private var resettingChildBackStack = false
    private val attachedRecyclerScrollListeners = mutableMapOf<RecyclerView, RecyclerView.OnScrollListener>()

    private var userDismissedNotificationPromptThisLaunch = false
    private var notificationPromptSheet: com.google.android.material.bottomsheet.BottomSheetDialog? = null

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        appPrefs.setHasRequestedNotificationPermission(true)
        if (isGranted) {
            notificationPromptSheet?.dismiss()
            notificationPromptSheet = null
            Toast.makeText(this, "Notifications enabled! You'll stay updated.", Toast.LENGTH_SHORT).show()
        } else {
            val btnAllow = notificationPromptSheet?.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAllowNotifications)
            btnAllow?.text = "Open Settings & Enable"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        applySystemBars()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBars()
        binding.starfield.isVisible = ThemeColors.isDark(this)

        auth = FirebaseAuth.getInstance()
        firestore = FirebaseFirestore.getInstance()
        appPrefs = AppPreferences(this)
        synchronizeV2Session()
        if (appPrefs.isShakeToTorchEnabled()) {
            com.shuaib.classmate.services.ShakeToTorchService.start(this)
        }

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
        if (navHostFragment != null) {
            navController = navHostFragment.navController
            setupChildNavigationOverlay()
        } else {
            Log.e("MainActivity", "NavHostFragment not found!")
            finish()
            return
        }

        setupViewPager()
        applyRootInsets()
        applyBottomNavInsets()

        binding.bottomNav.setOnItemSelectedListener { item ->
            if (updatingBottomSelection) return@setOnItemSelectedListener true
            val index = mainTabs.indexOf(item.itemId)
            if (index != -1) {
                showMainTab(item.itemId)
            }
            true
        }

        handleNotificationIntent(intent)
        deferStartupWork()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.navHostFragment.isVisible) {
                    val popped = navController.popBackStack()
                    if (!popped) {
                        binding.navHostFragment.isVisible = false
                        binding.mainViewPager.isVisible = true
                        showMainTab(childParentTabId ?: R.id.nav_timetable)
                    }
                } else {
                    val currentTabId = mainTabs.getOrNull(binding.mainViewPager.currentItem)
                    if (currentTabId != R.id.nav_timetable) {
                        showMainTab(R.id.nav_timetable)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
    }

    private fun synchronizeV2Session() {
        if (auth.currentUser == null || !sessionRepository.isConfigured) return

        lifecycleScope.launch {
            sessionRepository.synchronizeFirebaseSession()
                .onSuccess { profile ->
                    AppContextManager.applyV2Session(profile)
                    checkAdminStatus()
                    Log.i(
                        "V2Session",
                        "Firebase-to-Supabase startup sync succeeded: ${profile.status}"
                    )
                }
                .onFailure { error ->
                    Log.e("V2Session", "Firebase-to-Supabase startup sync failed", error)
                    if (BuildConfig.DEBUG) {
                        Toast.makeText(
                            this@MainActivity,
                            "V2 setup failed: ${error.message ?: error.javaClass.simpleName}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        }
    }

    fun setMainPageSwipeEnabled(enabled: Boolean) {
        binding.mainViewPager.isUserInputEnabled = enabled
    }

    private fun setupViewPager() {
        val adapter = MainPagerAdapter(this)
        binding.mainViewPager.adapter = adapter
        // Load distant tabs when opened so Library and Profile requests do not
        // compete with the timetable on the first screen.
        binding.mainViewPager.offscreenPageLimit = 1

        binding.mainViewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val tabId = mainTabs[position]
                if (!updatingBottomSelection) {
                    HapticHelper.lightPop(binding.bottomNav)
                }
                updatingBottomSelection = true
                binding.bottomNav.selectedItemId = tabId
                updatingBottomSelection = false

                updateBottomNavItemStates(tabId)
                updateBottomChromeVisibility(tabId)
                setMainPageSwipeEnabled(true)

                if (tabId == R.id.nav_notices) {
                    NoticeReadTracker.markReadNow(this@MainActivity)
                    updateNoticeBadge(0)
                } else {
                    refreshUnreadNoticeBadge()
                }
                applySystemBars()
            }
        })
    }

    private fun setupChildNavigationOverlay() {
        navController.addOnDestinationChangedListener { _, destination, _ ->
            val destinationId = destination.id
            if (resettingChildBackStack) return@addOnDestinationChangedListener
            if (destinationId in MAIN_TAB_DESTINATIONS) {
                val tabId = childParentTabId ?: destinationId
                childParentTabId = null
                if (binding.navHostFragment.isVisible) {
                    binding.navHostFragment.isVisible = false
                    binding.mainViewPager.isVisible = true
                    showMainTab(tabId)
                }
                return@addOnDestinationChangedListener
            }

            val tabId = TAB_DESTINATION_MAP[destinationId] ?: childParentTabId
            updateBottomNavSelection(tabId ?: destinationId)
            updateBottomChromeVisibility(destinationId)
            applySystemBars()
        }
    }

    fun showMainTab(tabId: Int) {
        val index = mainTabs.indexOf(tabId)
        if (index == -1) return
        childParentTabId = null
        binding.navHostFragment.isVisible = false
        binding.mainViewPager.isVisible = true
        if (binding.mainViewPager.currentItem != index) {
            binding.mainViewPager.currentItem = index
        }
        updateBottomNavSelection(tabId)
        updateBottomNavItemStates(tabId)
        updateBottomChromeVisibility(tabId)
    }

    fun openChildDestination(parentTabId: Int, destinationId: Int, args: Bundle? = null) {
        val parentIndex = mainTabs.indexOf(parentTabId)
        if (parentIndex != -1 && binding.mainViewPager.currentItem != parentIndex) {
            binding.mainViewPager.currentItem = parentIndex
        }
        childParentTabId = parentTabId
        binding.mainViewPager.isVisible = false
        binding.navHostFragment.isVisible = true
        updateBottomNavSelection(parentTabId)
        updateBottomChromeVisibility(destinationId)

        runCatching {
            resettingChildBackStack = true
            try {
                navController.popBackStack(navController.graph.startDestinationId, false)
            } finally {
                resettingChildBackStack = false
            }
            navController.navigate(destinationId, args)
        }.onFailure {
            Log.e("MainActivity", "Child navigation failed to $destinationId", it)
            showMainTab(parentTabId)
        }
    }

    private inner class MainPagerAdapter(activity: AppCompatActivity) : FragmentStateAdapter(activity) {
        override fun getItemCount(): Int = mainTabs.size
        override fun createFragment(position: Int): androidx.fragment.app.Fragment {
            return when (mainTabs[position]) {
                R.id.nav_timetable -> TimetableFragment()
                R.id.nav_notices -> NoticeFragment()
                R.id.nav_upcoming -> com.shuaib.classmate.fragments.UpcomingAssessmentsFragment()
                R.id.nav_pdf -> PdfLibraryFragment()
                R.id.nav_profile -> ProfileFragment()
                else -> TimetableFragment()
            }
        }
    }

    private fun getCurrentDestinationId(): Int {
        return if (binding.mainViewPager.isVisible) {
            mainTabs.getOrNull(binding.mainViewPager.currentItem) ?: -1
        } else {
            navController.currentDestination?.id ?: -1
        }
    }

    private fun checkAdminStatus() {
        val uid = auth.currentUser?.uid ?: return
        val v2Context = AppContextManager.appContextFlow.value
        val v2Admin = v2Context.isAdmin()
        if (sessionRepository.isConfigured && !v2Context.v2SessionActive) return
        if (v2Context.v2SessionActive) {
            isAdmin = v2Admin
            return
        }
        firestore.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                if (!doc.exists()) {
                    isAdmin = v2Admin
                    return@addOnSuccessListener
                }
                val user = doc.toObject(User::class.java)
                isAdmin = if (v2Context.v2SessionActive) v2Admin else user?.isAdmin() == true
            }
            .addOnFailureListener {
                isAdmin = v2Admin
            }
    }

    private fun updateBottomChromeVisibility(destinationId: Int) {
        bottomChromeAllowed = destinationId in MAIN_TAB_DESTINATIONS
        bottomChromeHiddenByScroll = false
        clearBottomChromeScrollBehavior()
        binding.bottomNav.animate().cancel()
        binding.bottomNav.translationY = 0f
        binding.bottomNav.alpha = 1f
        binding.bottomNav.isVisible = bottomChromeAllowed
        if (bottomChromeAllowed) {
            attachBottomChromeScrollBehavior(destinationId)
        }
    }

    private fun attachBottomChromeScrollBehavior(destinationId: Int) {
        if (destinationId !in MAIN_TAB_DESTINATIONS) return
        val pageIndex = mainTabs.indexOf(destinationId)
        if (pageIndex == -1) return

        binding.mainViewPager.post {
            if (!bottomChromeAllowed ||
                !binding.mainViewPager.isVisible ||
                binding.mainViewPager.currentItem != pageIndex
            ) return@post

            val root = currentMainPagerFragmentView(pageIndex)
            if (root == null) {
                binding.mainViewPager.postDelayed({
                    if (!bottomChromeAllowed ||
                        !binding.mainViewPager.isVisible ||
                        binding.mainViewPager.currentItem != pageIndex
                    ) return@postDelayed

                    currentMainPagerFragmentView(pageIndex)?.let { retryRoot ->
                        activeScrollRoot = retryRoot
                        attachScrollCallbacks(retryRoot)
                    }
                }, 120L)
                return@post
            }

            activeScrollRoot = root
            attachScrollCallbacks(root)
        }
    }

    private fun currentMainPagerFragmentView(pageIndex: Int): View? {
        val itemId = binding.mainViewPager.adapter?.getItemId(pageIndex) ?: pageIndex.toLong()
        return supportFragmentManager.findFragmentByTag("f$itemId")?.view
    }

    private fun clearBottomChromeScrollBehavior() {
        activeScrollRoot?.let { clearNestedScrollCallbacks(it) }
        attachedRecyclerScrollListeners.forEach { (recyclerView, listener) ->
            recyclerView.removeOnScrollListener(listener)
        }
        attachedRecyclerScrollListeners.clear()
        activeScrollRoot = null
    }

    private fun attachScrollCallbacks(view: View) {
        when (view) {
            is RecyclerView -> {
                if (attachedRecyclerScrollListeners.containsKey(view)) return
                val listener = object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        handleBottomChromeScrollDelta(dy)
                    }
                }
                view.addOnScrollListener(listener)
                attachedRecyclerScrollListeners[view] = listener
            }
            is androidx.core.widget.NestedScrollView -> {
                var previousY = view.scrollY
                view.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                    val delta = if (oldScrollY != scrollY) scrollY - oldScrollY else scrollY - previousY
                    previousY = scrollY
                    handleBottomChromeScrollDelta(delta)
                }
            }
        }

        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                attachScrollCallbacks(view.getChildAt(index))
            }
        }
    }

    private fun clearNestedScrollCallbacks(view: View) {
        if (view is androidx.core.widget.NestedScrollView) {
            view.setOnScrollChangeListener(null as View.OnScrollChangeListener?)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                clearNestedScrollCallbacks(view.getChildAt(index))
            }
        }
    }

    private fun handleBottomChromeScrollDelta(deltaY: Int) {
        if (!bottomChromeAllowed) return
        when {
            deltaY > BOTTOM_CHROME_SCROLL_THRESHOLD -> setBottomChromeHiddenByScroll(true)
            deltaY < -BOTTOM_CHROME_SCROLL_THRESHOLD -> setBottomChromeHiddenByScroll(false)
        }
    }

    private fun setBottomChromeHiddenByScroll(hidden: Boolean) {
        if (!bottomChromeAllowed || bottomChromeHiddenByScroll == hidden) return
        bottomChromeHiddenByScroll = hidden
        val navOffset = if (hidden) {
            binding.bottomNav.height + bottomSystemInset + dp(24)
        } else {
            0
        }.toFloat()
        val fabOffset = if (hidden) dp(88).toFloat() else 0f

        if (!binding.bottomNav.isVisible) binding.bottomNav.isVisible = true
        binding.bottomNav.animate()
            .translationY(navOffset)
            .alpha(if (hidden) 0f else 1f)
            .setDuration(BOTTOM_CHROME_ANIMATION_MS)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .withEndAction {
                if (!hidden && bottomChromeAllowed) binding.bottomNav.isVisible = true
            }
            .start()
    }

    private fun updateBottomNavSelection(destinationId: Int) {
        val selectedTabId = TAB_DESTINATION_MAP[destinationId] ?: return
        if (binding.bottomNav.selectedItemId == selectedTabId) return
        updatingBottomSelection = true
        try {
            binding.bottomNav.selectedItemId = selectedTabId
        } finally {
            updatingBottomSelection = false
        }
    }

    private fun updateBottomNavItemStates(selectedTabId: Int?) {
        val activeIndex = mainTabs.indexOf(selectedTabId ?: -1)
        if (activeIndex != -1) {
            binding.bottomNav.updateActiveTab(activeIndex, mainTabs.size)
        }

        if (com.shuaib.classmate.utils.AnimUtils.isReduceMotionEnabled(this)) {
            MAIN_TAB_DESTINATIONS.forEach { tabId ->
                val itemView = binding.bottomNav.findViewById<View>(tabId) ?: return@forEach
                val selected = tabId == selectedTabId
                itemView.scaleX = if (selected) 1.05f else 1f
                itemView.scaleY = if (selected) 1.05f else 1f
                itemView.translationY = if (selected) -dp(3).toFloat() else 0f
            }
            return
        }

        MAIN_TAB_DESTINATIONS.forEach { tabId ->
            val itemView = binding.bottomNav.findViewById<View>(tabId) ?: return@forEach
            val selected = tabId == selectedTabId
            itemView.animate().cancel()
            
            // Concept 1 Physics: Elastic fluid spring with scale compression & gentle elevation lift
            val targetScale = if (selected) 1.08f else 1f
            val targetTranslation = if (selected) -dp(4).toFloat() else 0f
            val duration = if (selected) 320L else 200L
            val interpolator = if (selected) {
                android.view.animation.OvershootInterpolator(1.85f)
            } else {
                android.view.animation.DecelerateInterpolator(1.5f)
            }
            
            itemView.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .translationY(targetTranslation)
                .setDuration(duration)
                .setInterpolator(interpolator)
                .start()
        }
    }

    private fun applyRootInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            statusBarHeight = systemBars.top
            bottomSystemInset = systemBars.bottom
            applySystemBars()
            insets
        }
    }

    private fun applyBottomNavInsets() {
        val baseHorizontal = resources.getDimensionPixelSize(R.dimen.bottom_nav_inner_horizontal_padding)
        val baseVertical = resources.getDimensionPixelSize(R.dimen.bottom_nav_inner_vertical_padding)
        val baseBottomMargin = resources.getDimensionPixelSize(R.dimen.bottom_nav_bottom_margin)

        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { view, insets ->
            bottomSystemInset = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            view.setPadding(baseHorizontal, baseVertical, baseHorizontal, baseVertical)
            view.layoutParams = (view.layoutParams as ConstraintLayout.LayoutParams).apply {
                bottomMargin = baseBottomMargin + bottomSystemInset
            }
            insets
        }
    }

    private fun navigateBottom(destinationId: Int) {
        if (destinationId !in MAIN_TAB_DESTINATIONS) return
        if (navController.currentDestination?.id == destinationId) return

        val options = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setRestoreState(true)
            .setPopUpTo(navController.graph.startDestinationId, false, true)
            .build()

        runCatching {
            navController.navigate(destinationId, null, options)
        }.onFailure {
            Log.e("BottomNavDebug", "Navigation failed to $destinationId", it)
        }
    }

    private fun showAdminPopupMenu(view: View) {
        val popup = PopupMenu(this, view)
        popup.menu.add(0, 1, 0, "Post Notices")
        popup.menu.add(0, 2, 1, "Timetable Editor")
        popup.menu.add(0, 3, 2, "Create Poll")
        popup.menu.add(0, 4, 3, "Upload a PDF")

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> startActivity(Intent(this, PostNoticeActivity::class.java))
                2 -> startActivity(Intent(this, TimetableManagementActivity::class.java))
                3 -> startActivity(Intent(this, CreatePollActivity::class.java))
                4 -> startActivity(Intent(this, PdfUploadActivity::class.java))
            }
            true
        }
        popup.show()
    }

    override fun onResume() {
        super.onResume()
        applySystemBars()
        if (!firstResumeHandled) {
            firstResumeHandled = true
            return
        }
        WidgetUpdater.refresh(this)
        refreshUnreadNoticeBadge()
        handleNotificationRouting()
        if (isNotificationPermissionGranted()) {
            notificationPromptSheet?.dismiss()
            notificationPromptSheet = null
        } else if (notificationPromptSheet?.isShowing != true && !userDismissedNotificationPromptThisLaunch) {
            checkNotificationPermission()
        }
    }

    private fun applySystemBars() {
        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        val isNoticesTab = if (::binding.isInitialized) {
            binding.mainViewPager.isVisible && mainTabs.getOrNull(binding.mainViewPager.currentItem) == R.id.nav_notices
        } else {
            false
        }

        if (::binding.isInitialized) {
            val topPadding = if (isNoticesTab) 0 else statusBarHeight
            binding.mainViewPager.setPadding(0, topPadding, 0, 0)
            binding.navHostFragment.setPadding(0, statusBarHeight, 0, bottomSystemInset)
        }

        try {
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !isNight
                isAppearanceLightNavigationBars = !isNight
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to set system bar appearance: ${e.message}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        startupHandler.removeCallbacksAndMessages(null)
        noticeBadgeListener?.remove()
    }

    private fun deferStartupWork() {
        startupHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            checkAdminStatus()
            listenForUnreadNotices()
            handleNotificationRouting()
            checkNotificationPermission()
        }, FIRST_DRAW_WORK_DELAY_MS)

        startupHandler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            WidgetUpdater.refresh(this)
            scheduleMidnightReset()
            NoticeReminderManager.syncRemindersWithLocal(this)
            com.shuaib.classmate.services.AutoMuteScheduler.scheduleAlarms(this)
        }, BACKGROUND_WORK_DELAY_MS)

    }

    private fun listenForUnreadNotices() {
        noticeBadgeListener?.remove()
        noticeBadgeListener = null
        if (sessionRepository.isConfigured) {
            // The legacy Firestore badge is not a valid count for the V2 feed.
            updateNoticeBadge(0)
            return
        }
        val batchId = com.shuaib.classmate.utils.AppContextManager.getBatchId()
        val lastReadTime = com.google.firebase.Timestamp(java.util.Date(NoticeReadTracker.lastReadMillis(this)))
        noticeBadgeListener = firestore.collection("batches").document(batchId).collection("notices")
            .whereGreaterThan("timestamp", lastReadTime)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e("MainActivity", "Error listening for unread notices", error)
                    return@addSnapshotListener
                }
                val unreadCount = snapshot?.size() ?: 0
                updateNoticeBadge(unreadCount)
            }
    }

    private fun refreshUnreadNoticeBadge() {
        listenForUnreadNotices()
    }

    private fun updateNoticeBadge(count: Int) {
        val badge = binding.bottomNav.getOrCreateBadge(R.id.nav_notices)
        if (count > 0) {
            badge.isVisible = true
            badge.number = count
            badge.maxCharacterCount = 3
            badge.backgroundColor = ThemeColors.error(this)
            badge.badgeTextColor = ThemeColors.onPrimary(this)
        } else {
            binding.bottomNav.removeBadge(R.id.nav_notices)
        }
    }

    private fun handleNotificationRouting() {
        val tab = NotificationRouter.pendingTab ?: return
        val subject = NotificationRouter.pendingSubject

        when (tab) {
            "notices" -> showMainTab(R.id.nav_notices)
            "timetable" -> showMainTab(R.id.nav_timetable)
            "pdf_library" -> {
                showMainTab(R.id.nav_pdf)
                if (subject != null) {
                    val bundle = bundleOf("subjectName" to subject)
                    openChildDestination(R.id.nav_pdf, R.id.fragment_subject_pdf_list, bundle)
                }
            }
        }

        NotificationRouter.pendingTab = null
        NotificationRouter.pendingSubject = null
        NotificationRouter.pendingChatRoomId = null
        NotificationRouter.pendingChatSenderId = null
        NotificationRouter.pendingChatRoomType = null
        NotificationRouter.pendingChatSenderName = null
    }

    private fun scheduleMidnightReset() {
        val now = Calendar.getInstance()
        val midnight = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val delay = midnight.timeInMillis - now.timeInMillis

        val resetWork = OneTimeWorkRequestBuilder<TimetableResetWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(this).enqueueUniqueWork(
            "midnight_reset",
            ExistingWorkPolicy.REPLACE,
            resetWork
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val FIRST_DRAW_WORK_DELAY_MS = 1200L
        private const val BACKGROUND_WORK_DELAY_MS = 3000L
        private const val BOTTOM_CHROME_SCROLL_THRESHOLD = 8
        private const val BOTTOM_CHROME_ANIMATION_MS = 220L

        private val MAIN_TAB_DESTINATIONS = setOf(
            R.id.nav_timetable,
            R.id.nav_notices,
            R.id.nav_upcoming,
            R.id.nav_pdf,
            R.id.nav_profile
        )

        private val TAB_DESTINATION_MAP = mapOf(
            R.id.nav_timetable to R.id.nav_timetable,
            R.id.nav_notices to R.id.nav_notices,
            R.id.nav_upcoming to R.id.nav_upcoming,
            R.id.nav_pdf to R.id.nav_pdf,
            R.id.fragment_library_all_files to R.id.nav_pdf,
            R.id.fragment_library_search to R.id.nav_pdf,
            R.id.fragment_subject_pdf_list to R.id.nav_pdf,
            R.id.nav_profile to R.id.nav_profile
        )
    }

    private fun isNotificationPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
        }
    }

    private fun checkNotificationPermission() {
        if (isFinishing || isDestroyed) return
        if (userDismissedNotificationPromptThisLaunch) return
        if (isNotificationPermissionGranted()) {
            notificationPromptSheet?.dismiss()
            notificationPromptSheet = null
            return
        }
        showNotificationPermissionSheet()
    }

    private fun showNotificationPermissionSheet() {
        if (isFinishing || isDestroyed) return
        if (notificationPromptSheet?.isShowing == true) return

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(
            this,
            R.style.Theme_ClassMate_BottomSheetDialog
        )
        val view = layoutInflater.inflate(R.layout.dialog_notification_permission, null, false)
        dialog.setContentView(view)

        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (bottomSheet != null) {
                val behavior = com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet)
                behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }

        val btnAllow = view.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnAllowNotifications)
        val btnLater = view.findViewById<View>(R.id.btnDismissNotificationPrompt)

        val isPermanentlyDenied = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appPrefs.hasRequestedNotificationPermission() && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            !androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
        }

        if (isPermanentlyDenied) {
            btnAllow?.text = "Open Settings & Enable"
        } else {
            btnAllow?.text = "Allow Notifications"
        }

        btnAllow?.setOnClickListener {
            HapticHelper.lightPop(it)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val needsSettings = appPrefs.hasRequestedNotificationPermission() &&
                    !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                if (needsSettings) {
                    openNotificationSettings()
                } else {
                    requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                openNotificationSettings()
            }
        }

        btnLater?.setOnClickListener {
            HapticHelper.lightPop(it)
            userDismissedNotificationPromptThisLaunch = true
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            notificationPromptSheet = null
        }

        notificationPromptSheet = dialog
        dialog.show()
    }

    private fun openNotificationSettings() {
        try {
            val intent = Intent().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    action = android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                } else {
                    action = android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                    data = android.net.Uri.fromParts("package", packageName, null)
                }
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return

        val noticeId = intent.getStringExtra("noticeId")
            ?: intent.data?.takeIf { it.scheme == "classmate" && it.host == "notice" }?.lastPathSegment
        if (!noticeId.isNullOrBlank()) {
            NotificationRouter.pendingNoticeId = noticeId
            showMainTab(R.id.nav_notices)
            return
        }

        // Handle OneSignal / Other Notifications
        intent.getStringExtra("OPEN_TAB")?.let { tab ->
            when (tab) {
                "notices" -> showMainTab(R.id.nav_notices)
                "polls" -> showMainTab(R.id.nav_notices)
                "timetable" -> showMainTab(R.id.nav_timetable)
                "bus_schedule" -> {
                    com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = true
                    showMainTab(R.id.nav_timetable)
                    binding.mainViewPager.post {
                        if (com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode) {
                            findViewById<android.view.View>(R.id.btnToggleBus)?.let { btn ->
                                com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = false
                                btn.performClick()
                            }
                        }
                    }
                }
                "pdf_library" -> showMainTab(R.id.nav_pdf)
            }
        }
    }
}
