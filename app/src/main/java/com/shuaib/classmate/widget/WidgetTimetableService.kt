package com.shuaib.classmate.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.shuaib.classmate.R
import com.shuaib.classmate.activities.ClassMateAcademicCache
import com.shuaib.classmate.activities.ClassMateCalendarData
import com.shuaib.classmate.data.local.ClassMateDatabase
import com.shuaib.classmate.utils.DateHelper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetTimetableService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return WidgetTimetableFactory(applicationContext)
    }
}

private data class WidgetPeriodRow(
    val id: String,
    val subject: String,
    val startTime: String,
    val endTime: String,
    val meta: String,
    val isCancelled: Boolean,
    val isLab: Boolean
)

class WidgetTimetableFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var periodsList: List<WidgetPeriodRow> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val fromCache = loadFromSupabaseCache()
        periodsList = if (fromCache != null) {
            fromCache
        } else {
            loadFromLegacyRoom()
        }
    }

    override fun onDestroy() {
        periodsList = emptyList()
    }

    override fun getCount(): Int = periodsList.size

    override fun getViewAt(position: Int): RemoteViews? {
        if (position < 0 || position >= periodsList.size) return null
        val row = periodsList[position]
        val views = RemoteViews(context.packageName, R.layout.item_widget_period)

        views.setTextViewText(R.id.tvWidgetPeriodSubject, row.subject)
        val startFormatted = formatTo12Hour(row.startTime)
        val endFormatted = formatTo12Hour(row.endTime)
        views.setTextViewText(
            R.id.tvWidgetPeriodTime,
            if (endFormatted.isNotBlank()) "$startFormatted – $endFormatted" else startFormatted
        )
        views.setTextViewText(R.id.tvWidgetPeriodMeta, row.meta)

        when {
            row.isCancelled -> {
                views.setInt(R.id.vWidgetPeriodIndicator, "setBackgroundResource", R.drawable.bg_widget_indicator_cancel)
                views.setTextViewText(R.id.tvWidgetPeriodBadge, "CANCELLED")
                views.setInt(R.id.tvWidgetPeriodBadge, "setBackgroundResource", R.drawable.bg_badge_red)
                views.setTextColor(R.id.tvWidgetPeriodBadge, context.getColor(R.color.cm_error))
            }
            row.isLab -> {
                views.setInt(R.id.vWidgetPeriodIndicator, "setBackgroundResource", R.drawable.bg_widget_indicator_default)
                views.setTextViewText(R.id.tvWidgetPeriodBadge, "LAB")
                views.setInt(R.id.tvWidgetPeriodBadge, "setBackgroundResource", R.drawable.bg_badge_green)
                views.setTextColor(R.id.tvWidgetPeriodBadge, context.getColor(R.color.cm_file_lab_text))
            }
            else -> {
                views.setInt(R.id.vWidgetPeriodIndicator, "setBackgroundResource", R.drawable.bg_widget_indicator_default)
                views.setTextViewText(R.id.tvWidgetPeriodBadge, "CLASS")
                views.setInt(R.id.tvWidgetPeriodBadge, "setBackgroundResource", R.drawable.bg_badge_blue)
                views.setTextColor(R.id.tvWidgetPeriodBadge, context.getColor(R.color.cm_primary))
            }
        }

        val fillInIntent = Intent().apply {
            putExtra("OPEN_TAB", "timetable")
            putExtra("periodId", row.id)
        }
        views.setOnClickFillInIntent(R.id.layoutWidgetPeriodRoot, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = periodsList.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
    override fun hasStableIds(): Boolean = true

    private fun loadFromSupabaseCache(): List<WidgetPeriodRow>? {
        val profile = ClassMateAcademicCache.home(context) ?: return null
        val userId = profile.optString("id").trim()
        val batchId = profile.optString("batch_id").trim()
        if (batchId.isBlank()) return null

        val snap = (if (userId.isNotBlank()) ClassMateAcademicCache.read(context, userId, batchId, "routine") else null)
            ?: ClassMateAcademicCache.read(context, "default_user", batchId, "routine")
            ?: return null

        val today = LocalDate.now()
        val resolvedUser = userId.ifBlank { "default_user" }
        if (ClassMateCalendarData(context) { resolvedUser }.classClosure(today) != null) return emptyList()
        val dow = today.dayOfWeek.value % 7
        val weekendDays = ClassMateAcademicCache.weekendDays(context)
        if (today.dayOfWeek in weekendDays) return emptyList()

        val namesObj = snap.optJSONObject("names") ?: JSONObject()
        val detailsArr = snap.optJSONArray("details") ?: JSONArray()
        val teachersByCourse = mutableMapOf<String, String>()
        for (i in 0 until detailsArr.length()) {
            val d = detailsArr.optJSONObject(i) ?: continue
            val cid = d.optString("semester_course_id")
            val t = d.optString("teacher_name").trim()
            if (cid.isNotBlank() && t.isNotBlank() && t != "null") teachersByCourse[cid] = t
        }

        val todayStr = today.toString()
        val cancelledIds = mutableSetOf<String>()
        val changesArr = snap.optJSONArray("changes") ?: JSONArray()
        for (i in 0 until changesArr.length()) {
            val ch = changesArr.optJSONObject(i) ?: continue
            if (ch.optString("effective_date") == todayStr) {
                cancelledIds.add(ch.optString("semester_course_id"))
            }
        }

        val entriesArr = snap.optJSONArray("entries") ?: JSONArray()
        val out = mutableListOf<WidgetPeriodRow>()
        for (i in 0 until entriesArr.length()) {
            val slot = entriesArr.optJSONObject(i) ?: continue
            if (slot.optInt("day_of_week", -1) != dow) continue
            val cid = slot.optString("semester_course_id")
            val title = namesObj.optString(cid).trim().ifBlank { "Class" }
            val start = slot.optString("start_time").trim()
            val end = slot.optString("end_time").trim()
            val room = slot.optString("room").trim()
            val teacher = slot.optString("teacher_name").trim()
                .takeIf { it.isNotBlank() && it != "null" }
                ?: teachersByCourse[cid].orEmpty()
            val isCancelled = cid in cancelledIds
            val type = slot.optString("type").trim().lowercase(Locale.ENGLISH)
            val isLab = type == "lab" || type == "practical" ||
                title.endsWith("lab", ignoreCase = true) ||
                title.endsWith("labs", ignoreCase = true)

            val meta = when {
                isCancelled -> "Class cancelled today"
                room.isNotBlank() && room != "null" && teacher.isNotBlank() -> {
                    val roomLabel = if (room.firstOrNull()?.isDigit() == true) "Room $room" else room
                    "$roomLabel · $teacher"
                }
                room.isNotBlank() && room != "null" -> {
                    if (room.firstOrNull()?.isDigit() == true) "Room $room" else room
                }
                teacher.isNotBlank() -> teacher
                else -> "Scheduled"
            }

            out.add(
                WidgetPeriodRow(
                    id = slot.optString("id").ifBlank { "$cid:$start" },
                    subject = title,
                    startTime = start,
                    endTime = end,
                    meta = meta,
                    isCancelled = isCancelled,
                    isLab = isLab
                )
            )
        }
        return out.sortedBy { it.startTime }
    }

    private fun loadFromLegacyRoom(): List<WidgetPeriodRow> {
        val db = ClassMateDatabase.getInstance(context)
        val batchId = com.shuaib.classmate.utils.AppContextManager.getBatchId()
        val semesterId = com.shuaib.classmate.utils.AppContextManager.getSemesterId()
        val todayStr = DateHelper.today()
        return db.timetableDao().getPeriodsSync(batchId, semesterId, DateHelper.todayDayString()).map { entity ->
            val isCancelled = entity.cancelDate == todayStr
            val isLab = entity.subject.trim().endsWith("lab", ignoreCase = true) ||
                entity.subject.trim().endsWith("labs", ignoreCase = true)
            WidgetPeriodRow(
                id = entity.id,
                subject = entity.subject,
                startTime = entity.startTime,
                endTime = entity.endTime,
                meta = if (isCancelled) "Class cancelled today" else "Teacher: ${entity.teacher}",
                isCancelled = isCancelled,
                isLab = isLab
            )
        }
    }

    private fun formatTo12Hour(timeRaw: String): String {
        val clean = timeRaw.trim().take(5)
        return try {
            val time = LocalTime.parse(clean)
            time.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        } catch (_: Exception) {
            clean
        }
    }
}
