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
import com.shuaib.classmate.activities.SplashActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class BusScheduleWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            updateWidget(context, appWidgetManager, widgetId)
        }
        syncFromApiAsync(context, appWidgetIds)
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
        val manager = AppWidgetManager.getInstance(context)
        val widgetIds = manager.getAppWidgetIds(
            ComponentName(context, BusScheduleWidget::class.java)
        )
        when (intent.action) {
            ACTION_TOGGLE_DIRECTION -> {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val next = when (prefs.getString(KEY_DIRECTION, DIR_ALL)) {
                    DIR_ALL -> DIR_CAMPUS
                    DIR_CAMPUS -> DIR_CITY
                    else -> DIR_ALL
                }
                prefs.edit().putString(KEY_DIRECTION, next).apply()
                widgetIds.forEach { id ->
                    updateWidget(context, manager, id)
                }
                manager.notifyAppWidgetViewDataChanged(widgetIds, R.id.lvWidgetBuses)
            }

            ACTION_REFRESH_BUS -> {
                widgetIds.forEach { id ->
                    val views = RemoteViews(context.packageName, R.layout.widget_bus_schedule)
                    views.setTextViewText(R.id.tvWidgetBusUpdated, "Syncing…")
                    manager.partiallyUpdateAppWidget(id, views)
                }
                syncFromApiAsync(context, widgetIds)
            }
        }
    }

    companion object {
        @Volatile
        var pendingOpenBusMode: Boolean = false

        const val PREFS_NAME = "classmate_bus_widget"
        const val KEY_DIRECTION = "direction_filter"
        const val KEY_LAST_SYNC = "last_sync_label"
        const val DIR_ALL = "all"
        const val DIR_CAMPUS = "campus"
        const val DIR_CITY = "city"

        private const val ACTION_TOGGLE_DIRECTION = "com.shuaib.classmate.widget.ACTION_TOGGLE_BUS_DIRECTION"
        private const val ACTION_REFRESH_BUS = "com.shuaib.classmate.widget.ACTION_REFRESH_BUS_SCHEDULE"
        private const val BUS_API_URL = "https://transport.mbstu.ac.bd/api/bus-schedule/"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val httpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            widgetId: Int,
            optionsOverride: Bundle? = null
        ) {
            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(widgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
            val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
            val isCompact = minWidthDp < 210 || minHeightDp < 150
            val isTiny2x2 = minWidthDp < 200 || minHeightDp < 150

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val dir = prefs.getString(KEY_DIRECTION, DIR_ALL) ?: DIR_ALL
            val lastSync = prefs.getString(KEY_LAST_SYNC, "") ?: ""

            val views = RemoteViews(context.packageName, R.layout.widget_bus_schedule)
            views.setTextViewText(R.id.tvWidgetBusTitle, "ClassMate")
            views.setTextViewText(
                R.id.tvWidgetBusUpdated,
                if (lastSync.isBlank() || isCompact) "Bus Schedule" else "Bus Schedule · $lastSync"
            )
            views.setViewVisibility(R.id.tvWidgetBusUpdated, if (minHeightDp < 120) View.GONE else View.VISIBLE)

            val dirLabel = when (dir) {
                DIR_CAMPUS -> if (isCompact) "C→City" else "Campus → City"
                DIR_CITY -> if (isCompact) "City→C" else "City → Campus"
                else -> "All"
            }
            views.setTextViewText(R.id.btnWidgetBusDirection, dirLabel)
            views.setViewVisibility(R.id.btnWidgetBusDirection, if (minWidthDp < 155) View.GONE else View.VISIBLE)

            // Header click opens SplashActivity -> ClassMateAuthActivity -> Timetable -> Bus Schedule
            val openBusTabIntent = Intent(context, SplashActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("OPEN_TAB", "bus_schedule")
            }
            val headerPending = PendingIntent.getActivity(
                context,
                widgetId + 31000,
                openBusTabIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetBusHeader, headerPending)
            views.setOnClickPendingIntent(R.id.tvWidgetBusTitle, headerPending)

            // Direction toggle broadcast
            val toggleIntent = Intent(context, BusScheduleWidget::class.java).apply {
                action = ACTION_TOGGLE_DIRECTION
            }
            views.setOnClickPendingIntent(
                R.id.btnWidgetBusDirection,
                PendingIntent.getBroadcast(
                    context,
                    widgetId + 32000,
                    toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // Refresh broadcast
            val refreshIntent = Intent(context, BusScheduleWidget::class.java).apply {
                action = ACTION_REFRESH_BUS
            }
            views.setOnClickPendingIntent(
                R.id.btnWidgetBusRefresh,
                PendingIntent.getBroadcast(
                    context,
                    widgetId + 33000,
                    refreshIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            // RemoteViews list adapter vs Compact 2x2 single-soonest-bus mode
            if (isTiny2x2) {
                views.setViewVisibility(R.id.lvWidgetBuses, View.GONE)
                views.setViewVisibility(R.id.tvWidgetBusEmpty, View.GONE)
                views.setViewVisibility(R.id.layoutWidgetBusCompact, View.VISIBLE)
                bindCompactSoonestBus(context, views, dir)
                views.setOnClickPendingIntent(R.id.layoutWidgetBusCompact, headerPending)
            } else {
                views.setViewVisibility(R.id.layoutWidgetBusCompact, View.GONE)
                views.setViewVisibility(R.id.lvWidgetBuses, View.VISIBLE)

                val adapterIntent = Intent(context, WidgetBusScheduleService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                views.setRemoteAdapter(R.id.lvWidgetBuses, adapterIntent)
                views.setEmptyView(R.id.lvWidgetBuses, R.id.tvWidgetBusEmpty)

                // Tapping any bus card opens SplashActivity -> Timetable with Bus Schedule toggle selected
                val cardTemplateIntent = Intent(context, SplashActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("OPEN_TAB", "bus_schedule")
                }
                views.setPendingIntentTemplate(
                    R.id.lvWidgetBuses,
                    PendingIntent.getActivity(
                        context,
                        widgetId + 34000,
                        cardTemplateIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                )
            }

            appWidgetManager.updateAppWidget(widgetId, views)
        }

        private fun bindCompactSoonestBus(context: Context, views: RemoteViews, dir: String) {
            val now = LocalTime.now()
            val showCampus = dir == DIR_ALL || dir == DIR_CAMPUS
            val showCity = dir == DIR_ALL || dir == DIR_CITY
            val patterns = listOf("h:mm a", "hh:mm a", "H:mm", "HH:mm")

            fun parseTime(raw: String): LocalTime? {
                for (p in patterns) {
                    try {
                        return LocalTime.parse(raw.uppercase(Locale.ENGLISH), DateTimeFormatter.ofPattern(p, Locale.ENGLISH))
                    } catch (_: Exception) {
                    }
                }
                return null
            }

            var bestName = "Bus Schedule"
            var bestDir = "No upcoming trips"
            var bestTime = "—"
            var bestMins = Long.MAX_VALUE

            val cacheFile = File(context.cacheDir, "mbstu_live_bus_schedules.json")
            if (cacheFile.exists()) {
                runCatching {
                    val arr = JSONArray(cacheFile.readText())
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("bus_name_bn", obj.optString("bus_no")).trim()
                        if (name.isBlank()) continue
                        if (showCampus) {
                            val cArr = obj.optJSONArray("campus_departures")
                            if (cArr != null) {
                                for (j in 0 until cArr.length()) {
                                    val s = cArr.optString(j).trim()
                                    val t = parseTime(s) ?: continue
                                    if (!t.isBefore(now)) {
                                        val mins = java.time.Duration.between(now, t).toMinutes().coerceAtLeast(0)
                                        if (mins < bestMins) {
                                            bestMins = mins
                                            bestName = name
                                            bestDir = "Campus → City"
                                            bestTime = s
                                        }
                                    }
                                }
                            }
                        }
                        if (showCity) {
                            val tArr = obj.optJSONArray("city_departures")
                            if (tArr != null) {
                                for (j in 0 until tArr.length()) {
                                    val s = tArr.optString(j).trim()
                                    val t = parseTime(s) ?: continue
                                    if (!t.isBefore(now)) {
                                        val mins = java.time.Duration.between(now, t).toMinutes().coerceAtLeast(0)
                                        if (mins < bestMins) {
                                            bestMins = mins
                                            bestName = name
                                            bestDir = "City → Campus"
                                            bestTime = s
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            views.setTextViewText(R.id.tvCompactBusName, bestName)
            views.setTextViewText(R.id.tvCompactBusDir, bestDir)
            views.setTextViewText(R.id.tvCompactBusTime, bestTime)
            if (bestMins != Long.MAX_VALUE) {
                val badge = when {
                    bestMins <= 0 -> "Now"
                    bestMins < 60 -> "Next ${bestMins}m"
                    else -> "Next ${bestMins / 60}h ${bestMins % 60}m"
                }
                views.setTextViewText(R.id.tvCompactBusStatus, badge)
                views.setInt(R.id.tvCompactBusStatus, "setBackgroundResource", R.drawable.bg_badge_emerald)
                views.setTextColor(R.id.tvCompactBusStatus, 0xFF10B981.toInt())
            } else {
                views.setTextViewText(R.id.tvCompactBusStatus, "Done")
                views.setInt(R.id.tvCompactBusStatus, "setBackgroundResource", R.drawable.bg_toggle_container)
                views.setTextColor(R.id.tvCompactBusStatus, 0xFF94A3B8.toInt())
            }
        }

        private fun syncFromApiAsync(context: Context, widgetIds: IntArray) {
            val appContext = context.applicationContext
            widgetScope.launch {
                try {
                    val body = """{"status":"success"}""".toRequestBody("application/json".toMediaType())
                    val req = Request.Builder()
                        .url(BUS_API_URL)
                        .post(body)
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val raw = resp.body?.string() ?: return@use
                        val json = JSONObject(raw)
                        if (json.optString("status") != "success") return@use
                        val data = json.optJSONArray("data") ?: return@use

                        val normalized = JSONArray()
                        for (i in 0 until data.length()) {
                            val b = data.optJSONObject(i) ?: continue
                            val busNo = b.optString("busNo").trim()
                            if (busNo.isBlank()) continue
                            normalized.put(
                                JSONObject().apply {
                                    put("id", busNo)
                                    put("bus_no", busNo)
                                    put("bus_name_bn", b.optString("busName").trim().ifBlank { busNo })
                                    put("campus_departures", b.optJSONArray("campusToDistrict") ?: JSONArray())
                                    put("city_departures", b.optJSONArray("districtToCampus") ?: JSONArray())
                                    put("pilot_contact", b.optString("pilotContact").trim())
                                    put("is_mbstu", true)
                                }
                            )
                        }

                        if (normalized.length() > 0) {
                            File(appContext.cacheDir, "mbstu_live_bus_schedules.json")
                                .writeText(normalized.toString())
                            val stamp = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                                .edit()
                                .putString(KEY_LAST_SYNC, stamp)
                                .apply()

                            val manager = AppWidgetManager.getInstance(appContext)
                            widgetIds.forEach { id ->
                                updateWidget(appContext, manager, id)
                            }
                            manager.notifyAppWidgetViewDataChanged(widgetIds, R.id.lvWidgetBuses)
                        }
                    }
                } catch (_: Exception) {
                    val manager = AppWidgetManager.getInstance(appContext)
                    widgetIds.forEach { id ->
                        updateWidget(appContext, manager, id)
                    }
                }
            }
        }
    }
}
