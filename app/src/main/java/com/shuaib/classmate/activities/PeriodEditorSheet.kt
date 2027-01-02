package com.shuaib.classmate.activities

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.shuaib.classmate.R
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Direct Add / Edit Period bottom sheet shown right over the Timetable (no intermediate page). */
internal object PeriodEditorSheet {

    private data class Offering(
        val id: String,
        val title: String,
        val name: String,
        val teachers: List<JSONObject> = emptyList()
    )

    private val DAYS = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
    private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("hh:mm a")

    private fun parseTime(value: String): LocalTime = runCatching {
        val parts = value.trim().split(":")
        if (parts.size >= 2) {
            val h = parts[0].toIntOrNull() ?: 9
            val m = parts[1].take(2).toIntOrNull() ?: 0
            LocalTime.of(h.coerceIn(0, 23), m.coerceIn(0, 59))
        } else {
            LocalTime.parse(value.trim().take(8))
        }
    }.getOrDefault(LocalTime.of(9, 0))

    fun show(
        activity: AppCompatActivity,
        batchId: String,
        batchLabel: String,
        role: String,
        profileId: String,
        initialDay: Int,
        slot: JSONObject? = null,
        onSaved: (selectedDay: Int) -> Unit = {}
    ) {
        if (batchId.isBlank()) return
        val dp = { value: Int -> (value * activity.resources.displayMetrics.density).toInt() }
        val color = { resId: Int -> activity.getColor(resId) }

        val sheet = BottomSheetDialog(activity)
        var busy = false
        var selectedPeriodDay = (slot?.optInt("day_of_week") ?: initialDay).coerceIn(0, 6)
        var offerings: List<Offering> = emptyList()
        var selectedOffering: Offering? = null
        val teachersMap = mutableMapOf<String, String>()
        val existingSlots = mutableListOf<JSONObject>()
        var selectedTeacherRecord = slot?.optString("teacher_record_id")?.takeUnless { it.isBlank() || it == "null" }
        var selectedTeacherName = slot?.optString("teacher_name")?.takeUnless { it.isBlank() || it == "null" }.orEmpty()
        var from: LocalTime? = slot?.let { parseTime(it.optString("start_time")) }
        var to: LocalTime? = slot?.let { parseTime(it.optString("end_time")) }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(24))
            background = GradientDrawable().apply {
                setColor(color(R.color.cm_surface))
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
        }

        // Drag handle
        container.addView(View(activity).apply {
            background = GradientDrawable().apply {
                setColor(color(R.color.cm_divider))
                cornerRadius = dp(2).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        })

        // Header row
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBlock = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(TextView(activity).apply {
            text = if (slot == null) "Add Period" else "Edit Period"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.cm_text_primary))
        })
        val subtitleTv = TextView(activity).apply {
            text = "${DAYS[selectedPeriodDay]} · $batchLabel"
            textSize = 12.5f
            setTextColor(color(R.color.cm_text_secondary))
        }
        titleBlock.addView(subtitleTv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        headerRow.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))

        val durationPill = TextView(activity).apply {
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.cm_primary))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(color(R.color.cm_primary_soft))
                cornerRadius = dp(12).toFloat()
            }
        }
        fun refreshDuration() {
            val f = from
            val t = to
            if (f == null || t == null) {
                durationPill.text = "Select time"
                return
            }
            val mins = Duration.between(f, t).toMinutes()
            durationPill.text = if (mins > 0) "$mins min" else "Invalid"
        }
        refreshDuration()
        headerRow.addView(durationPill)
        container.addView(headerRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })

        // Compact day chips
        container.addView(TextView(activity).apply {
            text = "DAY"
            textSize = 10.5f
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.cm_text_secondary))
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })

        val dayChipRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val dayChips = mutableListOf<TextView>()
        fun styleDayChips() {
            dayChips.forEachIndexed { idx, tv ->
                val active = idx == selectedPeriodDay
                tv.setTextColor(color(if (active) R.color.cm_text_inverse else R.color.cm_text_primary))
                tv.background = GradientDrawable().apply {
                    setColor(color(if (active) R.color.cm_primary else R.color.cm_card_alt))
                    cornerRadius = dp(10).toFloat()
                }
            }
            subtitleTv.text = "${DAYS[selectedPeriodDay]} · $batchLabel"
        }
        DAYS.forEachIndexed { idx, name ->
            val chip = TextView(activity).apply {
                text = name.take(3)
                textSize = 12f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(9), 0, dp(9))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedPeriodDay = idx
                    styleDayChips()
                }
            }
            dayChips.add(chip)
            dayChipRow.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (idx > 0) marginStart = dp(4)
            })
        }
        styleDayChips()
        container.addView(dayChipRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // Scrollable body
        val scroll = ScrollView(activity).apply { isFillViewport = false }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)

        // Loading indicator shown while courses fetch
        val loadingRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(10))
            addView(ProgressBar(activity, null, android.R.attr.progressBarStyleSmall), LinearLayout.LayoutParams(dp(18), dp(18)))
            addView(TextView(activity).apply {
                text = "Loading courses…"
                textSize = 12.5f
                setTextColor(color(R.color.cm_text_secondary))
                setPadding(dp(8), 0, 0, 0)
            })
        }
        body.addView(loadingRow)

        // Course dropdown
        val box = TextInputLayout(activity, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle).apply {
            hint = "Course"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            isEnabled = false
        }
        val course = MaterialAutoCompleteTextView(box.context).apply {
            inputType = InputType.TYPE_NULL
            setTextColor(color(R.color.cm_text_primary))
        }
        box.addView(course)
        body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // Instructor dropdown
        val teacherBox = TextInputLayout(activity, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle).apply {
            hint = "Instructor"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            isEnabled = false
        }
        val teacherDropdown = MaterialAutoCompleteTextView(teacherBox.context).apply {
            inputType = InputType.TYPE_NULL
            setTextColor(color(R.color.cm_text_primary))
        }
        teacherBox.addView(teacherDropdown)
        body.addView(teacherBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        fun updateTeacherDropdown(offering: Offering, preselect: Boolean = true) {
            val options = mutableListOf<Pair<String, Pair<String?, String>>>()
            if (offering.teachers.isNotEmpty()) {
                offering.teachers.forEach { t ->
                    val tid = t.optString("id").takeUnless { it.isBlank() || it == "null" }
                    val tname = t.optString("name").trim()
                    if (tname.isNotBlank()) options.add(tname to Pair(tid, tname))
                }
                if (offering.teachers.size > 1) {
                    val joint = offering.teachers.map { it.optString("name").trim() }.filter { it.isNotBlank() }.joinToString(" & ")
                    options.add("Both / Joint ($joint)" to Pair(null, joint))
                }
            } else {
                val tname = teachersMap[offering.id]?.trim().orEmpty()
                if (tname.isNotBlank()) options.add(tname to Pair(null, tname))
            }
            if (options.isEmpty()) options.add("Course Default" to Pair(null, ""))

            teacherDropdown.setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, options.map { it.first }))
            if (preselect) {
                val currentSelected = options.firstOrNull {
                    (selectedTeacherRecord != null && it.second.first == selectedTeacherRecord) ||
                        (selectedTeacherName.isNotBlank() && it.second.second.equals(selectedTeacherName, ignoreCase = true))
                } ?: options.first()
                teacherDropdown.setText(currentSelected.first, false)
                selectedTeacherRecord = currentSelected.second.first
                selectedTeacherName = currentSelected.second.second
            } else {
                teacherDropdown.setText("", false)
                selectedTeacherRecord = null
                selectedTeacherName = ""
            }
            teacherDropdown.setOnItemClickListener { _, _, position, _ ->
                val chosen = options.getOrNull(position)
                selectedTeacherRecord = chosen?.second?.first
                selectedTeacherName = chosen?.second?.second.orEmpty()
            }
        }

        course.setOnItemClickListener { _, _, position, _ ->
            offerings.getOrNull(position)?.let { chosen ->
                selectedOffering = chosen
                selectedTeacherRecord = null
                selectedTeacherName = ""
                box.error = null
                updateTeacherDropdown(chosen, preselect = false)
            }
        }

        // Room / Lab input
        val roomBox = TextInputLayout(activity, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = "Room or Lab (optional)"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
        }
        val room = TextInputEditText(roomBox.context).apply {
            setText(slot?.optString("room")?.takeUnless { it == "null" }.orEmpty())
            setTextColor(color(R.color.cm_text_primary))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            maxLines = 1
        }
        roomBox.addView(room)
        body.addView(roomBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Time slot cards
        body.addView(TextView(activity).apply {
            text = "TIME SLOT"
            textSize = 10.5f
            letterSpacing = 0.08f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.cm_text_secondary))
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })

        var fromValueTv: TextView? = null
        var toValueTv: TextView? = null
        fun makeTimeCard(caption: String, get: () -> LocalTime?, set: (LocalTime) -> Unit, onCreated: (TextView) -> Unit): LinearLayout {
            val valueTv = TextView(activity).apply {
                val cur = get()
                text = cur?.format(TIME_FMT) ?: "Select time"
                textSize = 15.5f
                setTypeface(typeface, if (cur != null) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(color(if (cur != null) R.color.cm_text_primary else R.color.cm_text_secondary))
            }
            onCreated(valueTv)
            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = GradientDrawable().apply {
                    setColor(color(R.color.cm_card_alt))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), color(R.color.cm_divider))
                }
                isClickable = true
                isFocusable = true
                addView(TextView(context).apply {
                    text = caption
                    textSize = 10.5f
                    setTextColor(color(R.color.cm_text_secondary))
                })
                addView(valueTv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
                setOnClickListener {
                    val cur = get() ?: LocalTime.of(9, 0)
                    MaterialTimePicker.Builder()
                        .setTimeFormat(TimeFormat.CLOCK_12H)
                        .setHour(cur.hour)
                        .setMinute(cur.minute)
                        .setTitleText(caption)
                        .build()
                        .also { picker ->
                            picker.addOnPositiveButtonClickListener {
                                val next = LocalTime.of(picker.hour, picker.minute)
                                set(next)
                                valueTv.text = next.format(TIME_FMT)
                                valueTv.setTypeface(valueTv.typeface, Typeface.BOLD)
                                valueTv.setTextColor(color(R.color.cm_text_primary))
                                refreshDuration()
                            }
                            picker.show(activity.supportFragmentManager, "period_time_${caption.lowercase()}")
                        }
                }
            }
        }

        val timeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeRow.addView(makeTimeCard("Start time", { from }, { from = it }) { fromValueTv = it }, LinearLayout.LayoutParams(0, -2, 1f))
        timeRow.addView(TextView(activity).apply {
            text = "→"
            textSize = 16f
            setTextColor(color(R.color.cm_text_secondary))
            setPadding(dp(10), 0, dp(10), 0)
        })
        timeRow.addView(makeTimeCard("End time", { to }, { to = it }) { toValueTv = it }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(timeRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val error = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(color(R.color.cm_error))
            visibility = View.GONE
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        body.addView(error)
        container.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Action buttons
        val btnSave = MaterialButton(activity).apply {
            text = if (slot == null) "Add Period" else "Save Changes"
            isAllCaps = false
            cornerRadius = dp(14)
            textSize = 15f
            isEnabled = false
        }
        val actionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var btnDelete: MaterialButton? = null
        if (slot != null) {
            btnDelete = MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Delete"
                isAllCaps = false
                cornerRadius = dp(14)
                setTextColor(color(R.color.cm_error))
                strokeColor = ColorStateList.valueOf(color(R.color.cm_error))
                isEnabled = false
            }
            actionRow.addView(btnDelete, LinearLayout.LayoutParams(-2, dp(50)).apply { marginEnd = dp(10) })
        }
        actionRow.addView(btnSave, LinearLayout.LayoutParams(0, dp(50), 1f))
        container.addView(actionRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        sheet.setContentView(container)
        sheet.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()

        // Load courses + instructors in background
        activity.lifecycleScope.launch {
            runCatching {
                val semesters = ClassMateAuthApi.rows("semesters", "select=id,status&batch_id=eq.$batchId&status=in.(active,not_started)&order=semester_number.desc")
                val semester = (0 until semesters.length()).map { semesters.getJSONObject(it) }.firstOrNull { it.optString("status") == "active" }
                    ?: semesters.optJSONObject(0)
                if (semester == null) {
                    sheet.dismiss()
                    if (role != "teacher") {
                        ClassMateCourses.prompt(activity) {
                            activity.startActivity(ClassMateCourses.intent(activity, batchId, batchLabel, role, profileId))
                        }
                    } else {
                        Toast.makeText(activity, "No active semester found.", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                val rows = ClassMateAuthApi.rows("semester_courses", "select=id,course_id&semester_id=eq.${semester.getString("id")}")
                val courses = ClassMateCourses.catalog(batchId)
                val names = (0 until courses.length()).associate { courses.getJSONObject(it).let { item -> item.getString("id") to item } }
                val allowed = if (role == "teacher") {
                    ClassMateAuthApi.rows("teacher_course_assignments", "select=semester_course_id&teacher_id=eq.$profileId&active=eq.true")
                        .let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("semester_course_id") }.toSet() }
                } else null
                val nextCatalog = mutableMapOf<String, Offering>()
                for (i in 0 until rows.length()) {
                    val item = rows.getJSONObject(i)
                    val c = names[item.optString("course_id")] ?: continue
                    val name = c.optString("course_title")
                    val teachersList = mutableListOf<JSONObject>()
                    val assigned = c.optJSONArray("assigned_teachers")
                    if (assigned != null) {
                        for (j in 0 until assigned.length()) assigned.optJSONObject(j)?.let { teachersList.add(it) }
                    }
                    if (teachersList.isEmpty() && c.optString("teacher_record_id").isNotBlank() && c.optString("teacher_record_id") != "null") {
                        teachersList.add(JSONObject().put("id", c.optString("teacher_record_id")).put("name", c.optString("teacher_name")))
                    }
                    nextCatalog[item.getString("id")] = Offering(item.getString("id"), "${c.optString("course_code")} · $name", name, teachersList)
                }
                val ids = nextCatalog.keys.joinToString(",")
                val routine = if (ids.isEmpty()) JSONArray() else ClassMateAuthApi.rows(
                    "routine_slots",
                    "select=id,semester_course_id,day_of_week,start_time,end_time,room,type,teacher_record_id,teacher_name&semester_course_id=in.($ids)&order=start_time"
                )
                val details = if (ids.isEmpty()) JSONArray() else JSONArray(
                    ClassMateAuthApi.rpcText(
                        "timetable_details",
                        JSONObject().put("target_batch", batchId).put("target_date", LocalDate.now().toString()).put("target_course_ids", JSONArray(nextCatalog.keys.toList()))
                    )
                )
                existingSlots.clear()
                for (i in 0 until routine.length()) existingSlots.add(routine.getJSONObject(i))
                teachersMap.clear()
                for (i in 0 until details.length()) {
                    details.getJSONObject(i).let {
                        teachersMap[it.optString("semester_course_id")] = it.optString("teacher_name").takeUnless { n -> n.equals("null", true) }.orEmpty()
                    }
                }
                val list = nextCatalog.values.filter { allowed == null || it.id in allowed }
                if (list.isEmpty()) {
                    sheet.dismiss()
                    if (role != "teacher") {
                        ClassMateCourses.prompt(activity) {
                            activity.startActivity(ClassMateCourses.intent(activity, batchId, batchLabel, role, profileId))
                        }
                    } else {
                        Toast.makeText(activity, "You can edit only your assigned courses.", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                offerings = list
                loadingRow.visibility = View.GONE
                box.isEnabled = true
                teacherBox.isEnabled = true
                course.setAdapter(ArrayAdapter(activity, android.R.layout.simple_dropdown_item_1line, offerings.map { it.title }))
                if (slot != null) {
                    val chosen = offerings.firstOrNull { it.id == slot.optString("semester_course_id") } ?: offerings.first()
                    selectedOffering = chosen
                    course.setText(chosen.title, false)
                    updateTeacherDropdown(chosen, preselect = true)
                } else {
                    selectedOffering = null
                    course.setText("", false)
                    teacherDropdown.setText("", false)
                    refreshDuration()
                }
                btnSave.isEnabled = true
                btnDelete?.isEnabled = true
            }.onFailure {
                loadingRow.visibility = View.GONE
                error.visibility = View.VISIBLE
                error.text = "Could not load courses. Check connection and try again."
            }
        }

        fun saveAction(deleting: Boolean) {
            if (busy) return
            val offering = offerings.firstOrNull { it.title == course.text.toString() }
            val startTime = from
            val endTime = to
            if (!deleting && offering == null) { box.error = "Select a course"; return }
            if (!deleting && (startTime == null || endTime == null)) { error.visibility = View.VISIBLE; error.text = "Select both start and end times."; return }
            if (!deleting && startTime!! >= endTime!!) { error.visibility = View.VISIBLE; error.text = "End time must be after start time."; return }
            if (!ClassMateAcademicCache.online(activity)) { error.visibility = View.VISIBLE; error.text = "Connect to save changes."; return }
            busy = true; sheet.setCancelable(false)
            btnSave.isEnabled = false; btnDelete?.isEnabled = false
            btnSave.text = if (deleting) "Deleting…" else "Saving…"
            error.visibility = View.GONE
            activity.lifecycleScope.launch {
                try {
                    if (deleting) {
                        ClassMateAuthApi.rpcText("delete_routine_slot", JSONObject().put("target_id", slot!!.getString("id")))
                        ClassMateAcademicCache.updateSchedule(activity, profileId, batchId, "routine", null, deletedId = slot.getString("id"))
                    } else {
                        val saved = ClassMateAuthApi.rpc(
                            "save_routine_slot",
                            JSONObject()
                                .put("target_id", slot?.optString("id") ?: JSONObject.NULL)
                                .put("target_semester_course", offering!!.id)
                                .put("target_day", selectedPeriodDay)
                                .put("target_start", startTime.toString())
                                .put("target_end", endTime.toString())
                                .put("target_room", room.text.toString().trim())
                                .put("target_teacher_record", selectedTeacherRecord ?: JSONObject.NULL)
                                .put("target_teacher_name", selectedTeacherName.ifBlank { JSONObject.NULL })
                        )
                        ClassMateAcademicCache.updateSchedule(activity, profileId, batchId, "routine", saved, courseName = offering.name)
                    }
                    sheet.dismiss()
                    onSaved(selectedPeriodDay)
                } catch (e: Exception) {
                    error.visibility = View.VISIBLE
                    error.text = e.message ?: "Could not save. Try again."
                } finally {
                    busy = false; sheet.setCancelable(true)
                    btnSave.isEnabled = true; btnDelete?.isEnabled = true
                    btnSave.text = if (slot == null) "Add Period" else "Save Changes"
                }
            }
        }

        btnSave.setOnClickListener { saveAction(false) }
        btnDelete?.setOnClickListener {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Delete period?")
                .setMessage("Remove this period from ${DAYS[selectedPeriodDay]}'s timetable?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ -> saveAction(true) }
                .show()
        }
    }
}
