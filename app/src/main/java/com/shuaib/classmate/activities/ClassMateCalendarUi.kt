package com.shuaib.classmate.activities

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.datepicker.MaterialDatePicker
import com.shuaib.classmate.R
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class CalendarClassRow(
    val time: String,
    val course: String,
    val room: String = "",
    val cancelled: Boolean = false
)

/** Shared university calendar. All event content comes from Supabase or its last sync. */
internal class ClassMateCalendarUi(
    private val activity: AppCompatActivity,
    private val scope: CoroutineScope,
    private val data: ClassMateCalendarData,
    private val owner: () -> Boolean,
    private val classesForDate: ((LocalDate) -> List<CalendarClassRow>)? = null,
) {
    val scroll = ScrollView(activity).apply { isFillViewport = true; clipToPadding = false; isVerticalScrollBarEnabled = false }
    private val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(128)) }
    private var month = YearMonth.now()
    private var selected: LocalDate? = null
    private var request = 0
    private var error: String? = null
    private var motion: Int? = null
    var onOpenTimetable: ((LocalDate) -> Unit)? = null
    fun selectedDate(): LocalDate? = selected

    companion object {
        private val DAY_HEADING_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMM")
        private val MMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM")
        private val D_MMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
        private val SYNCED_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm")
    }
    init { scroll.addView(panel) }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    private fun color(id: Int) = activity.getColor(id)
    private fun label(value: String, size: Float = 14f, bold: Boolean = false) = TextView(activity).apply {
        text = value; textSize = size; setTextColor(color(R.color.cm_text_primary))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    private fun button(value: String, action: () -> Unit) = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = value; isAllCaps = false; textSize = 13f; cornerRadius = dp(14); setOnClickListener { action() }
    }
    fun show(force: Boolean = false) {
        render()
        val target = month
        if (!force && data.isFresh(target.year)) {
            error = null
            return
        }
        val ticket = ++request
        scope.launch {
            val failure = runCatching { data.refresh(target.year, force) }.exceptionOrNull()?.let { "Could not refresh. Showing the last synced calendar." }
            if (ticket == request && target == month && scroll.isAttachedToWindow) { error = failure; render() }
        }
    }
    private fun move(offset: Long) { month = month.plusMonths(offset); selected = null; error = null; motion=if(offset>0) 1 else -1; show() }
    private fun icon(drawable: Int, description: String, action: () -> Unit) = androidx.appcompat.widget.AppCompatImageButton(activity).apply {
        setImageResource(drawable); imageTintList = android.content.res.ColorStateList.valueOf(color(R.color.cm_primary))
        contentDescription = description; setPadding(dp(12), dp(12), dp(12), dp(12))
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(color(R.color.cm_primary_container)),
            GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color(R.color.cm_primary_soft)) }, null)
        setOnClickListener { action() }
    }
    private fun surface() = MaterialCardView(activity).apply {
        radius = dp(22).toFloat(); cardElevation = 0f; strokeWidth = dp(1)
        setCardBackgroundColor(color(R.color.cm_calendar_surface)); strokeColor = color(R.color.cm_calendar_border)
    }
    private fun quiet(value: String, action: () -> Unit) = MaterialButton(activity, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
        text = value; isAllCaps = false; textSize = 12f; minWidth = 0; minimumWidth = 0
        insetTop = 0; insetBottom = 0; setPadding(dp(8), 0, dp(8), 0); setOnClickListener { action() }
    }
    private fun render() {
        panel.removeAllViews()
        val events = data.parsedEvents(month.year)
        val weekends = ClassMateAcademicCache.weekendDays(activity)
        val monthStart = month.atDay(1)
        val monthEnd = month.atEndOfMonth()
        val monthEvents = events.filter { !it.end.isBefore(monthStart) && !it.start.isAfter(monthEnd) }.sortedBy { it.start }
        val calendar = ClassMateCalendarMonthView(
            activity, month, selected,
            monthEvents.map { it.title }.distinct().size,
            closed = { date -> data.kindFor(date, events, weekends) == "closed" },
            scopes = { date -> events.asSequence().filter { it.includes(date) }.map { it.scope }.toSet() },
            description = { date ->
                val closedStr = if (data.kindFor(date, events, weekends) == "closed") ", offices closed" else ""
                val classClosedStr = if (data.classClosure(date, events, weekends) != null) ", classes closed" else ""
                val titles = events.asSequence().filter { it.includes(date) }.joinToString { it.title }
                "$date$closedStr$classClosedStr. $titles"
            },
            onToday = { month = YearMonth.now(); selected = LocalDate.now(); scroll.scrollTo(0, 0); motion = 0; show() },
            onPrevious = { scroll.scrollTo(0, 0); move(-1) },
            onNext = { scroll.scrollTo(0, 0); move(1) },
            onJump = {
                MaterialDatePicker.Builder.datePicker().setTitleText("Jump to a date")
                    .setSelection((selected ?: month.atDay(1)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()).build().also { picker ->
                        picker.addOnPositiveButtonClickListener { value -> selected = Instant.ofEpochMilli(value).atZone(ZoneOffset.UTC).toLocalDate(); month = YearMonth.from(selected); motion = 0; show() }
                        picker.show(activity.supportFragmentManager, "calendar_jump")
                    }
            },
            onSelect = { date -> selected = if (selected == date) null else date; motion = 0; render() }
        )
        panel.addView(calendar)
        motion?.let { direction -> calendar.post { calendar.enter(direction) } }; motion = null
        val selectedClosure = selected?.let { data.classClosure(it, events, weekends) }
        val heading = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), dp(12), 0, dp(6)) }
        val sectionTitle = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        sectionTitle.addView(label(selected?.format(DAY_HEADING_FMT) ?: "This month", 18f, true))
        sectionTitle.addView(label(if (selected == null) "Holidays & university events" else if (selectedClosure != null) "Classes are closed" else "University events", 11f).apply { setTextColor(color(R.color.cm_calendar_muted)); setPadding(0, dp(3), 0, 0) })
        heading.addView(sectionTitle, LinearLayout.LayoutParams(0, -2, 1f))
        if (selected != null) {
            if (selectedClosure == null && onOpenTimetable != null) {
                heading.addView(button("View timetable") { onOpenTimetable?.invoke(selected!!) }, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(6) })
            }
            heading.addView(quiet("All") { selected = null; render() }, LinearLayout.LayoutParams(-2, dp(48)))
        }
        if (owner()) heading.addView(icon(R.drawable.ic_add, "Add calendar event") { edit(null) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        panel.addView(heading)
        val visible = if (selected == null) monthEvents else events.filter { it.includes(selected!!) }
        if (visible.isEmpty()) {
            val message = when {
                data.snapshot(month.year) == null -> if (ClassMateAcademicCache.online(activity)) "${if (error == null) "Syncing" else "Could not sync"} calendar" else "Connect to sync this calendar"
                selected != null && selectedClosure != null -> "Weekly holiday · no classes"
                events.isEmpty() && data.snapshot(month.year)?.optJSONObject("publication") == null -> "Official ${month.year} academic calendar has not been published yet. It will update automatically once added."
                else -> if (selected == null) "No events this month" else "No events on this day"
            }
            panel.addView(surface().apply { addView(label(message, 14f).apply { setTextColor(color(R.color.cm_text_disabled)); setPadding(dp(18), dp(22), dp(18), dp(22)) }) }, LinearLayout.LayoutParams(-1, -2))
        }
        val eventList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val eventSurface = surface().apply { addView(eventList) }
        if (visible.isNotEmpty()) panel.addView(eventSurface, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        if (selected != null && selectedClosure == null && classesForDate != null) {
            val dayClasses = classesForDate.invoke(selected!!)
            if (dayClasses.isNotEmpty()) {
                val classHeading = LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(2), dp(16), dp(2), dp(6))
                }
                classHeading.addView(
                    label("Classes (${dayClasses.size})", 15f, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                panel.addView(classHeading)

                val classList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                val classSurface = surface().apply { addView(classList) }
                dayClasses.forEachIndexed { idx, cls ->
                    if (idx > 0) {
                        classList.addView(
                            View(activity).apply { setBackgroundColor(color(R.color.cm_calendar_border)) },
                            LinearLayout.LayoutParams(-1, dp(1)).apply { leftMargin = dp(16); rightMargin = dp(16) }
                        )
                    }
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(12), dp(16), dp(12))
                    }
                    val topLine = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
                    topLine.addView(
                        label(cls.course, 14f, true).apply {
                            if (cls.cancelled) setTextColor(color(R.color.cm_calendar_closed))
                        },
                        LinearLayout.LayoutParams(0, -2, 1f)
                    )
                    if (cls.cancelled) {
                        topLine.addView(
                            label("Cancelled", 11f, true).apply {
                                setTextColor(color(R.color.cm_calendar_closed))
                            }
                        )
                    }
                    row.addView(topLine)
                    val meta = buildString {
                        append(cls.time)
                        if (cls.room.isNotBlank() && cls.room != "null") {
                            append(" · ")
                            append(if (cls.room.firstOrNull()?.isDigit() == true) "Room ${cls.room}" else cls.room)
                        }
                    }
                    row.addView(
                        label(meta, 12f).apply {
                            setTextColor(color(R.color.cm_calendar_muted))
                            setPadding(0, dp(3), 0, 0)
                        }
                    )
                    classList.addView(row)
                }
                panel.addView(classSurface, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
        }
        val surfaceColor = color(R.color.cm_surface)
        visible.sortedBy { it.start }.groupBy { it.title }.entries.forEachIndexed { index, (title, group) ->
            if (index > 0) eventList.addView(View(activity).apply { setBackgroundColor(color(R.color.cm_calendar_border)) }, LinearLayout.LayoutParams(-1, dp(1)).apply { leftMargin = dp(16); rightMargin = dp(16) })
            val body = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(16), dp(10), dp(16)) }
            val start = group.first().start
            val badgeAccent = color(when { group.any { it.scope == "university" } -> R.color.cm_calendar_closed; group.any { it.scope == "classes" } -> R.color.cm_calendar_classes; else -> R.color.cm_primary })
            val badge = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(androidx.core.graphics.ColorUtils.blendARGB(surfaceColor, badgeAccent, 0.1f)) } }
            badge.addView(label(start.format(MMM_FMT).uppercase(), 10f, true).apply { setTextColor(badgeAccent); gravity = Gravity.CENTER })
            badge.addView(label("${start.dayOfMonth}", 22f, true).apply { setTextColor(badgeAccent); gravity = Gravity.CENTER })
            body.addView(badge, LinearLayout.LayoutParams(dp(48), dp(56)).apply { rightMargin = dp(12) })
            val details = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            details.addView(label(title, 15f, true))
            val hasClassesScope = group.any { it.scope == "classes" }
            group.forEach { event ->
                val dates = if (event.start == event.end) event.start.format(D_MMM_FMT) else "${event.start.format(D_MMM_FMT)} – ${event.end.format(D_MMM_FMT)}"
                val category = when (event.scope) { "classes" -> "Classes closed"; "university" -> if (hasClassesScope) "Offices closed" else "Classes & offices closed"; "working_day" -> "Working day"; else -> "Observance" }
                details.addView(label(dates, 12f).apply { setTextColor(color(R.color.cm_calendar_muted)); setPadding(0, dp(5), 0, 0) })
                details.addView(label(category, 11f).apply { setTextColor(badgeAccent); setPadding(0, dp(3), 0, 0) })
            }
            if (group.any { it.provisional }) details.addView(label("Moon-sighting dependent", 10f).apply { setTextColor(color(R.color.cm_text_disabled)); setPadding(0, dp(5), 0, 0) })
            body.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            if (owner()) body.addView(icon(R.drawable.ic_more_vert, "Manage $title") {
                if (group.size == 1) edit(group.first().raw) else MaterialAlertDialogBuilder(activity).setTitle("Edit closure dates").setItems(group.map { if (it.scope == "classes") "Class holidays" else "Office holidays" }.toTypedArray()) { _, idx -> edit(group[idx].raw) }.show()
            }, LinearLayout.LayoutParams(dp(40), dp(48)).apply { leftMargin = dp(4) })
            eventList.addView(body)
        }
        val snapshot = data.snapshot(month.year)
        val footer = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        val synced = snapshot?.optLong("synced_at", snapshot.optLong("saved_at"))
        footer.addView(label(if (synced == null) "Not synced" else "${if (ClassMateAcademicCache.online(activity)) "Synced" else "Offline · synced"} ${Instant.ofEpochMilli(synced).atZone(java.time.ZoneId.systemDefault()).format(SYNCED_FMT)}", 10f).apply { setTextColor(color(R.color.cm_text_disabled)) }, LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(quiet("Refresh") { show(true) }, LinearLayout.LayoutParams(-2, dp(48)))
        snapshot?.optJSONObject("publication")?.let { publication -> footer.addView(quiet("Notes") {
            MaterialAlertDialogBuilder(activity).setTitle(publication.optString("title")).setMessage(publication.optString("notes")).setPositiveButton("Done", null).show()
        }, LinearLayout.LayoutParams(-2, dp(48))) }
        panel.addView(footer)
        error?.let { panel.addView(label(it, 12f)) }
    }
    private fun edit(event: JSONObject?) {
        if (!owner()) return
        val form = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), 0) }
        val title = EditText(activity).apply { hint = "Event name"; setText(event?.optString("title")); maxLines = 3 }
        form.addView(title)
        var start = event?.let { LocalDate.parse(it.getString("start_date")) } ?: month.atDay(1)
        var end = event?.let { LocalDate.parse(it.getString("end_date")) } ?: start
        fun choose(date: LocalDate, chosen: (LocalDate) -> Unit) {
            MaterialDatePicker.Builder.datePicker().setSelection(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()).build().also { picker ->
                picker.addOnPositiveButtonClickListener { chosen(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                picker.show(activity.supportFragmentManager, "calendar_date")
            }
        }
        val from = button("From · $start") {}; val to = button("To · $end") {}
        from.setOnClickListener { choose(start) { start = it; from.text = "From · $start"; if (end.isBefore(start)) { end = start; to.text = "To · $end" } } }
        to.setOnClickListener { choose(end) { end = it; to.text = "To · $end" } }
        form.addView(from); form.addView(to)
        val scopes = listOf("university", "classes", "observance", "working_day")
        val type = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, listOf("Classes & offices closed", "Classes only", "Observance · no closure", "Exceptional working day"))
            setSelection(scopes.indexOf(event?.optString("scope") ?: "university").coerceAtLeast(0))
        }
        form.addView(type)
        val status = label("", 12f); form.addView(status)
        val dialog = MaterialAlertDialogBuilder(activity).setTitle(if (event == null) "Add calendar event" else "Edit calendar event")
            .setView(form).setNegativeButton("Cancel", null).setPositiveButton("Save", null)
            .apply { if (event != null) setNeutralButton("Delete", null) }.create()
        dialog.setOnShowListener {
            var busy = false
            fun submit(delete: Boolean) {
                if (busy) return
                if (!delete && (title.text.toString().trim().isEmpty() || end.isBefore(start))) { status.text = "Enter a name and a valid date range."; return }
                busy = true; dialog.setCancelable(false); dialog.getButton(-2).isEnabled = false; dialog.getButton(-1).isEnabled = false; dialog.getButton(-3)?.isEnabled = false
                scope.launch {
                    try {
                        val saved = if (delete) {
                            ClassMateAuthApi.rpcText("delete_calendar_event", JSONObject().put("target_id", event!!.getString("id")))
                            null
                        } else JSONObject(ClassMateAuthApi.rpcText("save_calendar_event", JSONObject().put("target_id", event?.optString("id") ?: JSONObject.NULL)
                            .put("target_title", title.text.toString().trim()).put("target_start", start.toString()).put("target_end", end.toString()).put("target_scope", scopes[type.selectedItemPosition])))
                        data.applyChange(saved, event)
                        // A successful write stays successful even if the follow-up sync is offline.
                        runCatching { data.refresh(month.year, true) }
                        dialog.dismiss(); show()
                    } catch (e: Exception) { status.text = e.message ?: "Could not save. Try again." }
                    finally { busy = false; dialog.setCancelable(true); dialog.getButton(-2).isEnabled = true; dialog.getButton(-1).isEnabled = true; dialog.getButton(-3)?.isEnabled = true }
                }
            }
            dialog.getButton(-1).setOnClickListener { submit(false) }
            dialog.getButton(-3)?.setOnClickListener {
                MaterialAlertDialogBuilder(activity).setTitle("Delete this event?").setMessage("This changes the calendar for every batch.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ -> submit(true) }.show()
            }
        }
        dialog.show()
    }
}
