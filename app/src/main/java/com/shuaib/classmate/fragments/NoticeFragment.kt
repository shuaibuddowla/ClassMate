// com/shuaib/classmate/fragments/NoticeFragment.kt
package com.shuaib.classmate.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import android.view.animation.AnimationUtils
import com.google.android.material.snackbar.Snackbar
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SetOptions
import com.shuaib.classmate.R
import com.shuaib.classmate.activities.MainActivity
import com.shuaib.classmate.activities.PostNoticeActivity
import com.shuaib.classmate.adapters.NoticeAdapter
import com.shuaib.classmate.adapters.NoticeGroupHeader
import com.shuaib.classmate.databinding.FragmentNoticeBinding
import com.shuaib.classmate.models.Notice
import com.shuaib.classmate.models.Poll
import com.shuaib.classmate.notices.NoticeEngagement
import com.shuaib.classmate.notices.NoticeCommentsBottomSheetFragment
import com.shuaib.classmate.notices.NoticeLikeManager
import com.shuaib.classmate.notices.NoticeBookmarkManager
import com.shuaib.classmate.repositories.NoticeRepository
import com.shuaib.classmate.notices.NoticeReminderManager
import com.shuaib.classmate.notices.NoticeUi
import com.shuaib.classmate.utils.NetworkMonitor
import com.shuaib.classmate.utils.ThemeColors
import com.shuaib.classmate.utils.AppContextManager
import com.shuaib.classmate.utils.HapticHelper
import com.shuaib.classmate.utils.applyClickAnimation
import com.shuaib.classmate.viewmodels.NoticeViewModel
import kotlinx.coroutines.launch
import java.util.Locale

private val UUID_PATTERN = Regex("(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

class NoticeFragment : Fragment() {

    private var _binding: FragmentNoticeBinding? = null
    private val binding get() = _binding!!

    private lateinit var db: FirebaseFirestore
    private lateinit var auth: FirebaseAuth
    private lateinit var noticeAdapter: NoticeAdapter
    private val noticeViewModel: NoticeViewModel by viewModels()

    private var isAdmin = false
    private var currentUserId = ""
    private var selectedFilter = NoticeFilter.ALL
    private var lastFilter: NoticeFilter? = null
    private var searchQuery = ""
    private var allNotices: List<Notice> = emptyList()
    private var allPolls: List<Poll> = emptyList()
    private val fetchedEngagementNoticeIds = mutableSetOf<String>()
    private val likeCountByNotice = mutableMapOf<String, Int>()
    private var likedNoticeIds: Set<String> = emptySet()
    private val pendingPinnedState = mutableMapOf<String, Boolean>()
    private val personallyPinnedNoticeIds = mutableSetOf<String>()
    private var currentRenderedItems: List<Any> = emptyList()
    private var todayReminderShown = false

    private var statusBarHeight = 0
    private var totalScrollY = 0

    private enum class NoticeFilter(val label: String, val icon: String) {
        ALL("All", "✨"),
        NOTICES("Notices", "📢"),
        DEADLINES("Deadlines", "⏰"),
        POLLS("Polls", "📊"),
        RESOURCES("Resources", "📚"),
        EXAMS("Exams", "📝")
    }

    private val homeFilters = listOf(
        NoticeFilter.ALL,
        NoticeFilter.NOTICES,
        NoticeFilter.DEADLINES,
        NoticeFilter.POLLS,
        NoticeFilter.RESOURCES,
        NoticeFilter.EXAMS
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentNoticeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = FirebaseFirestore.getInstance()
        auth = FirebaseAuth.getInstance()
        currentUserId = auth.currentUser?.uid.orEmpty()
        val noticeIdArg = arguments?.getString("noticeId")
        if (!noticeIdArg.isNullOrBlank()) {
            com.shuaib.classmate.utils.NotificationRouter.pendingNoticeId = noticeIdArg
        }

        setupRecyclerView()
        setupTopBar()
        setupSearch()
        ViewCompat.setOnApplyWindowInsetsListener(binding.noticeHeaderPanel) { _, insets ->
            val statusBarHeight = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            this.statusBarHeight = statusBarHeight
            adjustHeaderOnScroll(totalScrollY)
            updateFeedInsets()
            insets
        }

        observeCachedNotices()
        checkAdminAccess()
        fetchData()

        binding.swipeRefresh.setOnRefreshListener {
            HapticHelper.lightPop(binding.swipeRefresh)
            fetchData()
        }
        val context = context ?: return
        binding.swipeRefresh.setProgressBackgroundColorSchemeColor(ThemeColors.surface(context))
        binding.swipeRefresh.setColorSchemeColors(
            ThemeColors.primarySoft(context),
            ThemeColors.info(context),
            ThemeColors.textSecondary(context)
        )
    }

    override fun onResume() {
        super.onResume()
    }

    private fun setupRecyclerView() {
        currentRenderedItems = emptyList()
        noticeAdapter = NoticeAdapter(
            currentUserId = currentUserId,
            isAdminProvider = { isAdmin },
            canManageNotice = { notice -> canManageNotice(notice) },
            onNoticeClick = { /* Handled inline via expansion toggle */ },
            onLikeClick = { notice -> toggleNoticeLike(notice) },
            onCommentClick = { notice -> showCommentsBottomSheet(notice.id) },
            onPinClick = { notice -> togglePin(notice) },
            onReminderClick = { notice -> NoticeReminderManager.showReminderOptions(requireContext(), notice) },
            onNoticeLongClick = { notice -> showNoticeActionsDialog(notice) },
            onCopyClick = { notice -> copyNoticeToClipboard(notice) },
            onPollVote = { pollId, option -> castVote(pollId, option) },
            onPollMultiVote = { poll, option -> toggleMultiVote(poll, option) },
            onPollDelete = { pollId -> deletePoll(pollId) }
        )
        binding.rvNotices.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = noticeAdapter
            itemAnimator?.changeDuration = 0
            
            addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                    super.onScrolled(recyclerView, dx, dy)
                    totalScrollY += dy
                    if (!recyclerView.canScrollVertically(-1)) {
                        totalScrollY = 0
                    }
                    adjustHeaderOnScroll(totalScrollY)

                }
            })
        }
    }

    private fun setupTopBar() {
        binding.btnPostNotice.applyClickAnimation { startActivity(Intent(requireContext(), PostNoticeActivity::class.java)) }
        binding.btnEmptyPost.applyClickAnimation { startActivity(Intent(requireContext(), PostNoticeActivity::class.java)) }
        binding.btnEmptyReset.applyClickAnimation { resetFiltersAndSearch() }
        binding.btnLoadOlder.applyClickAnimation { noticeViewModel.loadOlderNotices() }
    }

    private fun resetFiltersAndSearch() {
        selectedFilter = NoticeFilter.ALL
        searchQuery = ""
        binding.etNoticeSearch.text?.clear()
        noticeAdapter.setSearchQuery("")
        setSearchMode(false)
        renderFeed()
    }

    private fun setupSearch() {
        com.shuaib.classmate.ui.search.ClassMateSearchUi.attach(
            container = binding.searchContainer,
            input = binding.etNoticeSearch,
            icon = binding.ivNoticeSearchIcon,
            onQueryChanged = { raw ->
                searchQuery = raw.trim()
                noticeAdapter.setSearchQuery(searchQuery)
                renderFeed()
            }
        )
        binding.btnSearch.applyClickAnimation { setSearchMode(true) }
        binding.btnCloseSearch.applyClickAnimation {
            if (binding.etNoticeSearch.text?.isNotEmpty() == true) {
                binding.etNoticeSearch.text?.clear()
            } else {
                setSearchMode(false)
            }
        }
    }

    private fun setSearchMode(enabled: Boolean) {
        if (enabled) {
            binding.btnSearch.isVisible = false
            com.shuaib.classmate.ui.search.ClassMateSearchUi.expandHeader(
                searchHeader = binding.searchContainer,
                input = binding.etNoticeSearch,
                hideView = binding.headerTitleBlock
            )
        } else {
            com.shuaib.classmate.ui.search.ClassMateSearchUi.collapseHeader(
                searchHeader = binding.searchContainer,
                input = binding.etNoticeSearch,
                showView = binding.headerTitleBlock,
                onHidden = {
                    if (_binding != null) binding.btnSearch.isVisible = true
                }
            )
        }
    }

    private fun fetchData() {
        if (_binding == null) return
        fetchedEngagementNoticeIds.clear()
        if (!binding.swipeRefresh.isRefreshing && allNotices.isEmpty()) {
            binding.shimmerView.isVisible = true
            binding.shimmerView.startShimmer()
            binding.rvNotices.isVisible = false
        }
        binding.emptyNoticeState.isVisible = false
        binding.swipeRefresh.isRefreshing = true
        binding.tvNoticeSubtitle.text = getString(R.string.notice_home_loading)

        if (::noticeAdapter.isInitialized) {
            noticeAdapter.clearAnimationRegistry()
        }
        noticeViewModel.refresh()

        if (NetworkMonitor.isOnline(requireContext())) {
            fetchPolls()
        } else {
            binding.swipeRefresh.isRefreshing = false
            binding.shimmerView.stopShimmer()
            binding.shimmerView.isVisible = false
            binding.rvNotices.isVisible = true
            renderFeed()
        }
    }

    private fun observeCachedNotices() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    noticeViewModel.notices.collect { notices ->
                        if (_binding == null) return@collect
                        allNotices = notices
                        reconcilePendingPinState(notices)

                        binding.shimmerView.stopShimmer()
                        binding.shimmerView.isVisible = false
                        binding.rvNotices.isVisible = true

                        fetchEngagementState(notices.map { it.id }.filter { it.isNotBlank() }.toSet())
                        renderFeed()

                        // Show today's notices reminder banner (once per session)
                        if (!todayReminderShown) {
                            val todayStart = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.HOUR_OF_DAY, 0)
                                set(java.util.Calendar.MINUTE, 0)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }.timeInMillis
                            val todayCount = notices.count { notice ->
                                val ts = notice.timestamp?.toDate()?.time ?: 0L
                                ts >= todayStart
                            }
                            if (todayCount > 0) {
                                showTodayReminderBanner(todayCount)
                            }
                        }
                    }
                }
                launch {
                    noticeViewModel.isRefreshing.collect { refreshing ->
                        if (_binding == null) return@collect
                        if (!refreshing) {
                            binding.swipeRefresh.isRefreshing = false
                        }
                    }
                }
                launch {
                    noticeViewModel.isLoadingOlder.collect { loading ->
                        if (_binding == null) return@collect
                        binding.progressOlder.isVisible = loading
                        binding.btnLoadOlder.isEnabled = !loading
                        binding.btnLoadOlder.text = if (loading) "Loading previous notices…" else "Load previous notices"
                    }
                }
                launch {
                    AppContextManager.appContextFlow.collect { context ->
                        if (_binding == null || !context.v2SessionActive) return@collect
                        isAdmin = context.role in setOf("admin", "teacher", "cr")
                        binding.btnPostNotice.isVisible = isAdmin
                        binding.btnEmptyPost.isVisible = isAdmin && allNotices.isEmpty() && allPolls.isEmpty()
                    }
                }
            }
        }
    }

    private fun fetchPolls() {
        val pollDocsTask = db.collection("polls").get()
        pollDocsTask.addOnSuccessListener { querySnapshot ->
            if (_binding == null) return@addOnSuccessListener
            val docs = querySnapshot.documents
            if (docs.isEmpty()) {
                showFetchedPolls(emptyList())
                return@addOnSuccessListener
            }

            val tasks = docs.map { it.reference.collection("votes").get() }
            Tasks.whenAllComplete(tasks)
                .addOnSuccessListener {
                    if (_binding == null) return@addOnSuccessListener
                    val polls = mutableListOf<Poll>()
                    docs.forEachIndexed { index, doc ->
                        val voteTask = tasks[index]
                        val votes = if (voteTask.isSuccessful) voteTask.result as? QuerySnapshot else null
                        polls.add(buildPoll(doc, votes))
                    }
                    showFetchedPolls(polls)
                }
                .addOnFailureListener {
                    handlePollRefreshFailure("Could not load poll votes.")
                }
        }.addOnFailureListener {
            handlePollRefreshFailure("Could not load polls.")
        }
    }

    private fun showFetchedPolls(polls: List<Poll>) {
        if (_binding == null) return
        allPolls = polls
        binding.shimmerView.stopShimmer()
        binding.shimmerView.isVisible = false
        binding.rvNotices.isVisible = true
        binding.swipeRefresh.isRefreshing = false
        renderFeed()
    }

    private fun handlePollRefreshFailure(message: String) {
        if (_binding == null) return
        binding.swipeRefresh.isRefreshing = false
        binding.shimmerView.stopShimmer()
        binding.shimmerView.isVisible = false
        binding.rvNotices.isVisible = true

        if (allPolls.isEmpty()) {
            showFetchedPolls(emptyList())
        } else {
            renderFeed()
        }
        if (NetworkMonitor.isOnline(requireContext()) || allNotices.isEmpty()) {
            showNoticeError(message)
        }
    }

    private fun renderFeed(scrollToTop: Boolean = false) {
        if (_binding == null || !::noticeAdapter.isInitialized) return

        viewLifecycleOwner.lifecycleScope.launch {
            val pinnedIds = pinnedNoticeIds()
            val filteredItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                (allNotices + allPolls)
                    .filter { item -> itemMatchesFilter(item) }
                    .filter { item -> itemMatchesSearch(item) }
                    .sortedWith(
                        compareByDescending<Any> { item -> item is Notice && item.id in pinnedIds }
                            .thenByDescending { item -> itemTimestampMillis(item) }
                    )
            }

            if (_binding == null) return@launch
            updateNoticeHomeSubtitle(filteredItems.size)

            val rendered = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val pinnedItems = filteredItems.filterIsInstance<Notice>().filter { it.id in pinnedIds }
                val normalItems = filteredItems.filterNot { it is Notice && it.id in pinnedIds }

                val sections = linkedMapOf(
                    "Today" to mutableListOf<Any>(),
                    "Yesterday" to mutableListOf(),
                    "Earlier This Week" to mutableListOf(),
                    "Older" to mutableListOf()
                )

                normalItems.forEach { item ->
                    val section = NoticeUi.sectionFor(itemTimestampMillis(item))
                    sections.getOrPut(section) { mutableListOf() }.add(item)
                }

                val list = mutableListOf<Any>()
                if (pinnedItems.isNotEmpty()) {
                    list.add(NoticeGroupHeader(key = "pinned", title = "Pinned Notices", count = pinnedItems.size))
                    list.addAll(pinnedItems)
                }
                sections.forEach { (section, sectionItems) ->
                    if (sectionItems.isNotEmpty()) {
                        list.add(NoticeGroupHeader(key = section, title = section, count = sectionItems.size))
                        list.addAll(sectionItems)
                    }
                }
                list
            }

            if (_binding == null) return@launch
            val wasEmpty = currentRenderedItems.isEmpty()
            val filterChanged = lastFilter != selectedFilter
            lastFilter = selectedFilter

            if (rendered != currentRenderedItems || noticeAdapter.currentList != rendered) {
                currentRenderedItems = rendered
                noticeAdapter.submitList(rendered) {
                    if (_binding == null) return@submitList

                    // Handle highlighted notice from notification
                    com.shuaib.classmate.utils.NotificationRouter.pendingNoticeId?.let { highlightId ->
                        val pos = noticeAdapter.currentList.indexOfFirst { it is Notice && it.id == highlightId }
                        if (pos != -1) {
                            binding.rvNotices.post {
                                binding.rvNotices.scrollToPosition(pos)
                                binding.rvNotices.postDelayed({
                                    noticeAdapter.setHighlightedNotice(highlightId)
                                    noticeAdapter.expandNotice(highlightId)
                                }, 300)
                            }
                            // Clear it so it doesn't re-animate on every config change/refresh
                            com.shuaib.classmate.utils.NotificationRouter.pendingNoticeId = null
                        }
                    }

                    if (scrollToTop) {
                        val firstNoticePosition = if (noticeAdapter.currentList.getOrNull(0) is NoticeGroupHeader) 1 else 0
                        binding.rvNotices.scrollToPosition(firstNoticePosition)
                    }
                    noticeAdapter.setEngagementState(buildEngagementState())

                    if (wasEmpty || filterChanged) {
                        binding.rvNotices.scheduleLayoutAnimation()
                    }
                }
            } else {
                noticeAdapter.setEngagementState(buildEngagementState())
            }
            updateEmptyState(filteredItems.isEmpty())
        }
    }

    private fun showTodayReminderBanner(count: Int) {
        if (_binding == null || todayReminderShown) return
        todayReminderShown = true
        val banner = binding.layoutReminderBanner
        val label = if (count == 1) "notice" else "notices"
        binding.tvReminderText.text = "You have $count $label today"

        banner.visibility = android.view.View.VISIBLE
        val slideDown = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_down_in)
        banner.startAnimation(slideDown)

        val dismissAction = Runnable { dismissReminderBanner() }
        banner.tag = dismissAction
        banner.postDelayed(dismissAction, 4000L)

        binding.btnDismissReminder.setOnClickListener {
            HapticHelper.lightPop(it)
            banner.removeCallbacks(dismissAction)
            dismissReminderBanner()
        }
    }

    private fun dismissReminderBanner() {
        val banner = binding.layoutReminderBanner
        if (banner.visibility != android.view.View.VISIBLE) return
        val slideUp = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_up_out)
        slideUp.setAnimationListener(object : android.view.animation.Animation.AnimationListener {
            override fun onAnimationStart(a: android.view.animation.Animation?) = Unit
            override fun onAnimationRepeat(a: android.view.animation.Animation?) = Unit
            override fun onAnimationEnd(a: android.view.animation.Animation?) {
                if (_binding != null) banner.visibility = android.view.View.GONE
            }
        })
        banner.startAnimation(slideUp)
    }

    private fun buildPoll(doc: com.google.firebase.firestore.DocumentSnapshot, voteSnapshot: com.google.firebase.firestore.QuerySnapshot?): Poll {
        val votes = voteSnapshot?.documents?.associate { it.id to (it.getString("option") ?: "") }?.filterValues { it.isNotBlank() } ?: emptyMap()
        val multiVotes = voteSnapshot?.documents?.associate { voteDoc ->
            val selected = (voteDoc.get("selectedOptions") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            voteDoc.id to selected
        }?.filterValues { it.isNotEmpty() } ?: emptyMap()

        return Poll(
            id = doc.id,
            question = doc.getString("question") ?: "",
            options = (doc.get("options") as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
            createdBy = doc.getString("createdBy") ?: "",
            createdAt = doc.getTimestamp("createdAt"),
            expiresAt = doc.getTimestamp("expiresAt"),
            isActive = doc.getBoolean("isActive") ?: true,
            votes = votes,
            allowMultipleAnswers = doc.getBoolean("allowMultipleAnswers") ?: false,
            multiVotes = multiVotes
        )
    }

    private fun updateNoticeHomeSubtitle(visibleCount: Int) {
        if (_binding == null) return
        val total = allNotices.size + allPolls.size
        binding.tvNoticeSubtitle.text = when {
            total == 0 -> "No updates - Pull to refresh"
            searchQuery.isNotBlank() -> "$visibleCount found - Pull to refresh"
            selectedFilter != NoticeFilter.ALL -> "$visibleCount ${selectedFilter.label.lowercase(Locale.getDefault())} - Pull to refresh"
            else -> "$total ${if (total == 1) "update" else "updates"} - Pull to refresh"
        }
    }



    private fun updateEmptyState(isEmpty: Boolean) {
        binding.emptyNoticeState.isVisible = isEmpty
        binding.rvNotices.isVisible = !isEmpty && !binding.shimmerView.isVisible
        binding.btnEmptyPost.isVisible = isAdmin && allNotices.isEmpty() && allPolls.isEmpty()
        binding.btnEmptyReset.isVisible =
            isEmpty && (allNotices.isNotEmpty() || allPolls.isNotEmpty())
        binding.tvEmptyTitle.text = when {
            allNotices.isEmpty() && allPolls.isEmpty() -> "No notices yet"
            searchQuery.isNotBlank() -> "No matching notices"
            else -> "Nothing in this filter"
        }
        binding.tvEmptySubtitle.text = when {
            allNotices.isEmpty() && allPolls.isEmpty() -> "Important class updates will appear here."
            searchQuery.isNotBlank() -> "Try a different title, subject, type, or teacher."
            else -> "Switch to All to see every update."
        }
    }

    private fun itemMatchesFilter(item: Any): Boolean {
        return when (selectedFilter) {
            NoticeFilter.ALL -> true
            NoticeFilter.NOTICES -> item is Notice && (item.displayType == "notice" || item.displayType == "cancellation")
            NoticeFilter.DEADLINES -> item is Notice && item.displayType == "deadline"
            NoticeFilter.POLLS -> item is Poll
            NoticeFilter.RESOURCES -> item is Notice && item.displayType == "resource"
            NoticeFilter.EXAMS -> item is Notice && item.displayType == "exam"
        }
    }

    private fun itemMatchesSearch(item: Any): Boolean {
        if (searchQuery.isBlank()) return true
        val query = searchQuery.lowercase(Locale.getDefault())
        return when (item) {
            is Notice -> listOf(
                item.title,
                com.shuaib.classmate.notices.NoticeTextFormatter.stripMarkdown(item.content),
                item.displaySubject,
                item.displayType,
                item.displayAuthor,
                item.topic,
                item.attachmentName
            ).any { it.lowercase(Locale.getDefault()).contains(query) }
            is Poll -> listOf(item.question, item.createdBy, item.options.joinToString(" "))
                .any { it.lowercase(Locale.getDefault()).contains(query) }
            else -> false
        }
    }

    private fun itemTimestampMillis(item: Any): Long {
        return when (item) {
            is Notice -> item.createdAt?.toDate()?.time ?: 0L
            is Poll -> item.createdAt?.toDate()?.time ?: 0L
            else -> 0L
        }
    }



    private fun showCommentsBottomSheet(noticeId: String) {
        NoticeCommentsBottomSheetFragment.newInstance(noticeId)
            .show(childFragmentManager, NoticeCommentsBottomSheetFragment.TAG)
    }

    private fun toggleNoticeLike(notice: Notice) {
        val uid = signedInUidOrPrompt() ?: return
        currentUserId = uid
        val currentlyLiked = notice.id in likedNoticeIds
        val targetLiked = !currentlyLiked
        likedNoticeIds = if (targetLiked) likedNoticeIds + notice.id else likedNoticeIds - notice.id
        likeCountByNotice[notice.id] = ((likeCountByNotice[notice.id] ?: 0) + if (targetLiked) 1 else -1).coerceAtLeast(0)
        noticeAdapter.setEngagementState(buildEngagementState())
        if (UUID_PATTERN.matches(notice.id)) {
            viewLifecycleOwner.lifecycleScope.launch {
                runCatching { NoticeRepository.getInstance(requireContext()).setSupabaseLike(notice.id, targetLiked) }
                    .onFailure { error -> revertOptimisticLike(notice, targetLiked, error) }
            }
        } else {
            NoticeLikeManager.setLiked(uid, notice.id, targetLiked) { success, error ->
                if (!success) revertOptimisticLike(notice, targetLiked, error)
            }
        }
    }

    private fun revertOptimisticLike(notice: Notice, targetLiked: Boolean, error: Throwable?) {
        if (_binding == null) return
        likedNoticeIds = if (targetLiked) likedNoticeIds - notice.id else likedNoticeIds + notice.id
        likeCountByNotice[notice.id] = ((likeCountByNotice[notice.id] ?: 0) + if (targetLiked) -1 else 1).coerceAtLeast(0)
        noticeAdapter.setEngagementState(buildEngagementState())
        Toast.makeText(requireContext(), "Like update failed: ${actionErrorMessage(error)}", Toast.LENGTH_LONG).show()
    }

    private fun togglePin(notice: Notice) {
        val isSupabaseNotice = UUID_PATTERN.matches(notice.id)
        if (!isAdmin && !isSupabaseNotice) {
            val nextPersonalPin = notice.id !in personallyPinnedNoticeIds
            if (nextPersonalPin) personallyPinnedNoticeIds.add(notice.id)
            else personallyPinnedNoticeIds.remove(notice.id)
            NoticeBookmarkManager.setBookmarked(currentUserId, notice.id, nextPersonalPin) { success ->
                if (!success && _binding != null) {
                    if (nextPersonalPin) personallyPinnedNoticeIds.remove(notice.id)
                    else personallyPinnedNoticeIds.add(notice.id)
                }
                if (_binding != null) renderFeed()
            }
            renderFeed(scrollToTop = nextPersonalPin)
            return
        }
        val nextPinned = if (isAdmin) !notice.isPinned else notice.id !in personallyPinnedNoticeIds
        pendingPinnedState[notice.id] = nextPinned
        renderFeed(scrollToTop = nextPinned) // Scroll to top only if pinning
        if (isSupabaseNotice) {
            viewLifecycleOwner.lifecycleScope.launch {
                val result = runCatching {
                    val repository = NoticeRepository.getInstance(requireContext())
                    if (isAdmin) repository.setSupabaseGlobalPin(notice.id, nextPinned)
                    else repository.setSupabasePersonalPin(notice.id, nextPinned)
                }
                result.onSuccess {
                    pendingPinnedState.remove(notice.id)
                    if (!isAdmin) {
                        if (nextPinned) personallyPinnedNoticeIds.add(notice.id)
                        else personallyPinnedNoticeIds.remove(notice.id)
                    }
                    runCatching { NoticeRepository.getInstance(requireContext()).syncFromSupabase() }
                    if (_binding != null) renderFeed()
                }.onFailure { error ->
                    pendingPinnedState.remove(notice.id)
                    if (_binding != null) {
                        renderFeed()
                        Toast.makeText(requireContext(), "Pin update failed: ${actionErrorMessage(error)}", Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        db.collection("notices").document(notice.id)
            .update(mapOf("isPinned" to nextPinned, "updatedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener {
                if (_binding == null) return@addOnSuccessListener
                // We don't necessarily need another renderFeed here if the local cache
                // sync is fast, but we remove the pending state when the real data arrives.
                // Reconcile is called in observeCachedNotices.
            }
            .addOnFailureListener {
                pendingPinnedState.remove(notice.id)
                renderFeed()
                Toast.makeText(requireContext(), "Pin update failed", Toast.LENGTH_SHORT).show()
            }
    }

    private fun reconcilePendingPinState(notices: List<Notice>) {
        if (pendingPinnedState.isEmpty()) return
        val confirmedIds = pendingPinnedState
            .filter { (noticeId, pendingPinned) ->
                notices.firstOrNull { it.id == noticeId }?.isPinned == pendingPinned
            }
            .keys
        confirmedIds.forEach { pendingPinnedState.remove(it) }
    }

    private fun castVote(pollId: String, option: String) {
        val previousPolls = allPolls
        allPolls = allPolls.map { poll ->
            if (poll.id == pollId) {
                poll.copy(
                    votes = poll.votes + (currentUserId to option),
                    multiVotes = poll.multiVotes + (currentUserId to listOf(option))
                )
            } else {
                poll
            }
        }
        renderFeed()
        db.collection("polls").document(pollId).collection("votes").document(currentUserId)
            .set(
                mapOf(
                    "option" to option,
                    "selectedOptions" to listOf(option),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            .addOnFailureListener {
                allPolls = previousPolls
                renderFeed()
                showNoticeError("Vote failed: ${it.message}")
            }
    }

    private fun toggleMultiVote(poll: Poll, option: String) {
        val previousPolls = allPolls
        val selected = poll.selectedOptionsFor(currentUserId).toMutableList()
        if (selected.contains(option)) selected.remove(option) else selected.add(option)
        allPolls = allPolls.map {
            if (it.id == poll.id) {
                it.copy(
                    votes = it.votes + (currentUserId to Poll.encodeMultiVote(selected)),
                    multiVotes = it.multiVotes + (currentUserId to selected)
                )
            } else {
                it
            }
        }
        renderFeed()
        db.collection("polls").document(poll.id).collection("votes").document(currentUserId)
            .set(
                mapOf(
                    "option" to Poll.encodeMultiVote(selected),
                    "selectedOptions" to selected,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            .addOnFailureListener {
                allPolls = previousPolls
                renderFeed()
                showNoticeError("Vote failed: ${it.message}")
            }
    }

    private fun deletePoll(pollId: String) {
        db.collection("polls").document(pollId).delete()
            .addOnSuccessListener {
                Toast.makeText(requireContext(), "Poll deleted", Toast.LENGTH_SHORT).show()
                fetchData()
            }
    }

    private fun showNoticeActionsDialog(notice: Notice) {
        if (canManageNotice(notice)) {
            AlertDialog.Builder(requireContext(), R.style.Theme_ClassMate_Dialog)
                .setTitle("Notice Actions")
                .setItems(arrayOf("Edit", "Delete")) { _, which ->
                    if (which == 0) {
                        startActivity(
                            Intent(requireContext(), PostNoticeActivity::class.java)
                                .putExtra("NOTICE_ID", notice.id)
                                .putExtra("NOTICE_TITLE", notice.title)
                                .putExtra("NOTICE_BODY", notice.content)
                        )
                    } else {
                        confirmDeleteNotice(notice)
                    }
                }
                .show()
        }
    }

    private fun canManageNotice(notice: Notice): Boolean {
        val context = AppContextManager.appContextFlow.value
        return if (UUID_PATTERN.matches(notice.id)) {
            (context.profileId.isNotBlank() && notice.createdBy == context.profileId) || context.isAdmin()
        } else {
            (currentUserId.isNotBlank() && notice.createdBy == currentUserId) || isAdmin
        }
    }

    private fun copyNoticeToClipboard(notice: Notice) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val textToCopy = "Title: ${notice.title}\n\n${notice.content}"
        val clip = android.content.ClipData.newPlainText("Notice", textToCopy)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(requireContext(), "Notice copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun confirmDeleteNotice(notice: Notice) {
        AlertDialog.Builder(requireContext(), R.style.Theme_ClassMate_Dialog)
            .setTitle("Delete Notice")
            .setMessage("This notice will be removed from the feed.")
            .setPositiveButton("Delete") { _, _ -> deleteNotice(notice) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteNotice(notice: Notice) {
        if (!canManageNotice(notice)) return
        if (UUID_PATTERN.matches(notice.id)) {
            viewLifecycleOwner.lifecycleScope.launch {
                runCatching { NoticeRepository.getInstance(requireContext()).deleteSupabaseNotice(notice.id) }
                    .onSuccess {
                        allNotices = allNotices.filterNot { it.id == notice.id }
                        renderFeed()
                        Toast.makeText(requireContext(), "Notice deleted", Toast.LENGTH_SHORT).show()
                    }.onFailure {
                        Toast.makeText(requireContext(), "Delete failed: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            }
            return
        }
        NoticeRepository.getInstance(requireContext()).getNoticesCollection(notice.batchId.ifBlank { AppContextManager.getBatchId() }).document(notice.id)
            .update(mapOf("isDeleted" to true, "updatedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener {
                allNotices = allNotices.filterNot { it.id == notice.id }
                renderFeed()
                Toast.makeText(requireContext(), "Notice deleted", Toast.LENGTH_SHORT).show()
                fetchData()
            }
            .addOnFailureListener {
                Toast.makeText(requireContext(), "Delete failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun checkAdminAccess() {
        val uid = auth.currentUser?.uid ?: return
        val v2Context = AppContextManager.appContextFlow.value
        val v2CanPost = v2Context.role in setOf("admin", "teacher", "cr")
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                if (_binding == null) return@addOnSuccessListener
                val user = doc.toObject(com.shuaib.classmate.models.User::class.java)
                isAdmin = if (v2Context.v2SessionActive) v2CanPost else user?.canPostNotices() == true
                binding.btnPostNotice.isVisible = isAdmin
                binding.btnEmptyPost.isVisible = isAdmin && allNotices.isEmpty() && allPolls.isEmpty()
            }
            .addOnFailureListener {
                if (_binding == null) return@addOnFailureListener
                isAdmin = v2CanPost
                binding.btnPostNotice.isVisible = isAdmin
                binding.btnEmptyPost.isVisible = isAdmin && allNotices.isEmpty() && allPolls.isEmpty()
            }
    }

    override fun onDestroyView() {
        fetchedEngagementNoticeIds.clear()
        binding.rvNotices.adapter = null
        currentRenderedItems = emptyList()
        _binding = null
        super.onDestroyView()
    }

    private fun fetchEngagementState(noticeIds: Set<String>) {
        if (_binding == null) return
        val toFetch = noticeIds - fetchedEngagementNoticeIds
        if (toFetch.isEmpty()) {
            noticeAdapter.setEngagementState(buildEngagementState())
            return
        }

        fetchedEngagementNoticeIds.addAll(toFetch)

        val supabaseIds = toFetch.filterTo(mutableSetOf(), UUID_PATTERN::matches)
        if (supabaseIds.isNotEmpty()) {
            viewLifecycleOwner.lifecycleScope.launch {
                runCatching {
                    NoticeRepository.getInstance(requireContext()).loadSupabaseEngagement(supabaseIds)
                }.onSuccess { engagement ->
                    if (_binding == null) return@onSuccess
                    engagement.forEach { (id, state) ->
                        likeCountByNotice[id] = state.likeCount
                        if (state.isLiked) likedNoticeIds = likedNoticeIds + id
                        else likedNoticeIds = likedNoticeIds - id
                        if (state.isPersonallyPinned) personallyPinnedNoticeIds.add(id)
                        else personallyPinnedNoticeIds.remove(id)
                    }
                    noticeAdapter.setEngagementState(buildEngagementState())
                }.onFailure { error ->
                    android.util.Log.w("NoticeFragment", "Supabase engagement refresh failed", error)
                }
            }
        }

        val legacyIds = toFetch.filterNotTo(mutableSetOf(), UUID_PATTERN::matches)
        if (legacyIds.isEmpty()) return
        viewLifecycleOwner.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            legacyIds.chunked(30).forEach { chunk ->
                try {
                    val likesTask = db.collection("notice_likes")
                        .whereIn("noticeId", chunk)
                        .get()
                    val likesSnapshot = Tasks.await(likesTask)

                    if (_binding == null) return@forEach

                    val likeDocs = likesSnapshot.documents
                    val likeCounts = likeDocs.groupingBy { it.getString("noticeId").orEmpty() }.eachCount()
                    val userLikedIds = likeDocs.filter { it.getString("userId") == currentUserId }.mapNotNull { it.getString("noticeId") }.toSet()

                    launch(kotlinx.coroutines.Dispatchers.Main) {
                        if (_binding == null) return@launch
                        chunk.forEach { id ->
                            likeCountByNotice[id] = likeCounts[id] ?: 0
                        }
                        likedNoticeIds = likedNoticeIds + userLikedIds
                        noticeAdapter.setEngagementState(buildEngagementState())
                    }
                } catch (e: Exception) {
                    android.util.Log.e("NoticeFragment", "Failed to fetch engagement for chunk", e)
                    launch(kotlinx.coroutines.Dispatchers.Main) {
                        fetchedEngagementNoticeIds.removeAll(chunk.toSet())
                    }
                }
            }
        }
    }

    private fun buildEngagementState(): Map<String, NoticeEngagement> {
        return allNotices.associate { notice ->
            notice.id to NoticeEngagement(
                noticeId = notice.id,
                likeCount = likeCountByNotice[notice.id] ?: 0,
                commentCount = notice.discussionCount,
                shareCount = 0,
                isLiked = notice.id in likedNoticeIds,
                isPinned = pendingPinnedState[notice.id] ?: (notice.isPinned || notice.id in personallyPinnedNoticeIds)
            )
        }
    }

    private fun isPinned(notice: Notice): Boolean {
        return pendingPinnedState[notice.id] ?: (notice.isPinned || notice.id in personallyPinnedNoticeIds)
    }

    private fun pinnedNoticeIds(): Set<String> {
        return allNotices
            .asSequence()
            .filter { isPinned(it) }
            .map { it.id }
            .toSet()
    }

    private fun showNoticeError(message: String) {
        if (_binding == null) return
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
            .setAction("Retry") { fetchData() }
            .show()
    }

    private fun signedInUidOrPrompt(): String? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            Toast.makeText(requireContext(), "Please sign in again.", Toast.LENGTH_SHORT).show()
            return null
        }
        return uid
    }

    private fun actionErrorMessage(error: Throwable?): String {
        return error?.message ?: "Unknown error"
    }

    private fun updateFeedInsets() {
        if (_binding == null) return
        val density = resources.displayMetrics.density
        binding.rvNotices.setPadding(
            binding.rvNotices.paddingLeft,
            (72 * density).toInt() + statusBarHeight,
            binding.rvNotices.paddingRight,
            binding.rvNotices.paddingBottom
        )
        val bannerParams = binding.layoutReminderBanner.layoutParams as? ViewGroup.MarginLayoutParams
        if (bannerParams != null) {
            bannerParams.topMargin = (72 * density).toInt() + statusBarHeight
            binding.layoutReminderBanner.layoutParams = bannerParams
        }
        binding.shimmerView.setPadding(
            binding.shimmerView.paddingLeft,
            (72 * density).toInt() + statusBarHeight,
            binding.shimmerView.paddingRight,
            binding.shimmerView.paddingBottom
        )
        binding.emptyNoticeState.setPadding(
            binding.emptyNoticeState.paddingLeft,
            (72 * density).toInt() + statusBarHeight,
            binding.emptyNoticeState.paddingRight,
            binding.emptyNoticeState.paddingBottom
        )
    }

    private fun adjustHeaderOnScroll(scrollOffset: Int) {
        if (_binding == null) return
        val density = resources.displayMetrics.density
        val scrollLimit = 80 * density
        val fraction = (scrollOffset.toFloat() / scrollLimit).coerceIn(0f, 1f)

        // Title scaling
        val scale = 1.0f - (0.2f * fraction)
        binding.tvNoticeTitle.pivotX = 0f
        if (binding.tvNoticeTitle.height > 0) {
            binding.tvNoticeTitle.pivotY = binding.tvNoticeTitle.height.toFloat() / 2f
        }
        binding.tvNoticeTitle.scaleX = scale
        binding.tvNoticeTitle.scaleY = scale
        binding.tvNoticeTitle.translationY = (6 * density) * fraction

        // Subtitle collapsing & fade
        val subtitleAlpha = 1.0f - fraction
        binding.tvNoticeSubtitle.pivotY = 0f
        binding.tvNoticeSubtitle.alpha = subtitleAlpha
        binding.tvNoticeSubtitle.scaleY = subtitleAlpha
        binding.tvNoticeSubtitle.translationY = -(6 * density) * fraction

        // Buttons and search container scaling
        val buttonScale = 1.0f - (0.15f * fraction)
        if (binding.btnSearch.width > 0) {
            binding.btnSearch.pivotX = binding.btnSearch.width.toFloat() / 2f
            binding.btnSearch.pivotY = binding.btnSearch.height.toFloat() / 2f
        }
        binding.btnSearch.scaleX = buttonScale
        binding.btnSearch.scaleY = buttonScale

        if (binding.btnPostNotice.width > 0) {
            binding.btnPostNotice.pivotX = binding.btnPostNotice.width.toFloat()
            binding.btnPostNotice.pivotY = binding.btnPostNotice.height.toFloat() / 2f
        }
        binding.btnPostNotice.scaleX = buttonScale
        binding.btnPostNotice.scaleY = buttonScale

        if (binding.searchContainer.width > 0) {
            binding.searchContainer.pivotX = binding.searchContainer.width.toFloat()
            binding.searchContainer.pivotY = binding.searchContainer.height.toFloat() / 2f
        }
        binding.searchContainer.scaleX = buttonScale
        binding.searchContainer.scaleY = buttonScale

        // Dynamic padding adjustment
        val baseTopPadding = (12 * density).toInt()
        val targetTopPadding = (4 * density).toInt()
        val currentTopPadding = baseTopPadding - ((baseTopPadding - targetTopPadding) * fraction).toInt()

        val baseBottomPadding = (6 * density).toInt()
        val targetBottomPadding = (2 * density).toInt()
        val currentBottomPadding = baseBottomPadding - ((baseBottomPadding - targetBottomPadding) * fraction).toInt()

        binding.noticeHeaderPanel.setPadding(
            binding.noticeHeaderPanel.paddingLeft,
            statusBarHeight + currentTopPadding,
            binding.noticeHeaderPanel.paddingRight,
            currentBottomPadding
        )
    }

}
