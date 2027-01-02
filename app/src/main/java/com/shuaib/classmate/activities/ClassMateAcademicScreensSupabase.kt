package com.shuaib.classmate.activities

import com.shuaib.classmate.ui.design.applyTgPressScale
import com.shuaib.classmate.utils.overrideOpenTransition
import com.shuaib.classmate.notices.NoticeFeedAdapter
import com.shuaib.classmate.notices.NoticeFeedRow
import com.shuaib.classmate.notices.NoticePresentationModel
import com.shuaib.classmate.notices.NoticePresentationMapper
import com.shuaib.classmate.notices.NoticeCacheStore
import com.shuaib.classmate.notices.NoticeCachedPayload
import com.shuaib.classmate.notices.NoticeCardCallbacks
import com.shuaib.classmate.notices.NoticeAttachmentItem
import com.shuaib.classmate.notices.PollPresentationModel

import android.view.MotionEvent







import android.content.ClipData



import android.content.ClipboardManager



import android.content.Context
import android.content.SharedPreferences



import android.content.Intent



import androidx.browser.customtabs.CustomTabsIntent



import androidx.core.view.doOnAttach



import com.shuaib.classmate.services.ClassMateNoticeReminderScheduler



import java.time.Instant



import java.time.ZonedDateTime



import android.net.Uri



import android.view.LayoutInflater



import android.view.View



import android.view.ViewGroup



import android.widget.EditText



import android.widget.ImageView



import android.widget.LinearLayout



import android.widget.TextView

import android.widget.Toast
import android.widget.FrameLayout
import androidx.viewpager2.widget.ViewPager2
import com.shuaib.classmate.adapters.NoticeImageCarouselAdapter



import com.google.android.material.button.MaterialButton



import androidx.appcompat.app.AppCompatActivity



import androidx.appcompat.app.AppCompatDelegate



import androidx.appcompat.app.AlertDialog



import androidx.appcompat.widget.SwitchCompat



import androidx.recyclerview.widget.LinearLayoutManager



import androidx.recyclerview.widget.RecyclerView



import androidx.swiperefreshlayout.widget.SwipeRefreshLayout



import com.google.android.gms.auth.api.signin.GoogleSignIn



import com.google.firebase.messaging.FirebaseMessaging



import com.shuaib.classmate.R



import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request



import com.shuaib.classmate.utils.AppPreferences



import com.shuaib.classmate.BuildConfig



import com.shuaib.classmate.update.UpdateActionActivity



import com.shuaib.classmate.update.UpdateCoordinator



import kotlinx.coroutines.CoroutineScope



import kotlinx.coroutines.Dispatchers



import kotlinx.coroutines.async



import kotlinx.coroutines.coroutineScope



import kotlinx.coroutines.launch



import kotlinx.coroutines.withContext



import org.json.JSONArray



import org.json.JSONObject



import java.time.LocalDate



import java.time.LocalTime



import java.time.ZoneId



import java.time.format.DateTimeFormatter







/** Binds the original four ClassMate layouts to the Supabase Auth/RLS backend. */



internal class ClassMateAcademicScreensSupabase(



    private val activity: AppCompatActivity,



    private val scope: CoroutineScope,



    private val batchId: () -> String,



    private val batchLabel: () -> String,



    private val profile: () -> JSONObject,



    private val onPostNotice: () -> Unit,



    private val onUpload: () -> Unit,



    private val onEditFile: (JSONObject) -> Unit,



    private val onSignOut: () -> Unit,



    private val onSwitchBatch: () -> Unit,



    private val onAddPeriod: (JSONObject?, Int) -> Unit,



    private val onAddBus: (JSONObject?, String) -> Unit,



    private val onOpenCourse: (String, String, Boolean) -> Unit,



    private val onEditProfile: () -> Unit,



    private val onManage: () -> Unit,



    private val onConfigure: () -> Unit,



    private val onEnableNotifications: () -> Unit,



    private val onOpenAi: () -> Unit,



    private val onNoticeRead: () -> Unit = {},



) {



    private val appPrefs by lazy { AppPreferences(activity) }



    private var selectedDay = LocalDate.now().dayOfWeek.value % 7



    private var lastTimetableSetupDate = LocalDate.now()

    var statusBarInsetTop: Int = 0

    fun onStatusBarInset(top: Int) {
        if (top <= 0 || top == statusBarInsetTop) return
        statusBarInsetTop = top
        for ((_, root) in tabRoots) {
            applyHeaderTopInset(root)
        }
    }

    fun applyHeaderTopInset(root: View?) {
        if (root == null || statusBarInsetTop <= 0) return
        val header = root.findViewById<View>(R.id.noticeHeaderPanel)
            ?: root.findViewById<View>(R.id.timetableHeaderLayout)
            ?: root.findViewById<View>(R.id.headerLayout)
            ?: root.findViewById<View>(R.id.profileHeaderLayout)
        header?.let { h ->
            val baseTop = (2 * activity.resources.displayMetrics.density).toInt()
            val targetPaddingTop = statusBarInsetTop + baseTop
            if (h.paddingTop != targetPaddingTop) {
                h.setPadding(h.paddingLeft, targetPaddingTop, h.paddingRight, h.paddingBottom)
            }
            // For Timetable: header and day selectors are already in vertical LinearLayout, no extra paddingTop needed
            if (h.id == R.id.timetableHeaderLayout) {
                root.findViewById<View>(R.id.nestedScrollView)?.let { s ->
                    if (s.paddingTop != 0) {
                        s.setPadding(s.paddingLeft, 0, s.paddingRight, s.paddingBottom)
                    }
                }
            }
            // Only adjust scroll padding for floating headers (Courses, Profile)
            val isFloatingHeader = (h.id == R.id.headerLayout || h.id == R.id.profileHeaderLayout)
            if (isFloatingHeader) {
                val adjustScrollPadding = {
                    val hHeight = h.height.takeIf { it > 0 } ?: h.measuredHeight
                    if (hHeight > 0) {
                        val scroll = root.findViewById<View>(R.id.nestedScrollView)
                            ?: root.findViewById<View>(R.id.scrollProfile)
                        scroll?.let { s ->
                            val minPadding = hHeight + (6 * activity.resources.displayMetrics.density).toInt()
                            if (s.paddingTop != minPadding) {
                                s.setPadding(s.paddingLeft, minPadding, s.paddingRight, s.paddingBottom)
                            }
                        }
                    }
                }
                if (h.isLaidOut) {
                    adjustScrollPadding()
                } else {
                    h.post { adjustScrollPadding() }
                }
            }
        }
    }



    private var busMode = false



    private var calendarMode = false



    private var attendanceMode = false



    private val calendarData = ClassMateCalendarData(activity) { profile().optString("id") }



    private fun busDayKind() = calendarData.kindFor(selectedScheduleDate())



    private var timetableRequest = 0



    private var navShown = true



    private var noticeHeaderCollapsed = false



    private var noticeScrollTravel = 0



    private var noticeRequest = 0



    private var noticeSyncedAt = 0L



    private val noticeResourcePattern=Regex("(?i)\\bresource\\s*:")



    private val noticeCancellationPattern=Regex("(?i)\\b(cancelled|canceled|cancellation)\\b")



    private val noticeDateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", java.util.Locale.ENGLISH).withZone(ZoneId.systemDefault())



    private var noticeBatch = ""



    private var noticeFeed = emptyList<JSONObject>()



    private val noticePageSize = 20



    private var noticeHasMore=true



    private var noticeLoadingOlder=false



    private var noticeOlderError=false



    private var noticeOfflineTail=emptyList<JSONObject>()



    private val noticeStates = mutableMapOf<String, JSONObject>()



    private val noticeAuthors = mutableMapOf<String, JSONObject>()



    private val noticeReadCounts = mutableMapOf<String, JSONObject>()



    private val noticeReaderPreviews = mutableMapOf<String, List<JSONObject>>()
    private val noticeResources = mutableMapOf<String, JSONObject>()
    private val noticeAttachments = mutableMapOf<String, List<JSONObject>>()
    private val noticePolls = mutableMapOf<String, JSONObject>()
    private val pollVoteJobs = mutableMapOf<String, kotlinx.coroutines.Job>()
    private var hasShownUnreadIslandThisSession = false
    private var isCheckingUnreadIsland = false
    private var noticeTabVisitId = 0



    private val noticeTranslations=mutableMapOf<String,JSONObject>()



    private val translatedNotices=mutableSetOf<String>()



    private val translatingNoticeIds = mutableSetOf<String>()



    private val expandedNoticeIds=mutableSetOf<String>()



    private val noticeReadSent = mutableSetOf<String>()



    private var noticeVisibleIds = emptyList<String>()



    private var noticeHeaderOffset = 0



    private val noticeBusy = mutableSetOf<String>()



    private val ownGoogleAvatar by lazy {



        GoogleSignIn.getLastSignedInAccount(activity)?.photoUrl?.toString()



            ?.takeIf { it.startsWith("https://") }



    }



    private var readerDialog: AlertDialog? = null



    private var liveOpenSessionsMap = mutableMapOf<String, JSONObject>()



    private var attendancePollerJob: kotlinx.coroutines.Job? = null



    private var attendanceEnabledCache: Pair<String, Boolean>? = null



    private var noticeRealtimeClient: com.shuaib.classmate.data.remote.supabase.ClassMateRealtimeClient? = null
    private var noticeRealtimeDebounceJob: kotlinx.coroutines.Job? = null

    private fun startNoticePoller(root: View) {
        if (noticeRealtimeClient != null) return
        val currentBatch = batchId()
        val client = com.shuaib.classmate.data.remote.supabase.ClassMateRealtimeClient(
            tables = listOf("notices", "polls", "poll_options", "poll_votes", "notice_reactions")
        ) { _ ->
            if (!active(root) || currentBatch != batchId()) return@ClassMateRealtimeClient
            noticeRealtimeDebounceJob?.cancel()
            noticeRealtimeDebounceJob = scope.launch {
                kotlinx.coroutines.delay(180L)
                if (active(root) && currentBatch == batchId() && ClassMateAcademicCache.online(activity)) {
                    val refresh = root.findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
                    if (refresh?.isRefreshing != true) {
                        loadNoticesDeltaSilent(root)
                    }
                }
            }
        }
        noticeRealtimeClient = client
        client.connect()
    }

    private fun stopNoticePoller() {
        noticeRealtimeDebounceJob?.cancel()
        noticeRealtimeDebounceJob = null
        noticeRealtimeClient?.disconnect()
        noticeRealtimeClient = null
    }



    private fun isAttendanceBatchAllowed(): Boolean {



        val currentBatch = batchId()



        if (currentBatch.isBlank()) return false



        val cached = attendanceEnabledCache



        if (cached != null && cached.first == currentBatch) {



            return cached.second



        }



        return currentBatch.equals("de0b3379-54a0-4275-a526-5970295c787e", ignoreCase = true)



    }



    private fun syncAttendanceFeatureStatus(root: View) {



        val currentBatch = batchId()



        if (currentBatch.isBlank()) return



        scope.launch {



            try {



                val res = ClassMateAuthApi.rpcText("is_attendance_feature_enabled", JSONObject().put("target_batch", currentBatch)).trim()



                val enabled = res.equals("true", ignoreCase = true)



                attendanceEnabledCache = Pair(currentBatch, enabled)



            } catch (_: Exception) {}



        }



    }



    private var libraryCategory = "theory"



    private var libraryFilter = "All"



    private data class LibrarySnapshot(



        val batchId: String,



        val offerings: List<JSONObject>,



        val courses: Map<String, JSONObject>,



        val files: List<JSONObject>,



        val favoriteIds: MutableSet<String>,



    )



    private var librarySnapshot: LibrarySnapshot? = null



    private var libraryLoadingRoot: View? = null

    private fun saveLibraryCache(snapshot: LibrarySnapshot) {
        val bId = snapshot.batchId.ifBlank { batchId() }
        if (bId.isBlank()) return
        val json = JSONObject().apply {
            put("batch_id", bId)
            put("offerings", JSONArray(snapshot.offerings))
            val coursesObj = JSONObject()
            snapshot.courses.forEach { (k, v) -> coursesObj.put(k, v) }
            put("courses", coursesObj)
            put("files", JSONArray(snapshot.files))
            put("favorites", JSONArray(snapshot.favoriteIds))
            put("saved_at", System.currentTimeMillis())
        }
        val pId = profile().optString("id").ifBlank { "default_user" }
        ClassMateAcademicCache.save(activity, pId, bId, "library", json)
        ClassMateAcademicCache.save(activity, "default_user", bId, "library", json)
    }

    private fun restoreLibraryCache(batch: String): LibrarySnapshot? {
        if (batch.isBlank()) return null
        val pId = profile().optString("id")
        val data = ClassMateAcademicCache.read(activity, pId, batch, "library")
            ?: ClassMateAcademicCache.read(activity, "default_user", batch, "library")
            ?: run {
                val allPrefs = activity.getSharedPreferences("classmate_academic_cache_${BuildConfig.CLASSMATE_ENV}", Context.MODE_PRIVATE).all
                val matchingKey = allPrefs.keys.firstOrNull { it.endsWith(":$batch:library") }
                matchingKey?.let { key -> runCatching { JSONObject(allPrefs[key] as String) }.getOrNull() }
            } ?: return null

        val offerings = rows(data.optJSONArray("offerings") ?: JSONArray())
        val coursesJson = data.optJSONObject("courses") ?: JSONObject()
        val courses = mutableMapOf<String, JSONObject>()
        coursesJson.keys().forEach { k -> coursesJson.optJSONObject(k)?.let { courses[k] = it } }
        val files = rows(data.optJSONArray("files") ?: JSONArray())
        val favorites = mutableSetOf<String>()
        data.optJSONArray("favorites")?.let { arr ->
            for (i in 0 until arr.length()) favorites.add(arr.optString(i))
        }
        return LibrarySnapshot(batch, offerings, courses, files, favorites)
    }



    fun invalidateLibrary() { librarySnapshot = null }



    fun invalidateNotices() { noticeSyncedAt=0L; noticeTranslations.clear(); translatedNotices.clear(); expandedNoticeIds.clear(); noticeRequest++; noticeFeed=emptyList(); noticeBatch=""; noticeHasMore=true; noticeLoadingOlder=false; noticeOfflineTail=emptyList() }

    fun refreshNoticesLive() {
        tabRoots[R.id.nav_notices]?.let { root ->
            if (active(root)) {
                loadNoticesDeltaSilent(root)
            }
        }
    }

    /**
     * Silent foreground-only delta sync (`updated_at > last_synced_at`):
     *  - Zero spinner, zero flicker, ~80 bytes when nothing changed.
     *  - Automatically catches new notices, edits, AI enrichments, and soft-deletes.
     */
    private fun loadNoticesDeltaSilent(root: View) {
        val selectedBatch = batchId()
        if (selectedBatch.isBlank() || !ClassMateAcademicCache.online(activity)) return
        val meta = com.shuaib.classmate.notices.NoticeDeltaStore.getSyncMeta(activity, selectedBatch) ?: return
        scope.launch {
            runCatching {
                val encodedCursor = java.net.URLEncoder.encode(meta.lastSyncedAt, "UTF-8")
                val deltaSelect = "select=id,title,body,published_at,updated_at,deleted_at,semester_course_id,author_id,resource_id,class_change_id,poll_id"
                val rawRows = rows(ClassMateAuthApi.rows("notices",
                    "$deltaSelect&batch_id=eq.$selectedBatch${teacherNoticeFilter()}&updated_at=gt.$encodedCursor&order=updated_at.asc&limit=30"))
                if (rawRows.isEmpty() || !active(root) || selectedBatch != batchId()) return@launch

                val deletedIds = rawRows.filter { !it.isNull("deleted_at") && it.optString("deleted_at").isNotBlank() && it.optString("deleted_at") != "null" }
                    .mapNotNull { it.optString("id").takeIf { id -> id.isNotBlank() } }
                val changed = rawRows.filter { it.isNull("deleted_at") || it.optString("deleted_at").isBlank() || it.optString("deleted_at") == "null" }

                if (deletedIds.isNotEmpty()) {
                    val delSet = deletedIds.toSet()
                    noticeFeed = noticeFeed.filterNot { it.optString("id") in delSet }
                    com.shuaib.classmate.notices.NoticeDeltaStore.deleteByIdsAsync(activity, deletedIds)
                }

                if (changed.isNotEmpty()) {
                    val details = ClassMateAuthApi.rpc(
                        "notice_feed_details",
                        JSONObject().put("target_ids", JSONArray(changed.map { it.getString("id") }))
                    )
                    rows(details.optJSONArray("resources") ?: JSONArray()).forEach { noticeResources[it.getString("notice_id")] = it }
                    rows(details.optJSONArray("attachments") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (id, atts) -> noticeAttachments[id] = atts }
                    rows(details.optJSONArray("previews") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (id, readers) -> noticeReaderPreviews[id] = readers }
                    rows(details.optJSONArray("polls") ?: JSONArray()).forEach { noticePolls[it.getString("notice_id")] = it }
                    rows(details.optJSONArray("engagement") ?: JSONArray()).forEach { noticeStates[it.getString("notice_id")] = it }
                    rows(details.optJSONArray("authors") ?: JSONArray()).forEach { noticeAuthors[it.getString("notice_id")] = it }
                    rows(details.optJSONArray("reads") ?: JSONArray()).forEach {
                        noticeReadCounts[it.getString("notice_id")] = it
                        if (it.optBoolean("read_by_me")) noticeReadSent.add(it.getString("notice_id"))
                    }

                    val changedIds = changed.map { it.optString("id") }.toSet()
                    noticeFeed = (changed + noticeFeed.filter { it.optString("id") !in changedIds })
                        .distinctBy { it.optString("id") }
                        .sortedWith(compareByDescending<JSONObject> { it.optString("published_at") }.thenByDescending { it.optString("id") })

                    com.shuaib.classmate.notices.NoticeDeltaStore.upsertAsync(
                        context = activity,
                        batchId = selectedBatch,
                        notices = changed,
                        authors = noticeAuthors,
                        states = noticeStates,
                        reads = noticeReadCounts,
                        previews = noticeReaderPreviews,
                        polls = noticePolls,
                        attachments = noticeAttachments,
                        translations = noticeTranslations,
                        markFullSync = false
                    )
                }

                if (active(root) && (changed.isNotEmpty() || deletedIds.isNotEmpty())) {
                    renderNoticeFeed(root)
                }
            }
        }
    }



    fun onNoticeCreated(createdNotice: JSONObject) {
        val actualNotice = createdNotice.optJSONObject("notice") ?: createdNotice
        val id = actualNotice.optString("id").ifBlank { createdNotice.optString("notice_id") }
        createdNotice.optJSONObject("poll")?.let { pollObj ->
            if (id.isNotBlank()) noticePolls[id] = pollObj
        }
        if (id.isBlank()) {
            refreshNoticesLive()
            return
        }

        actualNotice.optJSONArray("_local_attachments")?.let { localAtts ->
            if (localAtts.length() > 0) {
                noticeAttachments[id] = (0 until localAtts.length()).mapNotNull { localAtts.optJSONObject(it) }
            }
            actualNotice.remove("_local_attachments")
        }

        if (actualNotice.has("title") || actualNotice.has("body") || actualNotice.has("poll_id")) {
            noticeFeed = (listOf(actualNotice) + noticeFeed).distinctBy { it.optString("id") }
            saveNoticeCache()
        }



        tabRoots[R.id.nav_notices]?.let { root ->



            if (active(root)) {



                renderNoticeFeed(root)



                loadNotices(root, preserveOlder = true)



            }



        }



    }



    private val inflater get() = LayoutInflater.from(activity)



    // One instance per signed-in batch. Retain only the four academic roots.



    private val tabRoots = mutableMapOf<Int, View>()



    private val days = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")



    private fun selectedScheduleDate(): LocalDate {



        val today = LocalDate.now()



        val todayIndex = today.dayOfWeek.value % 7



        return today.plusDays(((selectedDay - todayIndex + 7) % 7).toLong())



    }







    private var pendingCourseMaterialNoticeRefresh = false

    fun onResume() {
        if (pendingCourseMaterialNoticeRefresh) {
            pendingCourseMaterialNoticeRefresh = false
            noticeSyncedAt = 0L
            refreshNoticesLive()
            tabRoots[R.id.nav_notices]?.postDelayed({ refreshNoticesLive() }, 1200L)
        }



        tabRoots[R.id.nav_timetable]?.let { root ->



            if (LocalDate.now() != lastTimetableSetupDate) {



                lastTimetableSetupDate = LocalDate.now()



                selectedDay = LocalDate.now().dayOfWeek.value % 7



                if (root.isAttachedToWindow) {



                    setupTimetable(root)



                }



            } else if (root.isAttachedToWindow && !busMode && !calendarMode) {



                scope.launch {



                    checkActiveAttendanceSessions(root, batchId())



                }



            }



        }



        tabRoots[R.id.nav_notices]?.let { root ->



            if (root.isAttachedToWindow) {



                startNoticePoller(root)



                if (ClassMateAcademicCache.online(activity)) {



                    loadNotices(root, preserveOlder = true)



                }



            }



        }



    }







    fun prewarmTabs(host: ViewGroup) {
        com.shuaib.classmate.ui.ClassMateHamburgerSheet.warmUp(activity)
        host.postDelayed({
            val tabsToPrewarm = listOf(R.id.nav_notices, R.id.nav_pdf, R.id.nav_upcoming, R.id.nav_profile)
            for (tab in tabsToPrewarm) {
                if (tabRoots[tab] == null) {
                    try {
                        val layout = when (tab) {
                            R.id.nav_notices -> R.layout.fragment_notice
                            R.id.nav_pdf -> R.layout.fragment_pdf_library
                            R.id.nav_upcoming -> R.layout.fragment_upcoming
                            else -> R.layout.classmate_profile
                        }
                        val prewarmed = inflater.inflate(layout, host, false)
                        prewarmed.visibility = View.GONE
                        tabRoots[tab] = prewarmed
                        host.addView(prewarmed, LinearLayout.LayoutParams(-1, -1))
                        applyHeaderTopInset(prewarmed)
                        when (tab) {
                            R.id.nav_notices -> setupNotices(prewarmed)
                            R.id.nav_pdf -> setupLibrary(prewarmed)
                            R.id.nav_upcoming -> setupUpcomingAssessments(prewarmed)
                            else -> setupProfile(prewarmed)
                        }
                        bindFloatingNavigation(tab, prewarmed)
                    } catch (_: Throwable) {}
                }
            }
        }, 150)
    }

    private val noticeComposerVisibleState = androidx.compose.runtime.mutableStateOf(false)
    private val noticeComposerTextState = androidx.compose.runtime.mutableStateOf("")
    private val noticeComposerSubmittingState = androidx.compose.runtime.mutableStateOf(false)
    private val noticeComposerUploadStatus = androidx.compose.runtime.mutableStateOf("")
    private val noticeComposerAttachments = androidx.compose.runtime.mutableStateListOf<com.shuaib.classmate.ui.notice.InlineNoticeAttachmentDraft>()
    private val noticeComposerCourses = androidx.compose.runtime.mutableStateOf<List<com.shuaib.classmate.ui.notice.InlineCourseOption>>(emptyList())
    private val noticeComposerVoiceState = androidx.compose.runtime.mutableStateOf(com.shuaib.classmate.ui.notice.VoiceRecordingState.IDLE)
    private val noticeComposerVoiceTimer = androidx.compose.runtime.mutableStateOf("0:00")
    private val noticeComposerVoiceAmp = androidx.compose.runtime.mutableStateOf(0f)

    fun addInlineNoticeAttachments(uris: List<android.net.Uri>, isImage: Boolean) {
        val resolver = activity.contentResolver
        val allowedDocExts = setOf(
            "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx",
            "zip", "rar", "7z", "csv", "txt", "rtf", "odt", "ods", "odp"
        )
        if (isImage) {
            val remaining = (5 - noticeComposerAttachments.count { it.isImage }).coerceAtLeast(0)
            if (remaining == 0) {
                Toast.makeText(activity, "You can attach up to 5 photos", Toast.LENGTH_SHORT).show()
                return
            }
            uris.take(remaining).forEach { uri ->
                val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "photo.jpg"
                val size = resolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
                } ?: 0L
                val mime = resolver.getType(uri).orEmpty().ifBlank { "image/jpeg" }
                noticeComposerAttachments.add(
                    com.shuaib.classmate.ui.notice.InlineNoticeAttachmentDraft(
                        id = java.util.UUID.randomUUID().toString(),
                        uri = uri,
                        name = name,
                        mimeType = mime,
                        sizeBytes = size,
                        isImage = true
                    )
                )
            }
        } else {
            val existingFiles = noticeComposerAttachments.count { !it.isImage }
            val remaining = (10 - existingFiles).coerceAtLeast(0)
            if (remaining == 0) {
                Toast.makeText(activity, "You can attach up to 10 files", Toast.LENGTH_SHORT).show()
                return
            }
            var addedCount = 0
            uris.take(remaining).forEach { uri ->
                val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "document.pdf"
                val size = resolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use {
                    if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L
                } ?: 0L
                val ext = name.substringAfterLast('.', "").lowercase()
                val rawType = resolver.getType(uri)
                val looksLikeImage = ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif") ||
                    rawType?.startsWith("image/", ignoreCase = true) == true
                val mime = if (looksLikeImage) {
                    rawType.orEmpty().ifBlank { "image/jpeg" }
                } else {
                    com.shuaib.classmate.notices.NoticeFileDownloader.resolveMimeType(name, rawType)
                }
                if (!looksLikeImage && ext !in allowedDocExts && !mime.startsWith("application/") && !mime.startsWith("text/")) {
                    Toast.makeText(activity, "Skipped $name (unsupported format)", Toast.LENGTH_SHORT).show()
                    return@forEach
                }
                if (size > 100L * 1024L * 1024L) {
                    Toast.makeText(activity, "Skipped $name (exceeds 100 MB limit)", Toast.LENGTH_SHORT).show()
                    return@forEach
                }
                noticeComposerAttachments.add(
                    com.shuaib.classmate.ui.notice.InlineNoticeAttachmentDraft(
                        id = java.util.UUID.randomUUID().toString(),
                        uri = uri,
                        name = name,
                        mimeType = mime,
                        sizeBytes = size,
                        isImage = looksLikeImage
                    )
                )
                addedCount++
            }
            if (uris.size > remaining && addedCount > 0) {
                Toast.makeText(activity, "Attached first $addedCount files (max 10)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshInlineComposerCourses() {
        val currentBatch = batchId()
        if (currentBatch.isBlank()) return
        fun JSONObject.optClean(key: String): String =
            if (isNull(key)) "" else optString(key).trim().takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }.orEmpty()
        val snap = librarySnapshot ?: restoreLibraryCache(currentBatch)
        if (snap != null && snap.offerings.isNotEmpty()) {
            noticeComposerCourses.value = snap.offerings.mapNotNull { off ->
                val offeringId = off.optClean("id").ifBlank { return@mapNotNull null }
                val c = snap.courses[off.optClean("course_id")] ?: return@mapNotNull null
                val code = off.optClean("code_override").ifBlank { c.optClean("course_code") }
                val title = off.optClean("title_override").ifBlank { c.optClean("course_title") }
                if (code.isBlank() && title.isBlank()) return@mapNotNull null
                com.shuaib.classmate.ui.notice.InlineCourseOption(
                    offeringId = offeringId,
                    label = when {
                        code.isNotBlank() && title.isNotBlank() -> "$code · $title"
                        title.isNotBlank() -> title
                        else -> code
                    }
                )
            }
            return
        }
        scope.launch {
            runCatching {
                val sems = rows(ClassMateAuthApi.rows("semesters", "select=id&batch_id=eq.$currentBatch&status=eq.active&limit=1"))
                val semId = sems.firstOrNull()?.optClean("id").orEmpty()
                if (semId.isBlank()) return@runCatching
                val offerings = rows(ClassMateAuthApi.rows("semester_courses", "select=id,course_id,code_override,title_override&semester_id=eq.$semId"))
                val courses = rows(ClassMateAuthApi.rows("courses", "select=id,course_code,course_title"))
                    .associateBy { it.optClean("id") }
                noticeComposerCourses.value = offerings.mapNotNull { off ->
                    val offeringId = off.optClean("id").ifBlank { return@mapNotNull null }
                    val c = courses[off.optClean("course_id")] ?: return@mapNotNull null
                    val code = off.optClean("code_override").ifBlank { c.optClean("course_code") }
                    val title = off.optClean("title_override").ifBlank { c.optClean("course_title") }
                    if (code.isBlank() && title.isBlank()) return@mapNotNull null
                    com.shuaib.classmate.ui.notice.InlineCourseOption(
                        offeringId = offeringId,
                        label = when {
                            code.isNotBlank() && title.isNotBlank() -> "$code · $title"
                            title.isNotBlank() -> title
                            else -> code
                        }
                    )
                }
            }
        }
    }

    fun render(tab: Int, host: LinearLayout) {
        noticeComposerVisibleState.value = (tab == R.id.nav_notices)
        tabRoots[tab]?.let { root ->
            navShown = true
            if (root.parent !== host) {
                (root.parent as? ViewGroup)?.removeView(root)
                host.addView(root, LinearLayout.LayoutParams(-1, -1))
            }
            for (i in 0 until host.childCount) {
                val child = host.getChildAt(i)
                child.visibility = if (child === root) View.VISIBLE else View.GONE
            }
            applyHeaderTopInset(root)

            if (tab == R.id.nav_transit) {
                resumeTransitWebView()
                pendingTransitBusId?.let { targetBus ->
                    tabRoots[R.id.nav_transit]?.findViewById<android.webkit.WebView>(R.id.transit_webview)?.apply {
                        postDelayed({
                            evaluateJavascript("if (window.__classmateSelectBus) { window.__classmateSelectBus('$targetBus'); }", null)
                            pendingTransitBusId = null
                        }, 200)
                    }
                }
            } else {
                pauseTransitWebView()
            }

            val atTop = when (tab) {
                R.id.nav_notices -> !(root.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvNotices)?.canScrollVertically(-1) ?: false)
                R.id.nav_timetable, R.id.nav_pdf -> (root.findViewById<androidx.core.widget.NestedScrollView>(R.id.nestedScrollView)?.scrollY ?: 0) == 0
                R.id.nav_profile -> (root.findViewById<androidx.core.widget.NestedScrollView>(R.id.scrollProfile)?.scrollY ?: 0) == 0
                else -> true
            }
            updateTabHeaderColors(root, !atTop)
            setTabHeaderCollapsed(root, !atTop)

            when (tab) {
                R.id.nav_upcoming -> {
                    stopNoticePoller()
                    val isDarkTheme = com.shuaib.classmate.utils.AppPreferences(activity).isAppInDarkMode(activity)
                    val insetsController = androidx.core.view.WindowInsetsControllerCompat(activity.window, activity.window.decorView)
                    insetsController.isAppearanceLightStatusBars = !isDarkTheme
                    activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
                    // Auto-sync Tests tab on entry so it never gets stuck empty waiting for manual refresh
                    val bId = batchId()
                    if (bId.isNotBlank() && ClassMateAcademicCache.online(activity)) {
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                com.shuaib.classmate.repositories.AssessmentRepository.getInstance(activity)
                                    .refreshFromRemote(bId)
                            }
                        }
                    }
                }
                R.id.nav_timetable -> {
                    stopNoticePoller()
                    if (LocalDate.now() != lastTimetableSetupDate) {
                        lastTimetableSetupDate = LocalDate.now()
                        selectedDay = LocalDate.now().dayOfWeek.value % 7
                        setupTimetable(root)
                    } else if (calendarMode) {
                        (root.getTag(R.id.btnToggleCalendar) as? ClassMateCalendarUi)?.show()
                    } else if (ClassMateAcademicCache.online(activity)) {
                        loadTimetable(root)
                    }
                }
                R.id.nav_notices -> {
                    startNoticePoller(root)
                    if (!ClassMateAcademicCache.online(activity)) {
                        if (noticeFeed.isEmpty() || noticeBatch != batchId()) restoreNoticeCache()
                        renderNoticeFeed(root)
                    } else {
                        if (noticeFeed.isEmpty() || noticeBatch != batchId()) {
                            restoreNoticeCache()
                            if (noticeFeed.isEmpty()) {
                                val shimmer = root.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerView)
                                shimmer?.visibility = View.VISIBLE
                                shimmer?.startShimmer()
                                root.v<View>(R.id.emptyNoticeState).visibility = View.GONE
                                root.v<View>(R.id.rvNotices).visibility = View.GONE
                            } else {
                                renderNoticeFeed(root)
                            }
                        }
                        if (noticeFeed.isEmpty() || android.os.SystemClock.elapsedRealtime() - noticeSyncedAt > 10_000) {
                            loadNotices(root, preserveOlder = true)
                        }
                    }
                }
                R.id.nav_pdf -> {
                    stopNoticePoller()
                    if (!ClassMateAcademicCache.online(activity)) {
                        if (librarySnapshot == null || librarySnapshot?.batchId != batchId()) {
                            librarySnapshot = restoreLibraryCache(batchId())
                        }
                    }
                    root.findViewById<View>(R.id.libraryCategoryToggle)?.let { toggle ->
                        toggle.post { updateLibrarySegment(root, false) }
                    }
                }
                R.id.nav_transit -> {
                    stopNoticePoller()
                }
                else -> {
                    stopNoticePoller()
                }
            }
            return
        }

        val layout = when (tab) {
            R.id.nav_timetable -> R.layout.fragment_timetable
            R.id.nav_notices -> R.layout.fragment_notice
            R.id.nav_pdf -> R.layout.fragment_pdf_library
            R.id.nav_transit -> R.layout.fragment_transit
            R.id.nav_upcoming -> R.layout.fragment_upcoming
            else -> R.layout.classmate_profile
        }

        val root = inflater.inflate(layout, host, false)
        tabRoots[tab] = root
        host.addView(root, LinearLayout.LayoutParams(-1, -1))
        for (i in 0 until host.childCount) {
            val child = host.getChildAt(i)
            child.visibility = if (child === root) View.VISIBLE else View.GONE
        }
        applyHeaderTopInset(root)

        navShown = true

        if (tab == R.id.nav_notices) { noticeHeaderCollapsed = false; noticeScrollTravel = 0 }

        root.doOnAttach {
            when (tab) {
                R.id.nav_timetable -> {
                    setupTimetable(root)
                    prewarmTabs(host)
                }
                R.id.nav_notices -> {
                    noticeTabVisitId++
                    setupNotices(root)
                }
                R.id.nav_pdf -> setupLibrary(root)
                R.id.nav_transit -> setupTransit(root)
                R.id.nav_upcoming -> setupUpcomingAssessments(root)
                else -> {
                    setupProfile(root)
                    refreshProfile(root, isPullToRefresh = false)
                }
            }
            bindFloatingNavigation(tab, root)
        }
    }

    private fun bindFloatingNavigation(tab: Int, root: View) {
        if (root.getTag(R.id.tag_floating_nav_bound) == true) return
        root.setTag(R.id.tag_floating_nav_bound, true)

        var navDownTravel = 0
        var navUpTravel = 0
        val density = activity.resources.displayMetrics.density
        val hideThreshold = (20 * density).toInt()
        val showThreshold = (16 * density).toInt()
        val threshold = (16 * density).toInt()

        fun react(delta: Int, atTop: Boolean) {
            // Bottom navigation bar is permanently docked at bottom and never hides on scroll.
            navDownTravel = 0
            navUpTravel = 0
            setNavigationShown(true)
        }

        var tabScrollTravel = 0
        fun handleHeaderScroll(dy: Int, atTop: Boolean) {
            updateTabHeaderColors(root, !atTop)
            if (atTop) {
                tabScrollTravel = 0
                setTabHeaderCollapsed(root, false)
            } else if (dy != 0) {
                tabScrollTravel = if ((tabScrollTravel >= 0 && dy > 0) ||
                    (tabScrollTravel <= 0 && dy < 0))
                    (tabScrollTravel + dy).coerceIn(-threshold * 2, threshold * 2) else dy
                if (tabScrollTravel >= threshold) setTabHeaderCollapsed(root, true)
                if (tabScrollTravel <= -threshold) setTabHeaderCollapsed(root, false)
            }
        }

        when (tab) {
            R.id.nav_notices -> root.v<RecyclerView>(R.id.rvNotices)
                .addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                        if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                            markVisibleNoticesRead(root, recyclerView)
                            val first = (recyclerView.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: -1
                            if (first in 0..5 && !noticeLoadingOlder && noticeHasMore) {
                                loadOlderNotices(root)
                            }
                        }
                    }

                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        val atTop = !recyclerView.canScrollVertically(-1)
                        react(dy, atTop)
                        handleHeaderScroll(dy, atTop)

                        val first = (recyclerView.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: -1
                        if (dy <= 0 && first in 0..5 && !noticeLoadingOlder && noticeHasMore) {
                            loadOlderNotices(root)
                        }
                    }
                })

            R.id.nav_timetable, R.id.nav_pdf -> root.v<androidx.core.widget.NestedScrollView>(
                R.id.nestedScrollView).setOnScrollChangeListener { _: androidx.core.widget.NestedScrollView,
                    _: Int, scrollY: Int, _: Int, oldY: Int ->
                val dy = scrollY - oldY
                val atTop = scrollY == 0
                react(dy, atTop)
                handleHeaderScroll(dy, atTop)
            }

            R.id.nav_transit -> {
                setNavigationShown(true)
                root.findViewById<android.webkit.WebView>(R.id.transit_webview)?.setOnScrollChangeListener { _, _, scrollY, _, oldY ->
                    react(scrollY - oldY, scrollY == 0)
                }
            }

            R.id.nav_profile -> {
                setNavigationShown(true)
                root.findViewById<androidx.core.widget.NestedScrollView>(R.id.scrollProfile)?.setOnScrollChangeListener { _: androidx.core.widget.NestedScrollView,
                    _: Int, scrollY: Int, _: Int, oldY: Int ->
                    val dy = scrollY - oldY
                    val atTop = scrollY == 0
                    react(dy, atTop)
                    handleHeaderScroll(dy, atTop)
                }
            }
        }

        if (tab == R.id.nav_timetable) {
            (root.getTag(R.id.btnToggleCalendar) as? ClassMateCalendarUi)?.scroll?.setOnScrollChangeListener { _, _, y, _, oldY ->
                val dy = y - oldY
                val atTop = y == 0
                react(dy, atTop)
                handleHeaderScroll(dy, atTop)
            }
        }
    }

    fun setTabHeaderCollapsed(root: View, collapsed: Boolean) {
        // Keep the Notices header title steady while scrolling (no shrink/grow animation)
        if (root.findViewById<View>(R.id.noticeHeaderPanel) != null) return
        val current = root.getTag(R.id.tag_header_collapsed_state) as? Boolean
        if (current == collapsed) return
        root.setTag(R.id.tag_header_collapsed_state, collapsed)

        val title = root.findViewById<TextView>(R.id.tvNoticeTitle)
            ?: root.findViewById<TextView>(R.id.tvBrandTitle)
            ?: root.findViewById<TextView>(R.id.tvLibraryTitle)
            ?: root.findViewById<TextView>(R.id.tvProfileHeaderTitle)
            ?: return

        val density = activity.resources.displayMetrics.density
        title.pivotX = 0f
        title.pivotY = 0f
        title.animate().cancel()
        title.animate().scaleX(if (collapsed) 0.86f else 1f)
            .scaleY(if (collapsed) 0.86f else 1f)
            .translationY(if (collapsed) 3f * density else 0f)
            .setDuration(180).start()

        val subtitle = root.findViewById<View>(R.id.tvNoticeSubtitle)
            ?: root.findViewById<View>(R.id.tvLibrarySubtitle)
        subtitle?.let {
            it.animate().cancel()
            it.animate().alpha(if (collapsed) 0f else 1f)
                .translationY(if (collapsed) -5f * density else 0f)
                .setDuration(150).start()
        }

        listOf(R.id.btnSearch, R.id.btnPostNotice, R.id.btnLibrarySearch, R.id.btnUploadPdf, R.id.btnAddPeriod).forEach { id ->
            root.findViewById<View>(id)?.let { actionView ->
                actionView.animate().cancel()
                actionView.animate().scaleX(if (collapsed) 0.88f else 1f)
                    .scaleY(if (collapsed) 0.88f else 1f).setDuration(180).start()
            }
        }
    }

    private var tabHeaderColorAnimator: android.animation.ValueAnimator? = null

    fun updateTabHeaderColors(root: View, scrolledDown: Boolean) {
        // Keep header text crisp and readable over both Notices and Timetable; never invert to white while scrolling in light mode
        @Suppress("NAME_SHADOWING")
        val scrolledDown = if (
            root.findViewById<View>(R.id.noticeHeaderPanel) != null ||
            root.findViewById<View>(R.id.timetableContentContainer) != null ||
            root.findViewById<View>(R.id.tvBrandTitle) != null
        ) false else scrolledDown
        val isDark = com.shuaib.classmate.utils.AppPreferences(activity).isAppInDarkMode(activity)
        val stateKey = "${isDark}_$scrolledDown"
        if (root.getTag(R.id.tag_header_scrolled_state) == stateKey) return
        root.setTag(R.id.tag_header_scrolled_state, stateKey)

        val window = activity.window
        val insetsController = androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)

        val title = root.findViewById<TextView>(R.id.tvNoticeTitle)
            ?: root.findViewById<TextView>(R.id.tvBrandTitle)
            ?: root.findViewById<TextView>(R.id.tvLibraryTitle)
            ?: root.findViewById<TextView>(R.id.tvProfileHeaderTitle)
            ?: return
        val subtitle = root.findViewById<TextView>(R.id.tvNoticeSubtitle)
            ?: root.findViewById<TextView>(R.id.tvLibrarySubtitle)
        val ivHamburger = root.findViewById<ImageView>(R.id.ivHamburgerMenu)
            ?: (root.findViewById<ViewGroup>(R.id.btnHamburgerMenu)?.getChildAt(0) as? ImageView)
        val ivSearch = root.findViewById<ImageView>(R.id.ivNoticeSearch)
            ?: root.findViewById<ImageView>(R.id.ivLibrarySearch)
            ?: (root.findViewById<ViewGroup>(R.id.btnSearch)?.getChildAt(0) as? ImageView)
            ?: (root.findViewById<ViewGroup>(R.id.btnLibrarySearch)?.getChildAt(0) as? ImageView)
        val btnSearch = root.findViewById<View>(R.id.btnSearch)
            ?: root.findViewById<View>(R.id.btnLibrarySearch)

        // In dark mode: keep standard clean dark mode styling always (white text/icons, no scroll color changes)
        if (isDark) {
            tabHeaderColorAnimator?.cancel()
            val white = android.graphics.Color.WHITE
            title.setTextColor(white)
            title.setShadowLayer(0f, 0f, 0f, 0)
            subtitle?.setTextColor(android.graphics.Color.parseColor("#94A3B8"))
            subtitle?.setShadowLayer(0f, 0f, 0f, 0)
            val csl = android.content.res.ColorStateList.valueOf(white)
            ivHamburger?.imageTintList = csl
            ivSearch?.imageTintList = csl
            btnSearch?.setBackgroundResource(R.drawable.bg_notice_search_icon_button)

            insetsController.isAppearanceLightStatusBars = false
            return
        }

        // In light mode:
        //   Top (scrolledDown = false) -> Black (#0F172A)
        //   Scrolled down (scrolledDown = true) -> White (#FFFFFF)
        val isHeaderDark = !scrolledDown
        insetsController.isAppearanceLightStatusBars = isHeaderDark

        val targetColor = if (scrolledDown) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#0F172A")
        val startColor = title.currentTextColor

        // Drop shadow for white text in light mode so it remains crisp and legible over cards
        val shadowRadius = if (scrolledDown) 8f else 0f
        val shadowColor = if (scrolledDown) android.graphics.Color.argb(160, 0, 0, 0) else 0

        title.setShadowLayer(shadowRadius, 0f, 2f, shadowColor)
        subtitle?.setShadowLayer(shadowRadius, 0f, 2f, shadowColor)

        // Adapt search button circular background in light mode
        if (scrolledDown) {
            btnSearch?.setBackgroundResource(R.drawable.bg_notice_search_icon_button_scrolled)
        } else {
            btnSearch?.setBackgroundResource(R.drawable.bg_notice_search_icon_button)
        }

        tabHeaderColorAnimator?.cancel()
        if (startColor == targetColor) {
            title.setTextColor(targetColor)
            subtitle?.setTextColor(targetColor)
            val csl = android.content.res.ColorStateList.valueOf(targetColor)
            ivHamburger?.imageTintList = csl
            ivSearch?.imageTintList = csl
        } else {
            tabHeaderColorAnimator = android.animation.ValueAnimator.ofArgb(startColor, targetColor).apply {
                duration = 200
                addUpdateListener { animator ->
                    val color = animator.animatedValue as Int
                    title.setTextColor(color)
                    subtitle?.setTextColor(color)
                    val csl = android.content.res.ColorStateList.valueOf(color)
                    ivHamburger?.imageTintList = csl
                    ivSearch?.imageTintList = csl
                }
                start()
            }
        }
    }

    private fun setNoticeHeaderCollapsed(root: View, collapsed: Boolean) = setTabHeaderCollapsed(root, collapsed)
    fun updateNoticeHeaderColors(root: View, scrolledDown: Boolean) = updateTabHeaderColors(root, scrolledDown)







    internal fun setNavigationShown(show: Boolean) {
        // Bottom navigation bar is permanently docked at the bottom and never hides on scroll.
        navShown = true
        val container = activity.findViewById<View>(R.id.classmate_bottom_nav_container)
            ?: activity.findViewById<View>(R.id.classmate_home_compose_nav)
            ?: return
        container.animate().cancel()
        if (container.translationY != 0f) {
            container.translationY = 0f
        }
        val nav = activity.findViewById<View>(R.id.classmate_home_nav)
        nav?.animate()?.cancel()
        if (nav != null && nav.translationY != 0f) {
            nav.translationY = 0f
        }
    }







    @Suppress("UNCHECKED_CAST")
    private fun <T : View> View.v(id: Int): T {
        var cache = getTag(R.id.tag_view_holder_cache) as? android.util.SparseArray<View>
        if (cache == null) {
            cache = android.util.SparseArray(16)
            setTag(R.id.tag_view_holder_cache, cache)
        }
        var target = cache.get(id)
        if (target == null) {
            target = findViewById(id) ?: return findViewById(id)
            cache.put(id, target)
        }
        return target as T
    }



    private fun rows(array: JSONArray): List<JSONObject> = (0 until array.length()).map(array::getJSONObject)



    private fun launch(root: View, task: suspend () -> Unit) {
        scope.launch {
            runCatching { task() }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                if (root.isAttachedToWindow) Toast.makeText(activity,
                    com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(error), Toast.LENGTH_LONG).show()
            }
        }
    }



    private fun active(root: View) = root.isAttachedToWindow && batchId().isNotBlank()



    private fun text(view: View, id: Int, value: String) { view.v<TextView>(id).text = value }



    private fun parseLocalTime(value: String?): LocalTime? =
        com.shuaib.classmate.utils.AcademicDateTimeUtils.parseLocalTime(value)

    private fun hour(value: String): String =
        com.shuaib.classmate.utils.AcademicDateTimeUtils.formatHour12(value)







    private class Cards(



        private val layout: Int,



        private val items: List<JSONObject>,



        private val bind: (View, JSONObject) -> Unit,



    ) : RecyclerView.Adapter<Cards.Holder>() {



        class Holder(val root: View) : RecyclerView.ViewHolder(root)



        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =



            Holder(LayoutInflater.from(parent.context).inflate(layout, parent, false))



        override fun getItemCount() = items.size



        override fun onBindViewHolder(holder: Holder, position: Int) = bind(holder.root, items[position])



    }



    private fun recycler(root: View, id: Int, layout: Int, items: List<JSONObject>,



                         bind: (View, JSONObject) -> Unit) {



        root.v<RecyclerView>(id).apply {

            setHasFixedSize(false)
            setItemViewCacheSize(15)

            if (layoutManager == null) {
                layoutManager = LinearLayoutManager(activity)
            }



            adapter = Cards(layout, items, bind)



        }



    }







    private fun updateDayPills(root: View) {



        val selector = root.v<LinearLayout>(R.id.daySelector)



        for (i in 0 until selector.childCount) {



            val card = selector.getChildAt(i)



            val date = card.tag as? LocalDate ?: continue



            val selected = date.dayOfWeek.value % 7 == selectedDay



            val closure = calendarData.classClosure(date)



            card.setBackgroundResource(if (selected) R.drawable.bg_day_card_selected else R.drawable.bg_day_card_unselected)



            if (closure != null && !selected) card.background = android.graphics.drawable.GradientDrawable().apply {



                cornerRadius = 16 * activity.resources.displayMetrics.density



                setColor(activity.getColor(R.color.cm_period_cancel_bg))



                setStroke((activity.resources.displayMetrics.density).toInt().coerceAtLeast(1), activity.getColor(R.color.cm_border_glass))



            }



            val onPrimaryColor = com.google.android.material.color.MaterialColors.getColor(activity, R.attr.cmOnPrimary, android.graphics.Color.WHITE)

            card.v<TextView>(R.id.tvDayShort).setTextColor(if (selected) onPrimaryColor else activity.getColor(if (closure != null) R.color.cm_notice_cancel_text else R.color.cm_text_disabled))



            card.v<TextView>(R.id.tvDayDate).setTextColor(if (selected) onPrimaryColor else activity.getColor(if (closure != null) R.color.cm_notice_cancel_text else R.color.cm_text_primary))



            card.v<View>(R.id.vDayIndicator).apply {



                visibility = if (selected || closure != null) View.VISIBLE else View.INVISIBLE



                backgroundTintList = android.content.res.ColorStateList.valueOf(if (closure != null && !selected) activity.getColor(R.color.cm_error) else onPrimaryColor)



            }



            card.contentDescription = "${days[date.dayOfWeek.value % 7]}, $date${closure?.let { ", $it. No classes" }.orEmpty()}"



        }



    }







    @android.annotation.SuppressLint("SetJavaScriptEnabled")

    private var pendingTransitBusId: String? = null

    fun openTransitForBus(busId: String = "") {
        val cleanBusId = if (busId.isNotBlank()) {
            if (busId.startsWith("SB", ignoreCase = true)) busId.uppercase() else "SB$busId"
        } else ""
        pendingTransitBusId = cleanBusId.ifBlank { null }

        val intent = Intent(activity, ClassMateTransitActivity::class.java).apply {
            if (cleanBusId.isNotBlank()) {
                putExtra("EXTRA_BUS_ID", cleanBusId)
            }
        }
        activity.startActivity(intent)
    }

    private fun setupTransit(root: View) {

        val webView = root.findViewById<android.webkit.WebView>(R.id.transit_webview) ?: return

        val loadingView = root.findViewById<View>(R.id.transit_loading_view)
        loadingView?.visibility = View.VISIBLE
        loadingView?.alpha = 1f



        webView.settings.apply {

            javaScriptEnabled = true

            domStorageEnabled = true

            databaseEnabled = true

            setSupportZoom(false)

            builtInZoomControls = false

            displayZoomControls = false

            loadsImagesAutomatically = true

            allowFileAccess = true

            allowContentAccess = true

            setGeolocationEnabled(true)

            mediaPlaybackRequiresUserGesture = false

            cacheMode = if (ClassMateAcademicCache.online(activity)) android.webkit.WebSettings.LOAD_DEFAULT else android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK

            userAgentString = "${userAgentString} ClassMate-Android"

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                offscreenPreRaster = true
            }
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(android.webkit.WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }

        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        webView.setBackgroundColor(android.graphics.Color.parseColor("#0F172A"))



        val backCallback = object : androidx.activity.OnBackPressedCallback(false) {

            override fun handleOnBackPressed() {

                webView.evaluateJavascript("if (window.__classmateTransitGoBack) { window.__classmateTransitGoBack(); } else if (window.history.length > 1) { window.history.back(); }", null)

            }

        }

        activity.onBackPressedDispatcher.addCallback(activity, backCallback)



        val bridge = com.shuaib.classmate.transit.ClassMateTransitBridge(activity)

        bridge.onBackStateChanged = { canGoBack ->
            activity.runOnUiThread {
                backCallback.isEnabled = canGoBack
            }
        }

        bridge.onMapReadyListener = {
            activity.runOnUiThread {
                if (loadingView?.visibility == View.VISIBLE) {
                    loadingView?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction {
                        loadingView?.visibility = View.GONE
                    }?.start()
                }
                pendingTransitBusId?.let { targetBus ->
                    val safeBus = targetBus.replace(Regex("[^A-Za-z0-9_-]"), "")
                    if (safeBus.isNotEmpty()) {
                        webView.evaluateJavascript("if (window.__classmateSelectBus) { window.__classmateSelectBus('$safeBus'); }", null)
                    }
                    pendingTransitBusId = null
                }
            }
        }

        webView.addJavascriptInterface(bridge, "ClassMateNativeBridge")

        fun isTrustedTransitOrigin(urlOrOrigin: String?): Boolean {
            if (urlOrOrigin.isNullOrBlank()) return false
            if (urlOrOrigin.startsWith("file:///android_asset/", ignoreCase = true) || urlOrOrigin == "file://") return true
            val uri = runCatching { Uri.parse(urlOrOrigin) }.getOrNull() ?: return false
            return uri.scheme.equals("https", ignoreCase = true) &&
                uri.host?.lowercase() in setOf("classmatebd.vercel.app", "classmate-web-editor.vercel.app")
        }

        webView.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: android.webkit.GeolocationPermissions.Callback?
            ) {
                callback?.invoke(origin, isTrustedTransitOrigin(origin), false)
            }
        }

        webView.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: android.webkit.WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString()
                if (isTrustedTransitOrigin(url)) return false
                if (!url.isNullOrBlank()) {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }
                return true
            }
            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Let JavaScript bridge onMapReady or safety fallback dismiss shimmer
                view?.postDelayed({
                    if (loadingView?.visibility == View.VISIBLE) {
                        loadingView?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction {
                            loadingView?.visibility = View.GONE
                        }?.start()
                    }
                }, 400)
            }

            override fun onReceivedError(
                view: android.webkit.WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val failingUrl = request.url?.toString() ?: ""
                    android.util.Log.w("ClassMateTransit", "Transit load error: ${error?.errorCode} ${error?.description} for $failingUrl")
                    if (!failingUrl.startsWith("file://") && view?.url?.startsWith("file://") != true) {
                        view?.loadUrl("file:///android_asset/transit/index.html")
                    }
                }
            }
        }

        val viewParam = if (pendingTransitBusId != null) "view=map" else "view=list"
        val busParam = pendingTransitBusId?.let { "&bus=$it" } ?: ""
        val transitUrl = "https://classmatebd.vercel.app/transit-preview?app=android&$viewParam$busParam&v=20261101_v3_clean"
        webView.clearCache(true)
        webView.loadUrl(transitUrl)

    }



    private fun bindHamburgerMenu(root: View) {
        root.findViewById<View>(R.id.btnHamburgerMenu)?.apply {
            applyTgPressScale(pressedScale = 0.86f, enableHaptic = false)
            setOnClickListener { btn ->
                btn.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                com.shuaib.classmate.ui.ClassMateHamburgerSheet.show(
                    activity = activity,
                    scope = scope,
                    batchId = batchId,
                    batchLabel = batchLabel,
                    profile = profile
                )
                // Snappy zero-delay micro feedback on the hamburger icon
                btn.animate().cancel()
                btn.animate()
                    .rotation(14f)
                    .scaleX(0.9f)
                    .scaleY(0.9f)
                    .setDuration(50)
                    .withEndAction {
                        btn.animate()
                            .rotation(0f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(110)
                            .setInterpolator(android.view.animation.OvershootInterpolator(1.4f))
                            .start()
                    }
                    .start()
            }
        }
    }

    private fun setupTimetable(root: View) {



        lastTimetableSetupDate = LocalDate.now()

        // Lightweight foreground auto-refresh so admin routine edits appear automatically
        // while the user is viewing the Timetable tab (cancels cleanly on detach).
        val autoRefreshIntervalMs = 30_000L
        val existingAutoRefresh = root.getTag(R.id.swipeRefresh) as? Runnable
        if (existingAutoRefresh != null) root.removeCallbacks(existingAutoRefresh)
        val autoRefreshTask = object : Runnable {
            override fun run() {
                if (root.isAttachedToWindow && root.isShown && !activity.isFinishing && !activity.isDestroyed) {
                    val swipe = root.findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)
                    if (swipe?.isRefreshing != true) {
                        loadTimetable(root, force = true)
                    }
                    root.postDelayed(this, autoRefreshIntervalMs)
                }
            }
        }
        root.setTag(R.id.swipeRefresh, autoRefreshTask)
        root.postDelayed(autoRefreshTask, autoRefreshIntervalMs)

        // True instant updates (<1s) via Supabase Realtime WebSocket when admin edits routine/classes
        val realtimeClient = com.shuaib.classmate.data.remote.supabase.ClassMateRealtimeClient(
            tables = listOf("class_changes", "routine_entries", "routines", "timetable_entries"),
            onTableChanged = {
                if (root.isAttachedToWindow && root.isShown && !activity.isFinishing && !activity.isDestroyed) {
                    loadTimetable(root, force = true)
                }
            }
        )
        realtimeClient.connect()

        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                v.removeCallbacks(autoRefreshTask)
                v.postDelayed(autoRefreshTask, autoRefreshIntervalMs)
                realtimeClient.connect()
            }
            override fun onViewDetachedFromWindow(v: View) {
                v.removeCallbacks(autoRefreshTask)
                realtimeClient.disconnect()
            }
        })



        val name = profile().optString("full_name").substringBefore(' ').ifBlank { "Student" }



        text(root, R.id.tvUserName, name)



        val hour = LocalTime.now().hour



        val greetings = when (hour) {



            in 0..4 -> listOf("Your campus, even after hours.")



            in 5..11 -> listOf("Ready for a fresh start?", "Welcome back.", "What’s on your schedule?")



            in 12..17 -> listOf("Let’s plan the rest of your day.", "Your next class, at a glance.", "Ready for what’s next?")



            else -> listOf("Time to wrap up your day.", "A quick look at tomorrow?", "Welcome back.")



        }



        text(root, R.id.tvGreeting, greetings[LocalDate.now().dayOfYear % greetings.size])



        root.v<View>(R.id.heroNextClass).visibility = View.GONE



        root.v<View>(R.id.calendarExceptionBanner).visibility = View.GONE



        root.v<View>(R.id.countdownSection).visibility = View.GONE



        root.v<View>(R.id.btnAddPeriod).visibility = View.GONE

        bindHamburgerMenu(root)

        // Interim CR Onboarding Guide Banner
        val isUserCr = profile().optBoolean("is_cr")
        val crGuideCard = root.findViewById<View>(R.id.cardCrOnboardingGuide)
        val prefs = activity.getSharedPreferences("classmate_prefs", android.content.Context.MODE_PRIVATE)
        if (crGuideCard != null) {
            val isDismissed = prefs.getBoolean("cr_guide_dismissed_${batchId()}", false)
            crGuideCard.visibility = if (isUserCr && !isDismissed) View.VISIBLE else View.GONE
            root.findViewById<View>(R.id.btnDismissCrGuide)?.setOnClickListener {
                crGuideCard.visibility = View.GONE
                prefs.edit().putBoolean("cr_guide_dismissed_${batchId()}", true).apply()
            }
            root.findViewById<View>(R.id.btnCrGuideAddCourses)?.setOnClickListener {
                onConfigure()
            }
            root.findViewById<View>(R.id.btnCrGuideAddRoutine)?.setOnClickListener {
                onAddPeriod(null, selectedDay)
            }
        }

        val selector = root.v<LinearLayout>(R.id.daySelector)



        selector.removeAllViews()



        (0..6).forEach { offset ->



            val date = LocalDate.now().plusDays(offset.toLong())



            val index = date.dayOfWeek.value % 7



            val card = inflater.inflate(R.layout.item_day_card, selector, false)



            text(card, R.id.tvDayShort, days[index].take(3))



            text(card, R.id.tvDayDate, date.dayOfMonth.toString())



            card.tag = date



            if (index == selectedDay) {



                card.setBackgroundResource(R.drawable.bg_day_card_selected)



                val onPrimaryColor = com.google.android.material.color.MaterialColors.getColor(activity, R.attr.cmOnPrimary, android.graphics.Color.WHITE)

                card.v<View>(R.id.vDayIndicator).visibility = View.VISIBLE
                card.v<View>(R.id.vDayIndicator).backgroundTintList = android.content.res.ColorStateList.valueOf(onPrimaryColor)



                card.v<TextView>(R.id.tvDayShort).setTextColor(onPrimaryColor)



                card.v<TextView>(R.id.tvDayDate).setTextColor(onPrimaryColor)



            }



            card.setOnClickListener {



                if (selectedDay != index) {



                    com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



                    selectedDay = index



                    updateDayPills(root)



                    loadTimetable(root)



                }



            }



            selector.addView(card)



        }



        updateDayPills(root)



        val routine = root.v<TextView>(R.id.btnToggleRoutine)



        val bus = root.v<TextView>(R.id.btnToggleBus)



        val calendar = root.v<TextView>(R.id.btnToggleCalendar)



        val calendarUi = (root.getTag(R.id.btnToggleCalendar) as? ClassMateCalendarUi)



            ?: ClassMateCalendarUi(
                activity,
                scope,
                calendarData,
                { profile().optString("role") == "admin" },
                classesForDate = { targetDate ->
                    val acct = profile().optString("id")
                    val bId = batchId()
                    val snap = if (acct.isNotBlank() && bId.isNotBlank()) {
                        ClassMateAcademicCache.read(activity, acct, bId, "routine")
                    } else null
                    if (snap == null) {
                        emptyList()
                    } else {
                        val dow = targetDate.dayOfWeek.value % 7
                        val namesObj = snap.optJSONObject("names") ?: JSONObject()
                        val cancelledIds = rows(snap.optJSONArray("changes") ?: JSONArray())
                            .filter { it.optString("effective_date") == targetDate.toString() }
                            .map { it.optString("semester_course_id") }
                            .toSet()
                        rows(snap.optJSONArray("entries") ?: JSONArray())
                            .filter { it.optInt("day_of_week") == dow }
                            .sortedBy { it.optString("start_time") }
                            .map { slot ->
                                val cid = slot.optString("semester_course_id")
                                val start = slot.optString("start_time").take(5)
                                val end = slot.optString("end_time").take(5)
                                CalendarClassRow(
                                    time = if (end.isNotBlank()) "$start – $end" else start,
                                    course = namesObj.optString(cid).ifBlank { "Class" },
                                    room = slot.optString("room"),
                                    cancelled = cid in cancelledIds
                                )
                            }
                    }
                }
            ).also { ui ->



                root.setTag(R.id.btnToggleCalendar, ui)



                val container = root.findViewById<FrameLayout>(R.id.timetableContentContainer)

                if (container != null) {

                    container.addView(ui.scroll, 0, FrameLayout.LayoutParams(-1, -1))

                } else {

                    (root as LinearLayout).addView(ui.scroll, LinearLayout.LayoutParams(-1, 0, 1f))

                }



            }



        fun updateToggle(forceBusRefresh: Boolean = false) {



            val special = calendarMode || busMode



            text(root, R.id.tvUserName, if (calendarMode) "Academic calendar" else if (busMode) "Campus buses" else name)



            text(root, R.id.tvGreeting, if (calendarMode) "Your university, month by month" else if (busMode) "Student transport" else greetings[LocalDate.now().dayOfYear % greetings.size])



            root.v<View>(R.id.tvGreetingWave).visibility = if (special) View.GONE else View.VISIBLE

            root.v<View>(R.id.busSummary).visibility = View.GONE



            root.v<View>(R.id.daySelector).visibility = if (calendarMode) View.GONE else View.VISIBLE



            root.v<View>(R.id.swipeRefresh).visibility = if (calendarMode) View.GONE else View.VISIBLE



            calendarUi.scroll.visibility = if (calendarMode) View.VISIBLE else View.GONE



            val isRoutine = !busMode && !calendarMode
            val onPrimaryColor = com.google.android.material.color.MaterialColors.getColor(activity, R.attr.cmOnPrimary, android.graphics.Color.WHITE)
            val secondaryTextColor = activity.getColor(R.color.cm_text_secondary)



            routine.setBackgroundResource(if (isRoutine) R.drawable.bg_toggle_item_selected else android.R.color.transparent)



            routine.setTextColor(if (isRoutine) onPrimaryColor else secondaryTextColor)



            bus.setBackgroundResource(if (busMode && !calendarMode) R.drawable.bg_toggle_item_selected else android.R.color.transparent)



            bus.setTextColor(if (busMode && !calendarMode) onPrimaryColor else secondaryTextColor)



            calendar.setBackgroundResource(if (calendarMode) R.drawable.bg_toggle_item_selected else android.R.color.transparent)



            calendar.setTextColor(if (calendarMode) onPrimaryColor else secondaryTextColor)



            val timetable = com.shuaib.classmate.databinding.FragmentTimetableBinding.bind(root)



            timetable.tvAddPeriod.text = if (busMode) "Add Bus" else "Add Period"



            timetable.btnAddPeriod.visibility = View.GONE

            val canManageSpeedDial = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")
            root.findViewById<View>(R.id.btnSpeedDialFab)?.visibility = if (canManageSpeedDial && !calendarMode) View.VISIBLE else View.GONE
            if (calendarMode) {
                root.findViewById<View>(R.id.fabSpeedDialScrim)?.visibility = View.GONE
                root.findViewById<View>(R.id.layoutSpeedDialOptions)?.visibility = View.GONE
                root.findViewById<ImageView>(R.id.ivSpeedDialFabIcon)?.rotation = 0f
                root.findViewById<View>(R.id.layoutDynamicIslandContainer)?.visibility = View.GONE
            }



            if (calendarMode) { stopAttendanceSessionsPoller(); timetableRequest++; calendarUi.show() }



            else loadTimetable(root, force = forceBusRefresh && busMode)



        }



        calendarUi.onOpenTimetable = { targetDate ->



            calendarMode = false



            busMode = false



            selectedDay = targetDate.dayOfWeek.value % 7



            if (com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode) {
            com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = false
            busMode = true
            calendarMode = false
        }
        updateToggle()



        }



        routine.setOnClickListener {



            if (busMode || calendarMode) com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



            calendarUi.selectedDate()?.let { d -> selectedDay = d.dayOfWeek.value % 7 }



            busMode = false



            calendarMode = false



            if (com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode) {
            com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = false
            busMode = true
            calendarMode = false
        }
        updateToggle()



        }



        bus.setOnClickListener { if(!busMode || calendarMode) com.shuaib.classmate.ui.ClassMateHaptics.selection(it); stopAttendanceSessionsPoller(); busMode = true; calendarMode = false; updateToggle(forceBusRefresh = true) }



        calendar.setOnClickListener { if(!calendarMode) com.shuaib.classmate.ui.ClassMateHaptics.selection(it); stopAttendanceSessionsPoller(); calendarMode = true; busMode = false; updateToggle() }



        root.v<SwipeRefreshLayout>(R.id.swipeRefresh).setOnRefreshListener { loadTimetable(root, true) }



        if (com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode) {
            com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = false
            busMode = true
            calendarMode = false
        }
        updateToggle()
        setupSpeedDial(root)
        checkUnreadNoticesIsland(root)



    }

    private fun setupSpeedDial(root: View) {
        val canManage = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")
        val fabSpeedDial = root.findViewById<View>(R.id.btnSpeedDialFab) ?: return
        val scrim = root.findViewById<View>(R.id.fabSpeedDialScrim)
        val layoutOptions = root.findViewById<ViewGroup>(R.id.layoutSpeedDialOptions)
        val fabIcon = root.findViewById<ImageView>(R.id.ivSpeedDialFabIcon)
        val btnAddFund = root.findViewById<View>(R.id.btnSpeedDialAddFund)
        val nestedScrollView = root.findViewById<androidx.core.widget.NestedScrollView>(R.id.nestedScrollView)
        val rvNotices = root.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvNotices)

        val isTimetable = root.findViewById<View>(R.id.timetableContentContainer) != null
        val isNoticesEarly = rvNotices != null
        if (!isNoticesEarly && (!canManage || !isTimetable)) {
            fabSpeedDial.visibility = View.GONE
            scrim?.visibility = View.GONE
            layoutOptions?.visibility = View.GONE
            return
        }

        fabSpeedDial.visibility = if (isTimetable && calendarMode) View.GONE else View.VISIBLE
        var isSpeedDialOpen = false

        fun setSpeedDialState(open: Boolean, animated: Boolean = true) {
            android.util.Log.d("SPEED_DIAL", "setSpeedDialState called: open=$open, current=$isSpeedDialOpen")
            if (isSpeedDialOpen == open) return
            isSpeedDialOpen = open
            android.util.Log.d("SPEED_DIAL", "setSpeedDialState executing: open=$open")

            if (animated) {
                val duration = 280L
                val rotationTarget = if (open) 135f else 0f
                fabIcon?.animate()
                    ?.rotation(rotationTarget)
                    ?.setDuration(duration)
                    ?.setInterpolator(android.view.animation.OvershootInterpolator(2.2f))
                    ?.start()

                if (open) {
                    scrim?.apply {
                        visibility = View.VISIBLE
                        alpha = 0f
                        animate().alpha(1f).setDuration(220L).start()
                    }
                    layoutOptions?.apply {
                        visibility = View.VISIBLE
                        val count = childCount
                        for (i in 0 until count) {
                            val child = getChildAt(i)
                            child.alpha = 0f
                            child.scaleX = 0.5f
                            child.scaleY = 0.5f
                            child.translationY = 40f
                            val delay = ((count - 1 - i) * 40L).coerceAtLeast(0L)
                            child.animate()
                                .alpha(1f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .translationY(0f)
                                .setStartDelay(delay)
                                .setDuration(250L)
                                .setInterpolator(android.view.animation.OvershootInterpolator(1.8f))
                                .start()
                        }
                    }
                } else {
                    scrim?.animate()?.alpha(0f)?.setDuration(180L)?.withEndAction {
                        scrim.visibility = View.GONE
                    }?.start()
                    layoutOptions?.apply {
                        val count = childCount
                        for (i in 0 until count) {
                            val child = getChildAt(i)
                            child.animate()
                                .alpha(0f)
                                .scaleX(0.6f)
                                .scaleY(0.6f)
                                .translationY(30f)
                                .setStartDelay(0L)
                                .setDuration(160L)
                                .setInterpolator(android.view.animation.AccelerateInterpolator())
                                .start()
                        }
                        postDelayed({
                            if (!isSpeedDialOpen) visibility = View.GONE
                        }, 180L)
                    }
                }
            } else {
                fabIcon?.rotation = if (open) 135f else 0f
                scrim?.visibility = if (open) View.VISIBLE else View.GONE
                scrim?.alpha = if (open) 1f else 0f
                layoutOptions?.visibility = if (open) View.VISIBLE else View.GONE
            }
        }

        val btnStartAttendance = root.findViewById<View>(R.id.btnSpeedDialStartAttendance)
        val btnAddPeriod = root.findViewById<View>(R.id.btnSpeedDialAddPeriod)
        val btnPostAssessment = root.findViewById<View>(R.id.btnSpeedDialPostAssessment)

        val isNotices = root.findViewById<View>(R.id.rvNotices) != null
        btnStartAttendance?.visibility = if (isTimetable) View.VISIBLE else View.GONE
        btnAddPeriod?.visibility = if (isTimetable) View.VISIBLE else View.GONE
        btnPostAssessment?.visibility = View.GONE
        btnAddFund?.visibility = if (isTimetable) View.VISIBLE else View.GONE

        if (!canManage && !isNotices) {
            fabSpeedDial.visibility = View.GONE
            scrim?.visibility = View.GONE
            layoutOptions?.visibility = View.GONE
            return
        }

        if (isNotices) {
            // Notices screen: NEVER show the shortcuts FAB or speed-dial menu for any user.
            // Show only a compact downward-chevron jump-to-bottom button (matching the 48dp
            // composer mic button size) when scrolled away from the newest bottom notice.
            val density = activity.resources.displayMetrics.density
            val micBtnSize = (48 * density).toInt()
            val micIconSize = (22 * density).toInt()
            val endMargin = (10 * density).toInt()
            (fabSpeedDial.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.width = micBtnSize
                lp.height = micBtnSize
                lp.marginEnd = endMargin
                fabSpeedDial.layoutParams = lp
            }
            (fabIcon?.layoutParams)?.let { lp ->
                lp.width = micIconSize
                lp.height = micIconSize
                fabIcon.layoutParams = lp
            }
            fabIcon?.setImageResource(R.drawable.ic_chevron_down)
            fabIcon?.rotation = 0f
            scrim?.visibility = View.GONE
            layoutOptions?.visibility = View.GONE
            fabSpeedDial.visibility = View.GONE

            val applyNoticesFabMode = { scrolledUp: Boolean ->
                val panelOpen = root.findViewById<View>(R.id.btnSpeedDialFab)?.tag == "panel_open"
                if (scrolledUp && !panelOpen && fabSpeedDial.visibility != View.VISIBLE) {
                    fabIcon?.setImageResource(R.drawable.ic_chevron_down)
                    fabIcon?.rotation = 0f
                    fabSpeedDial.animate().cancel()
                    fabSpeedDial.visibility = View.VISIBLE
                    fabSpeedDial.alpha = 0f
                    fabSpeedDial.scaleX = 0.7f
                    fabSpeedDial.scaleY = 0.7f
                    fabSpeedDial.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160L).start()
                } else if ((!scrolledUp || panelOpen) && fabSpeedDial.visibility == View.VISIBLE) {
                    fabSpeedDial.animate().cancel()
                    fabSpeedDial.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(140L).withEndAction {
                        if (!(rvNotices?.canScrollVertically(1) == true) || fabSpeedDial.tag == "panel_open") {
                            fabSpeedDial.visibility = View.GONE
                        }
                    }.start()
                }
            }
            applyNoticesFabMode(rvNotices?.canScrollVertically(1) == true)

            fabSpeedDial.setOnClickListener {
                com.shuaib.classmate.utils.HapticHelper.lightPop(it)
                val count = rvNotices?.adapter?.itemCount ?: 0
                if (count > 0) {
                    rvNotices?.smoothScrollToPosition(count - 1)
                }
            }

            rvNotices?.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                    applyNoticesFabMode(recyclerView.canScrollVertically(1))
                    val first = (recyclerView.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: -1
                    if (dy <= 0 && first in 0..5 && !noticeLoadingOlder && noticeHasMore) {
                        loadOlderNotices(root)
                    }
                }
            })

            return
        } else {
            fabSpeedDial.setOnClickListener {
                android.util.Log.d("SPEED_DIAL", "fabSpeedDial clicked! isSpeedDialOpen=$isSpeedDialOpen")
                com.shuaib.classmate.utils.HapticHelper.lightPop(it)
                setSpeedDialState(!isSpeedDialOpen)
            }
        }

        btnStartAttendance?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            setSpeedDialState(false)
            val isCse22 = batchId() == "de0b3379-54a0-4275-a526-5970295c787e" ||
                batchLabel().contains("CSE", ignoreCase = true) && batchLabel().contains("22")
            if (!isCse22) {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                    .setTitle("CSE 22 Batch Only")
                    .setMessage("This attendance feature has been built only for the CSE 22 batch. If you want it for your batch, please contact our admin.")
                    .setPositiveButton("Got it", null)
                    .show()
                return@setOnClickListener
            }
            val intent = Intent(activity, ClassMateAdminAttendanceActivity::class.java)
                .putExtra("EXTRA_BATCH_ID", batchId())
                .putExtra("EXTRA_BATCH_LABEL", batchLabel())
                .putExtra("EXTRA_AUTO_START_ATTENDANCE", true)
            activity.startActivity(intent)
        }

        btnAddPeriod?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            setSpeedDialState(false)
            PeriodEditorSheet.show(
                activity = activity,
                batchId = batchId(),
                batchLabel = batchLabel(),
                role = profile().optString("role"),
                profileId = profile().optString("id"),
                initialDay = selectedDay
            ) { savedDay ->
                selectedDay = savedDay
                if (active(root)) loadTimetable(root, force = true)
            }
        }

        btnPostAssessment?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            setSpeedDialState(false)
            openPostAssessmentSheet()
        }

        scrim?.setOnClickListener {
            android.util.Log.d("SPEED_DIAL", "scrim clicked!")
            com.shuaib.classmate.utils.HapticHelper.lightPop(it)
            setSpeedDialState(false)
        }

        btnAddFund?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            setSpeedDialState(false)
            val intent = Intent(activity, ClassMateBatchFundActivity::class.java)
                .putExtra("batch_id", batchId())
                .putExtra("batch_label", batchLabel())
                .putExtra("open_record_dialog", true)
                .putExtra("open_add_fund", true)
            activity.startActivity(intent)
        }

        // Dismiss on scroll handled centrally in bindFloatingNavigation and rvNotices listener
        if (!isNotices) {
            rvNotices?.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                    if (isSpeedDialOpen && Math.abs(dy) > 8) {
                        setSpeedDialState(false)
                    }
                    val first = (recyclerView.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: -1
                    if (dy <= 0 && first in 0..5 && !noticeLoadingOlder && noticeHasMore) {
                        loadOlderNotices(root)
                    }
                }
            })
        }
    }

    private fun checkUnreadNoticesIsland(root: View) {
        if (hasShownUnreadIslandThisSession || isCheckingUnreadIsland || !ClassMateAcademicCache.online(activity)) return
        isCheckingUnreadIsland = true

        scope.launch(Dispatchers.IO) {
            try {
                var currentBatch = batchId()
                var attempts = 0
                while (currentBatch.isBlank() && attempts < 20) {
                    kotlinx.coroutines.delay(200)
                    currentBatch = batchId()
                    attempts++
                }
                if (currentBatch.isBlank()) {
                    isCheckingUnreadIsland = false
                    return@launch
                }

                val counts = ClassMateAuthApi.rpc("unread_activity", JSONObject().put("target_batch", currentBatch))
                val unreadCount = counts.optInt("notices")
                if (unreadCount <= 0) {
                    hasShownUnreadIslandThisSession = true
                    isCheckingUnreadIsland = false
                    return@launch
                }

                val raw = ClassMateAuthApi.rows(
                    "notices",
                    "select=id,title,body,published_at,semester_course_id,author_id,resource_id,class_change_id,poll_id" +
                        "&batch_id=eq.$currentBatch${teacherNoticeFilter()}&order=published_at.desc,id.desc&limit=15"
                )
                val list = rows(raw)
                if (list.isEmpty()) {
                    hasShownUnreadIslandThisSession = true
                    isCheckingUnreadIsland = false
                    return@launch
                }

                val details = ClassMateAuthApi.rpc(
                    "notice_feed_details",
                    JSONObject().put("target_ids", JSONArray(list.map { it.getString("id") }))
                )
                val reads = rows(details.optJSONArray("reads") ?: JSONArray())
                val authors = rows(details.optJSONArray("authors") ?: JSONArray())
                val authorsMap = authors.associateBy { it.optString("notice_id").ifBlank { it.optString("id") } }

                val readIds = reads.filter { it.optBoolean("read_by_me") }.map { it.optString("notice_id") }.toSet()
                val unreadList = list.filter { !readIds.contains(it.optString("id")) }
                if (unreadList.isEmpty()) {
                    hasShownUnreadIslandThisSession = true
                    isCheckingUnreadIsland = false
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    if (calendarMode || hasShownUnreadIslandThisSession) {
                        isCheckingUnreadIsland = false
                        return@withContext
                    }
                    showDynamicIsland(root, unreadList, authorsMap)
                }
            } catch (e: Exception) {
                isCheckingUnreadIsland = false
                android.util.Log.e("ClassMateTimetable", "Error checking unread notices island", e)
            }
        }
    }

    private fun showDynamicIsland(
        root: View,
        unreadList: List<JSONObject>,
        authorsMap: Map<String, JSONObject>
    ) {
        val container = root.findViewById<ViewGroup>(R.id.layoutDynamicIslandContainer) ?: return
        if (container.visibility == View.VISIBLE || hasShownUnreadIslandThisSession) return
        hasShownUnreadIslandThisSession = true
        isCheckingUnreadIsland = false
        val card = root.findViewById<View>(R.id.cardDynamicIsland) ?: return
        val tvBadge = root.findViewById<TextView>(R.id.tvDynamicIslandCountBadge)
        val tvTitle = root.findViewById<TextView>(R.id.tvDynamicIslandTitle)
        val tvSubtitle = root.findViewById<TextView>(R.id.tvDynamicIslandSubtitle)
        val btnDismiss = root.findViewById<View>(R.id.btnDynamicIslandDismiss)
        val btnExpand = root.findViewById<View>(R.id.btnDynamicIslandExpand)

        val count = unreadList.size
        tvBadge?.text = if (count > 99) "99+" else count.toString()
        tvTitle?.text = "$count Missed Notice${if (count > 1) "s" else ""}"

        val latestTitle = unreadList.firstOrNull()?.optString("title")?.takeIf { it.isNotBlank() }
            ?: "Tap or swipe up to view"
        tvSubtitle?.text = latestTitle

        btnDismiss?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.lightPop(it)
            dismissDynamicIsland(root)
        }
        btnExpand?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            showMissedNoticesPeekSheet(root, unreadList, authorsMap)
        }

        var startX = 0f
        var startY = 0f
        var isDragging = false

        card.setOnTouchListener { v, event ->
            // Let dismiss and expand child buttons handle their own touches
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val loc = IntArray(2)
                btnDismiss?.let { b ->
                    b.getLocationOnScreen(loc)
                    if (event.rawX >= loc[0] && event.rawX <= loc[0] + b.width &&
                        event.rawY >= loc[1] && event.rawY <= loc[1] + b.height) {
                        return@setOnTouchListener false
                    }
                }
                btnExpand?.let { b ->
                    b.getLocationOnScreen(loc)
                    if (event.rawX >= loc[0] && event.rawX <= loc[0] + b.width &&
                        event.rawY >= loc[1] && event.rawY <= loc[1] + b.height) {
                        return@setOnTouchListener false
                    }
                }
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    isDragging = false
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(100L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    if (Math.abs(dx) > 14 || Math.abs(dy) > 14) {
                        isDragging = true
                        v.translationX = dx * 0.35f
                        v.translationY = dy * 0.35f
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY

                    if (isDragging) {
                        if (dy < -35) {
                            // Slide up gesture: animate upward and smoothly expand the details sheet
                            com.shuaib.classmate.utils.HapticHelper.mediumThud(v)
                            v.animate()
                                .translationY(-120f)
                                .alpha(0f)
                                .scaleX(0.92f)
                                .scaleY(0.92f)
                                .setDuration(200L)
                                .withEndAction {
                                    container.visibility = View.GONE
                                    v.translationX = 0f
                                    v.translationY = 0f
                                    v.alpha = 1f
                                    v.scaleX = 1f
                                    v.scaleY = 1f
                                }
                                .start()
                            showMissedNoticesPeekSheet(root, unreadList, authorsMap)
                        } else if (dy > 45 || Math.abs(dx) > 65) {
                            // Slide down or swipe away: collapse back to bottom bar
                            com.shuaib.classmate.utils.HapticHelper.lightPop(v)
                            dismissDynamicIsland(root)
                        } else {
                            // Rebound back
                            v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(180L).start()
                        }
                    } else {
                        // Clean tap anywhere on the dynamic island: pulse and open details
                        com.shuaib.classmate.utils.HapticHelper.lightPop(v)
                        v.animate()
                            .scaleX(0.94f)
                            .scaleY(0.94f)
                            .setDuration(80L)
                            .withEndAction {
                                v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                                showMissedNoticesPeekSheet(root, unreadList, authorsMap)
                            }
                            .start()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    btnDismiss?.isPressed = false
                    v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(160L).start()
                    true
                }
                else -> false
            }
        }

        container.visibility = View.VISIBLE
        card.apply {
            translationX = -100f
            translationY = 120f
            scaleX = 0.25f
            scaleY = 0.25f
            alpha = 0f
            animate()
                .translationX(0f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(420L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.3f))
                .start()
        }
        com.shuaib.classmate.utils.HapticHelper.lightPop(card)
        hasShownUnreadIslandThisSession = true
    }

    private fun dismissDynamicIsland(root: View) {
        val container = root.findViewById<ViewGroup>(R.id.layoutDynamicIslandContainer) ?: return
        val card = root.findViewById<View>(R.id.cardDynamicIsland) ?: return
        card.animate()
            .translationX(-100f)
            .translationY(120f)
            .scaleX(0.2f)
            .scaleY(0.2f)
            .alpha(0f)
            .setDuration(260L)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                container.visibility = View.GONE
            }
            .start()
    }

    private fun showMissedNoticesPeekSheet(
        root: View,
        unreadList: List<JSONObject>,
        authorsMap: Map<String, JSONObject>
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val bottomSheet = com.google.android.material.bottomsheet.BottomSheetDialog(activity, R.style.Theme_ClassMate_BottomSheetDialog)
        val sheetView = LayoutInflater.from(activity).inflate(R.layout.sheet_missed_notices, null, false)
        bottomSheet.setContentView(sheetView)

        val tvCount = sheetView.findViewById<TextView>(R.id.tvSheetCountBadge)
        tvCount?.text = "${unreadList.size} new"

        val btnClose = sheetView.findViewById<View>(R.id.btnSheetClose)
        btnClose?.setOnClickListener {
            bottomSheet.dismiss()
        }

        val rv = sheetView.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvMissedNotices)
        rv?.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(activity)
        rv?.adapter = MissedNoticesAdapter(unreadList, authorsMap) { clickedNotice ->
            bottomSheet.dismiss()
            dismissDynamicIsland(root)
            showNoticeContent(clickedNotice)
        }

        val btnGoToFeed = sheetView.findViewById<View>(R.id.btnSheetGoToFeed)
        btnGoToFeed?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.mediumThud(it)
            bottomSheet.dismiss()
            dismissDynamicIsland(root)
            (activity as? ClassMateAuthActivity)?.selectHomeTab(R.id.nav_notices)
        }

        val btnMarkAllRead = sheetView.findViewById<View>(R.id.btnSheetMarkAllRead)
        btnMarkAllRead?.setOnClickListener {
            com.shuaib.classmate.utils.HapticHelper.lightPop(it)
            val ids = unreadList.map { it.optString("id") }.filter { it.isNotBlank() }
            if (ids.isNotEmpty()) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        ClassMateAuthApi.rpcText("mark_notices_read", JSONObject().put("target_ids", JSONArray(ids)))
                    }
                }
                noticeReadSent.addAll(ids)
                (activity as? ClassMateAuthActivity)?.setComposeBadge(com.shuaib.classmate.ui.ClassMateTab.NOTICES, null)
            }
            bottomSheet.dismiss()
            dismissDynamicIsland(root)
        }

        bottomSheet.setOnShowListener {
            val d = it as? com.google.android.material.bottomsheet.BottomSheetDialog
            val internalSheet = d?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            internalSheet?.let { sheet ->
                com.google.android.material.bottomsheet.BottomSheetBehavior.from(sheet).apply {
                    state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }

        bottomSheet.show()
    }

    private inner class MissedNoticesAdapter(
        private val notices: List<JSONObject>,
        private val authors: Map<String, JSONObject>,
        private val onNoticeClicked: (JSONObject) -> Unit
    ) : androidx.recyclerview.widget.RecyclerView.Adapter<MissedNoticesAdapter.ViewHolder>() {

        inner class ViewHolder(view: View) : androidx.recyclerview.widget.RecyclerView.ViewHolder(view) {
            val tvCategory: TextView = view.findViewById(R.id.tvPeekNoticeCategory)
            val tvTime: TextView = view.findViewById(R.id.tvPeekNoticeTime)
            val tvTitle: TextView = view.findViewById(R.id.tvPeekNoticeTitle)
            val tvBody: TextView = view.findViewById(R.id.tvPeekNoticeBody)
            val tvAuthor: TextView = view.findViewById(R.id.tvPeekNoticeAuthor)
            val tvAttachmentBadge: TextView = view.findViewById(R.id.tvPeekNoticeAttachmentBadge)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_missed_notice_peek, parent, false)
            return ViewHolder(v)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = notices[position]
            val noticeId = item.optString("id")
            val category = item.optString("category").ifBlank { "NOTICE" }.uppercase()
            holder.tvCategory.text = category
            holder.tvTime.text = noticeDate(item.optString("published_at"))
            holder.tvTitle.text = item.optString("title").ifBlank { "Notice" }

            val body = item.optString("body").trim()
            if (body.isNotBlank()) {
                holder.tvBody.visibility = View.VISIBLE
                holder.tvBody.text = body
            } else {
                holder.tvBody.visibility = View.GONE
            }

            val author = authors[noticeId]?.optString("full_name")?.takeIf { it.isNotBlank() }
                ?: authors[item.optString("author_id")]?.optString("full_name")?.takeIf { it.isNotBlank() }
            holder.tvAuthor.text = if (author != null) "By $author" else "Class Notice"

            val hasResource = item.optString("resource_id").isNotBlank() && item.optString("resource_id") != "null"
            holder.tvAttachmentBadge.visibility = if (hasResource) View.VISIBLE else View.GONE

            holder.itemView.setOnClickListener {
                onNoticeClicked(item)
            }
        }

        override fun getItemCount(): Int = notices.size
    }







    private fun stopAttendanceSessionsPoller() {



        attendancePollerJob?.cancel()



        attendancePollerJob = null



    }







    private suspend fun checkActiveAttendanceSessions(root: View, batch: String) {



        runCatching {



            val rpcRes = ClassMateAuthApi.rpcText("active_attendance_sessions", JSONObject().put("target_batch", batch))



            val arr = JSONArray(rpcRes)



            val latestMap = mutableMapOf<String, JSONObject>()



            for (i in 0 until arr.length()) {



                val o = arr.getJSONObject(i)



                val slotId = o.optString("routine_slot_id")



                if (slotId.isNotBlank()) {



                    latestMap[slotId] = JSONObject().apply {



                        put("id", o.optString("session_id"))



                        put("routine_slot_id", slotId)



                        put("semester_course_id", o.optString("semester_course_id"))



                        put("status", o.optString("status"))



                        put("present_count", o.optInt("present_count", 0))



                    }



                }



            }



            val hasChanged = latestMap.keys != liveOpenSessionsMap.keys ||



                latestMap.values.any { cur ->



                    val prev = liveOpenSessionsMap[cur.optString("routine_slot_id")]



                    prev?.optString("id") != cur.optString("id") || prev?.optString("status") != cur.optString("status")



                }



            if (hasChanged) {



                withContext(Dispatchers.Main) {



                    if (latestMap != liveOpenSessionsMap) {
                        liveOpenSessionsMap.clear()
                        liveOpenSessionsMap.putAll(latestMap)
                        if (active(root) && !busMode && !calendarMode && !attendanceMode) {
                            root.findViewById<RecyclerView>(R.id.rvPeriods)?.adapter?.notifyDataSetChanged()
                        }
                    }



                }



            }



        }



    }







    private fun startAttendanceSessionsPoller(root: View, batch: String) {



        if (attendancePollerJob?.isActive == true) return



        attendancePollerJob = scope.launch {



            // Immediate check upon starting poller



            checkActiveAttendanceSessions(root, batch)



            while (active(root) && batch == batchId() && !busMode && !calendarMode && !attendanceMode) {



                kotlinx.coroutines.delay(6000L)



                checkActiveAttendanceSessions(root, batch)



            }



        }



    }







    private fun canEditBus(): Boolean {
        val account = profile()



        return account.optString("role") == "admin" || (account.optBoolean("is_cr") &&



            account.optString("verification_status") == "active" &&



            (account.isNull("cr_valid_until") || runCatching {



                Instant.parse(account.optString("cr_valid_until")).isAfter(Instant.now())



            }.getOrDefault(false)))



    }








    private fun parse12hToLocalTime(timeStr: String): LocalTime? {
        val m = Regex("""^(\\d{1,2}):(\\d{2})\\s*(AM|PM)$""", RegexOption.IGNORE_CASE).matchEntire(timeStr.trim()) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        val isPm = m.groupValues[3].equals("PM", ignoreCase = true)
        if (isPm && h < 12) h += 12
        if (!isPm && h == 12) h = 0
        return runCatching { LocalTime.of(h, min) }.getOrNull()
    }

    private fun format12hTo24hSql(tStr: String): String {
        val m = Regex("""^(\\d{1,2}):(\\d{2})\\s*(AM|PM)$""", RegexOption.IGNORE_CASE).matchEntire(tStr.trim()) ?: return "08:00:00"
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        val isPm = m.groupValues[3].equals("PM", ignoreCase = true)
        if (isPm && h < 12) h += 12
        if (!isPm && h == 12) h = 0
        return String.format(java.util.Locale.US, "%02d:%02d:00", h, min)
    }

    private fun parseMbstuScheduleKind(rawJson: String?): String {
        val msg = runCatching {
            if (rawJson != null) JSONObject(rawJson).optString("message") else ""
        }.getOrDefault("")
        return if (
            msg.contains("off", ignoreCase = true) ||
            msg.contains("closed", ignoreCase = true) ||
            msg.contains("holiday", ignoreCase = true)
        ) "closed" else "office_open"
    }

    private fun fetchMbstuLiveBusScheduleEntries(
        context: Context,
        requestedBusKind: String = "office_open",
        effectiveDate: LocalDate = LocalDate.now()
    ): JSONArray {
        val liveCacheFile = java.io.File(context.cacheDir, "mbstu_live_bus_schedules.json")
        var liveRawJson: String? = null
        val isToday = effectiveDate == LocalDate.now()

        if (ClassMateAcademicCache.online(context)) {
            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                val jsonMediaType = "application/json; charset=utf-8".toMediaType()
                val request = Request.Builder()
                    .url("https://transport.mbstu.ac.bd/api/bus-schedule/")
                    .post("{\"status\":\"success\"}".toRequestBody(jsonMediaType))
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        if (!body.isNullOrBlank()) {
                            liveRawJson = body
                            liveCacheFile.writeText(body)
                            val detectedKind = parseMbstuScheduleKind(body)
                            java.io.File(context.cacheDir, "mbstu_live_bus_schedules_${detectedKind}.json").writeText(body)
                        }
                    }
                }
            }
        }

        if (liveRawJson == null && liveCacheFile.exists()) {
            runCatching { liveRawJson = liveCacheFile.readText() }
        }

        val liveKind = parseMbstuScheduleKind(liveRawJson)
        val typedCacheFile = java.io.File(context.cacheDir, "mbstu_live_bus_schedules_${requestedBusKind}.json")
        // Always honor requestedBusKind (Thursday/Friday off-days & academic calendar vacations/holidays).
        // Only use live API JSON when its schedule kind matches the resolved day kind;
        // otherwise use the matching typed cache or the accurate MBSTU off-day/work-day seed fleet.
        val selectedRawJson: String? = when {
            liveRawJson != null && liveKind == requestedBusKind -> liveRawJson
            typedCacheFile.exists() -> runCatching { typedCacheFile.readText() }.getOrNull()
            else -> null
        }
        val effectiveKind = requestedBusKind

        val knownBusEn = mapOf(
            "SB0001" to "Gitanjali",
            "SB0002" to "Agnibina",
            "SB0003" to "Sonartori",
            "SB0005" to "Shangshaptak",
            "SB0007" to "Dhaleshwari",
            "SB0009" to "Banolata",
            "SB0010" to "Raktakarabi",
            "SB5442" to "Sanchayita",
            "SB5448" to "Rakhali",
            "SB5488" to "Rakhali"
        )

        val result = JSONArray()
        val dataArray = runCatching {
            if (selectedRawJson != null) JSONObject(selectedRawJson).optJSONArray("data") else null
        }.getOrNull()

        if (dataArray != null && dataArray.length() > 0) {
            for (i in 0 until dataArray.length()) {
                val b = dataArray.getJSONObject(i)
                val busNo = b.optString("busNo").trim()
                if (busNo.isBlank()) continue
                val busNameBn = b.optString("busName").trim().ifBlank { busNo }
                val campusToDistrict = b.optJSONArray("campusToDistrict") ?: JSONArray()
                val districtToCampus = b.optJSONArray("districtToCampus") ?: JSONArray()
                val pilotContact = b.optString("pilotContact").trim()

                val firstCampus = if (campusToDistrict.length() > 0) campusToDistrict.optString(0) else "08:00 AM"
                val firstCity = if (districtToCampus.length() > 0) districtToCampus.optString(0) else "08:30 AM"

                val busObj = JSONObject().apply {
                    put("id", busNo)
                    put("bus_no", busNo)
                    put("bus_name_bn", busNameBn)
                    put("bus_name_en", knownBusEn[busNo] ?: busNo)
                    put("route_name", "মাভাবিপ্রবি ক্যাম্পাস ⇄ নিরালা (শহর কেন্দ্র)")
                    put("origin", "Campus")
                    put("destination", "Nirala (City)")
                    put("pilot_contact", pilotContact)
                    put("campus_departures", campusToDistrict)
                    put("city_departures", districtToCampus)
                    put("departure_time", format12hTo24hSql(firstCampus))
                    put("city_departure_time", format12hTo24hSql(firstCity))
                    put("schedule_kind", effectiveKind)
                    put("active", true)
                    put("is_mbstu", true)
                }
                result.put(busObj)
            }
        } else {
            val seedFleet = if (effectiveKind == "closed") {
                listOf(
                    Triple("SB0001", "গীতাঞ্জলি", listOf("Ofiicially Today has  no trips") to listOf("Ofiicially Today has  no trips")),
                    Triple("SB0002", "অগ্নিবীণা", listOf("9:00 AM", "12:00 PM", "4:30 PM", "6:00 PM") to listOf("9:30 AM", "12:30 PM", "5:30 PM", "7:00 PM")),
                    Triple("SB0003", "সোনারতরী", listOf("4:30 PM") to listOf("5:00 PM")),
                    Triple("SB0005", "সংশপ্তক", listOf("Ofiicially Today has  no trips") to listOf("Ofiicially Today has  no trips")),
                    Triple("SB0009", "বনলতা", listOf("2:30 PM", "8:20 PM") to listOf("3:00 PM", "9:00 PM")),
                    Triple("SB0010", "রক্তকরবী", listOf("9:00 AM", "12:00 PM", "4:30 PM", "6:00 PM") to listOf("9:30 AM", "12:30 PM", "5:30 PM", "7:00 PM")),
                    Triple("SB5442", "সঞ্চয়িতা", listOf("Ofiicially Today has  no trips") to listOf("Ofiicially Today has  no trips")),
                    Triple("SB5448", "রাখালী", listOf("Ofiicially Today has  no trips") to listOf("Ofiicially Today has  no trips"))
                )
            } else {
                listOf(
                    Triple("SB0001", "গীতাঞ্জলি", listOf("8:00 AM", "9:00 AM", "1:10 PM", "2:30 PM") to listOf("8:30 AM", "9:30 AM", "1:40 PM", "3:00 PM")),
                    Triple("SB0002", "অগ্নিবীণা", listOf("8:00 AM", "9:00 AM", "10:00 AM", "1:10 PM", "2:30 PM") to listOf("8:30 AM", "9:30 AM", "10:30 AM", "1:40 PM", "3:00 PM")),
                    Triple("SB0003", "সোনারতরী", listOf("4:10 PM", "5:15 PM", "6:20 PM", "8:10 PM") to listOf("4:40 PM", "5:45 PM", "7:00 PM", "8:50 PM")),
                    Triple("SB0005", "সংশপ্তক", listOf("8:00 AM", "9:00 AM", "1:10 PM", "2:30 PM") to listOf("8:30 AM", "9:30 AM", "1:40 PM", "3:00 PM")),
                    Triple("SB0009", "বনলতা", listOf("4:10 PM", "5:15 PM", "6:20 PM", "8:10 PM") to listOf("4:40 PM", "5:45 PM", "7:00 PM", "8:50 PM")),
                    Triple("SB0010", "রক্তকরবী", listOf("10:00 AM", "4:10 PM") to listOf("10:30 AM", "4:40 PM")),
                    Triple("SB5442", "সঞ্চয়িতা", listOf("4:10 PM", "5:15 PM", "6:20 PM", "8:10 PM") to listOf("4:40 PM", "5:45 PM", "7:00 PM", "8:50 PM")),
                    Triple("SB5448", "রাখালী", listOf("2:30 PM", "4:10 PM", "5:15 PM", "6:20 PM") to listOf("3:00 PM", "4:40 PM", "5:45 PM", "7:00 PM"))
                )
            }
            val seedPilots = mapOf(
                "SB0002" to "01721162819",
                "SB0003" to "01716658738",
                "SB0005" to "01799148449",
                "SB0009" to "01719221530",
                "SB0010" to "01688686781",
                "SB5442" to "01710802028",
                "SB5448" to "01710802028"
            )
            for ((no, bn, trips) in seedFleet) {
                val campusJson = JSONArray(trips.first)
                val cityJson = JSONArray(trips.second)
                result.put(JSONObject().apply {
                    put("id", no)
                    put("bus_no", no)
                    put("bus_name_bn", bn)
                    put("bus_name_en", knownBusEn[no] ?: no)
                    put("route_name", "মাভাবিপ্রবি ক্যাম্পাস ⇄ নিরালা (শহর কেন্দ্র)")
                    put("origin", "Campus")
                    put("destination", "Nirala (City)")
                    put("pilot_contact", seedPilots[no] ?: "")
                    put("campus_departures", campusJson)
                    put("city_departures", cityJson)
                    put("departure_time", format12hTo24hSql(trips.first.first()))
                    put("city_departure_time", format12hTo24hSql(trips.second.first()))
                    put("schedule_kind", effectiveKind)
                    put("active", true)
                    put("is_mbstu", true)
                })
            }
        }
        return result
    }

    private fun updateBusSummary(root: View, entries: List<JSONObject>, date: LocalDate, kind: String) {



        val today = LocalDate.now(); val now = LocalTime.now().withSecond(0).withNano(0)



        fun times(key: String): List<LocalTime> {
            val list = mutableListOf<LocalTime>()
            entries.forEach { item ->
                val arr = item.optJSONArray(if (key == "departure_time") "campus_departures" else "city_departures")
                if (arr != null && arr.length() > 0) {
                    for (i in 0 until arr.length()) {
                        parse12hToLocalTime(arr.optString(i))?.let { list.add(it) }
                    }
                } else {
                    runCatching { LocalTime.parse(item.optString(key).take(8)) }.getOrNull()?.let { list.add(it) }
                }
            }
            return list.distinct().sorted()
        }



        val campusTimes=times("departure_time"); val cityTimes=times("city_departure_time")



        val campusNext=ClassMateBusPresentation.next(campusTimes,date,today,now)



        val cityNext=ClassMateBusPresentation.next(cityTimes,date,today,now)



        val past=date.isBefore(today)



        val finished=date==today && campusNext==null && cityNext==null && (campusTimes.isNotEmpty() || cityTimes.isNotEmpty())



        val empty=campusTimes.isEmpty() && cityTimes.isEmpty()



        val compact=past || finished || empty



        root.v<View>(R.id.busSummaryTimes).visibility=if(compact) View.GONE else View.VISIBLE



        root.v<View>(R.id.tvBusSummaryStatus).visibility=if(compact) View.VISIBLE else View.GONE



        text(root,R.id.tvBusSummaryStatus,when { past -> "View the selected day’s timetable below."; finished -> "All departures for today are complete."; else -> "No departure times are listed for this day." })



        root.v<View>(R.id.busSummary).setOnClickListener {
            com.shuaib.classmate.ui.ClassMateHaptics.selection(it)
            openTransitForBus("")
        }
        text(root, R.id.tvBusSummaryTitle, when { past -> "Past schedule"; finished -> "Service has ended"; empty -> "No departures listed"; date==today -> "Next departures"; else -> "First departures · ${date.format(DateTimeFormatter.ofPattern("d MMM"))}" })



        fun departure(time: LocalTime?, available: Boolean, timeId: Int, hintId: Int) {



            text(root,timeId,time?.let { hour(it.toString()) } ?: if(available) "No more buses" else "Not listed")



            root.v<TextView>(timeId).textSize=if(time==null) 16f else 24f



            val hint=when {



                time==null -> if(available) "For this day" else "No scheduled time"



                date!=today -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM"))



                else -> {



                    val minutes=java.time.temporal.ChronoUnit.MINUTES.between(now,time)



                    if(minutes==0L) "Departs now" else if(minutes<60) "In $minutes min" else "In ${minutes/60}h ${minutes%60}m"



                }



            }



            text(root,hintId,hint)



        }



        departure(campusNext,campusTimes.isNotEmpty(),R.id.tvNextCampus,R.id.tvNextCampusHint)



        departure(cityNext,cityTimes.isNotEmpty(),R.id.tvNextCity,R.id.tvNextCityHint)



        text(root, R.id.tvBusService, if (kind == "closed") "HOLIDAY SERVICE" else "REGULAR SERVICE")



    }







    private fun loadTimetable(root: View, force: Boolean = false): Unit = launch(root) {



        val refresh = root.v<SwipeRefreshLayout>(R.id.swipeRefresh)



        if (LocalDate.now() != lastTimetableSetupDate) {



            lastTimetableSetupDate = LocalDate.now()



            selectedDay = LocalDate.now().dayOfWeek.value % 7



            setupTimetable(root)



            return@launch



        }



        val shimmer = root.v<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerView)



        val day = selectedDay



        val effectiveDate = selectedScheduleDate()



        val selectedBatch = batchId()



        val requestedBusMode = busMode



        val request = ++timetableRequest



        if (calendarData.snapshot(effectiveDate.year) == null) {



            // Do not flash recurring classes before a cold calendar sync resolves the date.



            shimmer.visibility = View.VISIBLE; shimmer.startShimmer()



            root.v<View>(R.id.rvPeriods).visibility = View.GONE



            root.v<View>(R.id.emptyState).visibility = View.GONE



        }



        if (calendarData.snapshot(effectiveDate.year) == null || force) {



            runCatching { calendarData.refresh(effectiveDate.year, force) }



        } else {



            val oldCalendar = calendarData.events(effectiveDate.year).joinToString { it.toString() }



            scope.launch {



                runCatching { calendarData.refresh(effectiveDate.year) }



                if (active(root) && !calendarMode && day == selectedDay && requestedBusMode == busMode &&



                    oldCalendar != calendarData.events(effectiveDate.year).joinToString { it.toString() }) loadTimetable(root)



            }



        }



        if (request != timetableRequest || calendarMode || day != selectedDay) return@launch



        if (!active(root) || requestedBusMode != busMode || selectedBatch != batchId()) return@launch



        updateDayPills(root)



        val otherYears = (0..6).map { LocalDate.now().plusDays(it.toLong()).year }.toSet() - effectiveDate.year



        if (otherYears.isNotEmpty()) scope.launch {



            otherYears.forEach { year -> runCatching { calendarData.refresh(year) } }



            if (active(root) && !calendarMode) updateDayPills(root)



        }



        val closure = calendarData.classClosure(effectiveDate)



        root.v<View>(R.id.calendarExceptionBanner).visibility = View.GONE



        if (!requestedBusMode && closure != null) {



            shimmer.stopShimmer(); shimmer.visibility = View.GONE; refresh.isRefreshing = false



            root.v<View>(R.id.scheduleHeader).visibility = View.VISIBLE



            text(root, R.id.tvScheduleLabel, "${days[day].uppercase()}'S SCHEDULE")



            text(root, R.id.tvPeriodCount, "Holiday")



            root.v<View>(R.id.rvPeriods).visibility = View.GONE



            root.v<View>(R.id.emptyState).visibility = View.VISIBLE



            text(root, R.id.tvNoClassesTitle, closure)



            text(root, R.id.tvNoClassesSubtitle, "${effectiveDate.format(DateTimeFormatter.ofPattern("d MMM yyyy"))} · No classes scheduled on this holiday")



            bindHolidayLottie(root, closure, effectiveDate)



            return@launch



        }



        text(root, R.id.tvNoClassesTitle, if(!requestedBusMode && profile().optString("role")=="teacher") {



            if(effectiveDate==LocalDate.now()) "You have no classes to take today" else "You have no classes to take on this day"



        } else "No classes scheduled")



        text(root, R.id.tvNoClassesSubtitle, "Enjoy your free day")



        val requestedBusKind = busDayKind()



        val cacheKind = if (requestedBusMode) {
            "bus_$requestedBusKind"
        } else "routine"



        val accountId = profile().optString("id")



        var snapshot = ClassMateAcademicCache.read(activity, accountId, selectedBatch, cacheKind)



        val hadSnapshot = snapshot != null



        var completed = false



        if (snapshot == null) {



            shimmer.visibility = View.VISIBLE; shimmer.startShimmer()



            root.v<View>(R.id.rvPeriods).visibility = View.GONE



            root.v<View>(R.id.emptyState).visibility = View.GONE



        }



        try {



            if (snapshot == null && !ClassMateAcademicCache.online(activity)) error("No saved schedule yet. Connect once to sync this batch.")



            val isPureMbstu = if (requestedBusMode) {
                snapshot?.optJSONArray("entries")?.let { arr ->
                    arr.length() > 0 && (0 until arr.length()).all { arr.optJSONObject(it)?.optBoolean("is_mbstu") == true }
                } ?: false
            } else true

            if (snapshot == null || (!isPureMbstu && ClassMateAcademicCache.online(activity)) || (force && ClassMateAcademicCache.online(activity))) {



                if (requestedBusMode) {



                    val mbstuBuses = fetchMbstuLiveBusScheduleEntries(activity, requestedBusKind, effectiveDate)
                    snapshot = JSONObject().put("entries", mbstuBuses).put("saved_at", System.currentTimeMillis())



                } else {



                    val semester = ClassMateAuthApi.rows("semesters", "select=id&batch_id=eq.$selectedBatch&status=eq.active&limit=1").optJSONObject(0)?.optString("id")



                    val selectedCatalog=rows(JSONArray(ClassMateAuthApi.rpcText("batch_timetable_catalog", JSONObject().put("target_batch", selectedBatch))))



                    val visibleIds=selectedCatalog.map {it.optString("offering_id")}.toSet()



                    if (!semester.isNullOrBlank()) {
                        ClassMateAcademicCache.syncActiveSemester(activity, selectedBatch, semester)
                    }
                    val offerings = (if (semester == null) emptyList() else rows(ClassMateAuthApi.rows("semester_courses", "select=id,course_id&semester_id=eq.$semester"))).filter {profile().optString("role")!="teacher" || it.optString("id") in visibleIds}



                    val ids = offerings.map { it.getString("id") }



                    val bundle = coroutineScope {



                        val courses = async { selectedCatalog.associateBy { it.getString("id") } }



                        val routines = async { if (ids.isEmpty()) JSONArray() else ClassMateAuthApi.rows("routine_slots", "select=id,semester_course_id,day_of_week,start_time,end_time,room,type&semester_course_id=in.(${ids.joinToString(",")})&order=start_time") }



                        val teachers = async { if (ids.isEmpty()) JSONArray() else JSONArray(ClassMateAuthApi.rpcText("timetable_details", JSONObject().put("target_batch", selectedBatch).put("target_date", LocalDate.now().toString()).put("target_course_ids", JSONArray(ids)))) }



                        val changes = async { JSONArray(ClassMateAuthApi.rpcText("timetable_cancellations",JSONObject().put("target_batch",selectedBatch).put("target_start",LocalDate.now().toString()).put("target_end",LocalDate.now().plusDays(7).toString()))) }



                        val assigned = async { when {



                            profile().optString("role") == "admin" || profile().optBoolean("is_cr") -> ids



                            profile().optString("role") == "teacher" -> rows(ClassMateAuthApi.rows("teacher_course_assignments", "select=semester_course_id&teacher_id=eq.$accountId&active=eq.true")).map { it.getString("semester_course_id") }



                            else -> emptyList()



                        } }



                        val openAttendance = async {



                            runCatching {



                                val rpcRes = ClassMateAuthApi.rpcText("active_attendance_sessions", JSONObject().put("target_batch", selectedBatch))



                                val arr = JSONArray(rpcRes)



                                val res = JSONArray()



                                for (i in 0 until arr.length()) {



                                    val o = arr.getJSONObject(i)



                                    res.put(JSONObject().apply {



                                        put("id", o.optString("session_id"))



                                        put("routine_slot_id", o.optString("routine_slot_id"))



                                        put("semester_course_id", o.optString("semester_course_id"))



                                        put("status", o.optString("status"))



                                        put("present_count", o.optInt("present_count", 0))



                                    })



                                }



                                res



                            }.getOrElse {



                                runCatching { ClassMateAuthApi.rows("attendance_sessions", "status=eq.open") }.getOrDefault(JSONArray())



                            }



                        }



                        val names = JSONObject(); val codes = JSONObject(); val catalog = courses.await()



                        offerings.forEach {



                            val cid = it.getString("course_id")



                            val cat = catalog[cid]



                            names.put(it.getString("id"), cat?.optString("course_title") ?: "Course")



                            codes.put(it.getString("id"), cat?.optString("course_code") ?: "")



                        }



                        JSONObject().put("entries", routines.await()).put("names", names).put("codes", codes).put("details", teachers.await()).put("changes", changes.await()).put("editable", JSONArray(assigned.await())).put("attendance", openAttendance.await()).put("saved_at", System.currentTimeMillis())



                    }



                    snapshot = bundle



                }



                snapshot?.let { ClassMateAcademicCache.save(activity, accountId, selectedBatch, cacheKind, it) }



            }



            val data = snapshot ?: return@launch



            val allEntries = rows(data.optJSONArray("entries") ?: JSONArray()).let { list -> if (requestedBusMode) list.filter { it.optBoolean("is_mbstu") } else list }



            val entries = allEntries.filter { item -> if (requestedBusMode) {
                if (item.optBoolean("is_mbstu")) {
                    item.optString("schedule_kind") == requestedBusKind
                } else {
                    val kind = item.optString("schedule_kind")
                    if (kind in setOf("office_open", "closed")) kind == requestedBusKind else {
                        val weekdays = item.optJSONArray("weekdays")
                        weekdays == null || (0 until weekdays.length()).any { weekdays.optInt(it) == day }
                    }
                }
            } else item.optInt("day_of_week") == day }



            val nameJson = data.optJSONObject("names") ?: JSONObject()



            val names = nameJson.keys().asSequence().associateWith { nameJson.optString(it) }



            val codeJson = data.optJSONObject("codes") ?: JSONObject()



            val codes = codeJson.keys().asSequence().associateWith { codeJson.optString(it) }



            val cancellations = rows(data.optJSONArray("changes") ?: JSONArray()).filter { it.optString("effective_date") == effectiveDate.toString() }.map { it.optString("semester_course_id") }.toSet()



            val details = rows(data.optJSONArray("details") ?: JSONArray()).associate { detail ->



                detail.getString("semester_course_id") to JSONObject(detail.toString()).put("cancelled", detail.getString("semester_course_id") in cancellations)



            }



            val editableCourses = data.optJSONArray("editable")?.let { array -> (0 until array.length()).map { array.optString(it) }.toSet() } ?: emptySet()



            val openSessionsMap = rows(data.optJSONArray("attendance") ?: JSONArray()).associateBy { it.optString("routine_slot_id") }



            liveOpenSessionsMap.clear()



            liveOpenSessionsMap.putAll(openSessionsMap)



            if (!active(root) || request != timetableRequest || day != selectedDay ||



                calendarMode || requestedBusMode != busMode || (requestedBusMode && requestedBusKind!=busDayKind()) || selectedBatch != batchId()) return@launch



            root.v<View>(R.id.scheduleHeader).visibility = View.VISIBLE



            text(root, R.id.tvScheduleLabel, if(requestedBusMode) "${days[day]} · all schedules" else "${days[day].uppercase()}'S SCHEDULE")



            text(root, R.id.tvPeriodCount, "${entries.size} ${if (requestedBusMode) { if (entries.size == 1) "bus" else "buses" } else if (entries.size == 1) "class" else "classes"}")



            root.v<TextView>(R.id.tvScheduleLabel).letterSpacing = if (requestedBusMode) 0f else 0.12f



            fun parseBusTime(raw: String): LocalTime? {
                val cleaned = raw.trim().uppercase(java.util.Locale.US)
                if (cleaned.isBlank()) return null
                val patterns = listOf("h:mm a", "hh:mm a", "H:mm", "HH:mm", "HH:mm:ss")
                for (p in patterns) {
                    val parsed = runCatching { LocalTime.parse(cleaned, DateTimeFormatter.ofPattern(p, java.util.Locale.US)) }.getOrNull()
                    if (parsed != null) return parsed
                }
                return null
            }

            fun extractDepartures(item: JSONObject, arrayKey: String, singleKey: String): List<String> {
                val arr = item.optJSONArray(arrayKey)
                if (arr != null && arr.length() > 0) {
                    return (0 until arr.length()).mapNotNull { idx -> arr.optString(idx).trim().takeIf { it.isNotBlank() } }
                }
                val single = item.optString(singleKey).trim()
                return if (single.isNotBlank() && !single.equals("null", true)) listOf(hour(single)) else emptyList()
            }

            val todayDate = LocalDate.now()
            val nowTime = LocalTime.now()
            val isTodaySchedule = effectiveDate == todayDate
            val isPastSchedule = effectiveDate.isBefore(todayDate)

            val renderEntries = if (!requestedBusMode) {
                entries
            } else {
                // Sort buses so those with an upcoming departure today appear first
                entries.sortedBy { item ->
                    if (!isTodaySchedule) return@sortedBy 0L
                    val allTimes = (extractDepartures(item, "campus_departures", "departure_time") +
                        extractDepartures(item, "city_departures", "city_departure_time"))
                        .mapNotNull { parseBusTime(it) }
                    val soonest = allTimes.filter { !it.isBefore(nowTime) }.minOrNull()
                    soonest?.toSecondOfDay()?.toLong() ?: Long.MAX_VALUE
                }
            }

            if (requestedBusMode && renderEntries.isNotEmpty()) {
                val busSummaryView = root.v<View>(R.id.busSummary)
                busSummaryView.visibility = View.VISIBLE
                busSummaryView.setOnClickListener {
                    com.shuaib.classmate.ui.ClassMateHaptics.selection(it)
                    openTransitForBus("")
                }

                var bestCampus: Triple<LocalTime, String, String>? = null
                var bestCity: Triple<LocalTime, String, String>? = null

                renderEntries.forEach { item ->
                    val bName = item.optString("bus_name_en").takeIf { it.isNotBlank() }
                        ?: item.optString("bus_name_bn", item.optString("route_name"))
                    extractDepartures(item, "campus_departures", "departure_time").forEach { raw ->
                        val t = parseBusTime(raw) ?: return@forEach
                        if (!isTodaySchedule || !t.isBefore(nowTime)) {
                            if (bestCampus == null || t.isBefore(bestCampus!!.first)) {
                                bestCampus = Triple(t, raw, bName)
                            }
                        }
                    }
                    extractDepartures(item, "city_departures", "city_departure_time").forEach { raw ->
                        val t = parseBusTime(raw) ?: return@forEach
                        if (!isTodaySchedule || !t.isBefore(nowTime)) {
                            if (bestCity == null || t.isBefore(bestCity!!.first)) {
                                bestCity = Triple(t, raw, bName)
                            }
                        }
                    }
                }

                val finishedToday = isTodaySchedule && bestCampus == null && bestCity == null
                val compactHero = isPastSchedule || finishedToday
                root.v<View>(R.id.busSummaryTimes).visibility = if (compactHero) View.GONE else View.VISIBLE
                root.v<View>(R.id.tvBusSummaryStatus).visibility = if (compactHero) View.VISIBLE else View.GONE
                text(root, R.id.tvBusSummaryTitle, when {
                    isPastSchedule -> "Past schedule"
                    finishedToday -> "Service ended for today"
                    isTodaySchedule -> "Next departures · Tap for live map"
                    else -> "First departures · ${effectiveDate.format(DateTimeFormatter.ofPattern("d MMM"))}"
                })
                text(root, R.id.tvBusSummaryStatus, if (isPastSchedule) "Viewing past bus schedule." else "All scheduled trips for today are complete.")

                fun formatCountdown(t: LocalTime): String {
                    val mins = java.time.Duration.between(nowTime, t).toMinutes()
                    return when {
                        mins <= 0 -> "Departing now"
                        mins < 60 -> "In ${mins}m"
                        else -> "In ${mins / 60}h ${mins % 60}m"
                    }
                }

                if (!compactHero) {
                    text(root, R.id.tvNextCampus, bestCampus?.second ?: "No more")
                    root.v<TextView>(R.id.tvNextCampus).textSize = if (bestCampus == null) 16f else 22f
                    text(root, R.id.tvNextCampusHint, bestCampus?.let {
                        if (isTodaySchedule) "${it.third} · ${formatCountdown(it.first)}" else it.third
                    } ?: "No trips remaining")

                    text(root, R.id.tvNextCity, bestCity?.second ?: "No more")
                    root.v<TextView>(R.id.tvNextCity).textSize = if (bestCity == null) 16f else 22f
                    text(root, R.id.tvNextCityHint, bestCity?.let {
                        if (isTodaySchedule) "${it.third} · ${formatCountdown(it.first)}" else it.third
                    } ?: "No trips remaining")
                }
            } else {
                root.v<View>(R.id.busSummary).visibility = View.GONE
            }

            val empty = entries.isEmpty()



            root.v<View>(R.id.emptyState).visibility = if (empty) View.VISIBLE else View.GONE



            root.v<View>(R.id.rvPeriods).visibility = if (empty) View.GONE else View.VISIBLE



            if (empty) {



                if (requestedBusMode) {



                    bindBusEmptyState(root)



                } else {



                    bindHolidayLottie(root, calendarData.classClosure(effectiveDate), effectiveDate)



                }



            } else {



                root.findViewById<com.airbnb.lottie.LottieAnimationView>(R.id.lottieNoClasses)?.let {



                    it.visibility = View.GONE



                    it.cancelAnimation()



                }



            }



            if (requestedBusMode) recycler(root, R.id.rvPeriods, R.layout.item_student_bus_schedule, renderEntries) { card, item ->
                val isMbstu = item.optBoolean("is_mbstu", false) || item.has("campus_departures")
                val busNo = item.optString("bus_no", item.optString("id"))
                val busNameBn = item.optString("bus_name_bn", item.optString("route_name"))
                val busNameEn = item.optString("bus_name_en", "")
                val density = activity.resources.displayMetrics.density

                card.v<View>(R.id.tvBusScheduleName).visibility = View.VISIBLE
                text(card, R.id.tvBusScheduleName, if (isMbstu) busNameBn else item.optString("route_name"))

                val tvBusSubtitle = card.v<TextView>(R.id.tvBusSubtitle)
                if (isMbstu && busNameEn.isNotBlank() && !busNameEn.equals(busNo, true) && !busNameEn.equals(busNameBn, true)) {
                    tvBusSubtitle.visibility = View.VISIBLE
                    tvBusSubtitle.text = busNameEn
                } else {
                    tvBusSubtitle.visibility = View.GONE
                }

                val btnTrackBus = card.findViewById<View>(R.id.btnTrackBus)
                btnTrackBus?.apply {
                    visibility = View.VISIBLE
                    setOnClickListener {
                        com.shuaib.classmate.ui.ClassMateHaptics.selection(it)
                        openTransitForBus(busNo)
                    }
                }

                val campusList = extractDepartures(item, "campus_departures", "departure_time")
                val cityList = extractDepartures(item, "city_departures", "city_departure_time")

                fun bindDirectionRow(
                    times: List<String>,
                    labelId: Int,
                    labelText: String,
                    badgeId: Int,
                    chipsId: Int,
                    emptyId: Int
                ) {
                    text(card, labelId, labelText)
                    val tvBadge = card.v<TextView>(badgeId)
                    val chipsContainer = card.v<LinearLayout>(chipsId)
                    val tvEmpty = card.v<TextView>(emptyId)
                    chipsContainer.removeAllViews()

                    if (times.isEmpty()) {
                        tvBadge.visibility = View.GONE
                        tvEmpty.visibility = View.VISIBLE
                        return
                    }
                    tvEmpty.visibility = View.GONE

                    val parsedList = times.map { it to parseBusTime(it) }
                    val nextPair = if (isTodaySchedule) {
                        parsedList.firstOrNull { (_, t) -> t != null && !t.isBefore(nowTime) }
                    } else {
                        parsedList.firstOrNull()
                    }

                    val allDoneToday = isTodaySchedule && nextPair == null
                    if (isTodaySchedule && nextPair?.second != null) {
                        val mins = java.time.Duration.between(nowTime, nextPair.second).toMinutes()
                        tvBadge.visibility = View.VISIBLE
                        tvBadge.setBackgroundResource(R.drawable.bg_badge_emerald)
                        tvBadge.setTextColor(android.graphics.Color.parseColor("#10B981"))
                        tvBadge.text = when {
                            mins <= 0 -> "Now"
                            mins < 60 -> "Next in ${mins}m"
                            else -> "Next in ${mins / 60}h ${mins % 60}m"
                        }
                    } else if (allDoneToday) {
                        tvBadge.visibility = View.VISIBLE
                        tvBadge.setBackgroundResource(R.drawable.bg_badge_paused)
                        tvBadge.setTextColor(activity.getColor(R.color.cm_text_muted))
                        tvBadge.text = "Done today"
                    } else {
                        tvBadge.visibility = View.GONE
                    }

                    parsedList.forEach { (rawStr, parsedTime) ->
                        val isNext = nextPair != null && rawStr == nextPair.first
                        val isPassed = isTodaySchedule && parsedTime != null && parsedTime.isBefore(nowTime)
                        val chip = TextView(activity).apply {
                            text = rawStr
                            textSize = 12.5f
                            typeface = if (isNext) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                            setPadding((11 * density).toInt(), (6 * density).toInt(), (11 * density).toInt(), (6 * density).toInt())
                            setBackgroundResource(if (isNext) R.drawable.bg_badge_blue else R.drawable.bg_toggle_container)
                            setTextColor(
                                activity.getColor(
                                    when {
                                        isNext -> R.color.cm_primary
                                        isPassed -> R.color.cm_text_disabled
                                        else -> R.color.cm_text_primary
                                    }
                                )
                            )
                            alpha = if (isPassed) 0.45f else 1f
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                marginEnd = (8 * density).toInt()
                            }
                        }
                        chipsContainer.addView(chip)
                    }
                }

                bindDirectionRow(
                    times = campusList,
                    labelId = R.id.tvCampusDepartureLabel,
                    labelText = "Campus → City",
                    badgeId = R.id.tvCampusStatusBadge,
                    chipsId = R.id.layoutCampusChips,
                    emptyId = R.id.tvCampusEmpty
                )

                card.v<View>(R.id.cityDepartureColumn).visibility = View.VISIBLE
                bindDirectionRow(
                    times = cityList,
                    labelId = R.id.tvCityDepartureLabel,
                    labelText = "City → Campus",
                    badgeId = R.id.tvCityStatusBadge,
                    chipsId = R.id.layoutCityChips,
                    emptyId = R.id.tvCityEmpty
                )

                if (!isMbstu && canEditBus()) {
                    card.setOnClickListener { com.shuaib.classmate.ui.ClassMateHaptics.selection(it); onAddBus(item, requestedBusKind) }
                    card.setOnLongClickListener { com.shuaib.classmate.ui.ClassMateHaptics.hold(it); onAddBus(item, requestedBusKind); true }
                    card.contentDescription = "${item.optString("route_name")}. Tap to edit bus schedule"
                } else {
                    card.setOnClickListener {
                        com.shuaib.classmate.ui.ClassMateHaptics.selection(it)
                        if (isMbstu && busNo.isNotBlank()) {
                            openTransitForBus(busNo)
                        }
                    }
                }
            } else recycler(root, R.id.rvPeriods, R.layout.item_period, entries) { card, item ->



                val courseId = item.optString("semester_course_id")



                val detail = details[courseId]



                val cancelled = detail?.optBoolean("cancelled") == true



                text(card, R.id.tvSubject, names[courseId] ?: "Class")



                text(card, R.id.tvStartTime, hour(item.optString("start_time")))



                text(card, R.id.tvEndTime, hour(item.optString("end_time")))



                val teacherName = detail?.optString("teacher_name").orEmpty().trim().takeUnless { it.equals("null", true) }.orEmpty()



                text(card, R.id.tvTeacher, teacherName)



                card.v<View>(R.id.layoutTeacherInfo).visibility =



                    if (teacherName.isBlank()) View.GONE else View.VISIBLE



                val room = item.optString("room").takeUnless { it == "null" }.orEmpty()



                text(card, R.id.tvRoom, room)



                card.v<View>(R.id.layoutRoomInfo).visibility =



                    if (room.isBlank()) View.GONE else View.VISIBLE



                val isToday = effectiveDate == LocalDate.now()



                val isLive = isToday && !cancelled && runCatching {



                    val now = LocalTime.now()



                    val start = parseLocalTime(item.optString("start_time"))



                    val end = parseLocalTime(item.optString("end_time"))



                    start != null && end != null && !now.isBefore(start) && now.isBefore(end)



                }.getOrDefault(false)



                val isLabSession = item.optString("type").equals("lab", true) ||



                    (names[courseId] ?: "").trim().endsWith("lab", ignoreCase = true) ||



                    (names[courseId] ?: "").trim().endsWith("labs", ignoreCase = true)







                if (cancelled) {



                    text(card, R.id.tvTypeBadge, "CANCELLED")



                    card.v<com.google.android.material.card.MaterialCardView>(R.id.cardRoot).apply {



                        setCardBackgroundColor(activity.getColor(R.color.cm_period_cancel_bg))



                        strokeColor = activity.getColor(R.color.cm_period_cancel_border)



                    }



                    card.v<View>(R.id.vStatusIndicator).backgroundTintList =



                        android.content.res.ColorStateList.valueOf(activity.getColor(R.color.cm_notice_cancel))



                    card.v<TextView>(R.id.tvTypeBadge).apply {



                        setBackgroundResource(R.drawable.bg_badge_cancelled)



                        setTextColor(activity.getColor(R.color.cm_notice_cancel_text))



                    }



                } else if (isLive) {



                    text(card, R.id.tvTypeBadge, "LIVE NOW")



                    card.v<com.google.android.material.card.MaterialCardView>(R.id.cardRoot).apply {



                        setCardBackgroundColor(activity.getColor(R.color.cm_card))



                        strokeColor = activity.getColor(R.color.cm_border_glass)



                    }



                    card.v<View>(R.id.vStatusIndicator).backgroundTintList =



                        android.content.res.ColorStateList.valueOf(activity.getColor(R.color.cm_primary))



                    card.v<TextView>(R.id.tvTypeBadge).apply {



                        setBackgroundResource(R.drawable.bg_badge_green)



                        setTextColor(activity.getColor(R.color.cm_file_lab_text))



                    }



                } else {



                    text(card, R.id.tvTypeBadge, if (isLabSession) "LAB" else "CLASS")



                    card.v<com.google.android.material.card.MaterialCardView>(R.id.cardRoot).apply {



                        setCardBackgroundColor(activity.getColor(R.color.cm_card))



                        strokeColor = activity.getColor(R.color.cm_border_glass)



                    }



                    card.v<View>(R.id.vStatusIndicator).backgroundTintList =



                        android.content.res.ColorStateList.valueOf(activity.getColor(if (isLabSession) R.color.cm_file_lab_text else R.color.cm_primary))



                    card.v<TextView>(R.id.tvTypeBadge).apply {



                        if (isLabSession) {



                            setBackgroundResource(R.drawable.bg_badge_green)



                            setTextColor(activity.getColor(R.color.cm_file_lab_text))



                        } else {



                            setBackgroundResource(R.drawable.bg_badge_blue)



                            setTextColor(activity.getColor(R.color.cm_primary))



                        }



                    }



                }



                val minutes = runCatching {



                    val start = parseLocalTime(item.optString("start_time"))



                    val end = parseLocalTime(item.optString("end_time"))



                    if (start != null && end != null) java.time.Duration.between(start, end).toMinutes().coerceAtLeast(0) else 0L



                }.getOrDefault(0L)



                text(card, R.id.tvDuration, "$minutes min")



                val canEdit = item.optString("semester_course_id") in editableCourses ||
                    profile().optBoolean("is_cr") ||
                    profile().optString("role") in setOf("admin", "teacher")

                val courseTitle = names[courseId] ?: "Class"
                val actualCourseCode = codes[courseId]?.trim().orEmpty()
                val p = com.shuaib.classmate.models.Period(
                    id = item.optString("id"),
                    subject = courseTitle,
                    room = item.optString("room").takeUnless { it == "null" },
                    teacher = teacherName,
                    startTime = item.optString("start_time"),
                    endTime = item.optString("end_time"),
                    courseCode = actualCourseCode,
                    classKind = item.optString("type").ifBlank { if (isLabSession) "lab" else "class" },
                    courseOfferingId = courseId
                )

                card.setOnClickListener {
                    com.shuaib.classmate.ui.ClassMateHaptics.selection(it)
                    com.shuaib.classmate.utils.ClassMateAnalytics.logScreen("PeriodCompanion", "PeriodSheet")
                    com.shuaib.classmate.ui.PeriodCompanionBottomSheet.show(
                        activity = activity,
                        period = p,
                        isAdmin = canEdit,
                        batchId = batchId(),
                        onChangePeriod = if (canEdit) { { onAddPeriod(item, day) } } else null,
                        onOpenResources = { onOpenCourse(courseId, courseTitle, false) }
                    )
                }

                if (canEdit) {
                    card.setOnLongClickListener {
                        com.shuaib.classmate.ui.ClassMateHaptics.hold(it)
                        onAddPeriod(item, day)
                        true
                    }
                }







                val slotId = item.optString("id")



                val slotSession = liveOpenSessionsMap[slotId]



                val hasOpenSession = slotSession != null







                val role = profile().optString("role")



                val isTeacherViewer = (role == "teacher" && courseId in editableCourses)



                val isAdminViewer = role == "admin"



                val isStudentViewer = role == "student" || role.isBlank()



                val batchAttendanceAllowed = isAttendanceBatchAllowed()



                val isAttendanceEnabled = (detail?.optBoolean("attendance_enabled") == true || isTeacherViewer || isAdminViewer) && batchAttendanceAllowed







                val strip = card.findViewById<View>(R.id.layoutAttendanceStrip)



                if (strip != null) {



                    strip.visibility = View.GONE



                }



            }



            if (!requestedBusMode && !calendarMode && !attendanceMode && isAttendanceBatchAllowed()) {



                startAttendanceSessionsPoller(root, selectedBatch)



            } else {



                stopAttendanceSessionsPoller()



            }



            if (!requestedBusMode && effectiveDate == LocalDate.now() && entries.isNotEmpty()) {



                val routineTick = object : Runnable {



                    override fun run() {



                        if (!active(root) || request != timetableRequest || busMode || calendarMode) return



                        if (activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {



                            root.v<RecyclerView>(R.id.rvPeriods).adapter?.notifyDataSetChanged()



                        }



                        root.postDelayed(this, 15_000L)



                    }



                }



                root.postDelayed(routineTick, 15_000L)



            }



            completed = true



            if (!force && ClassMateAcademicCache.online(activity) && System.currentTimeMillis() - data.optLong("saved_at") > 60_000)



                root.post { if (active(root) && day == selectedDay && requestedBusMode == busMode) loadTimetable(root, true) }



        } catch (e: Exception) {



            if (!hadSnapshot) throw e



            // A failed background sync never replaces the visible, last-synced schedule.



        } finally {



            refresh.isRefreshing = false



            if (request == timetableRequest && root.isAttachedToWindow) {



                shimmer.stopShimmer()



                shimmer.visibility = View.GONE



                if (!completed && !hadSnapshot) {



                    root.v<View>(R.id.emptyState).visibility = View.VISIBLE



                    text(root, R.id.tvNoClassesTitle, "Could not load schedule")



                    text(root, R.id.tvNoClassesSubtitle, "Connect and pull to sync this batch")



                    root.findViewById<com.airbnb.lottie.LottieAnimationView>(R.id.lottieNoClasses)?.let {



                        it.visibility = View.GONE



                        it.cancelAnimation()



                    }



                    root.findViewById<TextView>(R.id.tvEmptyEmoji)?.let {



                        it.visibility = View.VISIBLE



                        it.text = "📡"



                    }



                }



            }



        }



    }







    private fun bindHolidayLottie(root: View, closure: String?, date: LocalDate) {



        val lottieView = root.findViewById<com.airbnb.lottie.LottieAnimationView>(R.id.lottieNoClasses) ?: return



        val tvEmoji = root.findViewById<TextView>(R.id.tvEmptyEmoji) ?: return



        val textToMatch = (closure ?: "").lowercase()



        val dayOfWeek = date.dayOfWeek



        val isWeekend = dayOfWeek == java.time.DayOfWeek.THURSDAY || dayOfWeek == java.time.DayOfWeek.FRIDAY







        val (animName, fallbackEmoji) = when {



            listOf("eid", "ramadan", "romjan", "fitr", "azha", "adho", "barat", "meraj", "qadr", "ashura", "hijri", "muharram", "fateha", "milad", "ঈদ", "রমজান", "মিরাজ", "বরাত", "কদর", "আশুরা", "ফাতেহা", "মিলাদুন্নবী", "সোম্বা").any { textToMatch.contains(it) } ->



                "eid" to "🌙"



            listOf("puja", "pooja", "durga", "saraswati", "kali", "diwali", "deepavali", "janmashtami", "dashami", "navami", "bijoya", "shivratri", "purnima", "buddha", "পূজা", "দুর্গা", "সরস্বতী", "জন্মাষ্টমী", "লক্ষ্মী", "বুদ্ধপূর্ণিমা").any { textToMatch.contains(it) } ->



                "puja" to "🪔"



            listOf("vacation", "break", "recess", "summer", "winter", "autumn", "spring", "অবকাশ", "ছুটি").any { textToMatch.contains(it) } ->



                "vacation" to "🏖️"



            listOf("independence", "victory", "language", "ekushey", "21st february", "21 february", "mourning", "revolution", "bangabandhu", "shaheed", "national", "may day", "labor", "martyrs", "uprising", "স্বাধীনতা", "বিজয়", "মাতৃভাষা", "শহিদ", "গণঅভ্যুত্থান", "ভাসানী", "বুদ্ধিজীবী").any { textToMatch.contains(it) } ->



                "national" to "🌺"



            listOf("weekend", "weekly", "বৃহস্পতিবার", "শুক্রবার").any { textToMatch.contains(it) } || isWeekend ->



                "weekend" to "☕"



            else ->



                "celebration" to "🎉"



        }







        tvEmoji.text = fallbackEmoji



        val url = "https://classmatebd.vercel.app/animations/$animName.json"







        if (lottieView.tag == animName && lottieView.isAnimating) {



            lottieView.visibility = View.VISIBLE



            tvEmoji.visibility = View.GONE



            return



        }







        lottieView.tag = animName



        lottieView.visibility = View.GONE



        tvEmoji.visibility = View.VISIBLE







        lottieView.setFailureListener {



            lottieView.visibility = View.GONE



            tvEmoji.visibility = View.VISIBLE



        }



        lottieView.removeAllLottieOnCompositionLoadedListener()



        lottieView.addLottieOnCompositionLoadedListener {



            if (lottieView.tag == animName) {



                lottieView.visibility = View.VISIBLE



                tvEmoji.visibility = View.GONE



                lottieView.playAnimation()



            }



        }



        lottieView.setAnimationFromUrl(url)



    }







    private fun bindBusEmptyState(root: View) {



        val lottieView = root.findViewById<com.airbnb.lottie.LottieAnimationView>(R.id.lottieNoClasses)



        val tvEmoji = root.findViewById<TextView>(R.id.tvEmptyEmoji)



        lottieView?.visibility = View.GONE



        lottieView?.cancelAnimation()



        lottieView?.tag = null



        tvEmoji?.visibility = View.VISIBLE



        tvEmoji?.text = "🚌"



        text(root, R.id.tvNoClassesTitle, "No bus schedules")



        text(root, R.id.tvNoClassesSubtitle, "No trips scheduled for this date")



    }







    var currentNoticeRoot: View? = null



    private fun openUnifiedSearch(initialQuery: String = "") {
        val currentUserId = profile().optString("id")
        val noticeItems = noticeFeed.map { item ->
            com.shuaib.classmate.ui.search.ClassMateUnifiedSearchOverlay.NoticeSearchItem(
                id = item.optString("id"),
                title = item.optString("title").trim(),
                body = item.optString("body").trim(),
                timeText = noticeDate(item.optString("published_at").ifBlank { item.optString("created_at") }),
                isOutgoing = currentUserId.isNotBlank() && item.optString("author_id") == currentUserId,
                raw = item
            )
        }
        val courseItems = buildList {
            val snap = librarySnapshot ?: restoreLibraryCache(batchId())
            if (snap != null) {
                val courseMap = snap.courses
                snap.offerings.forEach { off ->
                    val cid = off.optString("course_id")
                    val c = courseMap[cid] ?: return@forEach
                    val code = off.optString("code_override").ifBlank { c.optString("course_code") }
                    val title = off.optString("title_override").ifBlank { c.optString("course_title") }
                    val type = c.optString("type").ifBlank { "Course" }.replaceFirstChar { it.uppercase() }
                    add(
                        com.shuaib.classmate.ui.search.ClassMateUnifiedSearchOverlay.CourseSearchItem(
                            id = off.optString("id"),
                            code = code,
                            title = title,
                            subtitle = type,
                            isFile = false,
                            raw = off
                        )
                    )
                }
                snap.files.forEach { f ->
                    add(
                        com.shuaib.classmate.ui.search.ClassMateUnifiedSearchOverlay.CourseSearchItem(
                            id = f.optString("id"),
                            code = f.optString("file_type").uppercase(),
                            title = f.optString("title"),
                            subtitle = "Study material",
                            isFile = true,
                            raw = f
                        )
                    )
                }
            }
        }

        com.shuaib.classmate.ui.search.ClassMateUnifiedSearchOverlay.show(
            activity = activity,
            initialQuery = initialQuery,
            notices = noticeItems,
            courses = courseItems,
            onSelectNotice = { selected ->
                val targetId = selected.id
                if (targetId.isNotBlank()) {
                    pendingNoticeScrollId = targetId
                    highlightedNoticeId = targetId
                    activity.findViewById<View>(R.id.nav_notices)?.performClick()
                    tabRoots[R.id.nav_notices]?.let { nRoot ->
                        if (nRoot.isAttachedToWindow) renderNoticeFeed(nRoot)
                    }
                    openDirectNotice(targetId)
                }
            },
            onSelectCourse = { selected ->
                if (selected.isFile) {
                    openFile(selected.raw)
                } else {
                    val canManage = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")
                    onOpenCourse(selected.id, selected.title, canManage)
                }
            }
        )
    }

    fun openNoticeSearch(query: String? = null) {
        currentNoticeRoot?.let { root ->
            root.findViewById<View>(R.id.headerTitleBlock)?.visibility = View.GONE
            root.findViewById<View>(R.id.btnSearch)?.visibility = View.GONE
            root.findViewById<View>(R.id.btnHamburgerMenu)?.visibility = View.GONE
            root.findViewById<View>(R.id.searchContainer)?.visibility = View.VISIBLE
            val input = root.findViewById<android.widget.EditText>(R.id.etNoticeSearch)
            if (!query.isNullOrBlank()) {
                input?.setText(query)
                input?.setSelection(query.length)
            } else {
                input?.text?.clear()
            }
            input?.requestFocus()
            input?.post {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(input, 0)
            }
        }
    }







    private fun setupNotices(root: View) {
        noticeTabVisitId++



        currentNoticeRoot = root
        root.background = com.shuaib.classmate.utils.ThemeColors.buildNoticeWallpaperDrawable(activity)
        bindHamburgerMenu(root)



        val feed = root.v<RecyclerView>(R.id.rvNotices)



        feed.itemAnimator = com.shuaib.classmate.notices.NoticeInsertItemAnimator()



        val header = root.v<View>(R.id.noticeHeaderPanel)
        updateNoticeHeaderColors(root, false)



        var headerPositioned = false



        fun fitFeedBelowHeader() {



            // Full-screen feed: padding sets its starting position without making



            // opaque header/footer bands. Anchor the first layout after measuring



            // the header so cached cards cannot retain the earlier padding offset.



            if (header.height == 0) return



            val params = feed.layoutParams as android.view.ViewGroup.MarginLayoutParams



            val top = layoutNoticeFoldArea(root) + (6 * activity.resources.displayMetrics.density).toInt()
            val canPostHere = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")
            val minBottom = ((if (canPostHere) 192 else 124) * activity.resources.displayMetrics.density).toInt()
            val safeBottom = maxOf(feed.paddingBottom, minBottom)
            val isInitialLayout = !headerPositioned

            if (params.topMargin != 0) { params.topMargin = 0; feed.layoutParams = params }

            if (feed.paddingTop != top || feed.paddingBottom != safeBottom) {
                feed.setPadding(feed.paddingLeft, top, feed.paddingRight, safeBottom)
            }
            val initialCount = feed.adapter?.itemCount ?: 0
            if (isInitialLayout && initialCount > 0) {
                feed.scrollToPosition(initialCount - 1)
                noticeStickyDecoration?.resetToInitialBottomState()
            }

            headerPositioned = true



            listOf(R.id.shimmerView, R.id.emptyNoticeState).forEach { id ->



                val overlay = root.v<View>(id)



                val overlayParams = overlay.layoutParams as android.view.ViewGroup.MarginLayoutParams



                if (overlayParams.topMargin != 0) { overlayParams.topMargin = 0; overlay.layoutParams = overlayParams }



                overlay.setPadding(overlay.paddingLeft, top, overlay.paddingRight, overlay.paddingBottom)



            }



        }



        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitFeedBelowHeader() }



        header.post { if (root.isAttachedToWindow) fitFeedBelowHeader() }

        // Premium "fold under the line" effect: notices scrolling upward fold into the line below the transparent header
        root.findViewById<com.shuaib.classmate.notices.NoticeTopFoldLayout>(R.id.noticeTopFoldContainer)?.let { fold ->
            feed.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    fold.applyFoldToChildren(recyclerView)
                }
            })
            feed.viewTreeObserver.addOnGlobalLayoutListener {
                if (feed.isAttachedToWindow) fold.applyFoldToChildren(feed)
            }
            feed.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {}
                override fun onChildViewDetachedFromWindow(view: View) {
                    view.scaleX = 1f; view.scaleY = 1f; view.rotationX = 0f
                    view.translationY = 0f; view.alpha = 1f
                }
            })
        }



        root.v<View>(R.id.layoutReminderBanner).visibility = View.GONE



        root.v<View>(R.id.btnLoadOlder).visibility = View.GONE



        root.v<View>(R.id.progressOlder).visibility = View.GONE



        val canPost = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")



        root.v<View>(R.id.btnPostNotice).visibility = View.GONE



        root.v<View>(R.id.btnSearch).setOnClickListener {
            root.v<View>(R.id.headerTitleBlock).visibility = View.GONE
            root.v<View>(R.id.btnSearch).visibility = View.GONE
            root.findViewById<View>(R.id.btnHamburgerMenu)?.visibility = View.GONE
            root.v<View>(R.id.searchContainer).visibility = View.VISIBLE
            val input = root.v<EditText>(R.id.etNoticeSearch)
            input.requestFocus()
            input.post {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as
                    android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
            }
        }



        root.v<View>(R.id.btnCloseSearch).setOnClickListener {



            root.v<EditText>(R.id.etNoticeSearch).text.clear()



            root.v<View>(R.id.searchContainer).visibility = View.GONE
            root.findViewById<View>(R.id.btnHamburgerMenu)?.visibility = View.VISIBLE



            root.v<View>(R.id.headerTitleBlock).visibility = View.VISIBLE



            root.v<View>(R.id.btnSearch).visibility = View.VISIBLE



            (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as



                android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)



            renderNoticeFeed(root)



        }



        var searchRender:Runnable?=null



        root.v<EditText>(R.id.etNoticeSearch).addTextChangedListener(object : android.text.TextWatcher {



            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}



            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {



                searchRender?.let { root.removeCallbacks(it) }



                val renderTask = Runnable { if (active(root)) renderNoticeFeed(root) }
                searchRender = renderTask
                root.postDelayed(renderTask, 180)



            }



            override fun afterTextChanged(s: android.text.Editable?) {}



        })



        val noticeSwipe = root.v<SwipeRefreshLayout>(R.id.swipeRefresh)
        noticeSwipe.setOnChildScrollUpCallback { _, child ->
            // Prevent SwipeRefreshLayout from hijacking top upward scroll while older pages exist
            child?.canScrollVertically(-1) == true || noticeHasMore || noticeLoadingOlder
        }
        noticeSwipe.setOnRefreshListener {
            if (noticeHasMore) {
                noticeSwipe.isRefreshing = false
                loadOlderNotices(root)
            } else {
                loadNotices(root, preserveOlder = true)
            }
        }



        val shimmer = root.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerView)
        restoreNoticeCache()

        if (noticeFeed.isEmpty()) {
            shimmer?.visibility = View.VISIBLE
            shimmer?.startShimmer()
            root.v<View>(R.id.emptyNoticeState).visibility = View.GONE
            root.v<View>(R.id.rvNotices).visibility = View.GONE
        } else {
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
            renderNoticeFeed(root)
        }

        if (ClassMateAcademicCache.online(activity)) {
            loadNotices(root)
        } else {
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
            if (noticeFeed.isEmpty()) {
                restoreNoticeCache()
            }
            renderNoticeFeed(root)
        }

        startNoticePoller(root)
        setupSpeedDial(root)
        setupInlineNoticeComposer(root)
    }

    private var inlineAudioRecord: android.media.AudioRecord? = null
    private var inlineLiveTranscribeClient: com.shuaib.classmate.ai.GeminiLiveTranscribeClient? = null
    private var inlineLiveStreamJob: kotlinx.coroutines.Job? = null
    private var inlineVoiceTimerJob: kotlinx.coroutines.Job? = null
    private var inlineFallbackPcmBuffer: java.io.ByteArrayOutputStream? = null
    private var inlineIsRecordingVoice = false
    private var inlineLiveReceivedAnyTranscript = false
    private var inlineLiveBaseText = ""
    private var inlineVoiceStartMs = 0L

    private fun pcm16ToWavBytes(pcmData: ByteArray, sampleRate: Int = 16000, channels: Int = 1, bitsPerSample: Int = 16): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = pcmData.size
        val totalDataLen = dataSize + 36
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte(); header[5] = (totalDataLen shr 8 and 0xff).toByte()
        header[6] = (totalDataLen shr 16 and 0xff).toByte(); header[7] = (totalDataLen shr 24 and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0
        header[22] = channels.toByte(); header[23] = 0
        header[24] = (sampleRate and 0xff).toByte(); header[25] = (sampleRate shr 8 and 0xff).toByte()
        header[26] = (sampleRate shr 16 and 0xff).toByte(); header[27] = (sampleRate shr 24 and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte(); header[29] = (byteRate shr 8 and 0xff).toByte()
        header[30] = (byteRate shr 16 and 0xff).toByte(); header[31] = (byteRate shr 24 and 0xff).toByte()
        header[32] = blockAlign.toByte(); header[33] = 0
        header[34] = bitsPerSample.toByte(); header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (dataSize and 0xff).toByte(); header[41] = (dataSize shr 8 and 0xff).toByte()
        header[42] = (dataSize shr 16 and 0xff).toByte(); header[43] = (dataSize shr 24 and 0xff).toByte()
        val out = ByteArray(44 + dataSize)
        System.arraycopy(header, 0, out, 0, 44)
        System.arraycopy(pcmData, 0, out, 44, dataSize)
        return out
    }

    @Suppress("MissingPermission")
    private fun setupInlineNoticeComposer(root: View) {
        val composeView = root.findViewById<androidx.compose.ui.platform.ComposeView>(R.id.composeInlineNoticeBox) ?: return
        val canManage = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")
        if (!canManage) {
            composeView.visibility = View.GONE
            noticeComposerVisibleState.value = false
            // Normal students have no composer box: sit the newest bottom notice snug right above the bottom nav capsule
            val density = activity.resources.displayMetrics.density
            root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                val applyStudentPad = {
                    val navBottom = androidx.core.view.ViewCompat.getRootWindowInsets(rv)
                        ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
                    val tightPad = navBottom + (70 * density).toInt()
                    if (rv.paddingBottom != tightPad) {
                        rv.setPadding(rv.paddingLeft, rv.paddingTop, rv.paddingRight, tightPad)
                    }
                }
                applyStudentPad()
                androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(rv) { _, insets ->
                    val navBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
                    val tightPad = navBottom + (70 * density).toInt()
                    if (rv.paddingBottom != tightPad) {
                        rv.setPadding(rv.paddingLeft, rv.paddingTop, rv.paddingRight, tightPad)
                    }
                    insets
                }
            }
            return
        }

        // Telegram-style dynamic chat physics: track the live rendered height of the composer box
        // (covers keyboard raising/lowering, multi-line growth, photo chips, and the '+' action panel)
        // with ZERO Compose recomposition overhead and ZERO hardcoded margins.
        // Telegram SizeNotifierFrameLayout-style native IME inset tracking:
        // Drives composeView bottom padding directly from real WindowInsetsCompat.Type.ime()
        // with ZERO Compose recomposition lag and GUARANTEED keyboard lift on every Android version.
        val density = activity.resources.displayMetrics.density
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(composeView) { view, insets ->
            val imeBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            val navBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            val keyboardHeight = (imeBottom - navBottom).coerceAtLeast(0)
            val targetPadBottom = if (keyboardHeight > 0) imeBottom else 0
            if (view.paddingBottom != targetPadBottom) {
                view.setPadding(0, 0, 0, targetPadBottom)
            }
            if (keyboardHeight >= (140 * density).toInt()) {
                val kbDp = (keyboardHeight / density).coerceIn(220f, 440f)
                activity.getSharedPreferences("classmate_composer_prefs", android.content.Context.MODE_PRIVATE)
                    .edit().putFloat("keyboard_height_dp", kbDp).apply()
            }
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(composeView)

        var lastComposerHeight = 0
        composeView.addOnLayoutChangeListener { v, _, top, _, bottom, _, _, _, _ ->
            val newH = if (v.visibility == View.VISIBLE) (bottom - top).coerceAtLeast(0) else 0
            val delta = newH - lastComposerHeight
            if (delta == 0) return@addOnLayoutChangeListener
            lastComposerHeight = newH

            val gapPx = (4 * density).toInt()
            val targetBottomPad = if (newH > 0) newH + gapPx else (76 * density).toInt()
            root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                rv.post {
                    val wasAtOrNearBottom = !rv.canScrollVertically(1) || rv.computeVerticalScrollOffset() > 0
                    if (rv.paddingBottom != targetBottomPad) {
                        rv.setPadding(rv.paddingLeft, rv.paddingTop, rv.paddingRight, targetBottomPad)
                    }
                    if (delta > 0 && wasAtOrNearBottom) {
                        rv.scrollBy(0, delta)
                    }
                }
            }

            // Always perch the scroll-to-bottom chevron FAB 12dp ABOVE the live composer top edge
            val targetFabMargin = if (newH > 0) newH + (12 * density).toInt() else (98 * density).toInt()
            root.findViewById<View>(R.id.btnSpeedDialFab)?.let { fab ->
                val lp = fab.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null && lp.bottomMargin != targetFabMargin) {
                    lp.bottomMargin = targetFabMargin
                    fab.post { fab.requestLayout() }
                }
            }
        }

        composeView.visibility = View.VISIBLE
        noticeComposerVisibleState.value = true

        // Keep rvNotices scrolled cleanly ABOVE the lifted composer & keyboard whenever IME opens
        // or the composer grows (multi-line text, images inside box, or file chips above box).
        val rvNoticesRef = root.findViewById<RecyclerView>(R.id.rvNotices)
        var lastImeOpen = false
        val updateNoticesListBottomPad = { imeBottomPx: Int ->
            rvNoticesRef?.let { rv ->
                val basePad = (192 * density).toInt()
                val extraPad = (12 * density).toInt()
                val desiredPad = if (imeBottomPx > 0) {
                    val composerH = composeView.height.takeIf { it > 0 } ?: (72 * density).toInt()
                    maxOf(composerH + extraPad, imeBottomPx + (76 * density).toInt())
                } else {
                    maxOf(basePad, composeView.height + extraPad)
                }
                if (rv.paddingBottom != desiredPad) {
                    rv.setPadding(rv.paddingLeft, rv.paddingTop, rv.paddingRight, desiredPad)
                }
                val isImeNowOpen = imeBottomPx > 0
                if (isImeNowOpen && !lastImeOpen) {
                    val count = rv.adapter?.itemCount ?: 0
                    if (count > 0) {
                        rv.post { rv.scrollToPosition(count - 1) }
                    }
                }
                lastImeOpen = isImeNowOpen
            }
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val imeInsets = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())
            updateNoticesListBottomPad(imeInsets.bottom)
            insets
        }
        composeView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val imeBottom = androidx.core.view.ViewCompat.getRootWindowInsets(root)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom ?: 0
            updateNoticesListBottomPad(imeBottom)
        }

        val toggleVoiceDictation: () -> Unit = {
            if (inlineIsRecordingVoice || noticeComposerVoiceState.value == com.shuaib.classmate.ui.notice.VoiceRecordingState.RECORDING) {
                inlineIsRecordingVoice = false
                noticeComposerVoiceAmp.value = 0f
                inlineVoiceTimerJob?.cancel()
                inlineVoiceTimerJob = null
                val elapsed = android.os.SystemClock.elapsedRealtime() - inlineVoiceStartMs
                val recorder = inlineAudioRecord
                inlineAudioRecord = null
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
                val streamJob = inlineLiveStreamJob
                inlineLiveStreamJob = null
                val client = inlineLiveTranscribeClient
                inlineLiveTranscribeClient = null
                val pcmBytes = inlineFallbackPcmBuffer?.toByteArray() ?: ByteArray(0)
                inlineFallbackPcmBuffer = null

                if (elapsed < 500L || pcmBytes.size < 1600) {
                    streamJob?.cancel()
                    client?.close()
                    noticeComposerTextState.value = inlineLiveBaseText
                    noticeComposerVoiceState.value = com.shuaib.classmate.ui.notice.VoiceRecordingState.IDLE
                    Toast.makeText(activity, "Tap to speak, tap again to finish", Toast.LENGTH_SHORT).show()
                } else {
                    noticeComposerVoiceState.value = com.shuaib.classmate.ui.notice.VoiceRecordingState.TRANSCRIBING
                    scope.launch {
                        try {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { streamJob?.cancel() }
                            val finalLiveText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                client?.finishAndAwaitFinal(timeoutMs = 1500L).orEmpty().trim()
                            }
                            if (finalLiveText.isNotBlank() || inlineLiveReceivedAnyTranscript) {
                                val rawDictated = finalLiveText.ifBlank {
                                    noticeComposerTextState.value.removePrefix(inlineLiveBaseText).trim()
                                }
                                val polished = if (rawDictated.isNotBlank()) {
                                    kotlinx.coroutines.withTimeoutOrNull(8500L) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            ClassMateAuthApi.restoreSession()
                                            com.shuaib.classmate.services.AIService.polishVoiceTranscript(rawDictated)
                                                .getOrNull()?.trim()?.takeIf { it.isNotBlank() }
                                        }
                                    } ?: rawDictated
                                } else ""
                                if (polished.isNotBlank()) {
                                    noticeComposerTextState.value = if (inlineLiveBaseText.isEmpty()) polished else "$inlineLiveBaseText $polished"
                                }
                            } else {
                                // Seamless REST Gemini fallback if Live WS failed or returned nothing
                                val wavBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    pcm16ToWavBytes(pcmBytes)
                                }
                                val result = kotlinx.coroutines.withTimeoutOrNull(20000L) {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        ClassMateAuthApi.restoreSession()
                                        com.shuaib.classmate.services.AIService.transcribeAudio(wavBytes, "audio/wav")
                                    }
                                }
                                val rawText = result?.getOrNull()?.trim().orEmpty()
                                if (rawText.isNotBlank()) {
                                    val polished = kotlinx.coroutines.withTimeoutOrNull(8500L) {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            com.shuaib.classmate.services.AIService.polishVoiceTranscript(rawText)
                                                .getOrNull()?.trim()?.takeIf { it.isNotBlank() }
                                        }
                                    } ?: rawText
                                    noticeComposerTextState.value = if (inlineLiveBaseText.isEmpty()) polished else "$inlineLiveBaseText $polished"
                                } else {
                                    val err = result?.exceptionOrNull()?.message ?: "No speech recognized"
                                    Toast.makeText(activity, err, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } finally {
                            noticeComposerVoiceState.value = com.shuaib.classmate.ui.notice.VoiceRecordingState.IDLE
                            noticeComposerVoiceAmp.value = 0f
                        }
                    }
                }
            } else if (noticeComposerVoiceState.value == com.shuaib.classmate.ui.notice.VoiceRecordingState.IDLE) {
                val hasPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                    activity,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!hasPerm) {
                    androidx.core.app.ActivityCompat.requestPermissions(
                        activity,
                        arrayOf(android.Manifest.permission.RECORD_AUDIO),
                        9912
                    )
                    Toast.makeText(activity, "Allow microphone access for voice-to-text", Toast.LENGTH_SHORT).show()
                } else {
                    try {
                        val sampleRate = 16000
                        val channelConfig = android.media.AudioFormat.CHANNEL_IN_MONO
                        val audioFormat = android.media.AudioFormat.ENCODING_PCM_16BIT
                        val minBuf = android.media.AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
                        val bufferSize = maxOf(minBuf * 2, 6400)
                        val recorder = android.media.AudioRecord(
                            android.media.MediaRecorder.AudioSource.MIC,
                            sampleRate,
                            channelConfig,
                            audioFormat,
                            bufferSize
                        )
                        if (recorder.state != android.media.AudioRecord.STATE_INITIALIZED) {
                            recorder.release()
                            throw IllegalStateException("AudioRecord failed to initialize")
                        }
                        inlineAudioRecord = recorder
                        inlineLiveBaseText = noticeComposerTextState.value.trim()
                        inlineLiveReceivedAnyTranscript = false
                        inlineFallbackPcmBuffer = java.io.ByteArrayOutputStream()

                        val client = com.shuaib.classmate.services.AIService.createLiveTranscribeClient(
                            onTranscriptUpdate = { finalized, interim ->
                                val combined = listOf(finalized, interim).filter { it.isNotBlank() }.joinToString(" ").trim()
                                if (combined.isNotBlank()) {
                                    inlineLiveReceivedAnyTranscript = true
                                    activity.runOnUiThread {
                                        if (inlineIsRecordingVoice || noticeComposerVoiceState.value == com.shuaib.classmate.ui.notice.VoiceRecordingState.TRANSCRIBING) {
                                            noticeComposerTextState.value = if (inlineLiveBaseText.isEmpty()) combined else "$inlineLiveBaseText $combined"
                                        }
                                    }
                                }
                            },
                            onError = { err ->
                                android.util.Log.w("ClassMateVoice", "Inline Live WS error (fallback ready): $err")
                            }
                        )
                        inlineLiveTranscribeClient = client

                        recorder.startRecording()
                        inlineIsRecordingVoice = true
                        inlineVoiceStartMs = android.os.SystemClock.elapsedRealtime()
                        noticeComposerVoiceState.value = com.shuaib.classmate.ui.notice.VoiceRecordingState.RECORDING
                        noticeComposerVoiceTimer.value = "0:00"
                        noticeComposerVoiceAmp.value = 0.15f

                        inlineVoiceTimerJob?.cancel()
                        inlineVoiceTimerJob = scope.launch {
                            while (inlineIsRecordingVoice) {
                                val secs = ((android.os.SystemClock.elapsedRealtime() - inlineVoiceStartMs) / 1000L).coerceAtLeast(0L)
                                noticeComposerVoiceTimer.value = String.format(java.util.Locale.ENGLISH, "%d:%02d", secs / 60, secs % 60)
                                kotlinx.coroutines.delay(300L)
                            }
                        }

                        inlineLiveStreamJob?.cancel()
                        inlineLiveStreamJob = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            launch {
                                ClassMateAuthApi.restoreSession()
                                client.connect()
                            }
                            val chunk = ByteArray(3200)
                            while (inlineIsRecordingVoice) {
                                val read = recorder.read(chunk, 0, chunk.size)
                                if (read > 0) {
                                    val fb = inlineFallbackPcmBuffer
                                    if (fb != null && fb.size() < 5_000_000) fb.write(chunk, 0, read)
                                    var sumSq = 0.0
                                    var cnt = 0
                                    var idx = 0
                                    while (idx + 1 < read) {
                                        val lo = chunk[idx].toInt() and 0xFF
                                        val hi = chunk[idx + 1].toInt()
                                        val s = (hi shl 8) or lo
                                        sumSq += s.toDouble() * s.toDouble()
                                        cnt++
                                        idx += 2
                                    }
                                    val rms = if (cnt > 0) kotlin.math.sqrt(sumSq / cnt) else 0.0
                                    val norm = ((rms - 250.0) / 6250.0).toFloat().coerceIn(0f, 1f)
                                    noticeComposerVoiceAmp.value = noticeComposerVoiceAmp.value * 0.35f + norm * 0.65f
                                    client.sendPcmChunk(chunk, read)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("ClassMateVoice", "Inline voice start failed: ${e.message}", e)
                        runCatching { inlineAudioRecord?.release() }
                        inlineAudioRecord = null
                        inlineLiveTranscribeClient?.close()
                        inlineLiveTranscribeClient = null
                        inlineIsRecordingVoice = false
                        noticeComposerVoiceState.value = com.shuaib.classmate.ui.notice.VoiceRecordingState.IDLE
                        Toast.makeText(activity, "Could not start microphone recording", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        // Auto-restore saved draft for this batch (Telegram DraftMessage style)
        val draftPrefs = activity.getSharedPreferences("classmate_composer_prefs", android.content.Context.MODE_PRIVATE)
        val currentBatchKey = "draft_notice_${batchId()}"
        if (noticeComposerTextState.value.isBlank()) {
            val savedDraft = draftPrefs.getString(currentBatchKey, "").orEmpty()
            if (savedDraft.isNotBlank()) noticeComposerTextState.value = savedDraft
        }

        val publishInlineTextNotice: () -> Unit = {
            val rawBody = noticeComposerTextState.value.trim()
            val attachmentsSnapshot = noticeComposerAttachments.toList()
            val selectedBatch = batchId()
            if ((rawBody.isNotBlank() || attachmentsSnapshot.isNotEmpty()) && selectedBatch.isNotBlank()) {
                val effectiveBody = rawBody.ifBlank {
                    val fileItems = attachmentsSnapshot.filter { !it.isImage }
                    val imgItems = attachmentsSnapshot.filter { it.isImage }
                    when {
                        fileItems.size == 1 && imgItems.isEmpty() -> fileItems.first().name
                        fileItems.size > 1 -> "Shared ${fileItems.size} files"
                        else -> "Shared ${attachmentsSnapshot.size} photo${if (attachmentsSnapshot.size == 1) "" else "s"}"
                    }
                }
                // Instant clear + clear saved draft so composer is spotless for next notice
                noticeComposerTextState.value = ""
                noticeComposerAttachments.clear()
                draftPrefs.edit().remove("draft_notice_$selectedBatch").apply()
                val isOnlineNow = com.shuaib.classmate.workers.NoticeUploadManager.isOnline(activity)
                noticeComposerUploadStatus.value = if (isOnlineNow) {
                    "" // Live progress renders right inside the outgoing chat bubble!
                } else {
                    "Offline — queued to post when back online"
                }

                scope.launch {
                    try {
                        val destDir = com.shuaib.classmate.workers.NoticeUploadManager.queueDir(activity.applicationContext)
                        val staged = attachmentsSnapshot.map { att ->
                            val copied = ClassMateAuthApi.stageNoticeAttachmentToLocalFile(
                                context = activity.applicationContext,
                                uri = att.uri,
                                fileName = att.name,
                                mimeType = att.mimeType,
                                sizeHint = att.sizeBytes,
                                isImage = att.isImage,
                                destDir = destDir
                            )
                            com.shuaib.classmate.workers.NoticeUploadManager.QueuedAttachment(
                                id = att.id,
                                localPath = copied.file.absolutePath,
                                fileName = copied.fileName,
                                mimeType = copied.mimeType,
                                sizeBytes = copied.sizeBytes,
                                isImage = copied.isImage
                            )
                        }
                        val task = com.shuaib.classmate.workers.NoticeUploadManager.Task(
                            id = java.util.UUID.randomUUID().toString(),
                            batchId = selectedBatch,
                            courseId = null,
                            rawBody = rawBody,
                            effectiveBody = effectiveBody,
                            fallbackTitle = "Batch Notice",
                            clientRequestId = java.util.UUID.randomUUID().toString(),
                            attachments = staged
                        )
                        com.shuaib.classmate.workers.NoticeUploadManager.enqueueTask(activity.applicationContext, task)
                        if (!isOnlineNow) {
                            Toast.makeText(
                                activity,
                                "Offline — queued and will post automatically when back online",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: Exception) {
                        // Restore text only if staging failed before enqueueing
                        if (noticeComposerTextState.value.isBlank() && rawBody.isNotBlank()) {
                            noticeComposerTextState.value = rawBody
                        }
                        noticeComposerUploadStatus.value = ""
                        Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val publishQuickPoll: (String, List<String>, Boolean, Boolean, Int?) -> Unit = { q, opts, isMulti, isAnon, durationHours ->
            val selectedBatch = batchId()
            if (selectedBatch.isNotBlank() && q.isNotBlank() && opts.size >= 2) {
                noticeComposerSubmittingState.value = true
                noticeComposerUploadStatus.value = "Publishing poll…"
                scope.launch {
                    try {
                        val res = ClassMateAuthApi.rpc(
                            "publish_batch_poll",
                            JSONObject()
                                .put("target_batch", selectedBatch)
                                .put("poll_question", q)
                                .put("poll_options", JSONArray(opts))
                                .put("poll_description", "")
                                .put("is_multiple_choice", isMulti)
                                .put("is_anonymous", isAnon)
                                .put("duration_hours", durationHours ?: JSONObject.NULL)
                        )
                        onNoticeCreated(res)
                        Toast.makeText(activity, "Poll published", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e), Toast.LENGTH_LONG).show()
                    } finally {
                        noticeComposerSubmittingState.value = false
                        noticeComposerUploadStatus.value = ""
                    }
                }
            }
        }

        val publishCancellation: (String, String) -> Unit = { offeringId, dateOption ->
            val selectedBatch = batchId()
            if (selectedBatch.isNotBlank() && offeringId.isNotBlank()) {
                noticeComposerSubmittingState.value = true
                noticeComposerUploadStatus.value = "Posting cancellation…"
                scope.launch {
                    try {
                        val changeDate = LocalDate.now().plusDays(if (dateOption == "Tomorrow") 1 else 0).toString()
                        val res = ClassMateAuthApi.rpc(
                            "post_cancellation_notice",
                            JSONObject()
                                .put("target_batch", selectedBatch)
                                .put("target_course", offeringId)
                                .put("change_date", changeDate)
                        )
                        onNoticeCreated(res)
                        Toast.makeText(activity, "Class cancellation posted", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e), Toast.LENGTH_LONG).show()
                    } finally {
                        noticeComposerSubmittingState.value = false
                        noticeComposerUploadStatus.value = ""
                    }
                }
            }
        }

        // Observe persistent background NoticeUploadWorker status & live published/enriched events
        scope.launch {
            com.shuaib.classmate.workers.NoticeUploadManager.status.collect { update ->
                // Only surface the composer chip when truly waiting for internet; live upload % lives in the chat bubble!
                noticeComposerUploadStatus.value = if (update?.isWaitingForNetwork == true) {
                    update.message
                } else {
                    ""
                }
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.NoticeUploadManager.noticePublished.collect { postRes ->
                onNoticeCreated(postRes)
                // Also run a lightweight delta sync (0 extra rows if already patched) so ticks/attachments/resources match DB
                loadNotices(root)
                root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                    val count = rv.adapter?.itemCount ?: 0
                    if (count > 0) rv.smoothScrollToPosition(count - 1)
                }
                Toast.makeText(activity, "Notice posted", Toast.LENGTH_SHORT).show()
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.NoticeUploadManager.noticeEnriched.collect {
                // Triggers true updated_at delta sync — fetches ONLY the enriched notice row!
                loadNotices(root)
            }
        }
        // Live optimistic outgoing bubbles for in-flight Notice & Course Material uploads (Telegram-style parallel!)
        scope.launch {
            com.shuaib.classmate.workers.NoticeUploadManager.pendingTasks.collect {
                renderNoticeFeed(root)
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.NoticeUploadManager.taskProgress.collect { progressMap ->
                if (progressMap.isEmpty()) return@collect
                root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                    val adp = rv.adapter as? com.shuaib.classmate.notices.NoticeFeedAdapter ?: return@let
                    val anyChanged = adp.currentList.any { row ->
                        row is com.shuaib.classmate.notices.NoticeFeedRow.NoticeCard && (row.model.isUploading || row.model.isUploadFailed)
                    }
                    if (anyChanged) renderNoticeFeed(root)
                }
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.LibraryUploadManager.pendingTasks.collect {
                renderNoticeFeed(root)
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.LibraryUploadManager.taskProgress.collect { progressMap ->
                if (progressMap.isEmpty()) return@collect
                root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                    val adp = rv.adapter as? com.shuaib.classmate.notices.NoticeFeedAdapter ?: return@let
                    val anyChanged = adp.currentList.any { row ->
                        row is com.shuaib.classmate.notices.NoticeFeedRow.NoticeCard && (row.model.isUploading || row.model.isUploadFailed)
                    }
                    if (anyChanged) renderNoticeFeed(root)
                }
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.LibraryUploadManager.completedNotices.collect { noticeJson ->
                // Zero-latency sender patch: insert the exact notice returned by action="finish"
                onNoticeCreated(noticeJson)
            }
        }
        scope.launch {
            com.shuaib.classmate.workers.LibraryUploadManager.completedEvents.collect {
                // True updated_at delta sync (zero delay hacks, zero cursor wipe)
                loadNotices(root)
            }
        }
        // Lightweight foreground-only delta heartbeat (3s, only while Notices is active & attached).
        // Guarantees live arrival even during FCM cold-start spikes (e.g. 12s) or OEM throttling.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(3_000L)
                if (active(root) && root.isShown) {
                    loadNoticesDeltaSilent(root)
                }
            }
        }
        // Keep embedded Test cards in Notices 100% live-synced when AssessmentRepository finishes loading
        scope.launch {
            com.shuaib.classmate.repositories.AssessmentRepository.getInstance(activity).assessmentsFlow.collect {
                root.findViewById<RecyclerView>(R.id.rvNotices)?.let { rv ->
                    val adp = rv.adapter as? com.shuaib.classmate.notices.NoticeFeedAdapter ?: return@let
                    adp.currentList.forEachIndexed { idx, row ->
                        if (row is com.shuaib.classmate.notices.NoticeFeedRow.NoticeCard && !row.model.assessmentId.isNullOrBlank()) {
                            adp.notifyItemChanged(idx)
                        }
                    }
                }
            }
        }
        // Resume any pending notices from a previous offline session automatically
        if (com.shuaib.classmate.workers.NoticeUploadManager.getPendingTasks(activity).isNotEmpty()) {
            com.shuaib.classmate.workers.NoticeUploadWorker.enqueue(activity)
        }

        composeView.setContent {
            val isDark = com.shuaib.classmate.utils.AppPreferences(activity).isAppInDarkMode(activity)
            com.shuaib.classmate.ui.notice.NoticeIntegratedComposer(
                visible = noticeComposerVisibleState.value,
                messageText = noticeComposerTextState.value,
                onMessageChange = { newText ->
                    noticeComposerTextState.value = newText
                    val bKey = "draft_notice_${batchId()}"
                    if (newText.isBlank()) draftPrefs.edit().remove(bKey).apply()
                    else draftPrefs.edit().putString(bKey, newText).apply()
                },
                attachments = noticeComposerAttachments,
                onRemoveAttachment = { id -> noticeComposerAttachments.removeAll { it.id == id } },
                uploadStatusText = noticeComposerUploadStatus.value,
                voiceState = noticeComposerVoiceState.value,
                voiceTimerText = noticeComposerVoiceTimer.value,
                voiceAmplitude = noticeComposerVoiceAmp.value,
                isSubmitting = noticeComposerSubmittingState.value,
                availableCourses = noticeComposerCourses.value,
                onLoadCoursesRequested = { refreshInlineComposerCourses() },
                onSendNotice = publishInlineTextNotice,
                onVoiceClick = toggleVoiceDictation,
                onAttachPhoto = { (activity as? ClassMateAuthActivity)?.pickInlineNoticePhotos() },
                onAttachFile = { (activity as? ClassMateAuthActivity)?.pickInlineNoticeFile() },
                onAddCourseMaterial = {
                    pendingCourseMaterialNoticeRefresh = true
                    onUpload()
                },
                onPostAssessment = { openPostTestSheetInNotices() },
                triggerQuickPollSheet = triggerInlinePollSheet.value,
                onQuickPollSheetOpened = { triggerInlinePollSheet.value = false },
                triggerCancelClassSheet = triggerInlineCancelSheet.value,
                onCancelClassSheetOpened = { triggerInlineCancelSheet.value = false },
                onPanelOpenChange = { panelOpen ->
                    val fab = root.findViewById<View>(R.id.btnSpeedDialFab)
                    val rv = root.findViewById<RecyclerView>(R.id.rvNotices)
                    fab?.tag = if (panelOpen) "panel_open" else null
                    if (panelOpen) {
                        fab?.animate()?.cancel()
                        fab?.visibility = View.GONE
                    } else if (rv?.canScrollVertically(1) == true) {
                        fab?.visibility = View.VISIBLE
                        fab?.alpha = 1f
                        fab?.scaleX = 1f
                        fab?.scaleY = 1f
                    }
                },
                onSubmitQuickPoll = publishQuickPoll,
                onSubmitCancellation = publishCancellation,
                isDark = isDark
            )

            if (showInPlacePostTestSheet.value) {
                val bId = batchId().ifBlank {
                    ClassMateAcademicCache.home(activity)?.optString("batch").orEmpty().ifBlank {
                        ClassMateAuthApi.notificationIdentity()?.optString("batch_id").orEmpty()
                    }
                }
                val repo = androidx.compose.runtime.remember {
                    com.shuaib.classmate.repositories.AssessmentRepository.getInstance(activity)
                }
                val coursesForSheet = androidx.compose.runtime.remember(librarySnapshot, noticeComposerCourses.value) {
                    buildAssessmentCourseChoices(bId)
                }
                com.shuaib.classmate.ui.assessment.PostAssessmentBottomSheet(
                    initialAssessment = null,
                    currentBatchId = bId,
                    availableCourses = coursesForSheet,
                    routineLookup = { courseOfferingId, dayOfWeek ->
                        lookupRoutineForAssessment(bId, courseOfferingId, dayOfWeek)
                    },
                    onDismiss = { showInPlacePostTestSheet.value = false },
                    onSubmit = { item, alsoPostNotice ->
                        repo.saveAssessment(
                            item = item,
                            targetBatchId = bId,
                            alsoPostNotice = alsoPostNotice
                        ).getOrThrow()
                        if (!alsoPostNotice && bId.isNotBlank()) {
                            scope.launch(Dispatchers.IO) {
                                com.shuaib.classmate.utils.NotificationSender.sendToBatch(
                                    batchId = bId,
                                    title = "New ${item.assessmentType.displayName}: ${item.courseCode}",
                                    message = "${item.title} — Due ${item.getFormattedDate()} ${item.deadlineTime}",
                                    type = "assignment"
                                )
                            }
                        } else if (alsoPostNotice) {
                            noticeSyncedAt = 0L
                            com.shuaib.classmate.notices.NoticeDeltaStore.clearSyncCursor(activity, bId)
                            withContext(Dispatchers.Main) {
                                loadNotices(root, forceFull = true)
                            }
                        }
                    },
                    isDark = isDark
                )
            }
        }
    }

    private fun loadNotices(root: View, preserveOlder: Boolean = false, forceFull: Boolean = false): Unit = launch(root) {
        val refresh = root.v<SwipeRefreshLayout>(R.id.swipeRefresh)
        val selectedBatch = batchId()
        val shimmer = root.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerView)

        if (!ClassMateAcademicCache.online(activity)) {
            refresh.isRefreshing = false
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            restoreNoticeCache()
            renderNoticeFeed(root)
            return@launch
        }



        val request = ++noticeRequest



        noticeLoadingOlder=false; noticeOlderError=false



        val countToFetch = if (preserveOlder && noticeFeed.isNotEmpty()) maxOf(noticePageSize, minOf(noticeFeed.size, 50)) else noticePageSize



        val older=if(preserveOlder && noticeBatch==selectedBatch) noticeFeed.drop(countToFetch)+noticeOfflineTail else emptyList()



        val previousHasMore=noticeHasMore



        if (noticeFeed.isEmpty() || noticeBatch != selectedBatch) {
            restoreNoticeCache()
            if (noticeFeed.isNotEmpty()) {
                renderNoticeFeed(root)
                shimmer?.stopShimmer()
                shimmer?.visibility = View.GONE
                root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
            } else {
                shimmer?.visibility = View.VISIBLE
                shimmer?.startShimmer()
                root.v<View>(R.id.emptyNoticeState).visibility = View.GONE
                root.v<View>(R.id.rvNotices).visibility = View.GONE
            }
        } else {
            if (!refresh.isRefreshing) {
                refresh.isRefreshing = true
            }
        }



        try {
            val deltaMeta = if (!forceFull && !preserveOlder && !refresh.isRefreshing && noticeFeed.isNotEmpty() && noticeBatch == selectedBatch) {
                com.shuaib.classmate.notices.NoticeDeltaStore.getSyncMeta(activity, selectedBatch)
            } else null
            var useDeltaSync = deltaMeta != null &&
                (System.currentTimeMillis() - deltaMeta.lastFullSyncMs) < 15L * 60L * 1000L

            val deltaSelect = "select=id,title,body,published_at,updated_at,deleted_at,semester_course_id,author_id,resource_id,class_change_id,poll_id"
            val safeSelect = "select=id,title,body,published_at,semester_course_id,author_id,resource_id,class_change_id,poll_id"
            val rawRows = if (useDeltaSync) {
                val deltaRes = runCatching {
                    val encodedCursor = java.net.URLEncoder.encode(deltaMeta!!.lastSyncedAt, "UTF-8")
                    rows(ClassMateAuthApi.rows("notices",
                        "$deltaSelect&batch_id=eq.$selectedBatch${teacherNoticeFilter()}&updated_at=gt.$encodedCursor&order=updated_at.asc&limit=$countToFetch"))
                }
                if (deltaRes.isSuccess) {
                    deltaRes.getOrThrow()
                } else {
                    useDeltaSync = false
                    rows(ClassMateAuthApi.rows("notices",
                        "$safeSelect&batch_id=eq.$selectedBatch${teacherNoticeFilter()}&order=published_at.desc,id.desc&limit=$countToFetch"))
                }
            } else {
                runCatching {
                    rows(ClassMateAuthApi.rows("notices",
                        "$deltaSelect&batch_id=eq.$selectedBatch${teacherNoticeFilter()}&deleted_at=is.null&order=published_at.desc,id.desc&limit=$countToFetch"))
                }.getOrElse {
                    rows(ClassMateAuthApi.rows("notices",
                        "$safeSelect&batch_id=eq.$selectedBatch${teacherNoticeFilter()}&order=published_at.desc,id.desc&limit=$countToFetch"))
                }
            }

            // Separate soft-deleted rows returned by delta sync from active rows
            val deletedIds = rawRows.filter { !it.isNull("deleted_at") && it.optString("deleted_at").isNotBlank() && it.optString("deleted_at") != "null" }
                .mapNotNull { it.optString("id").takeIf { id -> id.isNotBlank() } }
            val visible = rawRows.filter { it.isNull("deleted_at") || it.optString("deleted_at").isBlank() || it.optString("deleted_at") == "null" }

            if (!active(root) || request != noticeRequest || selectedBatch != batchId()) return@launch

            if (deletedIds.isNotEmpty()) {
                val delSet = deletedIds.toSet()
                noticeFeed = noticeFeed.filterNot { it.optString("id") in delSet }
                com.shuaib.classmate.notices.NoticeDeltaStore.deleteByIdsAsync(activity, deletedIds)
            }

            if (useDeltaSync && visible.isEmpty()) {
                noticeSyncedAt = android.os.SystemClock.elapsedRealtime()
                if (deletedIds.isNotEmpty()) renderNoticeFeed(root)
                return@launch
            }

            noticeBatch = selectedBatch

            if (useDeltaSync) {
                val changedIds = visible.map { it.optString("id") }.toSet()
                noticeFeed = (visible + noticeFeed.filter { it.optString("id") !in changedIds })
                    .distinctBy { it.optString("id") }
                    .sortedWith(compareByDescending<JSONObject> { it.optString("published_at") }.thenByDescending { it.optString("id") })
            } else {
                noticeFeed = (visible + if (visible.isNotEmpty()) older else emptyList()).distinctBy { it.optString("id") }
                    .sortedWith(compareByDescending<JSONObject> { it.optString("published_at") }.thenByDescending { it.optString("id") })
                noticeOfflineTail = emptyList()
                noticeHasMore = if (older.isNotEmpty() && visible.isNotEmpty()) previousHasMore else visible.size == countToFetch
            }

            val detailsMap: Map<String, List<JSONObject>> = if (visible.isEmpty()) {
                emptyMap()
            } else {
                val details = ClassMateAuthApi.rpc("notice_feed_details", JSONObject().put("target_ids", JSONArray(visible.map { it.getString("id") })))
                rows(details.optJSONArray("resources") ?: org.json.JSONArray()).forEach { noticeResources[it.getString("notice_id")] = it }
                listOf("engagement", "authors", "reads", "previews", "polls", "attachments").associateWith { key ->
                    rows(details.optJSONArray(key) ?: JSONArray())
                }
            }

            if (!active(root) || request != noticeRequest || selectedBatch != batchId()) return@launch

            val attachments = detailsMap["attachments"] ?: emptyList()
            val previews = detailsMap["previews"] ?: emptyList()
            val polls = detailsMap["polls"] ?: emptyList()
            val engagement = detailsMap["engagement"] ?: emptyList()
            val authors = detailsMap["authors"] ?: emptyList()
            val reads = detailsMap["reads"] ?: emptyList()

            attachments.groupBy { it.getString("notice_id") }.forEach { (id, atts) -> noticeAttachments[id] = atts }
            previews.groupBy { it.getString("notice_id") }.forEach { (id, readers) -> noticeReaderPreviews[id] = readers }

            polls.forEach { noticePolls[it.getString("notice_id")] = it }

            engagement.forEach { noticeStates[it.getString("notice_id")] = it }

            authors.forEach { noticeAuthors[it.getString("notice_id")] = it }



            reads.forEach {



                noticeReadCounts[it.getString("notice_id")] = it



                if (it.optBoolean("read_by_me")) noticeReadSent.add(it.getString("notice_id"))



            }



            noticeSyncedAt=android.os.SystemClock.elapsedRealtime()
            com.shuaib.classmate.notices.NoticeDeltaStore.upsertAsync(
                context = activity,
                batchId = selectedBatch,
                notices = visible,
                authors = noticeAuthors,
                states = noticeStates,
                reads = noticeReadCounts,
                previews = noticeReaderPreviews,
                polls = noticePolls,
                attachments = noticeAttachments,
                translations = noticeTranslations,
                markFullSync = !useDeltaSync
            )
            saveNoticeCache()

            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
            renderNoticeFeed(root)

        } catch (e: Exception) {
            if (noticeFeed.isEmpty() || noticeBatch != selectedBatch) {
                restoreNoticeCache()
            }
            if (active(root)) {
                shimmer?.stopShimmer()
                shimmer?.visibility = View.GONE
                root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
                renderNoticeFeed(root)
            }
            if (noticeFeed.isEmpty()) throw e
        } finally {
            refresh.isRefreshing = false
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            root.v<View>(R.id.rvNotices).visibility = View.VISIBLE
            checkUnreadNoticesIsland(root)
        }



    }







    private fun loadOlderNotices(root: View) {



        if(!active(root) || noticeLoadingOlder || !noticeHasMore || noticeFeed.isEmpty()) return



        val online=ClassMateAcademicCache.online(activity)



        if(!online && noticeOfflineTail.isEmpty()) return



        val request=noticeRequest; val batch=batchId()
        val cursor = noticeFeed.minWithOrNull(
            compareBy<JSONObject> { parseNoticeEpochMillis(it) }.thenBy { it.optString("id") }
        ) ?: noticeFeed.lastOrNull() ?: return
        val rawTs = cursor.optString("published_at").ifBlank { cursor.optString("created_at") }.ifBlank { null } ?: return
        val id = cursor.optString("id").ifBlank { return }

        noticeLoadingOlder=true; noticeOlderError=false; renderNoticeFeed(root)

        launch(root) {

            try {

                val page=if(!online) noticeOfflineTail.take(noticePageSize) else {

                    val timestamp=java.net.URLEncoder.encode(rawTs,"UTF-8")



                    rows(ClassMateAuthApi.rows("notices","select=id,title,body,published_at,semester_course_id,author_id,resource_id,class_change_id,poll_id"+



                        "&batch_id=eq.$batch${teacherNoticeFilter()}&or=(published_at.lt.$timestamp,and(published_at.eq.$timestamp,id.lt.$id))&order=published_at.desc,id.desc&limit=$noticePageSize"))



                }



                if(!active(root) || request!=noticeRequest || batch!=batchId()) return@launch



                // Fetch authors/avatars/reads/details BEFORE committing the older page so receiver avatars,
                // sender names, tails and seen counts render atomically without flashing.
                var detailsApplied = false
                if (online && page.isNotEmpty()) {
                    runCatching {
                        val details = ClassMateAuthApi.rpc("notice_feed_details", JSONObject().put("target_ids", JSONArray(page.map { it.getString("id") })))
                        rows(details.optJSONArray("resources") ?: JSONArray()).forEach { noticeResources[it.getString("notice_id")] = it }
                        rows(details.optJSONArray("attachments") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (nid, atts) -> noticeAttachments[nid] = atts }
                        rows(details.optJSONArray("engagement") ?: JSONArray()).forEach { noticeStates[it.getString("notice_id")] = it }
                        rows(details.optJSONArray("polls") ?: JSONArray()).forEach { noticePolls[it.getString("notice_id")] = it }
                        rows(details.optJSONArray("authors") ?: JSONArray()).forEach { noticeAuthors[it.getString("notice_id")] = it }
                        rows(details.optJSONArray("reads") ?: JSONArray()).forEach { noticeReadCounts[it.getString("notice_id")] = it; if (it.optBoolean("read_by_me")) noticeReadSent.add(it.getString("notice_id")) }
                        rows(details.optJSONArray("previews") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (nid, readers) -> noticeReaderPreviews[nid] = readers }
                        detailsApplied = true
                    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                }

                if(!active(root) || request!=noticeRequest || batch!=batchId()) return@launch

                noticeFeed=(noticeFeed+page).distinctBy { it.optString("id") }



                if(!online) noticeOfflineTail=noticeOfflineTail.drop(page.size)



                noticeHasMore=if(online) page.size==noticePageSize else noticeOfflineTail.isNotEmpty()



                saveNoticeCache(); renderNoticeFeed(root)



                if(online && page.isNotEmpty() && !detailsApplied) {



                    val details=ClassMateAuthApi.rpc("notice_feed_details",JSONObject().put("target_ids",JSONArray(page.map { it.getString("id") })))



                    if(!active(root) || request!=noticeRequest || batch!=batchId()) return@launch



                    rows(details.optJSONArray("resources") ?: org.json.JSONArray()).forEach { noticeResources[it.getString("notice_id")] = it }
                    rows(details.optJSONArray("attachments") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (id, atts) -> noticeAttachments[id] = atts }
                    rows(details.optJSONArray("engagement") ?: JSONArray()).forEach { noticeStates[it.getString("notice_id")]=it }

                    rows(details.optJSONArray("polls") ?: JSONArray()).forEach { noticePolls[it.getString("notice_id")]=it }

                    rows(details.optJSONArray("authors") ?: JSONArray()).forEach { noticeAuthors[it.getString("notice_id")]=it }



                    rows(details.optJSONArray("reads") ?: JSONArray()).forEach { noticeReadCounts[it.getString("notice_id")]=it; if(it.optBoolean("read_by_me")) noticeReadSent.add(it.getString("notice_id")) }



                    rows(details.optJSONArray("previews") ?: JSONArray()).groupBy { it.getString("notice_id") }.forEach { (id,readers) -> noticeReaderPreviews[id]=readers }



                    saveNoticeCache()



                }



            } catch(e: Exception) {



                if(request==noticeRequest && active(root)) noticeOlderError=true



            } finally {



                if(request==noticeRequest) { noticeLoadingOlder=false; if(active(root)) renderNoticeFeed(root) }



            }



        }



    }







    private fun saveNoticeCache() {
        val bId = batchId().ifBlank {
            ClassMateAcademicCache.home(activity)?.optString("batch").orEmpty().ifBlank {
                ClassMateAuthApi.notificationIdentity()?.optString("batch_id").orEmpty()
            }
        }
        if (bId.isBlank()) return
        val pId = profile().optString("id").ifBlank { "default_user" }

        val combinedFeed = (noticeFeed + noticeOfflineTail)
            .distinctBy { it.optString("id") }
            .sortedWith(compareByDescending<JSONObject> { it.optString("published_at").ifBlank { it.optString("created_at") } }.thenByDescending { it.optString("id") })
            .take(150)

        NoticeCacheStore.saveCache(
            context = activity,
            userId = pId,
            batchId = bId,
            notices = combinedFeed,
            authors = noticeAuthors,
            states = noticeStates,
            reads = noticeReadCounts,
            previews = noticeReaderPreviews,
            polls = noticePolls,
            attachments = noticeAttachments,
            translations = noticeTranslations,
            hasMore = noticeHasMore
        )
    }

    private fun restoreNoticeCache() {
        noticeFeed = emptyList(); noticeStates.clear(); noticeAuthors.clear(); noticeReadCounts.clear(); noticeReaderPreviews.clear(); noticePolls.clear(); noticeResources.clear(); noticeAttachments.clear()
        noticeOfflineTail = emptyList(); noticeHasMore = false; noticeLoadingOlder = false; noticeOlderError = false
        noticeReadSent.clear(); translatingNoticeIds.clear()

        val bId = batchId().ifBlank {
            ClassMateAcademicCache.home(activity)?.optString("batch").orEmpty().ifBlank {
                ClassMateAuthApi.notificationIdentity()?.optString("batch_id").orEmpty()
            }
        }.ifBlank {
            activity.filesDir.listFiles()?.firstOrNull { it.name.startsWith("notices_cache_") && it.name.endsWith(".json") }?.let { file ->
                val parts = file.name.removePrefix("notices_cache_").removeSuffix(".json").split("_")
                parts.getOrNull(1)
            }.orEmpty()
        }
        if (bId.isBlank()) return
        noticeBatch = bId

        val pId = profile().optString("id").ifBlank { "default_user" }
        val cachedPayload = com.shuaib.classmate.notices.NoticeDeltaStore.loadSnapshot(activity, bId)
            ?: NoticeCacheStore.readCache(activity, pId, bId)
            ?: NoticeCacheStore.readCache(activity, "default_user", bId)

        if (cachedPayload != null) {
            val cached = cachedPayload.notices
            if (!ClassMateAcademicCache.online(activity)) {
                noticeFeed = cached
                noticeOfflineTail = emptyList()
                noticeHasMore = false
            } else {
                noticeFeed = cached.take(noticePageSize)
                noticeOfflineTail = cached.drop(noticePageSize)
                noticeHasMore = noticeOfflineTail.isNotEmpty() || cachedPayload.hasMore
            }
            noticeStates.putAll(cachedPayload.states)
            noticeAuthors.putAll(cachedPayload.authors)
            noticeReadCounts.putAll(cachedPayload.reads)
            noticeReaderPreviews.putAll(cachedPayload.previews)
            noticePolls.putAll(cachedPayload.polls)
            noticeAttachments.putAll(cachedPayload.attachments)
            noticeTranslations.putAll(cachedPayload.translations)
            return
        }

        // Legacy fallback to SharedPreferences if file cache does not exist yet
        val allPrefs = activity.getSharedPreferences("classmate_academic_cache_${BuildConfig.CLASSMATE_ENV}", Context.MODE_PRIVATE).all
        val matchingKey = if (bId.isNotBlank()) allPrefs.keys.firstOrNull { it.endsWith(":$bId:notices") } else null
            ?: allPrefs.keys.firstOrNull { it.endsWith(":notices") }
        val data = matchingKey?.let { key -> runCatching { JSONObject(allPrefs[key] as String) }.getOrNull() } ?: return

        val cached = rows(data.optJSONArray("feed") ?: JSONArray())
        if (!ClassMateAcademicCache.online(activity)) {
            noticeFeed = cached
            noticeOfflineTail = emptyList()
            noticeHasMore = false
        } else {
            noticeFeed = cached.take(noticePageSize)
            noticeOfflineTail = cached.drop(noticePageSize)
            noticeHasMore = noticeOfflineTail.isNotEmpty() || data.optBoolean("has_more", cached.size >= noticePageSize)
        }

        fun restore(name: String, map: MutableMap<String, JSONObject>) {
            val json = data.optJSONObject(name) ?: return
            json.keys().forEach { id -> json.optJSONObject(id)?.let { map[id] = it } }
        }

        restore("states", noticeStates)
        restore("authors", noticeAuthors)
        restore("reads", noticeReadCounts)
        restore("polls", noticePolls)
        restore("resources", noticeResources)
    }







    private fun teacherNoticeFilter() = if(profile().optString("role")=="teacher") "&author_id=eq.${profile().optString("id")}" else ""







    private fun renderNoticeFeed(root: View) {



        if (!root.isAttachedToWindow) return



        val search = root.v<EditText>(R.id.etNoticeSearch).text.toString().trim()



        text(root, R.id.tvNoticeSubtitle, "${noticeFeed.size}${if(noticeHasMore) "+" else ""} updates · ${if (ClassMateAcademicCache.online(activity)) "Pull to refresh" else "Offline · Last synced"}")



        val filtered = noticeFeed.filter { (profile().optString("role")!="teacher" || it.optString("author_id")==profile().optString("id")) && (search.isBlank() ||
            it.optString("title").contains(search, true) || it.optString("body").contains(search, true)) }



            .sortedWith(compareByDescending<JSONObject> {



                noticeStates[it.optString("id")]?.optBoolean("is_pinned") == true



            }.thenByDescending { it.optString("published_at") })



        if (filtered.isEmpty()) {
            val role = profile().optString("role")
            val canPost = role in setOf("admin", "teacher") || profile().optBoolean("is_cr")
            val btnReset = root.findViewById<TextView>(R.id.btnEmptyReset)
            val btnPost = root.findViewById<TextView>(R.id.btnEmptyPost)
            if (search.isNotBlank()) {
                text(root, R.id.tvEmptyTitle, "No matching notices")
                text(root, R.id.tvEmptySubtitle, "No notices matched \"$search\".")
                btnReset?.apply {
                    visibility = View.VISIBLE
                    text = "Clear Search"
                    setOnClickListener { root.v<EditText>(R.id.etNoticeSearch).setText("") }
                }
                btnPost?.visibility = View.GONE
            } else {
                btnReset?.visibility = View.GONE
                if (role == "teacher") {
                    text(root, R.id.tvEmptyTitle, "You haven’t posted any notices")
                    text(root, R.id.tvEmptySubtitle, "Try posting your first course notice!")
                } else if (canPost) {
                    text(root, R.id.tvEmptyTitle, "No notices posted yet")
                    text(root, R.id.tvEmptySubtitle, "Post an announcement, class update, or exam alert for your batch.")
                } else {
                    text(root, R.id.tvEmptyTitle, "No notices yet")
                    text(root, R.id.tvEmptySubtitle, "Class updates and announcements from your CR and teachers will appear here.")
                }
                btnPost?.apply {
                    visibility = if (canPost) View.VISIBLE else View.GONE
                    setOnClickListener { onPostNotice() }
                }
            }
        }



        noticeVisibleIds = filtered.map { it.optString("id") }



        noticeHeaderOffset = if (filtered.isEmpty()) 0 else 1



        val isShimmering = root.findViewById<View>(R.id.shimmerView)?.visibility == View.VISIBLE
        root.v<View>(R.id.emptyNoticeState).visibility = if (!isShimmering && filtered.isEmpty() && !noticeHasMore && !noticeLoadingOlder) View.VISIBLE else View.GONE

        val list = root.v<RecyclerView>(R.id.rvNotices)
        list.visibility = if (isShimmering && filtered.isEmpty()) View.GONE else View.VISIBLE

        list.setItemViewCacheSize(32)
        list.recycledViewPool.setMaxRecycledViews(NoticeFeedAdapter.VIEW_TYPE_NOTICE, 32)
        list.recycledViewPool.setMaxRecycledViews(NoticeFeedAdapter.VIEW_TYPE_DATE_HEADER, 16)
        list.setHasFixedSize(true)
        (list.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false

        if (list.layoutManager == null) {
            list.layoutManager = com.shuaib.classmate.ui.SafeLinearLayoutManager(activity).apply {
                stackFromEnd = true
                isItemPrefetchEnabled = true
                initialPrefetchItemCount = 6
            }
        }
        val minBottomPad = ((if (profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")) 192 else 124) * activity.resources.displayMetrics.density).toInt()
        if (list.paddingBottom < minBottomPad) {
            list.setPadding(list.paddingLeft, list.paddingTop, list.paddingRight, minBottomPad)
        }



        val callbacks = object : NoticeCardCallbacks {
            override fun onCardClick(model: NoticePresentationModel) {
                val id = model.id
                if (id in expandedNoticeIds) expandedNoticeIds.remove(id) else expandedNoticeIds.add(id)
                renderNoticeFeed(root)
            }

            override fun onOptionsClick(model: NoticePresentationModel, anchor: View) {
                showNoticeActions(root, model.rawJson, anchor)
            }

            override fun onOpenAssessment(assessmentId: String) {
                openAssessmentBottomSheetInPlace(assessmentId)
            }

            override fun onOpenFile(attachment: NoticeAttachmentItem) {
                onOpenFileWithProgress(attachment) {}
            }

            override fun onOpenFileWithProgress(attachment: NoticeAttachmentItem, onDone: () -> Unit) {
                val rawUrl = attachment.url.trim()
                if (rawUrl.isBlank()) {
                    Toast.makeText(activity, "Attachment URL is unavailable", Toast.LENGTH_SHORT).show()
                    onDone()
                    return
                }
                val uri = Uri.parse(rawUrl)
                if (uri.scheme.equals("content", ignoreCase = true)) {
                    runCatching {
                        val mime = com.shuaib.classmate.notices.NoticeFileDownloader.resolveMimeType(
                            attachment.fileName,
                            attachment.fileType
                        )
                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        activity.startActivity(Intent.createChooser(viewIntent, "Open ${attachment.fileName}"))
                    }.onFailure { e ->
                        Toast.makeText(activity, "Cannot open file: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                    onDone()
                    return
                }
                scope.launch {
                    try {
                        com.shuaib.classmate.notices.NoticeFileDownloader.downloadAndOpen(
                            context = activity,
                            downloadUrl = rawUrl,
                            suggestedFileName = attachment.fileName.ifBlank { "Notice_Attachment.pdf" },
                            declaredMime = attachment.fileType
                        )
                    } catch (e: Exception) {
                        Toast.makeText(activity, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                    } finally {
                        onDone()
                    }
                }
            }

            override fun onOpenProtectedResource(resourceId: String) {
                onOpenProtectedResourceWithMeta(resourceId, "", null) {}
            }

            override fun onOpenProtectedResourceWithMeta(
                resourceId: String,
                fallbackTitle: String,
                fallbackFileType: String?,
                onDone: () -> Unit
            ) {
                val matched = noticeResources.values.firstOrNull {
                    it.optString("resource_id") == resourceId || it.optString("id") == resourceId
                }
                val payload = JSONObject().put("id", resourceId)
                matched?.optString("link_url")?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let {
                    payload.put("link_url", it)
                }
                val resolvedTitle = matched?.optString("title")?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                    ?: fallbackTitle.takeIf { it.isNotBlank() }
                resolvedTitle?.let { payload.put("title", it) }
                val resolvedExt = matched?.optString("file_type")?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                    ?: fallbackFileType?.takeIf { it.isNotBlank() }
                resolvedExt?.let { payload.put("file_type", it) }
                matched?.optString("mime_type")?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let {
                    payload.put("mime_type", it)
                }
                openFile(payload, onDone)
            }

            override fun onOpenImages(imageUrls: List<String>, initialIndex: Int) {
                val intent = Intent(activity, ImageViewerActivity::class.java).apply {
                    putStringArrayListExtra(ImageViewerActivity.EXTRA_IMAGE_URLS, ArrayList(imageUrls))
                    putExtra(ImageViewerActivity.EXTRA_INITIAL_POSITION, initialIndex)
                }
                activity.startActivity(intent)
            }

            override fun onTranslateClick(model: NoticePresentationModel) {
                handleNoticeTranslate(root, model)
            }

            override fun onLikeClick(model: NoticePresentationModel) {
                setNoticeReaction(root, null, model.id, "❤️")
            }

            override fun onReactClick(model: NoticePresentationModel, emoji: String) {
                setNoticeReaction(root, null, model.id, emoji)
            }

            override fun onCommentClick(model: NoticePresentationModel) {
                showNoticeComments(root, null, model.rawJson)
            }

            override fun onShareClick(model: NoticePresentationModel) {
                shareNotice(model.rawJson)
            }

            override fun onReadReceiptsClick(model: NoticePresentationModel) {
                showNoticeReadReceipts(root, model.rawJson)
            }

            override fun onPollVoteClick(noticeId: String, pollId: String, optionId: String) {
                handlePollVote(root, noticeId, pollId, optionId)
            }

            override fun onPollViewVotesClick(noticeId: String, pollId: String) {
                val pollData = noticePolls[noticeId] ?: return
                showPollVotesSheet(root, pollData)
            }

            override fun onEditClick(model: NoticePresentationModel) {
                editNotice(root, model.rawJson)
            }

            override fun onPinClick(model: NoticePresentationModel) {
                val state = noticeStates[model.id]
                val isPinned = state?.optBoolean("is_pinned") == true || model.rawJson.optBoolean("is_pinned")
                togglePinNotice(root, model.rawJson, !isPinned)
            }

            override fun onDeleteClick(model: NoticePresentationModel) {
                deleteNotice(root, model.rawJson)
            }

            override fun onReminderClick(model: NoticePresentationModel, anchor: View) {
                showReminderOptions(root, anchor, model.rawJson)
            }

            override fun onCancelUploadClick(model: NoticePresentationModel) {
                val id = model.id
                when {
                    id.startsWith("optimistic_lib_") -> {
                        val taskId = id.removePrefix("optimistic_lib_")
                        com.shuaib.classmate.workers.LibraryUploadManager.cancelTask(activity.applicationContext, taskId)
                        Toast.makeText(activity, "Material upload cancelled", Toast.LENGTH_SHORT).show()
                    }
                    id.startsWith("optimistic_") -> {
                        val taskId = id.removePrefix("optimistic_")
                        com.shuaib.classmate.workers.NoticeUploadManager.cancelTask(activity.applicationContext, taskId)
                        Toast.makeText(activity, "Notice upload cancelled", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            override fun onRetryUploadClick(model: NoticePresentationModel) {
                val id = model.id
                when {
                    id.startsWith("optimistic_lib_") -> {
                        val taskId = id.removePrefix("optimistic_lib_")
                        com.shuaib.classmate.workers.LibraryUploadManager.retryTask(activity.applicationContext, taskId)
                        Toast.makeText(activity, "Retrying material upload…", Toast.LENGTH_SHORT).show()
                    }
                    id.startsWith("optimistic_") -> {
                        val taskId = id.removePrefix("optimistic_")
                        com.shuaib.classmate.workers.NoticeUploadManager.retryTask(activity.applicationContext, taskId)
                        Toast.makeText(activity, "Retrying notice upload…", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        val adapter = (list.adapter as? NoticeFeedAdapter) ?: NoticeFeedAdapter(
            callbacks = callbacks,
            onRetryPaging = { loadOlderNotices(root) }
        ).also {
            list.adapter = it
            list.addItemDecoration(com.shuaib.classmate.notices.NoticeStickyAvatarDecoration(it))
            val decoration = com.shuaib.classmate.notices.NoticeStickyDateDecoration(it)
            list.addItemDecoration(decoration)
            decoration.attachToRecyclerView(list)
            noticeStickyDecoration = decoration
        }

        val pId = profile().optString("id")
        val currentRole = profile().optString("role")
        val isCr = profile().optBoolean("is_cr")
        adapter.currentUserId = pId
        adapter.isAdminUser = currentRole == "admin"
        adapter.isCrOrTeacher = currentRole == "teacher" || isCr

        // WhatsApp order: paging footer at TOP, oldest first, newest at BOTTOM (pinned notices stay chronological)
        val chronological = filtered.sortedWith(
            compareBy<JSONObject> { parseNoticeEpochMillis(it) }
                .thenBy { it.optString("id") }
        )
        val todayLocal = LocalDate.now(ZoneId.systemDefault())
        val groupingInputs = chronological.map { item ->
                val rawDate = item.optString("published_at").ifBlank { item.optString("created_at") }
                val localDate = noticeLocalDate(rawDate)
                val sectionTitle = com.shuaib.classmate.notices.NoticeStickyDatePolicy.formatSectionTitle(localDate, todayLocal)
                val dayKey = localDate?.toString() ?: sectionTitle

                val model = NoticePresentationMapper.mapNotice(
                    item = item,
                    authorMap = noticeAuthors,
                    engagementMap = noticeStates,
                    readsMap = noticeReadCounts,
                    previewsMap = noticeReaderPreviews,
                    pollsMap = noticePolls,
                    attachmentsMap = noticeAttachments,
                    translationsMap = noticeTranslations,
                    translatingIds = translatingNoticeIds,
                    translatedIds = translatedNotices,
                    expandedIds = expandedNoticeIds,
                    currentUserId = pId,
                    currentRole = currentRole,
                    isCr = isCr,
                    highlightedId = highlightedNoticeId,
                    resourcesMap = noticeResources
                )
                com.shuaib.classmate.notices.NoticeBubbleGrouping.Input(
                    model = model,
                    dayKey = dayKey,
                    dateHeaderTitle = sectionTitle
                )
        }
        val serverRows = com.shuaib.classmate.notices.NoticeBubbleGrouping.buildFeedRows(
            inputs = groupingInputs,
            currentUserId = pId,
            includeDateHeaders = search.isBlank(),
            showPagingTop = noticeHasMore || noticeLoadingOlder,
            pagingLoading = noticeLoadingOlder,
            pagingError = noticeOlderError
        )
        // Append live optimistic outgoing bubbles for any in-flight or failed Notice / Course Material uploads
        val activeBatch = batchId()
        val meProfile = profile()
        val meName = meProfile.optString("full_name").ifBlank { "You" }
        val meRole = meProfile.optString("role")
        val meIsCr = meProfile.optBoolean("is_cr")
        val optimisticRows = if (search.isBlank()) {
            com.shuaib.classmate.notices.NoticeOptimisticUploadMapper.buildOptimisticNoticeRows(
                activeBatch = activeBatch,
                authorId = pId,
                authorName = meName,
                authorRole = meRole,
                authorIsCr = meIsCr
            )
        } else emptyList()
        val optimisticLibraryRows = if (search.isBlank()) {
            com.shuaib.classmate.notices.NoticeOptimisticUploadMapper.buildOptimisticLibraryRows(
                activeBatch = activeBatch,
                authorId = pId,
                authorName = meName,
                authorRole = meRole,
                authorIsCr = meIsCr
            )
        } else emptyList()
        val allOptimisticRows = optimisticRows + optimisticLibraryRows
        val rows = if (allOptimisticRows.isEmpty()) serverRows else serverRows + allOptimisticRows

        // Capture pre-update scroll state so upward history paging is 100% jump-free
        // and initial/bottom updates always land cleanly above the bottom bar.
        val lm = list.layoutManager as? LinearLayoutManager
        val prevRows = adapter.currentList
        val prevNoticeCards = prevRows.filterIsInstance<NoticeFeedRow.NoticeCard>()
        val prevOldestId = prevNoticeCards.firstOrNull()?.model?.id
        val prevNewestId = prevNoticeCards.lastOrNull()?.model?.id
        val newNoticeCards = rows.filterIsInstance<NoticeFeedRow.NoticeCard>()
        val newOldestId = newNoticeCards.firstOrNull()?.model?.id
        val newNewestId = newNoticeCards.lastOrNull()?.model?.id

        val firstVisPos = lm?.findFirstVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val lastVisPos = lm?.findLastVisibleItemPosition() ?: RecyclerView.NO_POSITION
        val wasAtBottom = prevRows.isEmpty() || !list.canScrollVertically(1) ||
            (lastVisPos != RecyclerView.NO_POSITION && lastVisPos >= prevRows.size - 2)

        var topAnchorNoticeId: String? = null
        var topAnchorOffsetPx = 0
        if (lm != null && firstVisPos != RecyclerView.NO_POSITION && prevRows.isNotEmpty()) {
            for (pos in firstVisPos..minOf(prevRows.lastIndex, firstVisPos + 4)) {
                val cardRow = prevRows.getOrNull(pos) as? NoticeFeedRow.NoticeCard ?: continue
                val child = lm.findViewByPosition(pos) ?: continue
                topAnchorNoticeId = cardRow.model.id
                topAnchorOffsetPx = child.top - list.paddingTop
                break
            }
        }
        val prependedOlderHistory = prevOldestId != null && newOldestId != null &&
            prevOldestId != newOldestId && newNoticeCards.size > prevNoticeCards.size
        val visitScrollKey = "wa_bottom_${noticeTabVisitId}_${batchId()}"
        val isFirstVisitScroll = list.getTag(R.id.rvNotices) != visitScrollKey

        adapter.submitList(rows) {
            val scrollTargetId = pendingNoticeScrollId
            if (!scrollTargetId.isNullOrBlank()) {
                val targetPos = rows.indexOfFirst {
                    (it as? NoticeFeedRow.NoticeCard)?.model?.id?.equals(scrollTargetId, ignoreCase = true) == true
                }
                if (targetPos >= 0) {
                    pendingNoticeScrollId = null
                    highlightedNoticeId = scrollTargetId
                    list.setTag(R.id.rvNotices, visitScrollKey)
                    list.postDelayed({
                        (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(targetPos, (40 * activity.resources.displayMetrics.density).toInt())
                    }, 150)
                    // Auto-clear highlight after 4 seconds so card smoothly returns to normal
                    list.postDelayed({
                        if (highlightedNoticeId.equals(scrollTargetId, ignoreCase = true)) {
                            highlightedNoticeId = null
                            if (active(root)) renderNoticeFeed(root)
                        }
                    }, 4000)
                }
            } else if (prependedOlderHistory && !topAnchorNoticeId.isNullOrBlank()) {
                // Keep exact reading position stationary when older history loads at the top
                val newAnchorPos = rows.indexOfFirst {
                    (it as? NoticeFeedRow.NoticeCard)?.model?.id == topAnchorNoticeId
                }
                if (newAnchorPos >= 0) {
                    (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(newAnchorPos, topAnchorOffsetPx)
                }
            } else if (rows.isNotEmpty() && (isFirstVisitScroll || (wasAtBottom && newNewestId != prevNewestId))) {
                // Land on the newest notice at the bottom cleanly above the bottom bar
                if (noticeSyncedAt > 0L || !ClassMateAcademicCache.online(activity)) {
                    list.setTag(R.id.rvNotices, visitScrollKey)
                }
                list.scrollToPosition(rows.lastIndex)
                if (isFirstVisitScroll) noticeStickyDecoration?.resetToInitialBottomState()
                list.post {
                    if (active(root) && adapter.itemCount > 0) {
                        list.scrollToPosition(adapter.itemCount - 1)
                    }
                }
            }
            list.post { if (active(root) && list.scrollState == RecyclerView.SCROLL_STATE_IDLE) markVisibleNoticesRead(root, list) }
        }
        bindNoticePinnedBar(root, rows, list)
    }

    private var noticeStickyDecoration: com.shuaib.classmate.notices.NoticeStickyDateDecoration? = null
    private var noticePinnedCycleIndex = 0

    /** Updates the foggy header zone, pinned bar offset, and RecyclerView top padding without any hard cutoff line. */
    private fun layoutNoticeFoldArea(root: View): Int {
        val header = root.findViewById<View>(R.id.noticeHeaderPanel) ?: return 0
        val fold = root.findViewById<com.shuaib.classmate.notices.NoticeTopFoldLayout>(R.id.noticeTopFoldContainer)
        val density = activity.resources.displayMetrics.density
        if (header.height == 0) return (56 * density).toInt()
        val headerBottom = header.bottom
        val bar = root.findViewById<View>(R.id.noticePinnedBar)
        var foldTop = headerBottom
        if (bar != null) {
            val barLp = bar.layoutParams as android.view.ViewGroup.MarginLayoutParams
            if (barLp.topMargin != headerBottom) { barLp.topMargin = headerBottom; bar.layoutParams = barLp }
            if (bar.visibility == View.VISIBLE) {
                if (bar.height == 0) { bar.post { if (root.isAttachedToWindow) layoutNoticeFoldArea(root) } }
                foldTop = headerBottom + bar.height + (4 * density).toInt()
            }
        }

        if (fold != null) {
            val foldLp = fold.layoutParams as android.view.ViewGroup.MarginLayoutParams
            if (foldLp.topMargin != 0) { foldLp.topMargin = 0; fold.layoutParams = foldLp }
            fold.foldLineY = foldTop.toFloat()
        }

        root.findViewById<View>(R.id.noticeHeaderFog)?.let { fog ->
            val targetFogHeight = foldTop + (28 * density).toInt()
            val fogLp = fog.layoutParams
            if (fogLp != null && fogLp.height != targetFogHeight) {
                fogLp.height = targetFogHeight
                fog.layoutParams = fogLp
            }
            fog.invalidate()
        }

        val targetFeedPaddingTop = foldTop + (6 * density).toInt()
        root.findViewById<RecyclerView>(R.id.rvNotices)?.let { feed ->
            if (feed.paddingTop != targetFeedPaddingTop) {
                feed.setPadding(feed.paddingLeft, targetFeedPaddingTop, feed.paddingRight, feed.paddingBottom)
            }
        }
        root.findViewById<SwipeRefreshLayout>(R.id.swipeRefresh)?.setProgressViewOffset(
            false,
            foldTop,
            foldTop + (44 * density).toInt()
        )
        return foldTop
    }

    /** WhatsApp Pinned Notice bar: newest pinned first, tap to jump & cycle, quick unpin. */
    private fun bindNoticePinnedBar(root: View, rows: List<NoticeFeedRow>, list: RecyclerView) {
        val bar = root.findViewById<View>(R.id.noticePinnedBar) ?: return
        val searching = root.findViewById<EditText>(R.id.etNoticeSearch)?.text?.isNotBlank() == true
        val pinned = if (searching) emptyList() else com.shuaib.classmate.notices.NoticePinningResolver.extractPinnedLatestFirst(rows)
        val wasVisible = bar.visibility == View.VISIBLE
        if (pinned.isEmpty()) {
            noticePinnedCycleIndex = 0
            if (wasVisible) { bar.visibility = View.GONE; layoutNoticeFoldArea(root) }
            return
        }
        val density = activity.resources.displayMetrics.density
        noticePinnedCycleIndex = com.shuaib.classmate.notices.NoticePinningResolver.clampIndex(noticePinnedCycleIndex, pinned.size)
        val current = pinned[noticePinnedCycleIndex]
        root.findViewById<TextView>(R.id.tvPinnedBarLabel)?.text =
            if (pinned.size > 1) "Pinned Notice ${noticePinnedCycleIndex + 1} of ${pinned.size}" else "Pinned Notice"
        root.findViewById<TextView>(R.id.tvPinnedBarPreview)?.text =
            current.cleanBody.toString().replace('\n', ' ').trim().ifBlank { current.title }

        root.findViewById<LinearLayout>(R.id.waPinnedSegments)?.let { seg ->
            seg.removeAllViews()
            val shown = pinned.size.coerceAtMost(4)
            val activeSeg = noticePinnedCycleIndex.coerceAtMost(shown - 1)
            val green = activity.getColor(R.color.wa_read_green)
            for (i in 0 until shown) {
                seg.addView(View(activity).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 2f * density
                        setColor(if (i == activeSeg) green else (green and 0x00FFFFFF) or 0x55000000)
                    }
                }, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                    if (i > 0) topMargin = (1.5f * density).toInt()
                })
            }
        }

        bar.setOnClickListener {
            val targetId = current.id
            val adapter = list.adapter as? NoticeFeedAdapter ?: return@setOnClickListener
            val pos = adapter.currentList.indexOfFirst { (it as? NoticeFeedRow.NoticeCard)?.model?.id == targetId }
            noticePinnedCycleIndex = com.shuaib.classmate.notices.NoticePinningResolver.nextCycleIndex(noticePinnedCycleIndex, pinned.size)
            if (pos >= 0) {
                (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(pos, (28 * density).toInt())
                highlightedNoticeId = targetId
                renderNoticeFeed(root)
                list.postDelayed({
                    if (highlightedNoticeId == targetId) {
                        highlightedNoticeId = null
                        if (active(root)) renderNoticeFeed(root)
                    }
                }, 2200)
            } else {
                renderNoticeFeed(root)
                Toast.makeText(activity, "Load older notices to view this pinned notice", Toast.LENGTH_SHORT).show()
            }
        }
        root.findViewById<View>(R.id.btnUnpinBar)?.setOnClickListener {
            togglePinNotice(root, current.rawJson, false)
        }

        if (!wasVisible) {
            bar.visibility = View.VISIBLE
            bar.alpha = 0f
            bar.translationY = -6f * density
            bar.animate().alpha(1f).translationY(0f).setDuration(180).start()
            bar.post { if (root.isAttachedToWindow) layoutNoticeFoldArea(root) }
        }
    }

    private fun parseNoticeEpochMillis(item: JSONObject): Long {
        val raw = item.optString("published_at").ifBlank { item.optString("created_at") }.trim()
        if (raw.isBlank()) return 0L
        return try {
            java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                java.time.Instant.parse(raw).toEpochMilli()
            } catch (_: Exception) {
                try {
                    java.time.LocalDateTime.parse(raw.replace(" ", "T"))
                        .atZone(java.time.ZoneOffset.UTC)
                        .toInstant()
                        .toEpochMilli()
                } catch (_: Exception) {
                    0L
                }
            }
        }
    }

    private fun handlePollVote(root: View, noticeId: String, pollId: String, optionId: String) {
        val pollData = noticePolls[noticeId] ?: return
        val isClosed = pollData.optBoolean("is_closed", false)
        if (isClosed) {
            com.shuaib.classmate.utils.HapticHelper.warning(activity)
            Toast.makeText(activity, "This poll has already ended", Toast.LENGTH_SHORT).show()
            return
        }

        val optionsArr = pollData.optJSONArray("options") ?: org.json.JSONArray()
        val isMultiple = pollData.optBoolean("is_multiple_choice", false)
        val backupPoll = org.json.JSONObject(pollData.toString())

        val currentVotedIds = mutableListOf<String>()
        for (j in 0 until optionsArr.length()) {
            val o = optionsArr.getJSONObject(j)
            if (o.optBoolean("is_my_vote")) currentVotedIds.add(o.getString("id"))
        }

        val selectedIds = if (isMultiple) {
            if (currentVotedIds.contains(optionId)) currentVotedIds.filter { it != optionId }
            else currentVotedIds + optionId
        } else {
            listOf(optionId)
        }

        if (!isMultiple && currentVotedIds == listOf(optionId)) {
            return
        }

        val optimisticOptions = org.json.JSONArray()
        var optimisticTotalVotes = 0
        val previouslyVotedAny = currentVotedIds.isNotEmpty()
        val willVoteAny = selectedIds.isNotEmpty()

        for (j in 0 until optionsArr.length()) {
            val o = optionsArr.getJSONObject(j)
            val oId = o.getString("id")
            val wasVoted = o.optBoolean("is_my_vote")
            val isNowVoted = selectedIds.contains(oId)
            var vCount = o.optInt("votes_count", 0)

            if (!wasVoted && isNowVoted) {
                vCount += 1
            } else if (wasVoted && !isNowVoted) {
                vCount = (vCount - 1).coerceAtLeast(0)
            }
            optimisticTotalVotes += vCount

            val newOpt = org.json.JSONObject(o.toString())
                .put("is_my_vote", isNowVoted)
                .put("votes_count", vCount)
            optimisticOptions.put(newOpt)
        }

        var optimisticTotalVoters = pollData.optInt("total_voters", 0)
        if (!previouslyVotedAny && willVoteAny) {
            optimisticTotalVoters += 1
        } else if (previouslyVotedAny && !willVoteAny) {
            optimisticTotalVoters = (optimisticTotalVoters - 1).coerceAtLeast(0)
        }

        val optimisticPoll = org.json.JSONObject(pollData.toString())
            .put("options", optimisticOptions)
            .put("total_votes", optimisticTotalVotes)
            .put("total_voters", optimisticTotalVoters)

        noticePolls[noticeId] = optimisticPoll
        renderNoticeFeed(root)

        pollVoteJobs[pollId]?.cancel()
        pollVoteJobs[pollId] = scope.launch {
            try {
                val res = ClassMateAuthApi.rpc("cast_poll_vote", org.json.JSONObject()
                    .put("target_poll", pollId)
                    .put("selected_option_ids", org.json.JSONArray(selectedIds)))
                noticePolls[noticeId] = res
                renderNoticeFeed(root)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) return@launch
                noticePolls[noticeId] = backupPoll
                renderNoticeFeed(root)
                if (root.isAttachedToWindow) {
                    Toast.makeText(activity, e.message ?: "Vote failed", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun handleNoticeTranslate(root: View, model: NoticePresentationModel) {
        val noticeId = model.id
        val rawItem = model.rawJson
        val origTitle = rawItem.optString("title")
        val origBody = rawItem.optString("body")
        val source = origTitle + "\n" + origBody
        if (noticeTranslations[noticeId]?.optString("source") != source) {
            noticeTranslations.remove(noticeId)
            translatedNotices.remove(noticeId)
        }

        val cached = noticeTranslations[noticeId]
        if (noticeId in translatedNotices) {
            translatedNotices.remove(noticeId)
            renderNoticeFeed(root)
        } else if (cached != null) {
            translatedNotices.add(noticeId)
            renderNoticeFeed(root)
        } else {
            translatingNoticeIds.add(noticeId)
            Toast.makeText(activity, "Translating notice…", Toast.LENGTH_SHORT).show()
            renderNoticeFeed(root)
            scope.launch {
                try {
                    val result = ClassMateAuthApi.ai(
                        org.json.JSONObject()
                            .put("mode", "translate")
                            .put("request_id", java.util.UUID.randomUUID().toString())
                            .put("batch_id", batchId())
                            .put("notice_id", noticeId)
                    )
                    if (!active(root)) return@launch
                    val resObj = result.getJSONObject("result").put("source", source)
                    noticeTranslations[noticeId] = resObj
                    translatedNotices.add(noticeId)
                    saveNoticeCache()
                } catch (e: Exception) {
                    if (active(root)) {
                        Toast.makeText(activity, e.message ?: "Translation failed", Toast.LENGTH_LONG).show()
                    }
                } finally {
                    translatingNoticeIds.remove(noticeId)
                    if (active(root)) renderNoticeFeed(root)
                }
            }
        }
    }








    private fun parseNoticeInstant(value: String): Instant? = runCatching {
        if (value.isBlank()) return@runCatching null
        val clean = if (value.contains(' ') && !value.contains('T')) {
            val parts = value.trim().split(" ")
            if (parts.size >= 2) "${parts[0]}T${parts[1]}" else value
        } else value
        runCatching { Instant.parse(clean) }
            .getOrElse {
                runCatching { java.time.OffsetDateTime.parse(clean).toInstant() }
                    .getOrElse { java.time.ZonedDateTime.parse(clean).toInstant() }
            }
    }.getOrNull()

    private fun noticeLocalDate(value: String): LocalDate? = runCatching {
        parseNoticeInstant(value)?.atZone(ZoneId.systemDefault())?.toLocalDate()
    }.getOrNull()

    private fun noticeDateSectionTitle(date: LocalDate?): String {
        if (date == null) return "OLDER NOTICES"
        val today = LocalDate.now(ZoneId.systemDefault())
        val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(date, today)
        return when {
            daysBetween == 0L -> "TODAY"
            daysBetween == 1L -> "YESTERDAY"
            daysBetween in 2..6 -> date.format(DateTimeFormatter.ofPattern("EEEE", java.util.Locale.ENGLISH)).uppercase()
            date.year == today.year -> date.format(DateTimeFormatter.ofPattern("dd MMMM", java.util.Locale.ENGLISH)).uppercase()
            else -> date.format(DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale.ENGLISH)).uppercase()
        }
    }

    private fun noticeDate(value: String): String = runCatching {
        val instant = parseNoticeInstant(value) ?: return@runCatching value.replace('T', ' ').take(16)
        val zonedDateTime = instant.atZone(ZoneId.systemDefault())
        val localDate = zonedDateTime.toLocalDate()
        val today = LocalDate.now(ZoneId.systemDefault())
        val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(localDate, today)
        val timeStr = zonedDateTime.format(DateTimeFormatter.ofPattern("hh:mm a", java.util.Locale.ENGLISH))

        when {
            daysBetween == 0L -> {
                val diffMinutes = java.time.Duration.between(instant, Instant.now()).toMinutes()
                when {
                    diffMinutes < 1 -> "Just now"
                    diffMinutes < 60 -> "${diffMinutes}m ago · $timeStr"
                    else -> "Today, $timeStr"
                }
            }
            daysBetween == 1L -> "Yesterday, $timeStr"
            daysBetween in 2..6 -> "${zonedDateTime.format(DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH))}, $timeStr"
            localDate.year == today.year -> zonedDateTime.format(DateTimeFormatter.ofPattern("dd MMM, hh:mm a", java.util.Locale.ENGLISH))
            else -> zonedDateTime.format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", java.util.Locale.ENGLISH))
        }
    }.getOrElse { value.replace('T', ' ').take(16) }







    private fun compactCount(count: Long): String = when {



        count >= 1_000_000 -> "${java.text.DecimalFormat("0.#").format(count / 1_000_000.0)}m"



        count >= 1_000 -> "${java.text.DecimalFormat("0.#").format(count / 1_000.0)}k"



        else -> count.toString()



    }



    private fun seenLabel(count: Long) = "${compactCount(count)} seen"







    private fun showNoticeContent(item: JSONObject, query: String = "") {
        com.shuaib.classmate.utils.ClassMateAnalytics.logScreen("NoticeDetail", "NoticeReaderSheet")

        val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_notice_detail, null, false)



        val tvNoticeDetailTitle = dialogView.findViewById<TextView>(R.id.tvNoticeDetailTitle)



        val tvNoticeDetailBody = dialogView.findViewById<TextView>(R.id.tvNoticeDetailBody)



        val btnCloseNotice = dialogView.findViewById<MaterialButton>(R.id.btnCloseNotice)



        val btnCopyNotice = dialogView.findViewById<MaterialButton>(R.id.btnCopyNotice)



        val fileAttachmentCard = dialogView.findViewById<View>(R.id.fileAttachmentCard)



        val btnOpenResource = dialogView.findViewById<MaterialButton>(R.id.btnOpenResource)







        val title = item.optString("title").trim()



        val body = item.optString("body").trim()



        val resourceId = item.optString("resource_id").takeIf { it.isNotBlank() && it != "null" }







        tvNoticeDetailTitle.text = ClassMateNoticeText.styled(tvNoticeDetailTitle, title, query)



        tvNoticeDetailTitle.setTextIsSelectable(true)



        tvNoticeDetailTitle.movementMethod = ClassMateNoticeText.newMovementMethod()







        tvNoticeDetailBody.text = ClassMateNoticeText.styled(tvNoticeDetailBody, body, query)



        tvNoticeDetailBody.setTextIsSelectable(true)



        tvNoticeDetailBody.movementMethod = ClassMateNoticeText.newMovementMethod()



        tvNoticeDetailBody.setLinkTextColor(activity.getColor(R.color.cm_primary))







        if (resourceId != null) {
            fileAttachmentCard.visibility = View.VISIBLE
            btnOpenResource.setOnClickListener {
                val resObj = noticeResources[item.optString("id")]
                val payload = JSONObject().put("id", resourceId)
                resObj?.optString("link_url")?.takeIf { it.isNotBlank() && !it.equals("null", true) }?.let {
                    payload.put("link_url", it)
                }
                openFile(payload)
            }
        } else {



            fileAttachmentCard.visibility = View.GONE



        }







        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)



            .setBackground(noticeDialogSurface())



            .setView(dialogView)



            .create()







        btnCloseNotice.setOnClickListener { dialog.dismiss() }







        btnCopyNotice.setOnClickListener {



            val clipboard = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager



            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ClassMate notice", "$title\n\n$body"))



            if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(activity, "Notice copied", Toast.LENGTH_SHORT).show()



            btnCopyNotice.text = "Copied!"



            btnCopyNotice.postDelayed({ btnCopyNotice.text = "Copy" }, 2000)



        }







        dialog.show()







        // Set wide layout width (compact & wider layout)



        dialog.window?.let { window ->



            val displayMetrics = activity.resources.displayMetrics



            val maxAllowedWidth = (720 * displayMetrics.density).toInt()



            val targetWidth = (displayMetrics.widthPixels * 0.96f).toInt().coerceAtMost(maxAllowedWidth)



            window.setLayout(targetWidth, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)



            window.setGravity(android.view.Gravity.CENTER)



        }



    }







    private fun getEffectiveSeen(noticeId: String, authorId: String = ""): Long {
        val rawReadCount = noticeReadCounts[noticeId]?.optLong("read_count") ?: 0L
        val adminReceiptsOff = profile().optString("role") == "admin" && !appPrefs.isNoticeReadReceiptsEnabled()
        val myProfileId = profile().optString("id")
        val previews = noticeReaderPreviews[noticeId].orEmpty()
            .filterNot { adminReceiptsOff && it.optString("profile_id") == myProfileId }
        return maxOf(rawReadCount, previews.size.toLong())
    }

    private fun bindSeenAvatar(card: View, noticeId: String, authorId: String = "", effectiveSeen: Long = -1L) {
        val group = card.findViewById<android.widget.FrameLayout>(R.id.seenAvatars) ?: return
        val myProfileId = profile().optString("id")
        val adminReceiptsOff = profile().optString("role") == "admin" && !appPrefs.isNoticeReadReceiptsEnabled()
        val myCurrentAvatar = profile().optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: ownGoogleAvatar.orEmpty()

        val readers = noticeReaderPreviews[noticeId].orEmpty()
            .filterNot { adminReceiptsOff && it.optString("profile_id") == myProfileId }
            .take(3)

        val totalCount = if (effectiveSeen >= 0L) effectiveSeen else getEffectiveSeen(noticeId, authorId)

        if (totalCount <= 0L && readers.isEmpty()) {
            group.tag = null
            group.removeAllViews()
            group.visibility = View.GONE
            return
        }

        val readerFingerprint = readers.joinToString(",") { 
            val av = if (it.optString("profile_id") == myProfileId && myCurrentAvatar.isNotBlank()) myCurrentAvatar else it.optString("avatar_url")
            "${it.optString("profile_id")}:$av"
        }
        val fingerprint = "$noticeTabVisitId-$noticeId-$totalCount-$adminReceiptsOff-$readerFingerprint"
        if (group.tag == fingerprint) return
        group.tag = fingerprint
        group.removeAllViews()

        fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()

        val avatarOverlap = 14
        val avatarSize = 22
        val avatarsCount = minOf(readers.size, totalCount.toInt())

        // 1. Up to 3 circular profile pictures
        readers.take(avatarsCount).forEachIndexed { index, reader ->
            val image = de.hdodenhof.circleimageview.CircleImageView(activity).apply {
                borderWidth = dp(1)
                borderColor = activity.getColor(R.color.cm_surface)
                contentDescription = reader.optString("reader_name")
                setImageResource(R.drawable.ic_default_avatar)
            }
            group.addView(image, android.widget.FrameLayout.LayoutParams(dp(avatarSize), dp(avatarSize)).apply {
                marginStart = dp(index * avatarOverlap)
            })

            val readerAvatar = if (reader.optString("profile_id") == myProfileId && myCurrentAvatar.isNotBlank()) {
                myCurrentAvatar
            } else {
                reader.optString("avatar_url")
            }

            if (readerAvatar.startsWith("https://")) {
                com.bumptech.glide.Glide.with(card)
                    .load(readerAvatar)
                    .override(dp(avatarSize), dp(avatarSize))
                    .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                    .placeholder(R.drawable.ic_default_avatar)
                    .error(R.drawable.ic_default_avatar)
                    .into(image)
            }
        }

        // 2. White circular overflow badge: only shown when totalCount > 3 and there are remaining readers beyond those shown
        val remainingCount = (totalCount - avatarsCount).coerceAtLeast(0)
        val showBadge = totalCount > 3 && remainingCount > 0

        if (showBadge) {
            val counterBadge = android.widget.TextView(activity).apply {
                textSize = if (remainingCount > 99) 8f else 9.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.CENTER
                setTextColor(0xFF0F172A.toInt())
                val shape = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFFFFFFFF.toInt())
                    setStroke(dp(1), 0x33000000.toInt())
                }
                background = shape
                elevation = (2 * activity.resources.displayMetrics.density)

                // Smooth count-up animation rising from 0 to remainingCount on tab visit
                val animator = android.animation.ValueAnimator.ofInt(0, remainingCount.toInt()).apply {
                    duration = 450L
                    interpolator = android.view.animation.DecelerateInterpolator()
                    addUpdateListener { va ->
                        val curr = va.animatedValue as Int
                        val countText = if (curr > 999) {
                            "+${curr / 1000}k"
                        } else if (curr > 99) {
                            "+99"
                        } else {
                            "+$curr"
                        }
                        text = countText
                    }
                }
                animator.start()
            }

            val badgeMarginStart = avatarsCount * avatarOverlap
            group.addView(counterBadge, android.widget.FrameLayout.LayoutParams(dp(avatarSize), dp(avatarSize)).apply {
                marginStart = dp(badgeMarginStart)
            })

            val totalWidth = badgeMarginStart + avatarSize
            group.layoutParams = group.layoutParams.apply {
                width = dp(totalWidth)
                height = dp(avatarSize)
            }
            group.visibility = View.VISIBLE
        } else {
            // totalCount <= 3: no overflow badge, only avatars shown
            if (avatarsCount > 0) {
                val totalWidth = (avatarsCount - 1) * avatarOverlap + avatarSize
                group.layoutParams = group.layoutParams.apply {
                    width = dp(totalWidth)
                    height = dp(avatarSize)
                }
                group.visibility = View.VISIBLE
            } else {
                group.visibility = View.GONE
            }
        }
    }







    private fun setReminderAppearance(card: View?, pending: Boolean) {
        if (card == null) return
        val icon = card.findViewById<android.widget.ImageView>(R.id.ivReminderIcon)
        icon?.setImageResource(
            if (pending) R.drawable.ic_notice_reminder_active
            else R.drawable.ic_notice_reminder_outline
        )
        icon?.imageTintList = android.content.res.ColorStateList.valueOf(
            activity.getColor(if (pending) R.color.cm_primary else R.color.cm_text_muted)
        )
        card.findViewById<View>(R.id.btnReminder)?.contentDescription =
            if (pending) "Reminder set. Change reminder" else "Set notice reminder"
    }







    private fun markVisibleNoticesRead(root: View, list: RecyclerView) {



        if (!ClassMateAcademicCache.online(activity)) return



        if (list.height == 0) {



            list.post { if (active(root) && list.height > 0) markVisibleNoticesRead(root, list) }



            return



        }



        val manager = list.layoutManager as? LinearLayoutManager ?: return



        val first = manager.findFirstVisibleItemPosition().coerceAtLeast(0)



        val last = manager.findLastVisibleItemPosition().coerceAtMost((list.adapter?.itemCount ?: 0)-1)



        if (last < first) return



        val newIds = (first..last).mapNotNull { position ->



            val child = manager.findViewByPosition(position) ?: return@mapNotNull null



            if (child.bottom <= list.paddingTop || child.top >= list.height ||



                (minOf(child.bottom, list.height) - maxOf(child.top, list.paddingTop)) <



                child.height / 2) return@mapNotNull null



            ((list.adapter as? NoticeFeedAdapter)?.noticeId(position) ?: (list.adapter as? ClassMateNoticeRows)?.noticeId(position))?.takeIf { noticeReadSent.add(it) }



        }



        if (newIds.isEmpty()) return







        val myProfileId = profile().optString("id")
        val isAdminReceiptsOff = profile().optString("role") == "admin" && !appPrefs.isNoticeReadReceiptsEnabled()
        val myAvatar = profile().optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: ownGoogleAvatar.orEmpty()

        // Optimistically apply read state immediately to UI and cache so badge and seen counts update with 0ms lag
        newIds.forEach { id ->
            if (!isAdminReceiptsOff) {
                val previews = noticeReaderPreviews[id].orEmpty()
                val filtered = previews.filterNot { it.optString("profile_id") == myProfileId }
                val myEntry = JSONObject().apply {
                    put("profile_id", myProfileId)
                    put("reader_name", profile().optString("full_name").ifBlank { "ClassMate member" })
                    put("avatar_url", myAvatar)
                    put("read_at", java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", java.util.Locale.US).format(java.util.Date()))
                }
                noticeReaderPreviews[id] = (listOf(myEntry) + filtered).take(4)
            } else {
                noticeReaderPreviews[id]?.let { previews ->
                    noticeReaderPreviews[id] = previews.filterNot { it.optString("profile_id") == myProfileId }
                }
            }

            val count = noticeReadCounts.getOrPut(id) { JSONObject() }
            if (!count.optBoolean("read_by_me")) {
                count.put("read_by_me", true)
                if (!isAdminReceiptsOff) {
                    count.put("read_count", count.optLong("read_count") + 1)
                }
            }
        }

        saveNoticeCache()



        onNoticeRead()







        for (position in first..last) {



            val id = (list.adapter as? NoticeFeedAdapter)?.noticeId(position) ?: (list.adapter as? ClassMateNoticeRows)?.noticeId(position)



            val view = manager.findViewByPosition(position)



            if (id in newIds && view != null) {



                val effective = if (id != null) getEffectiveSeen(id) else 0L
                text(view, R.id.tvReadCount, seenLabel(effective))
                id?.let { bindSeenAvatar(view, it, effectiveSeen = effective) }



            }



        }







        val requestedBatch=batchId()



        val requestedProfile=profile().optString("id")



        launch(root) {



            runCatching {



                ClassMateAuthApi.rpcText("mark_notices_read", JSONObject()



                    .put("target_ids", JSONArray(newIds)))



            }.onFailure {



                if (active(root) && requestedBatch == batchId() && requestedProfile == profile().optString("id")) {



                    noticeReadSent.removeAll(newIds.toSet())



                }



            }



        }



    }







    private fun showNoticeReadReceipts(root: View, notice: JSONObject) {



        val noticeId = notice.optString("id")



        val currentUserId = profile().optString("id")



        val isAdmin = profile().optString("role") == "admin"



        val receiptsEnabled = appPrefs.isNoticeReadReceiptsEnabled()



        val totalReadCount = getEffectiveSeen(noticeId)







        ClassMateMessageInfo.show(



            activity = activity,



            notice = notice,



            currentUserId = currentUserId,



            isAdmin = isAdmin,



            receiptsEnabled = receiptsEnabled,



            initialReadCount = totalReadCount



        )



    }







    private fun setNoticeReaction(root: View, card: View? = null, noticeId: String, emoji: String = "❤️") {



        if (!ClassMateAcademicCache.online(activity)) { Toast.makeText(activity, "Connect to update reactions", Toast.LENGTH_SHORT).show(); return }



        if (!noticeBusy.add(noticeId)) return



        val state = noticeStates.getOrPut(noticeId) { JSONObject() }



        val oldLiked = state.optBoolean("is_liked")
        val oldCount = state.optLong("like_count")
        val oldMyReaction = state.optString("my_reaction").takeUnless { it.isBlank() || it.equals("null", true) }
            ?: if (oldLiked) "❤️" else null
        val oldSummaryStr = state.optJSONArray("reaction_summary")?.toString()

        // Tapping the same emoji removes your reaction; tapping a different emoji switches immediately.
        val newMyReaction: String? = if (oldMyReaction == emoji) null else emoji
        val enabled = newMyReaction != null
        val newCount = when {
            oldMyReaction == null && newMyReaction != null -> oldCount + 1
            oldMyReaction != null && newMyReaction == null -> (oldCount - 1).coerceAtLeast(0)
            else -> oldCount.coerceAtLeast(1)
        }

        // Optimistically update summary counts
        val summaryMap = linkedMapOf<String, Int>()
        state.optJSONArray("reaction_summary")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val e = obj.optString("emoji").trim()
                val c = obj.optInt("count", 0)
                if (e.isNotBlank() && c > 0) summaryMap[e] = c
            }
        }
        if (oldMyReaction != null) {
            val prev = summaryMap[oldMyReaction] ?: if (oldCount > 0) oldCount.toInt() else 0
            if (prev <= 1) summaryMap.remove(oldMyReaction) else summaryMap[oldMyReaction] = prev - 1
        }
        if (newMyReaction != null) {
            summaryMap[newMyReaction] = (summaryMap[newMyReaction] ?: 0) + 1
        }
        val newSummaryArr = JSONArray().apply {
            summaryMap.entries.sortedByDescending { it.value }.forEach { (e, c) ->
                put(JSONObject().put("emoji", e).put("count", c))
            }
        }

        state.put("is_liked", enabled)
        state.put("like_count", newCount)
        state.put("my_reaction", newMyReaction ?: JSONObject.NULL)
        state.put("reaction_summary", newSummaryArr)

        renderNoticeFeed(root)



        launch(root) {



            runCatching {



                val baseRow = JSONObject()
                    .put("profile_id", profile().getString("id"))
                    .put("notice_id", noticeId)
                    .put("liked", enabled)
                    .put("pinned", state.optBoolean("is_pinned"))

                state.optString("reminder_at").takeIf { it.isNotBlank() && it != "null" }
                    ?.let { baseRow.put("reminder_at", it) }

                val rowWithEmoji = JSONObject(baseRow.toString())
                    .put("reaction_emoji", newMyReaction ?: JSONObject.NULL)

                try {
                    ClassMateAuthApi.upsert("notice_reactions", rowWithEmoji)
                } catch (_: Exception) {
                    // Graceful fallback when reaction_emoji migration hasn't been applied to Supabase yet
                    ClassMateAuthApi.upsert("notice_reactions", baseRow)
                }



                saveNoticeCache()



            }.onFailure {



                    state.put("is_liked", oldLiked)
                    state.put("like_count", oldCount)
                    state.put("my_reaction", oldMyReaction ?: JSONObject.NULL)
                    if (oldSummaryStr != null) {
                        state.put("reaction_summary", JSONArray(oldSummaryStr))
                    } else {
                        state.remove("reaction_summary")
                    }



                    renderNoticeFeed(root)



                    Toast.makeText(activity, "Could not update reaction", Toast.LENGTH_SHORT).show()



                }



            noticeBusy.remove(noticeId)



        }



    }







    private fun noticeDialogSurface() = com.google.android.material.shape.MaterialShapeDrawable(



        com.google.android.material.shape.ShapeAppearanceModel.builder().setAllCornerSizes(24f * activity.resources.displayMetrics.density).build()



    ).apply { fillColor = android.content.res.ColorStateList.valueOf(activity.getColor(R.color.cm_surface)) }







    private fun showNoticeActions(root: View, notice: JSONObject, card: View) {
        val noticeId = notice.optString("id")
        val state = noticeStates[noticeId]
        val isPinned = state?.optBoolean("is_pinned") == true || notice.optBoolean("is_pinned")
        val canManage = profile().optString("role") == "admin" ||
            (notice.optString("author_id") == profile().optString("id") &&
                (profile().optString("role") == "teacher" || profile().optBoolean("is_cr")))

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(activity, R.style.Theme_ClassMate_BottomSheetDialog)
        val dp = { n: Int -> (n * activity.resources.displayMetrics.density).toInt() }

        val sheetRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(24))
            setBackgroundColor(activity.getColor(R.color.cm_surface))
        }

        // Drag Handle
        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(14)
            }
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(activity.getColor(R.color.cm_text_muted))
            }
        }
        sheetRoot.addView(handle)

        // Header Title
        val tvTitle = TextView(activity).apply {
            text = "Notice options"
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(activity.getColor(R.color.cm_text_primary))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
        }
        sheetRoot.addView(tvTitle)

        // Subtitle (Notice title truncated)
        val noticeTitle = notice.optString("title").trim()
        if (noticeTitle.isNotBlank()) {
            val tvSubtitle = TextView(activity).apply {
                text = noticeTitle
                textSize = 12.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(activity.getColor(R.color.cm_text_secondary))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
            }
            sheetRoot.addView(tvSubtitle)
        } else {
            (tvTitle.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(12)
        }

        // Divider
        val divider = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(6) }
            setBackgroundColor(activity.getColor(R.color.cm_border))
        }
        sheetRoot.addView(divider)

        fun addActionRow(
            iconRes: Int,
            title: String,
            desc: String,
            isDestructive: Boolean = false,
            onClick: () -> Unit
        ) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
                setPadding(dp(10), dp(10), dp(10), dp(10))
                val outValue = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                setBackgroundResource(outValue.resourceId)
                isClickable = true
                isFocusable = true
            }

            val iconColor = if (isDestructive) activity.getColor(R.color.cm_cancel_red) else activity.getColor(R.color.cm_primary)
            val iconBg = android.widget.FrameLayout(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    marginEnd = dp(14)
                }
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(if (isDestructive) 0x1AE11D48.toInt() else 0x1A2563EB.toInt())
                }
            }
            val ivIcon = ImageView(activity).apply {
                layoutParams = android.widget.FrameLayout.LayoutParams(dp(20), dp(20), android.view.Gravity.CENTER)
                setImageResource(iconRes)
                setColorFilter(iconColor)
            }
            iconBg.addView(ivIcon)
            row.addView(iconBg)

            val textCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val tvRowTitle = TextView(activity).apply {
                text = title
                textSize = 14.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(if (isDestructive) activity.getColor(R.color.cm_cancel_red) else activity.getColor(R.color.cm_text_primary))
            }
            val tvRowDesc = TextView(activity).apply {
                text = desc
                textSize = 11.5f
                setTextColor(activity.getColor(R.color.cm_text_secondary))
            }
            textCol.addView(tvRowTitle)
            textCol.addView(tvRowDesc)
            row.addView(textCol)

            row.setOnClickListener {
                dialog.dismiss()
                onClick()
            }
            sheetRoot.addView(row)
        }

        // Action 1: Pin / Unpin
        val pinIcon = if (isPinned) R.drawable.ic_pin_filled else R.drawable.ic_pin_outline
        val pinText = if (isPinned) "Unpin notice" else "Pin notice"
        val pinDesc = if (isPinned) "Restore to chronological order" else "Show in the pinned bar above notices"
        addActionRow(pinIcon, pinText, pinDesc) {
            togglePinNotice(root, notice, !isPinned)
        }

        // Action 2: Reminder
        addActionRow(R.drawable.ic_notice_reminder_outline, "Set reminder", "Notify me before class or assignment") {
            showReminderOptions(root, card, notice)
        }

        // Action 3: Edit (if allowed)
        if (canManage) {
            addActionRow(R.drawable.ic_edit, "Edit title and message", "Update notice text or attachments") {
                editNotice(root, notice)
            }
        }

        // Action 4: Delete (if allowed)
        if (canManage) {
            addActionRow(R.drawable.ic_delete, "Delete notice", "Permanently remove from class feed", isDestructive = true) {
                deleteNotice(root, notice)
            }
        }

        dialog.setContentView(sheetRoot)
        (sheetRoot.parent as? View)?.setBackgroundResource(android.R.color.transparent)
        dialog.show()
    }

    private fun togglePinNotice(root: View, notice: JSONObject, newPinned: Boolean) {
        val noticeId = notice.optString("id")
        if (noticeId.isBlank()) return
        val profileId = profile().optString("id")
        if (profileId.isBlank()) return

        val state = noticeStates.getOrPut(noticeId) { JSONObject() }
        val oldPinned = state.optBoolean("is_pinned")
        state.put("is_pinned", newPinned)
        renderNoticeFeed(root)

        // Bottom-newest feed: never yank the reader to the top. Newly pinned notice surfaces first in the pinned bar.
        if (newPinned) {
            noticePinnedCycleIndex = 0
            renderNoticeFeed(root)
        }

        launch(root) {
            runCatching {
                val row = JSONObject()
                    .put("profile_id", profileId)
                    .put("notice_id", noticeId)
                    .put("liked", state.optBoolean("is_liked"))
                    .put("pinned", newPinned)
                state.optString("reminder_at").takeIf { it.isNotBlank() && it != "null" }?.let {
                    row.put("reminder_at", it)
                }
                ClassMateAuthApi.upsert("notice_reactions", row)
                saveNoticeCache()
                Toast.makeText(activity, if (newPinned) "📌 Notice pinned" else "Notice unpinned", Toast.LENGTH_SHORT).show()
            }.onFailure { e ->
                state.put("is_pinned", oldPinned)
                renderNoticeFeed(root)
                Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showPollVotesSheet(root: View, pollData: JSONObject) {
        if (pollData.optBoolean("is_anonymous", false)) {
            Toast.makeText(activity, "Voter identities are hidden for anonymous polls", Toast.LENGTH_SHORT).show()
            return
        }
        val pollId = pollData.optString("poll_id").ifBlank { pollData.optString("id") }
        if (pollId.isBlank()) return

        val pollQuestion = pollData.optString("question", "Poll Votes")
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(activity, R.style.Theme_ClassMate_BottomSheetDialog)

        val dp = { n: Int -> (n * activity.resources.displayMetrics.density).toInt() }

        val sheetRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
            setBackgroundColor(activity.getColor(R.color.cm_surface))
        }

        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(2).toFloat()
                setColor(activity.getColor(R.color.cm_text_muted))
            }
        }
        sheetRoot.addView(handle)

        val tvTitle = TextView(activity).apply {
            text = pollQuestion
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(activity.getColor(R.color.cm_text_primary))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
        }
        sheetRoot.addView(tvTitle)

        val tvSub = TextView(activity).apply {
            text = "Loading voters…"
            textSize = 12.5f
            setTextColor(activity.getColor(R.color.cm_text_secondary))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        }
        sheetRoot.addView(tvSub)

        val scroll = android.widget.ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            isFillViewport = true
        }
        val contentLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        scroll.addView(contentLayout)
        sheetRoot.addView(scroll)

        dialog.setContentView(sheetRoot)
        dialog.show()

        launch(root) {
            try {
                val res = ClassMateAuthApi.rpc("get_poll_voters", JSONObject().put("target_poll", pollId))
                val optionsArr = res.optJSONArray("data") ?: res.optJSONArray("voters") ?: JSONArray()

                contentLayout.removeAllViews()
                var totalVotersCount = 0

                for (i in 0 until optionsArr.length()) {
                    val opt = optionsArr.getJSONObject(i)
                    val optText = opt.optString("option_text")
                    val votersArr = opt.optJSONArray("voters") ?: JSONArray()
                    val votesCount = opt.optInt("votes_count", votersArr.length())
                    totalVotersCount += votersArr.length()

                    val optHeader = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                            topMargin = dp(if (i == 0) 0 else 16)
                            bottomMargin = dp(8)
                        }
                    }
                    val tvOptName = TextView(activity).apply {
                        text = optText
                        textSize = 14f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setTextColor(activity.getColor(R.color.cm_text_primary))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    }
                    val tvBadge = TextView(activity).apply {
                        text = "$votesCount " + (if (votesCount == 1) "vote" else "votes")
                        textSize = 11.5f
                        setTextColor(0xFF7C3AED.toInt())
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setPadding(dp(8), dp(3), dp(8), dp(3))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            cornerRadius = dp(12).toFloat()
                            setColor(0x228B5CF6.toInt())
                        }
                    }
                    optHeader.addView(tvOptName)
                    optHeader.addView(tvBadge)
                    contentLayout.addView(optHeader)

                    if (votersArr.length() == 0) {
                        val emptyTv = TextView(activity).apply {
                            text = "No votes for this option yet."
                            textSize = 12f
                            setTextColor(activity.getColor(R.color.cm_text_muted))
                            setPadding(dp(4), dp(4), dp(4), dp(10))
                        }
                        contentLayout.addView(emptyTv)
                    } else {
                        for (j in 0 until votersArr.length()) {
                            val voter = votersArr.getJSONObject(j)
                            val voterName = voter.optString("name", "Student")
                            val avatarUrl = voter.optString("avatar_url")
                            val studentId = voter.optString("student_id")

                            val row = LinearLayout(activity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = android.view.Gravity.CENTER_VERTICAL
                                setPadding(dp(4), dp(6), dp(4), dp(6))
                                layoutParams = LinearLayout.LayoutParams(-1, -2)
                            }
                            val ivAvatar = de.hdodenhof.circleimageview.CircleImageView(activity).apply {
                                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(12) }
                                borderWidth = dp(1)
                                borderColor = activity.getColor(R.color.cm_notice_premium_stroke)
                                setImageResource(R.drawable.ic_default_avatar)
                            }
                            if (avatarUrl.startsWith("https://")) {
                                com.bumptech.glide.Glide.with(activity).load(avatarUrl).placeholder(R.drawable.ic_default_avatar).into(ivAvatar)
                            }
                            val textCol = LinearLayout(activity).apply {
                                orientation = LinearLayout.VERTICAL
                                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                            }
                            val tvName = TextView(activity).apply {
                                text = voterName
                                textSize = 13.5f
                                typeface = android.graphics.Typeface.DEFAULT_BOLD
                                setTextColor(activity.getColor(R.color.cm_text_primary))
                            }
                            textCol.addView(tvName)
                            if (studentId.isNotBlank()) {
                                val tvId = TextView(activity).apply {
                                    text = "ID: $studentId"
                                    textSize = 11.5f
                                    setTextColor(activity.getColor(R.color.cm_text_secondary))
                                }
                                textCol.addView(tvId)
                            }
                            row.addView(ivAvatar)
                            row.addView(textCol)
                            contentLayout.addView(row)
                        }
                    }
                }

                tvSub.text = "$totalVotersCount total " + (if (totalVotersCount == 1) "vote" else "votes") + " recorded"
            } catch (e: Exception) {
                tvSub.text = com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e)
            }
        }
    }







    private fun editNotice(root: View, notice: JSONObject) {



        val form = ClassMateFormUi(activity)



        val titleField = form.field("Notice title").apply { setText(notice.optString("title")) }



        val bodyField = form.field("Message · links supported", true).apply { setText(notice.optString("body")) }



        val status = form.status()



        com.google.android.material.dialog.MaterialAlertDialogBuilder(activity).setBackground(noticeDialogSurface()).setTitle("Edit notice").setView(form.scroll)



            .setPositiveButton("Save changes", null).setNegativeButton("Cancel", null)



            .create().also { dialog ->



                dialog.setOnShowListener {



                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {



                        val title = titleField.text.toString().trim()



                        if (title.isBlank()) {



                            titleField.error = "Enter a title"



                            return@setOnClickListener



                        }



                        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)



                        save.isEnabled = false



                        launch(root) {



                            try {



                            val updated = ClassMateAuthApi.rpc("edit_notice", JSONObject()



                                .put("target_id", notice.getString("id"))



                                .put("target_title", title)



                                .put("target_body", bodyField.text.toString().trim()))



                            val index = noticeFeed.indexOfFirst { it.optString("id") == notice.optString("id") }



                            if (index >= 0) noticeFeed = noticeFeed.toMutableList().apply { set(index, updated) }



                            saveNoticeCache()



                            renderNoticeFeed(root)



                            dialog.dismiss()



                            } catch (e: Exception) { status.visibility = View.VISIBLE; status.text = e.message ?: "Could not save. Try again." }



                            finally { save.isEnabled = true }



                        }



                    }



                }



                dialog.show()



            }



    }







    private fun deleteNotice(root: View, notice: JSONObject) {



        com.google.android.material.dialog.MaterialAlertDialogBuilder(activity).setBackground(noticeDialogSurface()).setTitle("Delete notice?")



            .setMessage("This notice and its comments will be removed.")



            .setPositiveButton("Delete") { _, _ ->



                launch(root) {



                    val id = notice.getString("id")



                    ClassMateAuthApi.rpcText("delete_notice", JSONObject().put("target_id", id))



                    noticeFeed = noticeFeed.filterNot { it.optString("id") == id }



                    noticeStates.remove(id)



                    saveNoticeCache()



                    ClassMateNoticeReminderScheduler.schedule(activity, id,



                        notice.optString("title"), null)



                    renderNoticeFeed(root)



                }



            }.setNegativeButton("Cancel", null).show()



    }







    private fun showNoticeComments(root: View, card: View? = null, notice: JSONObject) {
        val noticeId = notice.getString("id")
        ClassMateComments.show(
            activity = activity,
            notice = notice,
            onCountChanged = { count ->
                val state = noticeStates.getOrPut(noticeId) { JSONObject() }
                state.put("comment_count", count)
                if (card != null) {
                    val tvComment = card.findViewById<TextView>(R.id.tvCommentCount)
                    if (tvComment != null) {
                        if (count > 0) {
                            tvComment.text = compactCount(count)
                            tvComment.setTextColor(activity.getColor(R.color.cm_text_secondary))
                            tvComment.visibility = View.VISIBLE
                        } else {
                            tvComment.visibility = View.GONE
                        }
                    }
                }
            },
            changed = { if (active(root)) loadNotices(root) }
        )
    }



    private fun showReminderOptions(root: View, card: View, notice: JSONObject) {



        val options = arrayOf("In 1 minute", "In one hour", "Tomorrow at 9 AM", "Clear reminder")



        AlertDialog.Builder(activity).setTitle("Remind me about this notice")



            .setItems(options) { _, choice ->



                val at = when (choice) {



                    0 -> Instant.now().plusSeconds(60)



                    1 -> Instant.now().plusSeconds(3600)



                    2 -> ZonedDateTime.now().plusDays(1).withHour(9).withMinute(0)



                        .withSecond(0).withNano(0).toInstant()



                    else -> null



                }



                launch(root) {



                    val profileId = profile().getString("id")



                    val noticeId = notice.getString("id")



                    val state = noticeStates.getOrPut(noticeId) { JSONObject() }



                    val row = JSONObject().put("profile_id", profileId).put("notice_id", noticeId)



                        .put("liked", state.optBoolean("is_liked"))



                        .put("pinned", state.optBoolean("is_pinned"))



                        .put("reminder_at", at?.toString() ?: JSONObject.NULL)



                    ClassMateAuthApi.upsert("notice_reactions", row)



                    ClassMateNoticeReminderScheduler.schedule(activity, noticeId,



                        notice.optString("title"), at)



                    if (active(root) && !activity.isFinishing && !activity.isDestroyed) {
                        state.put("reminder_at", at?.toString() ?: JSONObject.NULL)
                        saveNoticeCache()
                        setReminderAppearance(card, at != null)
                        val rv = root.findViewById<RecyclerView>(R.id.rvNotices)
                        val feedAdapter = rv?.adapter as? NoticeFeedAdapter
                        val pos = feedAdapter?.currentList?.indexOfFirst {
                            (it as? NoticeFeedRow.NoticeCard)?.model?.id == noticeId
                        } ?: -1
                        if (pos >= 0) {
                            feedAdapter?.notifyItemChanged(pos)
                        }
                        Toast.makeText(
                            activity,
                            if (at == null) "Reminder cleared" else "Reminder set",
                            Toast.LENGTH_SHORT
                        ).show()
                    }



                }



            }.show()



    }







    private var currentLibraryRoot: View? = null



    fun triggerRfidAttendanceDialog() {



        showRfidAttendanceDialog(currentLibraryRoot ?: activity.window.decorView)



    }







    private fun showRfidAttendanceDialog(root: View) {



        val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_rfid_attendance, null, false)



        val coursesView = dialogView.findViewById<LinearLayout>(R.id.layoutCoursesView)



        val tableView = dialogView.findViewById<LinearLayout>(R.id.layoutTableView)



        val coursesContainer = dialogView.findViewById<LinearLayout>(R.id.coursesContainer)



        val btnBack = dialogView.findViewById<View>(R.id.btnBackToCourses)



        val tvTableTitle = dialogView.findViewById<TextView>(R.id.tvTableCourseTitle)



        val tvTableCode = dialogView.findViewById<TextView>(R.id.tvTableCourseCode)



        val tableContainer = dialogView.findViewById<LinearLayout>(R.id.tableRowsContainer)



        val btnCloseAttendance = dialogView.findViewById<View>(R.id.btnCloseAttendanceSheet)



        val btnCloseTable = dialogView.findViewById<View>(R.id.btnCloseTableSheet)







        val bottomSheet = com.google.android.material.bottomsheet.BottomSheetDialog(activity, R.style.Theme_ClassMate_BottomSheetDialog)



        bottomSheet.setContentView(dialogView)







        val parentView = dialogView.parent as? View



        parentView?.setBackgroundResource(android.R.color.transparent)







        val density = activity.resources.displayMetrics.density



        val displayMetrics = activity.resources.displayMetrics



        val screenHeight = displayMetrics.heightPixels







        val behavior = bottomSheet.behavior



        behavior.isFitToContents = true



        behavior.skipCollapsed = true



        behavior.maxHeight = (screenHeight * 0.88f).toInt()



        behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED







        val padHorizontal = (20 * density).toInt()



        val padTop = (12 * density).toInt()



        val basePadBottom = (24 * density).toInt()







        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(dialogView) { v, insets ->



            val navBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())



            v.setPadding(padHorizontal, padTop, padHorizontal, basePadBottom + navBars.bottom)



            insets



        }



        androidx.core.view.ViewCompat.requestApplyInsets(dialogView)







        btnCloseAttendance?.setOnClickListener {



            com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



            bottomSheet.dismiss()



        }



        btnCloseTable?.setOnClickListener {



            com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



            bottomSheet.dismiss()



        }







        val padH = (12 * density).toInt()



        val padV = (10 * density).toInt()







        fun showCoursesView() {



            tableView.visibility = View.GONE



            coursesView.visibility = View.VISIBLE



            coursesView.alpha = 0f



            coursesView.animate().alpha(1f).setDuration(150).start()



            parentView?.post {



                parentView.requestLayout()



                behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED



            }



        }







        fun showTableView() {



            coursesView.visibility = View.GONE



            tableView.visibility = View.VISIBLE



            tableView.alpha = 0f



            tableView.animate().alpha(1f).setDuration(150).start()



            parentView?.post {



                parentView.requestLayout()



                behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED



            }



        }







        fun renderTable(course: JSONObject) {



            val courseTitle = course.optString("course_title").ifBlank { "Course Attendance" }



            val courseCode = course.optString("course_code").ifBlank { "Daily Log" }







            tvTableTitle.text = courseTitle



            tvTableCode.text = "$courseCode · Daily Attendance Log"



            tableContainer.removeAllViews()







            showTableView()







            val headerRow = LinearLayout(activity).apply {



                orientation = LinearLayout.HORIZONTAL



                setPadding(padH, padV, padH, padV)



                setBackgroundColor(activity.getColor(R.color.cm_surface_glass))



            }



            val headers = listOf("Date" to 2.2f, "Class" to 1.5f, "Status" to 1.8f, "Time" to 2.3f)



            headers.forEach { (text, weight) ->



                val tv = TextView(activity).apply {



                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)



                    this.text = text



                    textSize = 10.5f



                    setTextColor(activity.getColor(R.color.cm_text_secondary))



                    typeface = android.graphics.Typeface.DEFAULT_BOLD



                }



                headerRow.addView(tv)



            }



            tableContainer.addView(headerRow)







            val history = course.optJSONArray("history") ?: JSONArray()



            if (history.length() == 0) {



                val tvEmpty = TextView(activity).apply {



                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {



                        topMargin = (20 * density).toInt()



                        bottomMargin = (20 * density).toInt()



                    }



                    text = "No individual records found for this course yet."



                    gravity = android.view.Gravity.CENTER



                    textSize = 12.5f



                    setTextColor(activity.getColor(R.color.cm_text_muted))



                }



                tableContainer.addView(tvEmpty)



            } else {



                for (i in 0 until history.length()) {



                    val record = history.getJSONObject(i)



                    val dateStr = record.optString("date")



                    val timeStr = record.optString("time")



                    val rawRoom = record.optString("room").trim()



                    val displayRoom = when {



                        rawRoom.isEmpty() || rawRoom.equals("null", ignoreCase = true) -> "Station Reader"



                        rawRoom.contains("room", ignoreCase = true) || rawRoom.contains("station", ignoreCase = true) || rawRoom.contains("lab", ignoreCase = true) -> rawRoom



                        else -> "Room $rawRoom"



                    }



                    val isPresent = record.optString("status").equals("present", ignoreCase = true)



                    val classNum = "Class #${history.length() - i}"







                    val row = LinearLayout(activity).apply {



                        orientation = LinearLayout.HORIZONTAL



                        setPadding(padH, (8 * density).toInt(), padH, (8 * density).toInt())



                        gravity = android.view.Gravity.CENTER_VERTICAL



                    }



                    val tvDate = TextView(activity).apply {



                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2.2f)



                        text = dateStr



                        textSize = 11.5f



                        setTextColor(activity.getColor(R.color.cm_text_primary))



                    }



                    val tvClass = TextView(activity).apply {



                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.5f)



                        text = classNum



                        textSize = 11.5f



                        setTextColor(activity.getColor(R.color.cm_text_secondary))



                    }



                    val tvStatus = TextView(activity).apply {



                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.8f)



                        text = if (isPresent) "Present" else "Absent"



                        textSize = 11f



                        typeface = android.graphics.Typeface.DEFAULT_BOLD



                        setTextColor(if (isPresent) activity.getColor(R.color.cm_success) else activity.getColor(R.color.cm_error))



                    }



                    val tvTime = TextView(activity).apply {



                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2.3f)



                        text = if (timeStr.isNotBlank()) "$timeStr\n$displayRoom" else "—"



                        textSize = 10.5f



                        setTextColor(activity.getColor(R.color.cm_text_muted))



                    }



                    row.addView(tvDate)



                    row.addView(tvClass)



                    row.addView(tvStatus)



                    row.addView(tvTime)



                    tableContainer.addView(row)



                }



            }



        }







        btnBack.setOnClickListener {



            com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



            showCoursesView()



        }







        bottomSheet.setOnKeyListener { _, keyCode, event ->



            if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {



                if (tableView.visibility == View.VISIBLE) {



                    com.shuaib.classmate.ui.ClassMateHaptics.selection(dialogView)



                    showCoursesView()



                    true



                } else {



                    false



                }



            } else {



                false



            }



        }







        bottomSheet.onBackPressedDispatcher.addCallback(bottomSheet, object : androidx.activity.OnBackPressedCallback(true) {



            override fun handleOnBackPressed() {



                if (tableView.visibility == View.VISIBLE) {



                    com.shuaib.classmate.ui.ClassMateHaptics.selection(dialogView)



                    showCoursesView()



                } else {



                    isEnabled = false



                    bottomSheet.dismiss()



                }



            }



        })







        coursesContainer.removeAllViews()



        val progress = android.widget.ProgressBar(activity).apply {



            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {



                gravity = android.view.Gravity.CENTER_HORIZONTAL



                topMargin = (20 * density).toInt()



            }



        }



        coursesContainer.addView(progress)







        fun populateCourseCards(coursesList: List<JSONObject>) {



            coursesContainer.removeAllViews()



            if (coursesList.isEmpty()) {
                val emptyView = activity.layoutInflater.inflate(R.layout.view_empty_state, coursesContainer, false)
                com.shuaib.classmate.utils.EmptyStateHelper.show(
                    container = emptyView,
                    iconRes = R.drawable.ic_calendar,
                    title = "No attendance recorded yet",
                    subtitle = "Attendance sessions for your courses will appear here once your CR or teacher starts taking attendance."
                )
                coursesContainer.addView(emptyView)



                parentView?.post {



                    parentView.requestLayout()



                    behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED



                }



                return



            }







            coursesList.forEach { course ->



                val code = course.optString("course_code")



                val title = course.optString("course_title")



                val type = course.optString("course_type").uppercase()



                val attended = course.optInt("classes_attended")



                val held = course.optInt("classes_held")



                val percentage = course.optDouble("percentage")







                val card = LinearLayout(activity).apply {



                    orientation = LinearLayout.VERTICAL



                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {



                        topMargin = (10 * density).toInt()



                    }



                    setBackgroundResource(R.drawable.bg_library_card)



                    setPadding((14 * density).toInt(), (14 * density).toInt(), (14 * density).toInt(), (14 * density).toInt())



                    isClickable = true



                    isFocusable = true



                    foreground = android.util.TypedValue().let { tv ->



                        activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)



                        activity.getDrawable(tv.resourceId)



                    }



                    setOnClickListener {



                        com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



                        renderTable(course)



                    }



                }







                val topRow = LinearLayout(activity).apply {



                    orientation = LinearLayout.HORIZONTAL



                    gravity = android.view.Gravity.CENTER_VERTICAL



                }



                val tvType = TextView(activity).apply {



                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)



                    text = type



                    textSize = 10.5f



                    typeface = android.graphics.Typeface.DEFAULT_BOLD



                    setTextColor(activity.getColor(R.color.cm_text_secondary))



                }



                val tvStats = TextView(activity).apply {



                    text = "$attended/$held ($percentage%)"



                    textSize = 11f



                    typeface = android.graphics.Typeface.DEFAULT_BOLD



                    setTextColor(activity.getColor(if (percentage >= 75.0) R.color.cm_success else R.color.cm_warning))



                }



                topRow.addView(tvType)



                topRow.addView(tvStats)



                card.addView(topRow)







                val tvTitle = TextView(activity).apply {



                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {



                        topMargin = (6 * density).toInt()



                    }



                    text = title



                    textSize = 13.5f



                    typeface = android.graphics.Typeface.DEFAULT_BOLD



                    setTextColor(activity.getColor(R.color.cm_text_primary))



                }



                card.addView(tvTitle)







                val bottomRow = LinearLayout(activity).apply {



                    orientation = LinearLayout.HORIZONTAL



                    gravity = android.view.Gravity.CENTER_VERTICAL



                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {



                        topMargin = (6 * density).toInt()



                    }



                }



                val tvCode = TextView(activity).apply {



                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)



                    text = code



                    textSize = 11.5f



                    setTextColor(activity.getColor(R.color.cm_text_secondary))



                }



                val tvLog = TextView(activity).apply {



                    text = "View Daily Log ›"



                    textSize = 11.5f



                    typeface = android.graphics.Typeface.DEFAULT_BOLD



                    setTextColor(activity.getColor(R.color.cm_success))



                }



                bottomRow.addView(tvCode)



                bottomRow.addView(tvLog)



                card.addView(bottomRow)







                coursesContainer.addView(card)



            }



            parentView?.post {



                parentView.requestLayout()



                behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED



            }



        }







        val tvUserCardSubtitle = dialogView.findViewById<TextView>(R.id.tvUserCardSubtitle)

        fun bindCardStatus(cardUid: String) {
            val cleanUid = cardUid.trim()
            if (cleanUid.isNotEmpty() && cleanUid != "null") {
                tvUserCardSubtitle?.text = "Linked: ••••${cleanUid.takeLast(4).uppercase(java.util.Locale.US)} · Tap Ready"
                tvUserCardSubtitle?.setTextColor(android.graphics.Color.parseColor("#10B981"))
            } else {
                tvUserCardSubtitle?.text = "No card registered yet"
                tvUserCardSubtitle?.setTextColor(activity.getColor(R.color.cm_text_muted))
            }
        }

        val cachedCardUid = profile().optString("rfid_card_uid", "")
        bindCardStatus(cachedCardUid)

        launch(dialogView) {
            try {
                // Refresh card status from database
                try {
                    val myProfileId = profile().optString("id")
                    if (myProfileId.isNotBlank()) {
                        val rows = ClassMateAuthApi.rows("profiles", "select=rfid_card_uid&id=eq.$myProfileId")
                        if (rows.length() > 0) {
                            val freshCardUid = rows.getJSONObject(0).optString("rfid_card_uid", "")
                            profile().put("rfid_card_uid", freshCardUid)
                            if (active(dialogView)) {
                                bindCardStatus(freshCardUid)
                            }
                        }
                    }
                } catch (_: Exception) {}



                val params = JSONObject().put("target_batch", batchId())



                val res = ClassMateAuthApi.rpc("student_my_attendance", params)



                val arr = res?.optJSONArray("courses") ?: JSONArray()



                val activeList = mutableListOf<JSONObject>()



                for (i in 0 until arr.length()) {



                    val c = arr.getJSONObject(i)



                    if (c.optInt("classes_held", 0) > 0) {



                        activeList.add(c)



                    }



                }



                if (active(dialogView)) {



                    populateCourseCards(activeList)



                    root.findViewById<TextView>(R.id.tvAttendanceHeroSub)?.text =



                        "${activeList.size} ${if (activeList.size == 1) "Course" else "Courses"}"



                }



            } catch (_: Exception) {



                if (active(dialogView)) {



                    populateCourseCards(emptyList())



                }



            }



        }







        bottomSheet.show()



    }







    private fun setupLibrary(root: View) {



        currentLibraryRoot = root
        bindHamburgerMenu(root)



        val canUpload = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")



        root.v<View>(R.id.btnUploadPdf).visibility = View.GONE



                fun refreshAttendanceCount() {
            launch(root) {
                try {
                    val params = org.json.JSONObject().put("target_batch", batchId())
                    val res = ClassMateAuthApi.rpc("student_my_attendance", params)
                    val arr = res?.optJSONArray("courses") ?: org.json.JSONArray()
                    var count = 0
                    for (i in 0 until arr.length()) {
                        if (arr.getJSONObject(i).optInt("classes_held", 0) > 0) count++
                    }
                    if (active(root)) {
                        root.findViewById<android.widget.TextView>(R.id.tvAttendanceHeroSub)?.text =
                            if (count > 0) "$count ${if (count == 1) "Course" else "Courses"}" else "No active courses"
                    }
                } catch (_: Exception) {}
            }
        }
        refreshAttendanceCount()

        root.v<View>(R.id.cardAttendanceHero).apply {
            applyTgPressScale(pressedScale = 0.975f, enableHaptic = false)
            setOnClickListener { showRfidAttendanceDialog(root) }
        }

        val openArchive = { mode: String ->
            val p = profile()
            val intent = Intent(activity, ClassMateArchiveActivity::class.java).apply {
                putExtra(ClassMateArchiveActivity.EXTRA_MODE, mode)
                putExtra(ClassMateArchiveActivity.EXTRA_ROLE, p.optString("role"))
                putExtra(ClassMateArchiveActivity.EXTRA_IS_OWNER, p.optBoolean("is_server_owner"))
                putExtra(ClassMateArchiveActivity.EXTRA_IS_CR, p.optBoolean("is_cr"))
                putExtra(ClassMateArchiveActivity.EXTRA_BATCH_ID, batchId())
            }
            activity.startActivity(intent)
        }

        root.findViewById<View>(R.id.cardQuestionBank)?.apply {
            applyTgPressScale(pressedScale = 0.965f, enableHaptic = false)
            setOnClickListener { openArchive(ClassMateArchiveActivity.MODE_QUESTIONS) }
        }

        root.findViewById<View>(R.id.cardCseArchive)?.apply {
            applyTgPressScale(pressedScale = 0.965f, enableHaptic = false)
            setOnClickListener { openArchive(ClassMateArchiveActivity.MODE_ARCHIVE) }
        }



        root.v<View>(R.id.btnLibrarySearch).setOnClickListener {
            root.v<View>(R.id.titleColumn).visibility = View.GONE
            root.findViewById<View>(R.id.btnHamburgerMenu)?.visibility = View.GONE
            root.v<View>(R.id.btnLibrarySearch).visibility = View.GONE
            root.v<View>(R.id.btnUploadPdf).visibility = View.GONE
            root.v<View>(R.id.librarySearchContainer).visibility = View.VISIBLE
            val input = root.v<EditText>(R.id.etLibrarySearch)
            input.requestFocus()
            input.post {
                (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as
                    android.view.inputmethod.InputMethodManager).showSoftInput(input, 0)
            }
        }



        root.v<View>(R.id.btnCloseLibrarySearch).setOnClickListener {



            root.v<EditText>(R.id.etLibrarySearch).text.clear()



            root.v<View>(R.id.librarySearchContainer).visibility = View.GONE
            root.findViewById<View>(R.id.btnHamburgerMenu)?.visibility = View.VISIBLE



            root.v<View>(R.id.titleColumn).visibility = View.VISIBLE



            root.v<View>(R.id.btnLibrarySearch).visibility = View.VISIBLE



            root.v<View>(R.id.btnUploadPdf).visibility = View.GONE



            (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as



                android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(root.windowToken, 0)



            librarySnapshot?.takeIf { it.batchId == batchId() }?.let { renderLibrarySnapshot(root, it) } ?: loadLibrary(root)



        }



        root.v<View>(R.id.tvViewAll).setOnClickListener { showAllFiles() }



        root.v<EditText>(R.id.etLibrarySearch).addTextChangedListener(object : android.text.TextWatcher {



            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit



            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                librarySnapshot?.takeIf { it.batchId == batchId() }?.let { renderLibrarySnapshot(root, it) }
            }



            override fun afterTextChanged(s: android.text.Editable?) = Unit



        })



        listOf("All" to R.id.chipAll, "Notes" to R.id.chipNotes,



            "Slides" to R.id.chipSlides, "Questions" to R.id.chipQuestions,



            "Starred" to R.id.chipStarred).forEach { (value, id) ->



            root.v<View>(id).setOnClickListener {



                libraryFilter = value



                updateLibraryFilterChips(root)



                librarySnapshot?.takeIf { it.batchId == batchId() }?.let { renderLibrarySnapshot(root, it) }



            }



        }



        listOf("theory" to R.id.btnCategoryRegular, "lab" to R.id.btnCategoryLab).forEach { (value, id) ->



            root.v<View>(id).setOnClickListener {
                if (libraryCategory == value) return@setOnClickListener
                libraryCategory = value
                updateLibrarySegment(root, true)
                val snap = librarySnapshot ?: restoreLibraryCache(batchId())
                if (snap != null) {
                    renderLibrarySnapshot(root, snap)
                } else {
                    loadLibrary(root)
                }
            }



        }



        root.v<View>(R.id.btnCategorySyllabus).visibility = View.GONE



        root.v<SwipeRefreshLayout>(R.id.swipeRefresh).setOnRefreshListener {



            librarySnapshot = null

            refreshAttendanceCount()

            loadLibrary(root)



        }



        val toggle = root.v<View>(R.id.libraryCategoryToggle)
        toggle.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            if (right - left > 0) {
                updateLibrarySegment(root, false)
            }
        }
        toggle.post { updateLibrarySegment(root, false) }



        updateLibraryFilterChips(root)



        loadLibrary(root)
        setupSpeedDial(root)
    }







    private fun updateLibraryFilterChips(root: View) {



        listOf("All" to R.id.chipAll, "Notes" to R.id.chipNotes,



            "Slides" to R.id.chipSlides, "Questions" to R.id.chipQuestions,



            "Starred" to R.id.chipStarred).forEach { (name, id) ->



            root.v<TextView>(id).apply {



                setBackgroundResource(if (libraryFilter == name)



                    R.drawable.bg_library_chip_html_selected else R.drawable.bg_library_chip_html)



                setTextColor(activity.getColor(if (libraryFilter == name)



                    R.color.cm_text_inverse else R.color.cm_text_primary))



            }



        }



    }







    private fun updateLibrarySegment(root: View, animate: Boolean) {
        if (!root.isAttachedToWindow) return

        val track = root.v<View>(R.id.libraryCategoryToggle)
        val indicator = root.v<View>(R.id.libraryCategoryIndicator)

        val paddingHorizontal = track.paddingLeft + track.paddingRight
        val availableWidth = track.width - paddingHorizontal
        val width = availableWidth / 2

        if (width <= 0) {
            track.post { updateLibrarySegment(root, false) }
            return
        }

        if (indicator.layoutParams.width != width) {
            indicator.layoutParams = indicator.layoutParams.apply { this.width = width }
            indicator.requestLayout()
        }

        val index = if (libraryCategory == "lab") 1 else 0
        val target = (index * width).toFloat()

        indicator.animate().cancel()
        if (animate && indicator.width > 0 && indicator.isShown) {
            indicator.animate().translationX(target).setDuration(180).start()
        } else {
            indicator.translationX = target
        }

        listOf("theory" to R.id.btnCategoryRegular, "lab" to R.id.btnCategoryLab).forEach { (value, id) ->
            val tvOnPrimary = android.util.TypedValue()
            val tvSecondary = android.util.TypedValue()
            activity.theme.resolveAttribute(R.attr.cmOnPrimary, tvOnPrimary, true)
            activity.theme.resolveAttribute(R.attr.cmTextSecondary, tvSecondary, true)
            val activeColor = if (tvOnPrimary.resourceId != 0) activity.getColor(tvOnPrimary.resourceId) else tvOnPrimary.data
            val inactiveColor = if (tvSecondary.resourceId != 0) activity.getColor(tvSecondary.resourceId) else tvSecondary.data
            root.v<TextView>(id).setTextColor(if (libraryCategory == value) activeColor else inactiveColor)
        }
    }







    private fun loadLibrary(root: View): Unit = launch(root) {
        if (librarySnapshot == null && libraryLoadingRoot === root) return@launch
        if (librarySnapshot == null) libraryLoadingRoot = root
        val refresh = root.v<SwipeRefreshLayout>(R.id.swipeRefresh)
        val shimmer = root.findViewById<com.facebook.shimmer.ShimmerFrameLayout>(R.id.shimmerView)
        val scroll = root.v<View>(R.id.nestedScrollView)
        val selectedBatch = batchId()

        // Fast restore from persistent offline cache if memory is cold
        if (librarySnapshot == null || librarySnapshot?.batchId != selectedBatch) {
            restoreLibraryCache(selectedBatch)?.let { librarySnapshot = it }
        }

        val cachedSnap = librarySnapshot?.takeIf { it.batchId == selectedBatch }
        val isFirst = cachedSnap == null && !refresh.isRefreshing

        if (isFirst) {
            shimmer?.visibility = View.VISIBLE
            shimmer?.startShimmer()
            scroll.visibility = View.INVISIBLE
        } else {
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            scroll.visibility = View.VISIBLE
        }

        try {
            var loadedFromServer = false
            val snapshot = if (!ClassMateAcademicCache.online(activity)) {
                cachedSnap ?: restoreLibraryCache(selectedBatch) ?: LibrarySnapshot(selectedBatch, emptyList(), emptyMap(), emptyList(), mutableSetOf())
            } else {
                runCatching {
                    val semesters = ClassMateAuthApi.rows("semesters",
                        "select=id&batch_id=eq.$selectedBatch&status=eq.active&limit=1")
                    val semester = semesters.optJSONObject(0)?.optString("id")
                    if (!semester.isNullOrBlank()) {
                        ClassMateAcademicCache.syncActiveSemester(activity, selectedBatch, semester)
                    }
                    coroutineScope {
                        val offeringsJob = async { if (semester == null) emptyList() else rows(
                            ClassMateAuthApi.rows("semester_courses",
                                "select=id,course_id,code_override,title_override&semester_id=eq.$semester")) }
                        val coursesJob = async { rows(ClassMateCourses.catalog(selectedBatch))
                            .associateBy { it.getString("id") } }
                        val filesJob = async { rows(ClassMateAuthApi.rows("file_metadata",
                            "select=id,title,file_type,category,size_bytes,created_at,semester_course_id,link_url" +
                                "&batch_id=eq.$selectedBatch&status=eq.active&order=created_at.desc&limit=500")) }
                        val favoritesJob = async {
                            runCatching {
                                rows(ClassMateAuthApi.rows("file_favorites",
                                    "select=file_id&profile_id=eq.${profile().getString("id")}"))
                                    .map { it.getString("file_id") }.toMutableSet()
                            }.getOrDefault(mutableSetOf())
                        }
                        val offeringsList = offeringsJob.await()
                        val activeOfferingIds = offeringsList.map { it.optString("id") }.toSet()
                        val scopedFiles = if (semester == null) emptyList() else filesJob.await().filter {
                            it.optString("semester_course_id") in activeOfferingIds
                        }
                        LibrarySnapshot(selectedBatch, offeringsList, coursesJob.await(),
                            scopedFiles, favoritesJob.await()).also {
                            loadedFromServer = true
                            librarySnapshot = it
                            saveLibraryCache(it)
                        }
                    }
                }.getOrElse {
                    cachedSnap ?: restoreLibraryCache(selectedBatch) ?: LibrarySnapshot(selectedBatch, emptyList(), emptyMap(), emptyList(), mutableSetOf())
                }
            }

            val setupPrefs = activity.getSharedPreferences("cm_batch_setup_prefs", android.content.Context.MODE_PRIVATE)
            val batchConfiguredKey = "batch_configured_$selectedBatch"
            val profileId = profile().optString("id")
            val promptedKey = "setup_prompted_${profileId}_$selectedBatch"
            val isBatchConfigured = snapshot.offerings.isNotEmpty() || snapshot.courses.isNotEmpty() || snapshot.files.isNotEmpty()
            if (loadedFromServer) {
                setupPrefs.edit().putBoolean(batchConfiguredKey, isBatchConfigured).apply()
            }

            val isCrOrAdmin = profile().optString("role") == "admin" || profile().optBoolean("is_cr")
            val alreadyConfigured = isBatchConfigured || setupPrefs.getBoolean(batchConfiguredKey, false)
            val alreadyPrompted = setupPrefs.getBoolean(promptedKey, false)

            if (loadedFromServer &&
                !alreadyConfigured &&
                !alreadyPrompted &&
                isCrOrAdmin &&
                active(root) &&
                root.getTag(R.id.tvLibrarySubtitle) != "setup_prompted"
            ) {
                root.setTag(R.id.tvLibrarySubtitle, "setup_prompted")
                setupPrefs.edit().putBoolean(promptedKey, true).apply()
                ClassMateCourses.prompt(activity, onConfigure)
            }

            if (selectedBatch != batchId()) return@launch
            renderLibrarySnapshot(root, snapshot)

        } finally {
            refresh.isRefreshing = false
            shimmer?.stopShimmer()
            shimmer?.visibility = View.GONE
            scroll.visibility = View.VISIBLE
            if (libraryLoadingRoot === root) libraryLoadingRoot = null
        }

    }

    private fun renderLibrarySnapshot(root: View, snapshot: LibrarySnapshot) {
        val offerings = snapshot.offerings
        val courses = snapshot.courses
        val files = snapshot.files
        val favoriteIds = snapshot.favoriteIds

        val selectedFilter = libraryFilter
        val selectedCategory = libraryCategory
        val query = root.v<EditText>(R.id.etLibrarySearch).text.toString().trim()

        fun resolvedCourseTitle(offering: JSONObject, catalog: JSONObject): String =
            offering.optString("title_override").takeIf { it.isNotBlank() && !it.equals("null", true) }
                ?: catalog.optString("course_title")

        fun resolvedCourseCode(offering: JSONObject, catalog: JSONObject): String =
            offering.optString("code_override").takeIf { it.isNotBlank() && !it.equals("null", true) }
                ?: catalog.optString("course_code")

        val courseNames = offerings.associate { offering ->
            val cat = courses[offering.optString("course_id")]
            offering.optString("id") to (if (cat != null) resolvedCourseTitle(offering, cat) else "")
        }

        val visibleFiles = files.filter { file ->
            val fileId = file.optString("id")
            val cat = file.optString("category").trim().lowercase()
            val matchesFilter = when (selectedFilter) {
                "Notes" -> cat == "notes" || cat == "note"
                "Slides" -> cat == "slides" || cat == "slide"
                "Questions" -> cat == "questions" || cat == "question" || cat == "syllabus" ||
                    file.optString("title").contains("question", true)
                "Starred" -> fileId in favoriteIds
                else -> true
            }
            val matchesQuery = query.isBlank() ||
                file.optString("title").contains(query, true) ||
                courseNames[file.optString("semester_course_id")].orEmpty().contains(query, true)
            matchesFilter && matchesQuery
        }

        updateLibraryFilterChips(root)

        val isOnline = ClassMateAcademicCache.online(activity)
        val subView = root.findViewById<TextView>(R.id.tvLibrarySubtitle)
        if (!isOnline) {
            subView?.visibility = View.VISIBLE
            subView?.text = "Offline · Last synced"
        } else {
            subView?.visibility = View.GONE
        }

        // "New this week" section intentionally removed (users receive push notifications for new uploads).
        root.findViewById<View>(R.id.newThisWeekHeader)?.visibility = View.GONE
        root.v<TextView>(R.id.tvRecentEmpty).visibility = View.GONE
        root.v<View>(R.id.rvRecent).visibility = View.GONE

        val selected = offerings.mapNotNull { offering ->
            courses[offering.optString("course_id")]?.let { course -> offering to course }
        }.filter { (offering, course) ->
            val title = resolvedCourseTitle(offering, course)
            val code = resolvedCourseCode(offering, course)
            val rawType = course.optString("course_type").trim().lowercase()
            val isLabCourse = rawType == "lab" || rawType == "practical" || rawType == "sessional"
            val matchesCategory = if (selectedCategory == "lab") isLabCourse else !isLabCourse
            matchesCategory && (query.isBlank() ||
                title.contains(query, true) || code.contains(query, true) ||
                visibleFiles.any { file -> file.optString("semester_course_id") == offering.optString("id") })
        }

        val items = selected.map { (offering, course) ->
            JSONObject(course.toString())
                .put("offering_id", offering.getString("id"))
                .put("course_title", resolvedCourseTitle(offering, course))
                .put("course_code", resolvedCourseCode(offering, course))
        }.sortedWith(
            compareBy<JSONObject>(
                { !it.optString("course_code").trim().uppercase().startsWith("CSE") },
                { it.optString("course_code").trim().uppercase() }
            )
        )

        root.v<View>(R.id.tvNoSubjectResults).visibility = View.GONE
        root.findViewById<View>(R.id.emptySubjectsState)?.let { emptyBox ->
            if (items.isEmpty()) {
                val canConfigure = profile().optString("role") == "admin" || profile().optBoolean("is_cr")
                when {
                    query.isNotBlank() -> com.shuaib.classmate.utils.EmptyStateHelper.show(
                        container = emptyBox,
                        iconRes = R.drawable.ic_search_modern,
                        title = "No courses match \"$query\"",
                        subtitle = "Try a different course title or code, or clear your search.",
                        actionText = "Clear Search",
                        onAction = { root.v<EditText>(R.id.etLibrarySearch).setText("") }
                    )
                    offerings.isEmpty() && canConfigure -> com.shuaib.classmate.utils.EmptyStateHelper.show(
                        container = emptyBox,
                        iconRes = R.drawable.ic_library_outline,
                        title = "No courses configured yet",
                        subtitle = "Add your semester courses so classmates can access materials and attendance.",
                        actionText = "Set Up Courses",
                        onAction = { onConfigure() }
                    )
                    offerings.isEmpty() -> com.shuaib.classmate.utils.EmptyStateHelper.show(
                        container = emptyBox,
                        iconRes = R.drawable.ic_library_outline,
                        title = "No courses added yet",
                        subtitle = "Your CR hasn't set up the semester courses yet. Pull down to refresh.",
                        actionText = "Refresh",
                        onAction = { loadLibrary(root) }
                    )
                    else -> {
                        val otherLabel = if (selectedCategory == "lab") "Theory" else "Lab"
                        com.shuaib.classmate.utils.EmptyStateHelper.show(
                            container = emptyBox,
                            iconRes = R.drawable.ic_library_outline,
                            title = "No ${if (selectedCategory == "lab") "lab" else "theory"} courses",
                            subtitle = "No courses in this category yet. Switch to $otherLabel courses to view the rest.",
                            actionText = "View $otherLabel Courses",
                            onAction = {
                                val targetId = if (selectedCategory == "lab") R.id.btnCategoryRegular else R.id.btnCategoryLab
                                root.findViewById<View>(targetId)?.performClick()
                            }
                        )
                    }
                }
            } else {
                com.shuaib.classmate.utils.EmptyStateHelper.hide(emptyBox)
            }
        }

        text(root, R.id.tvLibrarySummary, "${items.size} ${if (items.size == 1) "course" else "courses"}")
        root.findViewById<View>(R.id.coursesListCard)?.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE

        listOf(R.id.rvRegular, R.id.rvLab, R.id.rvOther).forEach { root.v<View>(it).visibility = View.GONE }

        val listId = if (selectedCategory == "lab") R.id.rvLab else R.id.rvRegular
        val courseRv = root.v<androidx.recyclerview.widget.RecyclerView>(listId)
        courseRv.visibility = View.VISIBLE
        if (courseRv.layoutManager !is androidx.recyclerview.widget.GridLayoutManager) {
            courseRv.layoutManager = androidx.recyclerview.widget.GridLayoutManager(activity, 2)
        }
        if (courseRv.itemDecorationCount == 0) {
            val gapPx = (8 * activity.resources.displayMetrics.density).toInt()
            val halfGapPx = gapPx / 2
            courseRv.addItemDecoration(object : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
                override fun getItemOffsets(
                    outRect: android.graphics.Rect,
                    view: View,
                    parent: androidx.recyclerview.widget.RecyclerView,
                    state: androidx.recyclerview.widget.RecyclerView.State
                ) {
                    val pos = parent.getChildAdapterPosition(view)
                    if (pos == androidx.recyclerview.widget.RecyclerView.NO_POSITION) return
                    val col = pos % 2
                    outRect.left = if (col == 0) 0 else halfGapPx
                    outRect.right = if (col == 0) halfGapPx else 0
                    outRect.bottom = gapPx
                }
            })
        }

        val isLabCategory = selectedCategory == "lab"
        val tvPrimary = android.util.TypedValue()
        val tvMuted = android.util.TypedValue()
        activity.theme.resolveAttribute(R.attr.cmPrimary, tvPrimary, true)
        activity.theme.resolveAttribute(R.attr.cmTextMuted, tvMuted, true)
        val primaryColor = if (tvPrimary.resourceId != 0) activity.getColor(tvPrimary.resourceId) else tvPrimary.data
        val mutedColor = if (tvMuted.resourceId != 0) activity.getColor(tvMuted.resourceId) else tvMuted.data

        recycler(root, listId, R.layout.item_subject_card, items) { card, course ->
            card.setBackgroundResource(R.drawable.bg_course_tile_minimal)
            card.v<TextView>(R.id.tvSubjectName).text = ClassMateNoticeText.styled(card.v(R.id.tvSubjectName), course.optString("course_title"), query)
            card.v<TextView>(R.id.tvSubjectCode).apply {
                text = course.optString("course_code")
                setTextColor(primaryColor)
            }
            val count = visibleFiles.count { it.optString("semester_course_id") == course.optString("offering_id") }
            card.v<TextView>(R.id.tvPdfCount).apply {
                text = if (count == 0) "No files yet" else "$count ${if (count == 1) "file" else "files"}"
                setTextColor(mutedColor)
            }
            card.findViewById<android.widget.ImageView>(R.id.ivSubjectIcon)?.apply {
                setImageResource(if (isLabCategory) R.drawable.ic_filter_lab else R.drawable.ic_academic_cap)
                imageTintList = android.content.res.ColorStateList.valueOf(mutedColor)
            }
            card.applyTgPressScale(pressedScale = 0.97f, enableHaptic = false)
            card.setOnClickListener {
                onOpenCourse(course.optString("offering_id"), course.optString("course_title"),
                    profile().optString("role") in setOf("admin", "teacher") ||
                        profile().optBoolean("is_cr"))
            }
        }
        courseRv.requestLayout()
    }







    private fun bindLibraryFile(root: View, card: View, file: JSONObject, favorites: Set<String>, courseNames: Map<String, String> = emptyMap()) {



        val fileId = file.getString("id")



        card.v<TextView>(R.id.tvTitle).text = ClassMateNoticeText.styled(card.v(R.id.tvTitle), file.optString("title"), root.v<EditText>(R.id.etLibrarySearch).text.toString().trim())



        val courseName = courseNames[file.optString("semester_course_id")].orEmpty()



        val tvSub = card.v<TextView>(R.id.tvSubject)



        if (courseName.isNotBlank()) {



            tvSub.visibility = View.VISIBLE



            tvSub.text = courseName



        } else {



            tvSub.visibility = View.GONE



        }



        val rawLink = file.optString("link_url").trim()



        val linkUrl = if (rawLink.isBlank() || rawLink.equals("null", ignoreCase = true)) "" else rawLink



        val isDrive = com.shuaib.classmate.utils.FileVisuals.isGoogleDrive(linkUrl)



        val isLink = file.optString("file_type") == "link" || linkUrl.isNotBlank()



        val metaText = when {



            isDrive -> "Google Drive"



            isLink -> "External Link"



            file.optLong("size_bytes") > 0 -> "${file.optLong("size_bytes") / 1024} KB"



            else -> "File"



        }



        text(card, R.id.tvFileMeta, metaText)



        val tempPdf = com.shuaib.classmate.models.PdfFile(



            id = fileId,



            title = file.optString("title"),



            fileType = file.optString("file_type").ifBlank { if (isLink) "link" else "pdf" },



            materialType = file.optString("category"),



            sizeBytes = file.optLong("size_bytes"),



            driveUrl = linkUrl



        )



        val visuals = com.shuaib.classmate.utils.FileVisuals.getVisuals(tempPdf)



        com.shuaib.classmate.utils.FileVisuals.applyVisuals(



            card.findViewById<android.widget.ImageView>(R.id.ivFileIcon),



            card.findViewById<View>(R.id.iconContainer),



            visuals



        )



        card.v<android.widget.ImageView>(R.id.btnFavorite).apply {



            setImageResource(if (fileId in favorites) R.drawable.ic_star_filled else R.drawable.ic_star_outline)



            setOnClickListener {



                launch(root) {

                    runCatching {

                        if (fileId in favorites) ClassMateAuthApi.delete("file_favorites",

                            "profile_id=eq.${profile().getString("id")}&file_id=eq.$fileId")

                        else ClassMateAuthApi.insert("file_favorites", JSONObject()

                            .put("profile_id", profile().getString("id")).put("file_id", fileId))

                        if (fileId in favorites) librarySnapshot?.favoriteIds?.remove(fileId)

                        else librarySnapshot?.favoriteIds?.add(fileId)

                        librarySnapshot?.let { saveLibraryCache(it) }

                    }.onFailure {
                        android.widget.Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(it), android.widget.Toast.LENGTH_SHORT).show()
                    }

                    if (active(root)) {
                        librarySnapshot?.takeIf { it.batchId == batchId() }?.let { renderLibrarySnapshot(root, it) }
                    }



                }



            }



        }



        val canDelete = profile().optString("role") in setOf("admin", "teacher") ||



            profile().optBoolean("is_cr")



        card.v<View>(R.id.btnDelete).apply {



            visibility = if (canDelete) View.VISIBLE else View.GONE



            contentDescription = "Manage file"



            (this as android.widget.ImageView).setImageResource(R.drawable.ic_more_vert)



            setOnClickListener {



                val canEdit = profile().optString("role") == "admin" || profile().optBoolean("is_cr")



                fun confirmDelete() {



                AlertDialog.Builder(activity).setTitle("Permanently delete ${file.optString("title")}?")



                    .setMessage("This removes the protected file, library entry, and linked notice. This cannot be undone.")



                    .setPositiveButton("Delete permanently") { _, _ -> launch(root) {

                        runCatching {

                            ClassMateAuthApi.deleteResource(fileId)

                            ClassMateAcademicCache.removeResourceNotice(activity, profile().optString("id"), batchId(), fileId)

                            noticeFeed = noticeFeed.filterNot { it.optString("resource_id") == fileId }

                            librarySnapshot?.let { snapshot ->

                                val updated = snapshot.copy(files = snapshot.files.filterNot { it.optString("id") == fileId })
                                librarySnapshot = updated
                                saveLibraryCache(updated)

                            }

                        }.onFailure {
                            android.widget.Toast.makeText(activity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(it), android.widget.Toast.LENGTH_LONG).show()
                        }

                        if (active(root)) {
                            librarySnapshot?.takeIf { it.batchId == batchId() }?.let { renderLibrarySnapshot(root, it) }
                        }

                    } }.setNegativeButton("Cancel", null).show()



                }



                if (canEdit) com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)



                    .setTitle("Manage file").setItems(arrayOf("Edit file details", "Delete permanently")) { _, option ->



                        if(option == 0) onEditFile(file) else confirmDelete()



                    }.show()



                else confirmDelete()



            }



        }



        card.setOnClickListener { openFile(file) }



    }







    private fun searchLibrary(root: View) {



        val search = root.v<EditText>(R.id.etLibrarySearch)



        search.requestFocus()



        (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)



            .showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)



    }



    private fun showAllFiles() {



        onOpenCourse("", "Recently shared files", profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr"))



    }



    private fun chooseFile(files: List<JSONObject>) {



        if (files.isEmpty()) { Toast.makeText(activity, "No files", Toast.LENGTH_SHORT).show(); return }



        AlertDialog.Builder(activity).setTitle("Files")



            .setItems(files.map { it.optString("title") }.toTypedArray()) { _, index -> openFile(files[index]) }



            .show()



    }



    private var highlightedNoticeId: String? = null
    private var pendingNoticeScrollId: String? = null







    private fun highlightNoticeCard(card: View) {



        val cardView = card.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardRoot)



            ?: card as? com.google.android.material.card.MaterialCardView ?: return



        cardView.animate().scaleX(1.03f).scaleY(1.03f).setDuration(350)



            .setInterpolator(android.view.animation.DecelerateInterpolator())



            .withEndAction {



                cardView.animate().scaleX(1f).scaleY(1f).setDuration(350)



                    .setInterpolator(android.view.animation.DecelerateInterpolator())



                    .start()



            }.start()







        val primaryColor = activity.getColor(R.color.cm_primary)



        val originalStrokeColor = cardView.strokeColorStateList?.defaultColor ?: android.graphics.Color.TRANSPARENT



        val originalStrokeWidth = cardView.strokeWidth







        android.animation.ValueAnimator.ofFloat(0f, 1f, 0f).apply {



            duration = 2000



            addUpdateListener { animator ->



                val fraction = animator.animatedValue as Float



                val blended = androidx.core.graphics.ColorUtils.blendARGB(originalStrokeColor, primaryColor, fraction)



                cardView.setStrokeColor(android.content.res.ColorStateList.valueOf(blended))



                cardView.strokeWidth = (originalStrokeWidth.coerceAtLeast(2) * (1f + fraction)).toInt()



            }



            addListener(object : android.animation.AnimatorListenerAdapter() {



                override fun onAnimationEnd(animation: android.animation.Animator) {



                    cardView.setStrokeColor(android.content.res.ColorStateList.valueOf(originalStrokeColor))



                    cardView.strokeWidth = originalStrokeWidth



                    highlightedNoticeId = null



                }



            })



            start()



        }



    }







    private fun shareNotice(item: JSONObject) {



        val id = item.optString("id").takeIf { it.isNotBlank() } ?: return

        val resourceId = item.optString("resource_id").takeIf { it.isNotBlank() && it != "null" }
        val resObj = noticeResources[id]
        val body = item.optString("body")
        val bodySlugMatch = Regex("""https://classmatebd\.vercel\.app/r/([a-zA-Z0-9_\-]+)""").find(body)
        val bodySlug = bodySlugMatch?.groupValues?.getOrNull(1)
        val slug = resObj?.optString("slug")?.takeIf { it.isNotBlank() }
            ?: bodySlug
            ?: resourceId

        val title = (if (slug != null) resObj?.optString("title")?.takeIf { it.isNotBlank() } else null)
            ?: item.optString("title").takeIf { it.isNotBlank() } ?: "Notice"

        val shareUrl = if (slug != null) {
            "https://classmatebd.vercel.app/r/$slug"
        } else {
            "https://classmatebd.vercel.app/n/$id"
        }



        val shareText = "$title\n$shareUrl"



        val sendIntent = Intent().apply {



            action = Intent.ACTION_SEND



            putExtra(Intent.EXTRA_TEXT, shareText)



            putExtra(Intent.EXTRA_SUBJECT, title)



            setType("text/plain")



        }



        val chooser = Intent.createChooser(sendIntent, "Share Notice")



        activity.startActivity(chooser)



    }







    private val pendingTargetAssessmentId = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val triggerOpenPostAssessmentSheet = androidx.compose.runtime.mutableStateOf(false)
    private val showInPlacePostTestSheet = androidx.compose.runtime.mutableStateOf(false)
    private val triggerInlinePollSheet = androidx.compose.runtime.mutableStateOf(false)
    private val triggerInlineCancelSheet = androidx.compose.runtime.mutableStateOf(false)

    fun openPostTestSheetInNotices() {
        com.shuaib.classmate.utils.ClassMateAnalytics.logScreen("PostTest", "NoticeInPlaceSheet")
        refreshInlineComposerCourses()
        showInPlacePostTestSheet.value = true
    }

    fun openQuickPollInNotices() {
        triggerInlinePollSheet.value = true
    }

    fun openCancelClassInNotices() {
        refreshInlineComposerCourses()
        triggerInlineCancelSheet.value = true
    }

    fun openCourseMaterialsFromShortcut() {
        onUpload()
    }

    private fun buildAssessmentCourseChoices(bId: String): List<com.shuaib.classmate.ui.assessment.CourseChoice> {
        val cachedCourses = librarySnapshot?.courses?.values?.toList().orEmpty()
        return if (cachedCourses.isNotEmpty()) {
            cachedCourses.map { c ->
                val catalogId = c.optString("id")
                val offering = librarySnapshot?.offerings?.firstOrNull { it.optString("course_id") == catalogId }
                val effectiveOfferingId = offering?.optString("id").takeUnless { it.isNullOrBlank() } ?: catalogId
                com.shuaib.classmate.ui.assessment.CourseChoice(
                    courseOfferingId = effectiveOfferingId,
                    courseCode = c.optString("course_code").ifBlank { c.optString("code") },
                    courseTitle = c.optString("course_title").ifBlank { c.optString("title") }
                )
            }
        } else {
            val accountId = profile().optString("id").ifBlank { "default_user" }
            val routineSnap = ClassMateAcademicCache.read(activity, accountId, bId, "routine")
                ?: ClassMateAcademicCache.read(activity, "default_user", bId, "routine")
            val names = routineSnap?.optJSONObject("names") ?: JSONObject()
            val codes = routineSnap?.optJSONObject("codes") ?: JSONObject()
            names.keys().asSequence().map { offId ->
                com.shuaib.classmate.ui.assessment.CourseChoice(
                    courseOfferingId = offId,
                    courseCode = codes.optString(offId),
                    courseTitle = names.optString(offId)
                )
            }.toList()
        }
    }

    private fun lookupRoutineForAssessment(bId: String, courseOfferingId: String, dayOfWeek: Int): Pair<String, String>? {
        val accountId = profile().optString("id").ifBlank { "default_user" }
        val routineSnapshot = ClassMateAcademicCache.read(activity, accountId, bId, "routine")
            ?: ClassMateAcademicCache.read(activity, "default_user", bId, "routine")
        val entries = rows(routineSnapshot?.optJSONArray("entries") ?: JSONArray())

        var slot = entries.firstOrNull {
            it.optInt("day_of_week") == dayOfWeek &&
                it.optString("semester_course_id").equals(courseOfferingId, ignoreCase = true)
        }
        val snap = librarySnapshot
        if (slot == null && snap != null) {
            val matchingOfferingIds = snap.offerings
                .filter { it.optString("course_id").equals(courseOfferingId, ignoreCase = true) }
                .map { it.optString("id") }
                .toSet()
            if (matchingOfferingIds.isNotEmpty()) {
                slot = entries.firstOrNull {
                    it.optInt("day_of_week") == dayOfWeek &&
                        it.optString("semester_course_id") in matchingOfferingIds
                }
            }
        }
        if (slot == null) {
            val codesMap = routineSnapshot?.optJSONObject("codes")
            val namesMap = routineSnapshot?.optJSONObject("names")
            val courseObj = librarySnapshot?.courses?.get(courseOfferingId)
            val targetCode = courseObj?.optString("course_code").orEmpty()
            val targetTitle = courseObj?.optString("course_title").orEmpty()
            val matchedOfferingIds = mutableSetOf<String>()
            if (codesMap != null && targetCode.isNotBlank()) {
                codesMap.keys().forEach { id ->
                    if (codesMap.optString(id).equals(targetCode, ignoreCase = true)) {
                        matchedOfferingIds.add(id)
                    }
                }
            }
            if (namesMap != null && targetTitle.isNotBlank()) {
                namesMap.keys().forEach { id ->
                    if (namesMap.optString(id).equals(targetTitle, ignoreCase = true)) {
                        matchedOfferingIds.add(id)
                    }
                }
            }
            if (matchedOfferingIds.isNotEmpty()) {
                slot = entries.firstOrNull {
                    it.optInt("day_of_week") == dayOfWeek &&
                        it.optString("semester_course_id") in matchedOfferingIds
                }
            }
        }
        return if (slot != null) {
            val rawTime = slot.optString("start_time")
            val formattedTime = hour(rawTime)
            val room = slot.optString("room").takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
            Pair(formattedTime, room)
        } else {
            null
        }
    }

    fun openPostAssessmentSheet() {
        com.shuaib.classmate.utils.ClassMateAnalytics.logScreen("PostAssessment", "AssessmentSheet")
        val authAct = activity as? ClassMateAuthActivity
        authAct?.selectHomeTab(R.id.nav_upcoming)
        triggerOpenPostAssessmentSheet.value = true
        val root = tabRoots[R.id.nav_upcoming]
        if (root != null) {
            setupUpcomingAssessments(root)
        }
    }

    fun openDirectAssessment(assessmentId: String) {
        val cleanId = assessmentId.trim()
        if (cleanId.isBlank()) return
        com.shuaib.classmate.utils.ClassMateAnalytics.logScreen("AssessmentDetail", "AssessmentSheet")
        pendingTargetAssessmentId.value = cleanId
        val authAct = activity as? ClassMateAuthActivity
        authAct?.selectHomeTab(R.id.nav_upcoming)
        val root = tabRoots[R.id.nav_upcoming]
        if (root != null) {
            setupUpcomingAssessments(root)
        }
    }

    fun openAssessmentBottomSheetInPlace(assessmentId: String) {
        openDirectAssessment(assessmentId)
    }

    private fun setupUpcomingAssessments(root: View) {
        setupSpeedDial(root)
        val bId = batchId().ifBlank {
            ClassMateAcademicCache.home(activity)?.optString("batch").orEmpty().ifBlank {
                ClassMateAuthApi.notificationIdentity()?.optString("batch_id").orEmpty()
            }
        }
        if (librarySnapshot == null && bId.isNotBlank()) {
            librarySnapshot = restoreLibraryCache(bId)
        }
        val repo = com.shuaib.classmate.repositories.AssessmentRepository.getInstance(activity)
        launch(root) {
            repo.assessmentsFlow.collect { list ->
                val pendingCount = list.count { !it.isPast() }
                (activity as? ClassMateAuthActivity)?.setComposeBadge(
                    com.shuaib.classmate.ui.ClassMateTab.UPCOMING,
                    if (pendingCount > 0) com.shuaib.classmate.ui.NavBadge.Count(pendingCount) else null
                )
            }
        }
        if (bId.isNotBlank()) {
            repo.loadAssessments(bId)
            val accountId = profile().optString("id").ifBlank { "default_user" }
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val currentRoutine = ClassMateAcademicCache.read(activity, accountId, bId, "routine")
                        ?: ClassMateAcademicCache.read(activity, "default_user", bId, "routine")
                    if (currentRoutine == null && ClassMateAcademicCache.online(activity)) {
                        val semester = ClassMateAuthApi.rows("semesters", "select=id&batch_id=eq.$bId&status=eq.active&limit=1").optJSONObject(0)?.optString("id")
                        if (semester != null) {
                            val offerings = rows(ClassMateAuthApi.rows("semester_courses", "select=id,course_id&semester_id=eq.$semester"))
                            val ids = offerings.map { it.getString("id") }
                            if (ids.isNotEmpty()) {
                                val routines = ClassMateAuthApi.rows("routine_slots", "select=id,semester_course_id,day_of_week,start_time,end_time,room,type&semester_course_id=in.(${ids.joinToString(",")})&order=start_time")
                                val catalog = rows(JSONArray(ClassMateAuthApi.rpcText("batch_timetable_catalog", JSONObject().put("target_batch", bId)))).associateBy { it.getString("id") }
                                val names = JSONObject(); val codes = JSONObject()
                                offerings.forEach {
                                    val cid = it.getString("course_id")
                                    val cat = catalog[cid]
                                    names.put(it.getString("id"), cat?.optString("course_title") ?: "Course")
                                    codes.put(it.getString("id"), cat?.optString("course_code") ?: "")
                                }
                                val snapshot = JSONObject().put("entries", routines).put("names", names).put("codes", codes).put("saved_at", System.currentTimeMillis())
                                ClassMateAcademicCache.save(activity, accountId, bId, "routine", snapshot)
                                ClassMateAcademicCache.save(activity, "default_user", bId, "routine", snapshot)
                            }
                        }
                    }
                }
            }
        }

        val swipeRefresh = root.findViewById<androidx.swiperefreshlayout.widget.SwipeRefreshLayout>(R.id.swipeRefreshUpcoming)
        swipeRefresh?.setColorSchemeResources(R.color.cm_primary)
        swipeRefresh?.setOnRefreshListener {
            scope.launch(Dispatchers.IO) {
                if (bId.isNotBlank()) repo.refreshFromRemote(bId)
                withContext(Dispatchers.Main) {
                    swipeRefresh.isRefreshing = false
                }
            }
        }

        val composeView = root.findViewById<androidx.compose.ui.platform.ComposeView>(R.id.composeViewUpcoming) ?: return
        val role = profile().optString("role")
        val isCr = profile().optBoolean("is_cr")
        val canManage = role in setOf("admin", "teacher") || isCr

        val cachedCourses = librarySnapshot?.courses?.values?.toList().orEmpty()
        val availableCourses = if (cachedCourses.isNotEmpty()) {
            cachedCourses.map { c ->
                val catalogId = c.optString("id")
                val offering = librarySnapshot?.offerings?.firstOrNull { it.optString("course_id") == catalogId }
                val effectiveOfferingId = offering?.optString("id").takeUnless { it.isNullOrBlank() } ?: catalogId
                com.shuaib.classmate.ui.assessment.CourseChoice(
                    courseOfferingId = effectiveOfferingId,
                    courseCode = c.optString("course_code").ifBlank { c.optString("code") },
                    courseTitle = c.optString("course_title").ifBlank { c.optString("title") }
                )
            }
        } else {
            val accountId = profile().optString("id").ifBlank { "default_user" }
            val routineSnap = ClassMateAcademicCache.read(activity, accountId, bId, "routine")
                ?: ClassMateAcademicCache.read(activity, "default_user", bId, "routine")
            val names = routineSnap?.optJSONObject("names") ?: JSONObject()
            val codes = routineSnap?.optJSONObject("codes") ?: JSONObject()
            names.keys().asSequence().map { offId ->
                com.shuaib.classmate.ui.assessment.CourseChoice(
                    courseOfferingId = offId,
                    courseCode = codes.optString(offId),
                    courseTitle = names.optString(offId)
                )
            }.toList()
        }

        composeView.setContent {
            com.shuaib.classmate.ui.assessment.UpcomingAssessmentsScreen(
                repository = repo,
                currentBatchId = bId,
                canManage = canManage,
                availableCourses = availableCourses,
                routineLookup = { courseOfferingId, dayOfWeek ->
                    val accountId = profile().optString("id").ifBlank { "default_user" }
                    val routineSnapshot = ClassMateAcademicCache.read(activity, accountId, bId, "routine")
                        ?: ClassMateAcademicCache.read(activity, "default_user", bId, "routine")
                    val entries = rows(routineSnapshot?.optJSONArray("entries") ?: JSONArray())

                    // 1. Direct match by semester_course_id
                    var slot = entries.firstOrNull {
                        it.optInt("day_of_week") == dayOfWeek &&
                            it.optString("semester_course_id").equals(courseOfferingId, ignoreCase = true)
                    }

                    // 2. Match if courseOfferingId was a catalog course_id
                    val snap = librarySnapshot
                    if (slot == null && snap != null) {
                        val matchingOfferingIds = snap.offerings
                            .filter { it.optString("course_id").equals(courseOfferingId, ignoreCase = true) }
                            .map { it.optString("id") }
                            .toSet()
                        if (matchingOfferingIds.isNotEmpty()) {
                            slot = entries.firstOrNull {
                                it.optInt("day_of_week") == dayOfWeek &&
                                    it.optString("semester_course_id") in matchingOfferingIds
                            }
                        }
                    }

                    // 3. Match by course code or title in routine snapshot
                    if (slot == null) {
                        val codesMap = routineSnapshot?.optJSONObject("codes")
                        val namesMap = routineSnapshot?.optJSONObject("names")
                        val courseObj = librarySnapshot?.courses?.get(courseOfferingId)
                        val targetCode = courseObj?.optString("course_code").orEmpty()
                        val targetTitle = courseObj?.optString("course_title").orEmpty()

                        val matchedOfferingIds = mutableSetOf<String>()
                        if (codesMap != null && targetCode.isNotBlank()) {
                            codesMap.keys().forEach { id ->
                                if (codesMap.optString(id).equals(targetCode, ignoreCase = true)) {
                                    matchedOfferingIds.add(id)
                                }
                            }
                        }
                        if (namesMap != null && targetTitle.isNotBlank()) {
                            namesMap.keys().forEach { id ->
                                if (namesMap.optString(id).equals(targetTitle, ignoreCase = true)) {
                                    matchedOfferingIds.add(id)
                                }
                            }
                        }
                        if (matchedOfferingIds.isNotEmpty()) {
                            slot = entries.firstOrNull {
                                it.optInt("day_of_week") == dayOfWeek &&
                                    it.optString("semester_course_id") in matchedOfferingIds
                            }
                        }
                    }

                    if (slot != null) {
                        val rawTime = slot.optString("start_time")
                        val formattedTime = hour(rawTime)
                        val room = slot.optString("room").takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()
                        Pair(formattedTime, room)
                    } else {
                        null
                    }
                },
                onPostNotice = { title, body, courseId, onCreated ->
                    if (bId.isNotBlank()) {
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val nRepo = com.shuaib.classmate.repositories.NoticeRepository.getInstance(activity)
                                val nid = nRepo.publishSupabaseBatchNotice(bId, title, body)
                                onCreated?.invoke(nid)
                                noticeSyncedAt = 0L
                                withContext(Dispatchers.Main) {
                                    activity.findViewById<View>(R.id.rvNotices)?.let { rv ->
                                        var p: android.view.ViewParent? = rv.parent
                                        while (p is View && p.id != R.id.swipeRefresh) p = p.parent
                                        (p as? View ?: root).let { noticeRoot ->
                                            if (noticeRoot.isAttachedToWindow) loadNotices(noticeRoot)
                                        }
                                    }
                                }
                            }.onFailure { err ->
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        activity,
                                        "Assessment saved, but notice failed: ${com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(err)}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                },
                onBroadcastPush = { title, msg ->
                    if (bId.isNotBlank()) {
                        com.shuaib.classmate.utils.NotificationSender.sendToBatch(
                            batchId = bId,
                            title = title,
                            message = msg,
                            type = "assignment"
                        )
                    }
                },
                courseFilesLookup = { courseId ->
                    val files = librarySnapshot?.files ?: emptyList()
                    files.filter { it.optString("semester_course_id") == courseId }
                },
                onOpenFile = { fileObj ->
                    openFile(fileObj)
                },
                onOpenCourseFolder = { courseOfferingId, courseTitle ->
                    onOpenCourse(courseOfferingId, courseTitle, false)
                },
                onIsAtTopChanged = { isTop ->
                    swipeRefresh.isEnabled = isTop
                },
                onOpenHamburger = {
                    com.shuaib.classmate.ui.ClassMateHamburgerSheet.show(
                        activity = activity,
                        scope = scope,
                        batchId = if (bId.isNotBlank()) ({ bId }) else batchId,
                        batchLabel = batchLabel,
                        profile = profile
                    )
                },
                triggerOpenPostSheet = triggerOpenPostAssessmentSheet.value,
                onPostSheetOpened = { triggerOpenPostAssessmentSheet.value = false },
                targetAssessmentId = pendingTargetAssessmentId.value,
                onClearTargetAssessment = { pendingTargetAssessmentId.value = null }
            )
        }
    }

fun openDirectNotice(noticeId: String) = launch(activity.window.decorView) {
        val cleanId = noticeId.trim().lowercase()
        if (cleanId.isBlank()) return@launch

        val authAct = activity as? ClassMateAuthActivity
        authAct?.selectHomeTab(R.id.nav_notices)

        expandedNoticeIds.add(cleanId)
        highlightedNoticeId = cleanId
        pendingNoticeScrollId = cleanId

        val existing = noticeFeed.any { it.optString("id").equals(cleanId, ignoreCase = true) }
        if (!existing && ClassMateAcademicCache.online(activity)) {
            val fetched = runCatching {
                ClassMateAuthApi.rpc("get_public_notice", JSONObject().put("target_identifier", cleanId))
            }.getOrNull()
            val data = fetched?.optJSONObject("data") ?: fetched
            if (data != null && data.has("id")) {
                noticeFeed = (listOf(data) + noticeFeed).distinctBy { it.optString("id") }
                saveNoticeCache()
            }
        }

        val root = tabRoots[R.id.nav_notices]
        if (root != null) {
            renderNoticeFeed(root)
            val rv = root.findViewById<RecyclerView>(R.id.rvNotices)
            val feedAdapter = rv?.adapter as? NoticeFeedAdapter
            val targetPos = feedAdapter?.currentList?.indexOfFirst {
                (it as? NoticeFeedRow.NoticeCard)?.model?.id?.equals(cleanId, ignoreCase = true) == true
            } ?: (rv?.adapter as? ClassMateNoticeRows)?.currentList?.indexOfFirst { it.key.equals("notice:$cleanId", ignoreCase = true) } ?: -1
            if (targetPos >= 0 && rv != null) {
                pendingNoticeScrollId = null
                rv.postDelayed({
                    (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(targetPos, (40 * activity.resources.displayMetrics.density).toInt())
                }, 150)
                rv.postDelayed({
                    if (highlightedNoticeId.equals(cleanId, ignoreCase = true)) {
                        highlightedNoticeId = null
                        if (active(root)) renderNoticeFeed(root)
                    }
                }, 4000)
            }
        }
    }







    fun openDirectResource(resourceId: String) = launch(activity.window.decorView) {



        val meta = runCatching {



            ClassMateAuthApi.rpc("get_public_resource", JSONObject().put("target_identifier", resourceId))



        }.getOrNull()



        val data = meta?.optJSONObject("data") ?: meta



        val courseTitle = data?.optString("course_title").orEmpty()



        val semesterCourseId = data?.optString("semester_course_id").orEmpty()



        val courseCode = data?.optString("course_code").orEmpty()



        val fileBatchId = data?.optString("batch_id").orEmpty().ifBlank { "de0b3379-54a0-4275-a526-5970295c787e" }



        val displayTitle = if (courseTitle.isNotBlank()) {



            if (courseCode.isNotBlank()) "$courseTitle ($courseCode)" else courseTitle



        } else {



            "Course Files"



        }



        val canManage = profile().optString("role") in setOf("admin", "teacher") || profile().optBoolean("is_cr")



        val intent = Intent(activity, ClassMateCourseFilesActivity::class.java).apply {



            putExtra("course_id", semesterCourseId)



            putExtra("courseId", semesterCourseId)



            putExtra("course_name", displayTitle)



            putExtra("courseName", displayTitle)



            putExtra("batch_id", fileBatchId)



            putExtra("can_manage", canManage)



            putExtra("canManage", canManage)



            putExtra("role", profile().optString("role"))



            putExtra("is_cr", profile().optBoolean("is_cr"))



        }



        activity.startActivity(intent)



    }







    fun openFile(file: JSONObject, onDone: (() -> Unit)? = null) = launch(activity.window.decorView) {
        try {



        val fileId = file.optString("id").trim()



        var rawLink = file.optString("link_url").trim()



        if ((rawLink.isBlank() || rawLink.equals("null", ignoreCase = true)) && fileId.isNotBlank()) {



            val meta = runCatching {



                ClassMateAuthApi.rpc("get_public_resource", JSONObject().put("target_identifier", fileId))



            }.getOrNull()



            val data = meta?.optJSONObject("data") ?: meta



            rawLink = data?.optString("link_url").orEmpty().trim()



        }



        val linkUrl = if (rawLink.isBlank() || rawLink.equals("null", ignoreCase = true)) "" else rawLink



        if (linkUrl.isNotBlank()) {



            val validUrl = if (linkUrl.startsWith("http://", true) || linkUrl.startsWith("https://", true)) linkUrl else "https://$linkUrl"



            val uri = Uri.parse(validUrl)



            val opened = runCatching {



                CustomTabsIntent.Builder()



                    .setShowTitle(true)



                    .build()



                    .apply {



                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)



                    }



                    .launchUrl(activity, uri)



                true



            }.getOrElse { false }



            if (!opened) {



                runCatching {



                    activity.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {



                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)



                    })



                }.onFailure {



                    Toast.makeText(activity, "Unable to open link: ${it.message}", Toast.LENGTH_SHORT).show()



                }



            }



            return@launch



        }



        val cachedRes = noticeResources.values.firstOrNull {
            it.optString("resource_id") == fileId || it.optString("id") == fileId
        }
        val rawTitle = file.optString("title").trim()
            .ifBlank { cachedRes?.optString("title")?.trim().orEmpty() }
            .ifBlank { file.optString("file_name").trim() }
            .ifBlank { "ClassMate_Document" }
        val ext = file.optString("file_type").trim().lowercase()
            .ifBlank { cachedRes?.optString("file_type")?.trim()?.lowercase().orEmpty() }
            .ifBlank { rawTitle.substringAfterLast('.', "").lowercase() }
            .takeIf { it.isNotBlank() && it != "link" && it != "file" }
            ?: "pdf"
        val suggestedName = if (rawTitle.contains('.')) rawTitle else "$rawTitle.$ext"

        // Instant zero-network open if this file is already saved on local storage
        if (fileId.isNotBlank() && com.shuaib.classmate.notices.NoticeFileDownloader.tryOpenExistingLocal(
                context = activity,
                suggestedFileName = suggestedName,
                declaredMime = file.optString("mime_type").takeIf { it.isNotBlank() },
                logicalKey = fileId
            )
        ) {
            return@launch
        }

        val url = ClassMateAuthApi.signedResource(file.getString("id"))

        if (url.isNotBlank()) {
            val downloadedOk = runCatching {
                com.shuaib.classmate.notices.NoticeFileDownloader.downloadAndOpen(
                    context = activity,
                    downloadUrl = url,
                    suggestedFileName = suggestedName,
                    declaredMime = file.optString("mime_type").ifBlank { cachedRes?.optString("mime_type").orEmpty() },
                    logicalKey = fileId.takeIf { it.isNotBlank() }
                )
                true
            }.getOrElse { false }

            if (downloadedOk) return@launch

            val uri = Uri.parse(url)
            val opened = runCatching {
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .apply {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    .launchUrl(activity, uri)
                true
            }.getOrElse { false }

            if (!opened) {



                runCatching {



                    activity.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {



                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)



                    })



                }.onFailure {
                    Toast.makeText(activity, "Unable to open file: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        } finally {
            onDone?.invoke()
        }
    }







    private fun setupProfile(root: View) {
        bindHamburgerMenu(root)



        val account = profile()



        val role = account.optString("role")



        val isCr = account.optBoolean("is_cr")



        val isAdmin = role == "admin" || account.optBoolean("is_superadmin")



        val isTeacher = role == "teacher"



        val prefs = appPrefs







        root.findViewById<SwipeRefreshLayout>(R.id.swipeProfile)?.apply {



            setColorSchemeResources(R.color.cm_primary)



            setOnRefreshListener {



                refreshProfile(root, isPullToRefresh = true)



            }



        }







        val effectiveBatch = batchLabel().trim().ifBlank {
            ClassMateAcademicCache.home(activity)?.optString("label")?.trim().orEmpty()
        }

        // Bind Compact Hero Student & Batch Identity Card
        val photo = account.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
            ?: ownGoogleAvatar
        val heroAvatar = root.findViewById<ImageView>(R.id.ivHeroAvatar)
        if (heroAvatar != null) {
            if (!photo.isNullOrBlank()) {
                com.bumptech.glide.Glide.with(activity)
                    .load(photo)
                    .circleCrop()
                    .placeholder(R.drawable.ic_default_avatar)
                    .into(heroAvatar)
            } else {
                heroAvatar.setImageResource(R.drawable.ic_default_avatar)
            }
        }

        val onAvatarAction = View.OnClickListener {
            val authActivity = activity as? ClassMateAuthActivity
            if (authActivity != null) {
                val hasAvatar = !photo.isNullOrBlank()
                com.shuaib.classmate.utils.ClassMateProfileAvatarManager.showAvatarOptionsSheet(
                    authActivity,
                    hasExistingAvatar = hasAvatar,
                    onChooseGallery = { authActivity.pickProfilePhoto() },
                    onRemoveAvatar = { authActivity.removeProfilePhoto() }
                )
            }
        }
        heroAvatar?.setOnClickListener(onAvatarAction)
        root.findViewById<View>(R.id.btnHeroChangeAvatar)?.setOnClickListener(onAvatarAction)

        // Student identity details
        val fullName = account.optString("full_name").ifBlank { "ClassMate Student" }
        val studentId = account.optString("student_id").takeIf { it.isNotBlank() } ?: "MBSTU Student"
        val hometown = account.optString("hometown").takeIf { it.isNotBlank() }?.let { " · $it" } ?: " · MBSTU"

        root.findViewById<TextView>(R.id.tvHeroName)?.text = fullName
        root.findViewById<TextView>(R.id.tvHeroStudentId)?.text = studentId
        root.findViewById<TextView>(R.id.tvHeroHometown)?.text = hometown
        root.findViewById<TextView>(R.id.tvHeroBatchTitle)?.text = effectiveBatch.ifBlank { "MBSTU Academic Batch" }

        // Clean role-only status line directly under name (no pill box, pure Telegram style)
        root.findViewById<TextView>(R.id.tvHeroRoleBadge)?.apply {
            text = when {
                isAdmin -> "Admin"
                isCr -> "Class Representative"
                isTeacher -> "Faculty"
                else -> "Student"
            }
            setTextColor(activity.getColor(R.color.cm_text_secondary))
            background = null
        }

        // Keep the top header clean (no duplicate name beside the hamburger menu).
        // When scrolling, smoothly shrink & glide ONLY the avatar upward behind the camera notch.
        val headerTitle = root.findViewById<TextView>(R.id.tvProfileHeaderTitle)
        headerTitle?.visibility = View.GONE
        headerTitle?.alpha = 0f
        val avatarWrap = root.findViewById<View>(R.id.flTgHeroAvatarWrap)
        val density = activity.resources.displayMetrics.density
        val collapseDistancePx = 120f * density
        root.findViewById<androidx.core.widget.NestedScrollView>(R.id.scrollProfile)?.setOnScrollChangeListener(
            androidx.core.widget.NestedScrollView.OnScrollChangeListener { _, _, scrollY, _, _ ->
                val progress = (scrollY / collapseDistancePx).coerceIn(0f, 1f)
                avatarWrap?.apply {
                    val scale = 1f - (0.78f * progress)
                    scaleX = scale
                    scaleY = scale
                    alpha = (1f - progress * 1.15f).coerceIn(0f, 1f)
                    translationY = -44f * density * progress
                }
            }
        )

        // Show Administration section ONLY for Admin, CR, or Faculty (hidden for normal students)
        val showAdminSection = isAdmin || isCr || isTeacher
        root.findViewById<View>(R.id.tvProfileAdminHeader)?.visibility =
            if (showAdminSection) View.VISIBLE else View.GONE
        root.findViewById<View>(R.id.cardProfileAdminSection)?.visibility =
            if (showAdminSection) View.VISIBLE else View.GONE

        // Blood badge on Hero card
        val bloodGroup = account.optString("blood_group").trim()
        root.findViewById<TextView>(R.id.tvHeroBloodBadge)?.apply {
            if (bloodGroup.isNotBlank() && bloodGroup != "null") {
                visibility = View.VISIBLE
                text = "🩸 $bloodGroup"
            } else {
                visibility = View.GONE
            }
        }

        // Direct edit button on Hero card / 3-button Telegram action row
        root.findViewById<View>(R.id.btnHeroEditProfile)?.setOnClickListener {
            onEditProfile()
        }
        root.findViewById<View>(R.id.btnTgSetPhoto)?.setOnClickListener(onAvatarAction)
        root.findViewById<View>(R.id.btnTgOpenSettings)?.setOnClickListener {
            activity.startActivity(android.content.Intent(activity, ClassMateSettingsActivity::class.java))
            activity.overrideOpenTransition()
        }

        // Telegram-style Info card bindings with Copy / Edit popup menu per field
        fun copyField(label: String, value: String) {
            if (value.isBlank()) return
            val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
            android.widget.Toast.makeText(activity, "$label copied", android.widget.Toast.LENGTH_SHORT).show()
        }

        val phoneVal = listOf("phone", "mobile", "phone_number", "contact_number")
            .firstNotNullOfOrNull { key -> account.optString(key).trim().takeIf { it.isNotBlank() && it != "null" } }
            .orEmpty()
        root.findViewById<View>(R.id.rowTgInfoPhone)?.apply {
            visibility = if (phoneVal.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener { copyField("Mobile", phoneVal) }
        }
        root.findViewById<View>(R.id.divTgInfoPhone)?.visibility =
            if (phoneVal.isNotBlank()) View.VISIBLE else View.GONE
        root.findViewById<TextView>(R.id.tvTgInfoPhone)?.text = phoneVal

        val studentIdVal = account.optString("student_id").trim().takeIf { it.isNotBlank() && it != "null" } ?: studentId
        root.findViewById<TextView>(R.id.tvTgInfoStudentId)?.text = studentIdVal
        root.findViewById<View>(R.id.rowTgInfoStudentId)?.setOnClickListener {
            copyField("Student ID", studentIdVal)
        }

        val emailVal = account.optString("email").trim().takeIf { it.isNotBlank() && it != "null" }
            ?: com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email.orEmpty()
        root.findViewById<TextView>(R.id.tvTgInfoEmail)?.text = emailVal.ifBlank { "Not linked" }
        root.findViewById<View>(R.id.rowTgInfoEmail)?.setOnClickListener {
            copyField("Email", emailVal)
        }

        val batchDisplay = effectiveBatch.ifBlank { "MBSTU Academic Batch" }
        root.findViewById<TextView>(R.id.tvTgInfoBatch)?.text = batchDisplay
        root.findViewById<View>(R.id.rowTgInfoBatch)?.setOnClickListener {
            copyField("Batch", batchDisplay)
        }

        val bloodVal = bloodGroup.takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        root.findViewById<View>(R.id.rowTgInfoBlood)?.apply {
            visibility = if (bloodVal.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener { copyField("Blood Group", bloodVal) }
        }
        root.findViewById<View>(R.id.divTgInfoBlood)?.visibility = if (bloodVal.isNotBlank()) View.VISIBLE else View.GONE
        root.findViewById<TextView>(R.id.tvTgInfoBlood)?.text = bloodVal

        val hometownVal = account.optString("hometown").trim().takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        root.findViewById<View>(R.id.rowTgInfoHometown)?.apply {
            visibility = if (hometownVal.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener { copyField("Hometown", hometownVal) }
        }
        root.findViewById<View>(R.id.divTgInfoHometown)?.visibility = if (hometownVal.isNotBlank()) View.VISIBLE else View.GONE
        root.findViewById<TextView>(R.id.tvTgInfoHometown)?.text = hometownVal

        listOf(
            R.id.btnTgSetPhoto,
            R.id.btnHeroEditProfile,
            R.id.btnTgOpenSettings,
            R.id.rowTgInfoPhone,
            R.id.rowTgInfoStudentId,
            R.id.rowTgInfoEmail,
            R.id.rowTgInfoBatch,
            R.id.rowTgInfoBlood,
            R.id.rowTgInfoHometown
        ).forEach { id ->
            root.findViewById<View>(id)?.applyTgPressScale(pressedScale = 0.96f, enableHaptic = false)
        }









        // ACCOUNT & MANAGEMENT Section










        val cachedServerOwner = account.optBoolean("is_server_owner")



        val initialCanSwitch = cachedServerOwner || isTeacher || isAdmin



        val initialCanManage = initialCanSwitch || isCr







        root.v<View>(R.id.btnSwitchBatch).apply {



            text(root, R.id.tvSwitchBatchTitle, if (initialCanSwitch) "Switch Active Batch" else "Your Academic Batch")



            text(root, R.id.tvSwitchBatchSub, if (initialCanSwitch) "Active workspace and notice scope" else "Your enrolled academic batch")



            val shortBatch = effectiveBatch.split("·").firstOrNull()?.trim().orEmpty().ifBlank { effectiveBatch }
            text(root, R.id.tvSwitchBatchBadge, shortBatch.ifBlank { "MBSTU" })



            root.v<View>(R.id.ivSwitchBatchChevron).visibility = if (initialCanSwitch) View.VISIBLE else View.GONE



            if (initialCanSwitch) {



                isClickable = true



                isFocusable = true



                val typedValue = android.util.TypedValue()



                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, typedValue, true)



                setBackgroundResource(typedValue.resourceId)



                setOnClickListener { onSwitchBatch() }



            } else {



                setOnClickListener(null)



                isClickable = false



                isFocusable = false



                background = null



            }



        }











        root.v<View>(R.id.cardProfileManage).apply {



            visibility = if (initialCanManage) View.VISIBLE else View.GONE



            root.v<View>(R.id.dividerProfileManage).visibility = visibility



            text(root, R.id.tvBatchAdminTitle, if (isTeacher) "Teaching Tools" else "Batch Administration")



            text(root, R.id.tvBatchAdminSub, if (isTeacher) "Assigned courses and teaching resources" else "Manage timetable, members and batch settings")



            if (initialCanManage) {



                setOnClickListener { com.shuaib.classmate.ui.ClassMateHaptics.selection(it); onManage() }



            } else {



                setOnClickListener(null)



            }



        }

        val initialCanManageAttendance = isAdmin || cachedServerOwner



        root.v<View>(R.id.cardProfileAttendance).apply {



            visibility = if (initialCanManageAttendance) View.VISIBLE else View.GONE



            root.v<View>(R.id.dividerProfileAttendance).visibility = visibility



            if (initialCanManageAttendance) {



                setOnClickListener {



                    com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



                    val intent = Intent(activity, ClassMateAdminAttendanceActivity::class.java).apply {



                        putExtra("EXTRA_BATCH_ID", batchId())



                        putExtra("EXTRA_BATCH_LABEL", effectiveBatch)



                    }



                    activity.startActivity(intent)



                }



            } else {



                setOnClickListener(null)



            }



        }















        // Verify global owner status and batch management permissions with server RPC



        scope.launch {



            try {



                val isServerOwner = ClassMateAuthApi.rpcText("is_owner", JSONObject()).trim() == "true"



                account.put("is_server_owner", isServerOwner)



                if (active(root)) {



                    val canSwitch = isServerOwner || isTeacher || isAdmin



                    val canManage = isServerOwner || isTeacher || isCr || isAdmin







                    text(root, R.id.tvSwitchBatchTitle, if (canSwitch) "Switch Active Batch" else "Your Academic Batch")



                    text(root, R.id.tvSwitchBatchSub, if (canSwitch) "Active workspace and notice scope" else "Your enrolled academic batch")



                    root.v<View>(R.id.ivSwitchBatchChevron).visibility = if (canSwitch) View.VISIBLE else View.GONE



                    root.v<View>(R.id.btnSwitchBatch).apply {



                        if (canSwitch) {



                            isClickable = true



                            isFocusable = true



                            val typedValue = android.util.TypedValue()



                            activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, typedValue, true)



                            setBackgroundResource(typedValue.resourceId)



                            setOnClickListener { onSwitchBatch() }



                        } else {



                            setOnClickListener(null)



                            isClickable = false



                            isFocusable = false



                            background = null



                        }



                    }







                    root.v<View>(R.id.cardProfileManage).apply {



                        visibility = if (canManage) View.VISIBLE else View.GONE



                        root.v<View>(R.id.dividerProfileManage).visibility = visibility



                        text(root, R.id.tvBatchAdminTitle, if (isTeacher) "Teaching Tools" else "Batch Administration")



                        text(root, R.id.tvBatchAdminSub, if (isTeacher) "Assigned courses and teaching resources" else "Manage timetable, members and batch settings")



                        if (canManage) {



                            setOnClickListener { com.shuaib.classmate.ui.ClassMateHaptics.selection(it); onManage() }



                        } else {



                            setOnClickListener(null)



                        }



                    }

                    val canManageAttendance = isAdmin || isServerOwner || canManage



                    root.v<View>(R.id.cardProfileAttendance).apply {



                        visibility = if (canManageAttendance) View.VISIBLE else View.GONE



                        root.v<View>(R.id.dividerProfileAttendance).visibility = visibility



                        if (canManageAttendance) {



                            setOnClickListener {



                                com.shuaib.classmate.ui.ClassMateHaptics.selection(it)



                                val intent = Intent(activity, ClassMateAdminAttendanceActivity::class.java).apply {



                                    putExtra("EXTRA_BATCH_ID", batchId())



                                    putExtra("EXTRA_BATCH_LABEL", effectiveBatch)



                                }



                                activity.startActivity(intent)



                            }



                        } else {



                            setOnClickListener(null)



                        }



                    }











                }



            } catch (_: Exception) {}



        }







        // PREFERENCES & APPEARANCE Section



        val btnLight = root.v<View>(R.id.btnThemeLight)



        val btnDark = root.v<View>(R.id.btnThemeDark)



        val btnSystem = root.v<View>(R.id.btnThemeSystem)



        val tvSub = root.v<TextView>(R.id.tvThemeAppearanceSub)







        fun updateThemeControls(mode: String) {



            val isLight = mode == "light"



            val isDark = mode == "dark"



            val isSys = mode == "system"







            btnLight.setBackgroundResource(if (isLight) R.drawable.bg_segmented_item_active else android.R.color.transparent)



            root.v<ImageView>(R.id.ivThemeLightIcon).imageTintList = android.content.res.ColorStateList.valueOf(



                activity.getColor(if (isLight) R.color.cm_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeLightText).setTextColor(



                activity.getColor(if (isLight) R.color.cm_text_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeLightText).typeface = if (isLight) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT







            btnDark.setBackgroundResource(if (isDark) R.drawable.bg_segmented_item_active else android.R.color.transparent)



            root.v<ImageView>(R.id.ivThemeDarkIcon).imageTintList = android.content.res.ColorStateList.valueOf(



                activity.getColor(if (isDark) R.color.cm_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeDarkText).setTextColor(



                activity.getColor(if (isDark) R.color.cm_text_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeDarkText).typeface = if (isDark) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT







            btnSystem.setBackgroundResource(if (isSys) R.drawable.bg_segmented_item_active else android.R.color.transparent)



            root.v<ImageView>(R.id.ivThemeSystemIcon).imageTintList = android.content.res.ColorStateList.valueOf(



                activity.getColor(if (isSys) R.color.cm_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeSystemText).setTextColor(



                activity.getColor(if (isSys) R.color.cm_text_primary else R.color.cm_text_secondary))



            root.v<TextView>(R.id.tvThemeSystemText).typeface = if (isSys) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT







            tvSub.text = when (mode) {



                "light" -> "Clean light palette"



                "dark" -> "Comfortable dark palette"



                else -> "Following device system settings"



            }







            root.findViewById<ImageView>(R.id.ivThemeIcon)?.setImageResource(



                when (mode) {



                    "light" -> R.drawable.ic_sun



                    "dark" -> R.drawable.ic_dark_mode



                    else -> R.drawable.ic_monitor



                }



            )



        }







        updateThemeControls(prefs.getThemeMode())







        btnLight.setOnClickListener {
            prefs.setThemeMode("light")
            updateThemeControls("light")
            com.shuaib.classmate.utils.ThemeColors.applyThemeModeSmoothly(activity, "light")
        }

        btnDark.setOnClickListener {
            prefs.setThemeMode("dark")
            updateThemeControls("dark")
            com.shuaib.classmate.utils.ThemeColors.applyThemeModeSmoothly(activity, "dark")
        }

        btnSystem.setOnClickListener {
            prefs.setThemeMode("system")
            updateThemeControls("system")
            com.shuaib.classmate.utils.ThemeColors.applyThemeModeSmoothly(activity, "system")
        }







        // Notice Read Receipts



        root.v<View>(R.id.rowReadReceipts).apply {



            visibility = if (isAdmin) View.VISIBLE else View.GONE



            root.v<View>(R.id.dividerReadReceipts).visibility = visibility



            if (isAdmin) {



                val switch = root.v<SwitchCompat>(R.id.switchReadReceipts)



                val status = root.v<TextView>(R.id.tvReadReceiptsStatus)



                switch.isChecked = prefs.isNoticeReadReceiptsEnabled()



                status.text = if (switch.isChecked) "Recording your reads on notices" else "Silent mode — your reads are not recorded"



                scope.launch {



                    runCatching {



                        val prefsJson = ClassMateAuthApi.rpc("owner_preferences", JSONObject())



                        if (active(root) && prefsJson.has("read_receipts_enabled")) {



                            val enabled = prefsJson.optBoolean("read_receipts_enabled", true)



                            prefs.setNoticeReadReceiptsEnabled(enabled)



                            switch.isChecked = enabled



                            status.text = if (enabled) "Recording your reads on notices" else "Silent mode — your reads are not recorded"



                        }



                    }



                }



                switch.setOnCheckedChangeListener { _, checked ->
                    prefs.setNoticeReadReceiptsEnabled(checked)
                    status.text = if (checked) "Recording your reads on notices" else "Silent mode — your reads are not recorded"
                    noticeReadSent.clear()
                    noticeTabVisitId++
                    scope.launch {
                        runCatching {
                            ClassMateAuthApi.rpc("save_owner_preferences", JSONObject().put("target_read_receipts", checked))
                        }
                    }
                }
            }
        }







        // NOTIFICATIONS & CONNECTIVITY Section



        root.v<SwitchCompat>(R.id.switchNotifications).apply {



            (parent as? View)?.visibility = if (isTeacher) View.GONE else View.VISIBLE



            val channelBlocked = com.shuaib.classmate.utils.ClassMateNotificationChannels.isGeneralChannelDisabled(activity)



            val isNotifActive = prefs.isNotificationsEnabled() && androidx.core.app.NotificationManagerCompat.from(activity).areNotificationsEnabled() && !channelBlocked



            isChecked = isNotifActive



            val pill = root.v<TextView>(R.id.tvPushStatusPill)



            pill.text = if (isNotifActive) "ACTIVE" else "DISABLED"



            pill.setTextColor(activity.getColor(if (isNotifActive) R.color.cm_success else R.color.cm_text_muted))



            pill.setBackgroundResource(if (isNotifActive) R.drawable.bg_status_pill_active else R.drawable.bg_status_pill_inactive)



            if (prefs.isNotificationsEnabled() && !isChecked) {



                root.v<TextView>(R.id.tvNotificationStatus).text = "Blocked in Android settings. Tap to enable."



            }



            setOnCheckedChangeListener { _, checked ->



                if (checked) {



                    onEnableNotifications()



                    return@setOnCheckedChangeListener



                }



                prefs.setNotificationsEnabled(checked)



                pill.text = "DISABLED"



                pill.setTextColor(activity.getColor(R.color.cm_text_muted))



                pill.setBackgroundResource(R.drawable.bg_status_pill_inactive)



                FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->



                    scope.launch {



                        runCatching {



                            if (checked) ClassMateAuthApi.registerDeviceToken(token)



                            else ClassMateAuthApi.unregisterDeviceToken(token)



                        }



                    }



                }



            }



        }



        root.v<View>(R.id.tvNotificationStatus).setOnClickListener { onEnableNotifications() }







        // UTILITIES & STORAGE Section



        val r2StorageRow = root.findViewById<View>(R.id.layoutR2Storage)



        val r2StorageDivider = root.findViewById<View>(R.id.dividerR2Storage)



        if (r2StorageRow != null) {
            // Keep Cloudflare R2 internal storage quota hidden from the profile screen to keep it clean and minimal
            r2StorageRow.visibility = View.GONE
            r2StorageDivider?.visibility = View.GONE
        }







        fun calcStorageBytes(): Long {



            var total = 0L



            activity.cacheDir.listFiles()?.forEach { total += it.length() }



            return total



        }



        fun refreshStorageText() {



            val mb = calcStorageBytes().toDouble() / (1024 * 1024)



            val formattedMb = String.format(java.util.Locale.US, "%.1f", maxOf(mb, 0.0))



            text(root, R.id.tvCacheStorageSubtitle, "Local timetable, notices, and offline resources ($formattedMb MB cached)")



        }



        refreshStorageText()







        root.v<View>(R.id.btnClearCache).setOnClickListener {



            AlertDialog.Builder(activity).setTitle("Clear offline cache")



                .setMessage("Remove temporary timetable, notices, and cached resources from this device?")



                .setPositiveButton("Clear") { _, _ ->



                    ClassMateAcademicCache.clear(activity)



                    noticeFeed = emptyList(); noticeBatch = ""; noticeStates.clear(); noticeAuthors.clear(); noticeReadCounts.clear(); noticeReaderPreviews.clear(); noticePolls.clear()



                    activity.cacheDir.listFiles()?.forEach { file -> file.deleteRecursively() }



                    Toast.makeText(activity, "Offline cache cleared", Toast.LENGTH_SHORT).show()



                    refreshStorageText()



                }.setNegativeButton("Cancel", null).show()



        }







        // SYSTEM & UPDATES Section



        text(root, R.id.tvAppVersion, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")



        root.v<View>(R.id.layoutCheckUpdates).setOnClickListener {



            activity.startActivity(Intent(activity, UpdateActionActivity::class.java)



                .setAction(UpdateActionActivity.ACTION_RETRY))



        }







        root.v<SwitchCompat>(R.id.switchAutoUpdates).apply {



            isChecked = prefs.isAutoUpdateEnabled()



            setOnCheckedChangeListener { _, checked ->



                prefs.setAutoUpdateEnabled(checked)



                UpdateCoordinator.schedule(activity)



                if (checked) UpdateCoordinator.enqueueForegroundCheck(activity)



            }



        }







        root.v<SwitchCompat>(R.id.switchWifiOnlyUpdates).apply {



            isChecked = prefs.isWifiOnlyUpdates()



            setOnCheckedChangeListener { _, checked ->



                prefs.setWifiOnlyUpdates(checked)



                UpdateCoordinator.schedule(activity)



                if (!checked) UpdateCoordinator.enqueueForegroundCheck(activity)



            }



        }







        root.v<View>(R.id.cardAboutDeveloper).setOnClickListener { ClassMateFeatureUi.developer(activity) }







        // Sign Out Button



        root.v<View>(R.id.btnLogout).setOnClickListener { onSignOut() }

        // Telegram-style silky press-scale feedback across all Profile/Settings rows
        listOf(
            R.id.btnHeroEditProfile,
            R.id.btnHeroBatch,
            R.id.btnSwitchBatch,
            R.id.cardProfileManage,
            R.id.cardProfileAttendance,
            R.id.rowNotifications,
            R.id.rowReadReceipts,
            R.id.rowOfflineStorage,
            R.id.layoutR2Storage,
            R.id.layoutCheckUpdates,
            R.id.rowAuto,
            R.id.rowWifi,
            R.id.cardAboutDeveloper,
            R.id.btnLogout
        ).forEach { id ->
            root.findViewById<View>(id)?.applyTgPressScale(pressedScale = 0.985f, enableHaptic = false)
        }



    }







    private fun refreshProfile(root: View, isPullToRefresh: Boolean = false) {



        val swipe = root.findViewById<SwipeRefreshLayout>(R.id.swipeProfile)



        if (isPullToRefresh) {



            swipe?.isRefreshing = true



        }



        val authActivity = activity as? ClassMateAuthActivity



        if (authActivity != null) {



            authActivity.refreshProfileFromScreen { _ ->



                if (root.isAttachedToWindow) {



                    swipe?.isRefreshing = false



                    setupProfile(root)



                }



            }



        } else {



            swipe?.isRefreshing = false



        }



    }







    private fun showProfileDetails(root: View): Unit = launch(root) {



        val account = profile()



        val departmentId = account.optString("department_id")



        val department = if (departmentId.isBlank() || departmentId == "null") "Global"



            else ClassMateAuthApi.rows("departments", "select=name&id=eq.$departmentId")



                .optJSONObject(0)?.optString("name") ?: "Unknown"



        val assignedBatch = account.optString("batch_id")



        val batch = if (assignedBatch.isBlank() || assignedBatch == "null") "None"



            else ClassMateAuthApi.rows("batches",



                "select=batch_number,academic_session&id=eq.$assignedBatch")



                .optJSONObject(0)?.let {



                    "${it.optInt("batch_number")} · session ${ClassMateAcademicSession.format(it.optInt("academic_session"))}" } ?: "Unknown"



        val semesters = if (batchId().isBlank()) JSONArray() else ClassMateAuthApi.rows("semesters",



            "select=semester_number&batch_id=eq.${batchId()}&status=eq.active&limit=1")



        if (!root.isAttachedToWindow) return@launch



        val isTeacher = account.optString("role") == "teacher"



        val details = if (isTeacher) {



            listOf(



                "Email: ${account.optString("email")}",



                "Role: Teacher",



                "Verification: ${account.optString("verification_status")}",



            ).joinToString("\n")



        } else {



            listOf(



                "Email: ${account.optString("email")}",



                "Role: ${account.optString("role")}",



                "Department: $department",



                "Assigned batch: $batch",



                "Current semester: ${semesters.optJSONObject(0)?.optInt("semester_number") ?: "None"}",



                "CR: ${if (account.optBoolean("is_cr")) "Yes" else "No"}",



                "Verification: ${account.optString("verification_status")}",



            ).joinToString("\n")



        }



        AlertDialog.Builder(activity).setTitle("Profile details").setMessage(details)



            .setPositiveButton("Close", null)



            .apply {



                if (account.optString("role") in setOf("admin", "teacher"))



                    setNeutralButton("Switch batch") { _, _ -> onSwitchBatch() }



            }.show()



    }





    fun pauseTransitWebView() {
        tabRoots[R.id.nav_transit]?.findViewById<android.webkit.WebView>(R.id.transit_webview)?.apply {
            evaluateJavascript("if (window.pauseLiveTransit) { window.pauseLiveTransit(); }", null)
            onPause()
            pauseTimers()
        }
    }

    fun resumeTransitWebView() {
        tabRoots[R.id.nav_transit]?.findViewById<android.webkit.WebView>(R.id.transit_webview)?.apply {
            onResume()
            resumeTimers()
            evaluateJavascript("if (window.resumeLiveTransit) { window.resumeLiveTransit(); }", null)
        }
    }

    fun onPause() {
        stopNoticePoller()
        pauseTransitWebView()
    }

}
