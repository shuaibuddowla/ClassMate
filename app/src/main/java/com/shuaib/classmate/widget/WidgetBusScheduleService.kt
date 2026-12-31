package com.shuaib.classmate.widget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.shuaib.classmate.R
import org.json.JSONArray
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetBusScheduleService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return WidgetBusScheduleFactory(applicationContext)
    }
}

private data class DirectionSummary(
    val hasTrips: Boolean,
    val nextMinutesFromNow: Long?,
    val nextTimeText: String,
    val laterTimesText: String
)

private data class WidgetBusRow(
    val busNo: String,
    val nameBn: String,
    val campusSummary: DirectionSummary,
    val citySummary: DirectionSummary,
    val hasVisibleTrips: Boolean,
    val soonestNextMinutes: Long?
)

class WidgetBusScheduleFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var rows: List<WidgetBusRow> = emptyList()
    private var directionFilter: String = BusScheduleWidget.DIR_ALL

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val prefs = context.getSharedPreferences(BusScheduleWidget.PREFS_NAME, Context.MODE_PRIVATE)
        directionFilter = prefs.getString(BusScheduleWidget.KEY_DIRECTION, BusScheduleWidget.DIR_ALL)
            ?: BusScheduleWidget.DIR_ALL
        rows = loadAndSortBuses()
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews? {
        if (position < 0 || position >= rows.size) return null
        val row = rows[position]
        val views = RemoteViews(context.packageName, R.layout.item_widget_bus_schedule)

        views.setTextViewText(R.id.tvWidgetBusName, row.nameBn)

        if (!row.hasVisibleTrips) {
            // Collapse off-duty buses into a single quiet 1-line row (use XML night-aware colors)
            views.setViewVisibility(R.id.rowWidgetCampus, View.GONE)
            views.setViewVisibility(R.id.rowWidgetCity, View.GONE)
            views.setTextViewText(R.id.tvWidgetBusStatus, "No trips today")
            views.setInt(R.id.tvWidgetBusStatus, "setBackgroundResource", R.drawable.bg_toggle_container)
            views.setTextColor(R.id.tvWidgetBusStatus, 0xFF94A3B8.toInt())
        } else {
            val showCampus = directionFilter == BusScheduleWidget.DIR_ALL || directionFilter == BusScheduleWidget.DIR_CAMPUS
            val showCity = directionFilter == BusScheduleWidget.DIR_ALL || directionFilter == BusScheduleWidget.DIR_CITY

            views.setViewVisibility(R.id.rowWidgetCampus, if (showCampus) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.rowWidgetCity, if (showCity) View.VISIBLE else View.GONE)

            views.setTextViewText(R.id.tvWidgetCampusNext, row.campusSummary.nextTimeText)
            views.setTextViewText(R.id.tvWidgetCampusLater, row.campusSummary.laterTimesText)

            views.setTextViewText(R.id.tvWidgetCityNext, row.citySummary.nextTimeText)
            views.setTextViewText(R.id.tvWidgetCityLater, row.citySummary.laterTimesText)

            val statusText = when {
                row.soonestNextMinutes != null -> when {
                    row.soonestNextMinutes <= 0 -> "Now"
                    row.soonestNextMinutes < 60 -> "Next ${row.soonestNextMinutes}m"
                    else -> "Next ${row.soonestNextMinutes / 60}h ${row.soonestNextMinutes % 60}m"
                }
                else -> "Done"
            }
            views.setTextViewText(R.id.tvWidgetBusStatus, statusText)
            if (row.soonestNextMinutes != null) {
                views.setInt(R.id.tvWidgetBusStatus, "setBackgroundResource", R.drawable.bg_badge_emerald)
                views.setTextColor(R.id.tvWidgetBusStatus, 0xFF10B981.toInt())
            } else {
                views.setInt(R.id.tvWidgetBusStatus, "setBackgroundResource", R.drawable.bg_toggle_container)
                views.setTextColor(R.id.tvWidgetBusStatus, 0xFF94A3B8.toInt())
            }
        }

        val fillInIntent = Intent().apply {
            putExtra("OPEN_TAB", "bus_schedule")
        }
        views.setOnClickFillInIntent(R.id.widgetBusCardRoot, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true

    private fun summarizeDirection(rawTimes: List<String>, now: LocalTime): DirectionSummary {
        val valid = rawTimes
            .mapNotNull { raw ->
                val clean = raw.trim()
                val parsed = parseBusTime(clean) ?: return@mapNotNull null
                clean to parsed
            }
            .sortedBy { it.second }

        if (valid.isEmpty()) {
            return DirectionSummary(
                hasTrips = false,
                nextMinutesFromNow = null,
                nextTimeText = "No trips",
                laterTimesText = ""
            )
        }

        val upcoming = valid.filter { !it.second.isBefore(now) }
        return if (upcoming.isNotEmpty()) {
            val mins = java.time.Duration.between(now, upcoming.first().second).toMinutes().coerceAtLeast(0)
            val nextStr = upcoming.first().first
            val later = upcoming.drop(1).take(3).joinToString(" · ") { it.first }
            DirectionSummary(
                hasTrips = true,
                nextMinutesFromNow = mins,
                nextTimeText = nextStr,
                laterTimesText = if (later.isNotBlank()) "· $later" else ""
            )
        } else {
            DirectionSummary(
                hasTrips = true,
                nextMinutesFromNow = null,
                nextTimeText = "Done",
                laterTimesText = ""
            )
        }
    }

    private fun parseBusTime(raw: String): LocalTime? {
        val patterns = listOf("h:mm a", "hh:mm a", "H:mm", "HH:mm")
        for (p in patterns) {
            try {
                return LocalTime.parse(raw.uppercase(Locale.ENGLISH), DateTimeFormatter.ofPattern(p, Locale.ENGLISH))
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun loadAndSortBuses(): List<WidgetBusRow> {
        val now = LocalTime.now()
        val showCampus = directionFilter == BusScheduleWidget.DIR_ALL || directionFilter == BusScheduleWidget.DIR_CAMPUS
        val showCity = directionFilter == BusScheduleWidget.DIR_ALL || directionFilter == BusScheduleWidget.DIR_CITY

        val rawList = mutableListOf<Triple<String, String, Pair<List<String>, List<String>>>>()
        val cacheFile = File(context.cacheDir, "mbstu_live_bus_schedules.json")
        if (cacheFile.exists()) {
            try {
                val arr = JSONArray(cacheFile.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val busNo = obj.optString("bus_no", obj.optString("id")).trim()
                    if (busNo.isBlank()) continue
                    val nameBn = obj.optString("bus_name_bn", busNo).trim().ifBlank { busNo }
                    val campus = jsonToList(obj.optJSONArray("campus_departures"))
                    val city = jsonToList(obj.optJSONArray("city_departures"))
                    rawList.add(Triple(busNo, nameBn, campus to city))
                }
            } catch (_: Exception) {
            }
        }

        val source = if (rawList.isNotEmpty()) rawList else DEFAULT_BUSES
        val computed = source.map { (busNo, nameBn, dirs) ->
            val campusSummary = summarizeDirection(dirs.first, now)
            val citySummary = summarizeDirection(dirs.second, now)
            val hasVisibleTrips = (showCampus && campusSummary.hasTrips) || (showCity && citySummary.hasTrips)
            val soonest = listOfNotNull(
                if (showCampus) campusSummary.nextMinutesFromNow else null,
                if (showCity) citySummary.nextMinutesFromNow else null
            ).minOrNull()
            WidgetBusRow(
                busNo = busNo,
                nameBn = nameBn,
                campusSummary = campusSummary,
                citySummary = citySummary,
                hasVisibleTrips = hasVisibleTrips,
                soonestNextMinutes = soonest
            )
        }

        return computed.sortedWith(
            compareBy<WidgetBusRow>(
                {
                    when {
                        it.soonestNextMinutes != null -> 0
                        it.hasVisibleTrips -> 1
                        else -> 2
                    }
                },
                { it.soonestNextMinutes ?: Long.MAX_VALUE },
                {
                    val idx = FLEET_ORDER.indexOf(it.busNo)
                    if (idx == -1) 999 else idx
                },
                { it.busNo }
            )
        )
    }

    private fun jsonToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotBlank()) out.add(s)
        }
        return out
    }

    companion object {
        private val FLEET_ORDER = listOf("SB0001", "SB0002", "SB0003", "SB0005", "SB0009", "SB0010", "SB5442", "SB5448")

        private val DEFAULT_BUSES = listOf(
            Triple("SB0001", "গীতাঞ্জলি", listOf("7:30 AM", "1:30 PM", "4:30 PM") to listOf("8:15 AM", "2:15 PM")),
            Triple("SB0002", "অগ্নিবীণা", listOf("8:00 AM", "2:00 PM", "5:00 PM") to listOf("8:45 AM", "2:45 PM")),
            Triple("SB0003", "বিষাণ", listOf("8:30 AM", "3:00 PM") to listOf("9:15 AM", "3:45 PM")),
            Triple("SB0005", "প্রশান্তি", listOf("9:00 AM", "4:00 PM") to listOf("9:45 AM", "4:45 PM"))
        )
    }
}
