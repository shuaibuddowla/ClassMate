package com.shuaib.classmate.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.shuaib.classmate.R
import com.shuaib.classmate.activities.ClassMateAcademicCache
import com.shuaib.classmate.activities.ClassMateCalendarData
import com.shuaib.classmate.activities.SplashActivity
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import com.shuaib.classmate.notices.NoticeCacheStore
import com.shuaib.classmate.repositories.AssessmentRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class ClassMateWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            updateWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_OVERVIEW) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ClassMateWidget::class.java))
            ids.forEach { id -> updateWidget(context, manager, id) }
        }
    }

    companion object {
        private const val ACTION_REFRESH_OVERVIEW = "com.shuaib.classmate.widget.ACTION_REFRESH_OVERVIEW"
        private const val NOTICE_REQUEST_OFFSET = 10_000
        private const val DEADLINE_REQUEST_OFFSET = 15_000
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            widgetId: Int,
            optionsOverride: Bundle? = null
        ) {
            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(widgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 240)
            val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)

            val views = RemoteViews(context.packageName, R.layout.widget_classmate)
            val cal = Calendar.getInstance()
            val dayFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
            views.setTextViewText(R.id.tvWidgetDay, dayFormat.format(cal.time))
            views.setViewVisibility(R.id.tvWidgetDay, if (minWidthDp < 185) View.GONE else View.VISIBLE)

            // Holiday / closure reason for empty class list
            val homeProfile = ClassMateAcademicCache.home(context)
            val homeUserId = homeProfile?.optString("id")?.trim().orEmpty().ifBlank { "default_user" }
            val closureReason = runCatching {
                ClassMateCalendarData(context) { homeUserId }.classClosure(LocalDate.now())
            }.getOrNull()
            views.setTextViewText(
                R.id.tvWidgetEmptySchedule,
                if (!closureReason.isNullOrBlank()) "$closureReason\nNo classes today" else "No classes scheduled today"
            )

            // Header opens Timetable via SplashActivity
            views.setOnClickPendingIntent(
                R.id.widgetOverviewHeader,
                createSplashPendingIntent(context, widgetId, "timetable")
            )

            // Refresh icon refreshes widget data
            val refreshIntent = Intent(context, ClassMateWidget::class.java).apply {
                action = ACTION_REFRESH_OVERVIEW
            }
            views.setOnClickPendingIntent(
                R.id.btnWidgetOpen,
                PendingIntent.getBroadcast(
                    context,
                    widgetId + 25000,
                    refreshIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Scrollable Today's Classes list
            val adapterIntent = Intent(context, WidgetTimetableService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.lvWidgetPeriods, adapterIntent)
            views.setEmptyView(R.id.lvWidgetPeriods, R.id.tvWidgetEmptySchedule)

            val templateIntent = Intent(context, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("OPEN_TAB", "timetable")
            }
            views.setPendingIntentTemplate(
                R.id.lvWidgetPeriods,
                PendingIntent.getActivity(
                    context,
                    widgetId + 20000,
                    templateIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
            )

            // Default fallback texts & tap targets before cache/Supabase bind
            views.setTextViewText(R.id.tvWidgetAssignment, "No upcoming deadlines")
            views.setTextViewText(R.id.tvWidgetDaysLeft, "")
            views.setOnClickPendingIntent(
                R.id.widgetDeadlineRow,
                createSplashPendingIntent(context, widgetId + DEADLINE_REQUEST_OFFSET, "upcoming")
            )

            views.setTextViewText(R.id.tvWidgetNoticeTitle, "No notices yet")
            views.setTextViewText(R.id.tvWidgetNoticeTime, "")
            views.setOnClickPendingIntent(
                R.id.widgetNoticeRow,
                createSplashPendingIntent(context, widgetId + NOTICE_REQUEST_OFFSET, "notices")
            )

            views.setViewVisibility(R.id.widgetNoticeRow, if (minHeightDp < 130) View.GONE else View.VISIBLE)

            appWidgetManager.updateAppWidget(widgetId, views)
            appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lvWidgetPeriods)

            syncOverviewFromSupabaseAsync(context.applicationContext, appWidgetManager, widgetId)
        }

        private fun syncOverviewFromSupabaseAsync(
            context: Context,
            appWidgetManager: AppWidgetManager,
            widgetId: Int
        ) {
            widgetScope.launch {
                val profile = ClassMateAcademicCache.home(context)
                val userId = profile?.optString("id")?.trim().orEmpty()
                val batchId = profile?.optString("batch_id")?.trim().orEmpty()
                    .ifBlank { com.shuaib.classmate.utils.AppContextManager.getBatchId() }

                // 1. Bind cached data immediately
                val cachedViews = RemoteViews(context.packageName, R.layout.widget_classmate)
                var hasCached = false
                if (bindUpcomingAssessment(context, batchId, cachedViews, widgetId)) hasCached = true
                if (bindCachedNotice(context, userId, batchId, cachedViews, widgetId)) hasCached = true
                if (hasCached) {
                    appWidgetManager.partiallyUpdateAppWidget(widgetId, cachedViews)
                }

                // 2. Refresh live from Supabase when authenticated
                if (!ClassMateAuthApi.hasSavedSession() || batchId.isBlank()) return@launch

                val resolvedUser = userId.ifBlank { "default_user" }
                runCatching {
                    ClassMateCalendarData(context) { resolvedUser }.refresh(LocalDate.now().year, force = false)
                }

                runCatching {
                    AssessmentRepository.getInstance(context).refreshFromRemote(batchId)
                }

                val liveNotice = runCatching {
                    ClassMateAuthApi.rows(
                        "notices",
                        "select=id,title,body,published_at&batch_id=eq.$batchId&order=published_at.desc,id.desc&limit=1"
                    ).optJSONObject(0)
                }.getOrNull()

                val freshViews = RemoteViews(context.packageName, R.layout.widget_classmate)
                val closureReason = runCatching {
                    ClassMateCalendarData(context) { resolvedUser }.classClosure(LocalDate.now())
                }.getOrNull()
                freshViews.setTextViewText(
                    R.id.tvWidgetEmptySchedule,
                    if (!closureReason.isNullOrBlank()) "$closureReason\nNo classes today" else "No classes scheduled today"
                )

                bindUpcomingAssessment(context, batchId, freshViews, widgetId)
                if (liveNotice != null) {
                    bindNoticeJson(context, liveNotice, freshViews, widgetId)
                } else {
                    bindCachedNotice(context, userId, batchId, freshViews, widgetId)
                }

                appWidgetManager.partiallyUpdateAppWidget(widgetId, freshViews)
                appWidgetManager.notifyAppWidgetViewDataChanged(widgetId, R.id.lvWidgetPeriods)
            }
        }

        private fun bindUpcomingAssessment(
            context: Context,
            batchId: String,
            views: RemoteViews,
            widgetId: Int
        ): Boolean {
            if (batchId.isBlank()) return false
            val prefs = context.getSharedPreferences("classmate_assessments_store", Context.MODE_PRIVATE)
            val raw = prefs.getString("assessments_$batchId", null) ?: return false
            return runCatching {
                val arr = JSONArray(raw)
                val today = LocalDate.now()
                var bestTitle = ""
                var bestCode = ""
                var bestId = ""
                var bestDaysLeft = Long.MAX_VALUE

                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val dateStr = obj.optString("deadlineDate").trim()
                    if (dateStr.isBlank()) continue
                    val dueDate = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: continue
                    val daysLeft = ChronoUnit.DAYS.between(today, dueDate)
                    if (daysLeft < 0) continue
                    if (daysLeft < bestDaysLeft) {
                        bestDaysLeft = daysLeft
                        bestTitle = obj.optString("title").trim()
                        bestCode = obj.optString("courseCode").trim()
                        bestId = obj.optString("id").trim()
                    }
                }

                if (bestDaysLeft == Long.MAX_VALUE) return@runCatching false

                val label = listOf(bestCode, bestTitle).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "Upcoming Assessment" }
                val daysText = when (bestDaysLeft) {
                    0L -> "Today"
                    1L -> "1d left"
                    else -> "${bestDaysLeft}d left"
                }

                views.setTextViewText(R.id.tvWidgetAssignment, label)
                views.setTextViewText(R.id.tvWidgetDaysLeft, daysText)

                val intent = Intent(context, SplashActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("OPEN_TAB", "upcoming")
                    if (bestId.isNotBlank()) putExtra("EXTRA_ASSESSMENT_ID", bestId)
                }
                views.setOnClickPendingIntent(
                    R.id.widgetDeadlineRow,
                    PendingIntent.getActivity(
                        context,
                        widgetId + DEADLINE_REQUEST_OFFSET,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
                true
            }.getOrDefault(false)
        }

        private fun bindCachedNotice(
            context: Context,
            userId: String,
            batchId: String,
            views: RemoteViews,
            widgetId: Int
        ): Boolean {
            if (userId.isBlank() || batchId.isBlank()) return false
            val cached = NoticeCacheStore.readCache(context, userId, batchId)
            val first = cached?.notices?.firstOrNull() ?: return false
            bindNoticeJson(context, first, views, widgetId)
            return true
        }

        private fun bindNoticeJson(
            context: Context,
            notice: JSONObject,
            views: RemoteViews,
            widgetId: Int
        ) {
            val noticeId = notice.optString("id").trim()
            val title = notice.optString("title").trim()
                .ifBlank { notice.optString("body").trim().take(60) }
                .ifBlank { "Latest notice" }
            val stamp = notice.optString("published_at").trim()
                .ifBlank { notice.optString("created_at").trim() }
            val millis = runCatching { Instant.parse(stamp).toEpochMilli() }.getOrNull()

            views.setTextViewText(R.id.tvWidgetNoticeTitle, title)
            views.setTextViewText(R.id.tvWidgetNoticeTime, relativeTime(millis))

            val intent = Intent(context, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("OPEN_TAB", "notices")
                if (noticeId.isNotBlank()) putExtra("TARGET_NOTICE_ID", noticeId)
            }
            views.setOnClickPendingIntent(
                R.id.widgetNoticeRow,
                PendingIntent.getActivity(
                    context,
                    widgetId + NOTICE_REQUEST_OFFSET,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }

        private fun createSplashPendingIntent(
            context: Context,
            requestCode: Int,
            openTab: String
        ): PendingIntent {
            val intent = Intent(context, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("OPEN_TAB", openTab)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun relativeTime(millis: Long?): String {
            val timestamp = millis ?: return "New"
            val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
            return when {
                diff < TimeUnit.MINUTES.toMillis(1) -> "Now"
                diff < TimeUnit.HOURS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toMinutes(diff)}m"
                diff < TimeUnit.DAYS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toHours(diff)}h"
                else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestamp))
            }
        }
    }
}
