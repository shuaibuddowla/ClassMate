package com.shuaib.classmate.activities

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.shuaib.classmate.R
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject

/** Supabase-only course setup, teacher directory and owner roster. */
class ClassMateConfigurationActivity : ClassMateScheduleEditor() {
    private val batch by lazy { intent.getStringExtra("batch_id").orEmpty() }
    private val role by lazy { intent.getStringExtra("role").orEmpty() }
    private val isServerOwner by lazy { intent.getBooleanExtra("is_server_owner", false) }
    private val isCr by lazy { intent.getBooleanExtra("is_cr", false) }
    private val mode by lazy { intent.getStringExtra("mode") ?: "courses" }
    private lateinit var rowsHost: LinearLayout
    private var wizardCard: MaterialCardView? = null
    private var courses=emptyList<JSONObject>()
    private var departmentCatalog=emptyList<JSONObject>()
    private var request: Job?=null
    private var generation=0
    private var editor: androidx.appcompat.app.AlertDialog?=null
    private var semesterAvailable=false
    private var activeSemesterNumber=0
    private var routineSlotCount=0
    private var checklistExpanded=true
    private var openedTarget=false
    private var activeFilter = "all"
    private var currentSearchQuery = ""
    private var mcStatTotal: TextView? = null
    private var mcStatTheory: TextView? = null
    private var mcStatLab: TextView? = null
    private var mcFilterRow: LinearLayout? = null
    private var pendingCRChanges=mutableSetOf<String>()
    private fun rows(a: JSONArray)=(0 until a.length()).map { a.getJSONObject(it) }
    private fun clean(item: JSONObject,key: String)=item.optString(key).takeUnless { it=="null" }.orEmpty()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ClassMateAuthApi.attach(applicationContext)
        if (mode == "courses" || mode == "catalog") {
            setContentView(R.layout.activity_manage_courses)
            val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.mcToolbar)
            toolbar.title = if (mode == "catalog") "Global Course Catalog" else "Manage Courses"
            toolbar.setNavigationOnClickListener { finish() }
            findViewById<TextView>(R.id.mcBatchSubtitle).text =
                if (mode == "catalog") "Shared curriculum database across batches"
                else intent.getStringExtra("batch_label").orEmpty().ifBlank { "Active Batch" }
            mcStatTotal = findViewById(R.id.mcStatTotal)
            mcStatTheory = findViewById(R.id.mcStatTheory)
            mcStatLab = findViewById(R.id.mcStatLab)
            mcFilterRow = findViewById(R.id.mcFilterRow)
            wizardCard = findViewById(R.id.mcWizardCard)
            status = findViewById(R.id.mcStatus)
            rowsHost = findViewById(R.id.mcRowsHost)

            findViewById<MaterialButton>(R.id.mcBtnAddCourse).setOnClickListener {
                if (semesterAvailable) courseForm(null) else promptSelectRunningSemester { courseForm(null) }
            }
            findViewById<MaterialButton>(R.id.mcBtnFromCatalog).setOnClickListener {
                if (semesterAvailable) quickSelectCatalogCourses() else promptSelectRunningSemester { quickSelectCatalogCourses() }
            }
            findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.mcSearchInput).doAfterTextChanged {
                currentSearchQuery = it?.toString().orEmpty()
                renderCourseCards(currentSearchQuery)
            }
            renderFilterChips()
            load()
            return
        }
        page(when (mode) {
            "people" -> "All Users & Roles"
            "teachers" -> "Teachers"
            "overrides" -> "Batch Overrides"
            "catalog" -> "Global Course Catalog"
            else -> "Manage Courses"
        })
        save.visibility = View.GONE
        form.panel.setPadding(dp(16), dp(8), dp(16), dp(28))
        val subtitleText = when (mode) {
            "courses" -> intent.getStringExtra("batch_label").orEmpty()
            "people" -> "All ClassMate accounts across batches"
            "teachers" -> "Teacher profiles and course assignments"
            "overrides" -> "Retake, repeat & dropout batch overrides"
            "catalog" -> "Shared curriculum database across batches"
            else -> ""
        }
        if (subtitleText.isNotBlank()) {
            form.panel.addView(TextView(this).apply {
                text = subtitleText
                textSize = 13f
                setTextColor(getColor(R.color.cm_text_secondary))
                setPadding(dp(2), 0, dp(2), dp(12))
            })
        }
        status = form.status().apply {
            setPadding(dp(2), dp(4), dp(2), dp(8))
        }
        rowsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (mode == "people") { setupPeople(); return }
        if (mode == "overrides") {
            form.panel.addView(MaterialButton(this).apply {
                text = "+ Add Student Override"
                isAllCaps = false
                cornerRadius = dp(14)
                textSize = 14.5f
                setOnClickListener { overrideForm(prefillBatchId = batch.ifBlank { null }) }
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        }
        if (mode == "teachers") {
            form.panel.addView(MaterialButton(this).apply {
                text = "+ Add Teacher"
                isAllCaps = false
                cornerRadius = dp(14)
                textSize = 14.5f
                setOnClickListener { addTeacher() }
            }, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
        }
        if (mode == "courses" || mode == "catalog") {
            if (role != "teacher" && mode == "courses") {
                wizardCard = MaterialCardView(this).apply {
                    radius = dp(16).toFloat()
                    cardElevation = 0f
                    strokeWidth = dp(1)
                    strokeColor = getColor(R.color.cm_border)
                    setCardBackgroundColor(getColor(R.color.cm_surface))
                    visibility = View.GONE
                }
                form.panel.addView(wizardCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
            }
            // Side-by-side compact action bar
            val actionBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            actionBar.addView(MaterialButton(this).apply {
                text = "+ Add Course"
                isAllCaps = false
                cornerRadius = dp(14)
                textSize = 14f
                setOnClickListener {
                    if (semesterAvailable) courseForm(null) else promptSelectRunningSemester { courseForm(null) }
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
            actionBar.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "From Catalog"
                isAllCaps = false
                cornerRadius = dp(14)
                textSize = 13.5f
                setOnClickListener {
                    if (semesterAvailable) quickSelectCatalogCourses() else promptSelectRunningSemester { quickSelectCatalogCourses() }
                }
            }, LinearLayout.LayoutParams(-2, dp(48)))
            form.panel.addView(actionBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

            // Live search filter box for courses
            val searchLayout = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
                hint = "Search by code, title, or instructor"
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
                startIconDrawable = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_search_modern)
                endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
            }
            val searchEt = com.google.android.material.textfield.TextInputEditText(searchLayout.context).apply {
                textSize = 14f
                maxLines = 1
                setTextColor(getColor(R.color.cm_text_primary))
            }
            searchLayout.addView(searchEt)
            searchEt.doAfterTextChanged { renderCourseCards(it?.toString().orEmpty()) }
            form.panel.addView(searchLayout, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        form.panel.addView(rowsHost)
        load()
    }
    private fun isLabCourse(c: JSONObject): Boolean {
        val rawType = c.optString("course_type").lowercase()
        val titleStr = c.optString("course_title").trim()
        return rawType in listOf("lab", "practical", "sessional") ||
            titleStr.endsWith("lab", true) ||
            titleStr.endsWith("labs", true) ||
            titleStr.endsWith("practical", true) ||
            titleStr.endsWith("practicals", true) ||
            titleStr.endsWith("sessional", true)
    }

    private fun renderFilterChips() {
        val row = mcFilterRow ?: return
        row.removeAllViews()
        val filters = listOf(
            "all" to "All",
            "theory" to "Theory",
            "lab" to "Lab / Practical",
            "unassigned" to "No Instructor"
        )
        filters.forEachIndexed { idx, (key, label) ->
            val selected = activeFilter == key
            val chip = TextView(this).apply {
                text = label
                textSize = 12.5f
                setTypeface(typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(getColor(if (selected) R.color.cm_text_inverse else R.color.cm_text_primary))
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(getColor(if (selected) R.color.cm_primary else R.color.cm_surface))
                    cornerRadius = dp(20).toFloat()
                    if (!selected) setStroke(dp(1), getColor(R.color.cm_divider))
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (activeFilter != key) {
                        activeFilter = key
                        renderFilterChips()
                        renderCourseCards(currentSearchQuery)
                    }
                }
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply {
                if (idx > 0) marginStart = dp(8)
            })
        }
    }

    private fun renderCourseCards(query: String) {
        val totalCount = courses.size
        val labCount = courses.count { isLabCourse(it) }
        val theoryCount = totalCount - labCount
        mcStatTotal?.text = totalCount.toString()
        mcStatTheory?.text = theoryCount.toString()
        mcStatLab?.text = labCount.toString()

        rowsHost.removeAllViews()
        val q = query.trim().lowercase()
        val filtered = courses.filter { c ->
            val matchesQuery = q.isBlank() ||
                c.optString("course_code").lowercase().contains(q) ||
                c.optString("course_title").lowercase().contains(q) ||
                clean(c, "teacher_name").lowercase().contains(q)
            val matchesFilter = when (activeFilter) {
                "theory" -> !isLabCourse(c)
                "lab" -> isLabCourse(c)
                "unassigned" -> clean(c, "teacher_name").isBlank()
                else -> true
            }
            matchesQuery && matchesFilter
        }
        if (filtered.isEmpty()) {
            val card = MaterialCardView(this).apply {
                radius = dp(18).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = getColor(R.color.cm_divider)
                setCardBackgroundColor(getColor(R.color.cm_surface))
            }
            card.addView(TextView(this).apply {
                text = if (courses.isEmpty()) "No courses added yet.\nTap + Add Course to enter your batch's courses."
                else "No courses match this filter."
                textSize = 13.5f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.cm_text_secondary))
                setPadding(dp(20), dp(32), dp(20), dp(32))
            })
            rowsHost.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            return
        }
        filtered.forEach { c ->
            val card = layoutInflater.inflate(R.layout.item_manage_course_card, rowsHost, false)
            val codeRaw = c.optString("course_code").uppercase().trim()
            val match = Regex("^([A-Z]+)\\s*([0-9].*)$").find(codeRaw)
            val prefix = match?.groupValues?.get(1) ?: codeRaw.take(4)
            val num = match?.groupValues?.get(2) ?: ""
            val isLab = isLabCourse(c)
            val accent = if (isLab) android.graphics.Color.parseColor("#8B5CF6") else android.graphics.Color.parseColor("#2563EB")
            val accentBg = androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 28)

            val codeContainer = card.findViewById<View>(R.id.codeBadgeContainer)
            codeContainer.backgroundTintList = android.content.res.ColorStateList.valueOf(accentBg)
            card.findViewById<TextView>(R.id.tvCodePrefix).apply {
                text = prefix
                setTextColor(accent)
            }
            card.findViewById<TextView>(R.id.tvCodeNumber).apply {
                text = num
                visibility = if (num.isBlank()) View.GONE else View.VISIBLE
                setTextColor(accent)
            }

            card.findViewById<TextView>(R.id.tvCourseTitle).text = c.optString("course_title")
            card.findViewById<TextView>(R.id.tvCourseType).apply {
                text = if (isLab) "LAB / PRAC" else "THEORY"
                setTextColor(accent)
                backgroundTintList = android.content.res.ColorStateList.valueOf(accentBg)
            }
            val creditStr = c.optString("credit").takeUnless { it.isBlank() || it == "null" }
            card.findViewById<TextView>(R.id.tvCourseCredit).apply {
                text = if (creditStr != null) "$creditStr cr" else ""
                visibility = if (creditStr != null) View.VISIBLE else View.GONE
            }

            val teacherStr = clean(c, "teacher_name")
            card.findViewById<TextView>(R.id.tvCourseInstructor).apply {
                text = if (teacherStr.isNotBlank()) teacherStr else "No instructor assigned"
                setTextColor(getColor(if (teacherStr.isNotBlank()) R.color.cm_text_secondary else R.color.cm_error))
            }

            card.setOnClickListener {
                if (role == "teacher") deleteCourse(c) else courseForm(c)
            }
            card.findViewById<View>(R.id.btnDeleteCourse).setOnClickListener {
                deleteCourse(c)
            }
            rowsHost.addView(card)
        }
    }

    private fun card(title: String, detail: String, onDelete: (() -> Unit)? = null, action: () -> Unit) {
        val c = MaterialCardView(this).apply { radius = dp(18).toFloat(); cardElevation = 0f; strokeWidth = dp(1); strokeColor = getColor(R.color.cm_border); setCardBackgroundColor(getColor(R.color.cm_surface)) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(12), dp(14)) }
        val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(this).apply { text = title; textSize = 16f; setTypeface(null, 1); setTextColor(getColor(R.color.cm_text_primary)) })
        labels.addView(TextView(this).apply { text = detail; textSize = 13f; setPadding(0, dp(6), 0, 0); setTextColor(getColor(R.color.cm_text_secondary)) })
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        if (onDelete != null) {
            val deleteBtn = ImageView(this).apply {
                setImageResource(R.drawable.ic_delete)
                setColorFilter(getColor(R.color.cm_text_secondary))
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { onDelete() }
            }
            row.addView(deleteBtn)
        }
        c.addView(row); c.isClickable = true; c.isFocusable = true; c.setOnClickListener { action() }
        rowsHost.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }
    private fun load() {
        request?.cancel(); val version=++generation; status.visibility=View.VISIBLE; status.text="Loading…"
        request=lifecycleScope.launch {
            try {
                if(mode=="overrides") {
                    val records=rows(JSONArray(ClassMateAuthApi.rpcText("owner_batch_overrides",JSONObject())))
                    if(version!=generation) return@launch
                    rowsHost.removeAllViews()
                    records.forEach { o ->
                        val email = clean(o, "email")
                        val sid = clean(o, "student_id")
                        val oid = clean(o, "id")
                        val title = if (email.isNotBlank() && sid.isNotBlank()) "$sid ($email)" else email.ifBlank { sid }
                        val bName = clean(o, "batch_name").ifBlank {
                            "${clean(o, "department_code").uppercase()} Batch ${o.optInt("batch_number")} · Session ${ClassMateAcademicSession.format(o.optInt("academic_session"))}"
                        }
                        val r = clean(o, "reason").ifBlank { "No reason specified" }
                        card(
                            title = title,
                            detail = "$bName\n$r",
                            onDelete = {
                                MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity)
                                    .setTitle("Remove batch override?")
                                    .setMessage("Remove override for $title?")
                                    .setPositiveButton("Remove") { _, _ ->
                                        lifecycleScope.launch {
                                            try {
                                                ClassMateAuthApi.rpc(
                                                    "delete_batch_override",
                                                    JSONObject()
                                                        .put("target_student_id", email.ifBlank { sid })
                                                        .put("target_override_id", oid.ifBlank { JSONObject.NULL })
                                                )
                                                setResult(RESULT_OK)
                                                Toast.makeText(this@ClassMateConfigurationActivity, "Override removed", Toast.LENGTH_SHORT).show()
                                                load()
                                            } catch (e: Exception) {
                                                Toast.makeText(this@ClassMateConfigurationActivity, com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e), Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            }
                        ) { overrideForm(email.ifBlank { sid }, clean(o, "effective_batch_id"), o) }
                    }
                    status.text=if(records.isEmpty()) "No overrides configured. Add an override for a dropout student." else "${records.size} overrides configured"
                } else if(mode=="teachers") {
                    // Owner-only RPC also includes signed-in teachers without draft records.
                    val records=rows(JSONArray(ClassMateAuthApi.rpcText("owner_teachers",JSONObject())))
                    if(version!=generation) return@launch
                    rowsHost.removeAllViews(); records.forEach { t -> card(clean(t,"full_name"),
                        listOf(clean(t,"email").ifBlank { "Email not added" },"${t.optInt("course_count")} courses").joinToString(" · ")) { teacherForm(t) } }
                    val target=intent.getStringExtra("edit_target")
                    if(!openedTarget && !target.isNullOrBlank()) { openedTarget=true; records.find {it.optString("id")==target}?.let {teacherForm(it)} }
                    status.text=if(records.isEmpty()) "Add a teacher while configuring a course." else "${records.size} teachers"
                } else {
                    val semesters=ClassMateAuthApi.rows("semesters","select=id,semester_number&batch_id=eq.$batch&status=eq.active&limit=1")
                    courses=rows(ClassMateCourses.catalog(batch)); semesterAvailable=semesters.length()>0
                    activeSemesterNumber = semesters.optJSONObject(0)?.optInt("semester_number", 0) ?: 0
                    val offeringIds = courses.mapNotNull { it.optString("offering_id").takeIf { id -> id.isNotBlank() } }
                    routineSlotCount = if (semesterAvailable && offeringIds.isNotEmpty()) {
                        runCatching {
                            ClassMateAuthApi.rows("routine_slots", "select=id&semester_course_id=in.(${offeringIds.joinToString(",")})").length()
                        }.getOrDefault(0)
                    } else 0
                    if (departmentCatalog.isEmpty() && batch.isNotBlank()) {
                        runCatching {
                            val dept = ClassMateAuthApi.rows("batches", "select=department_id&id=eq.$batch").optJSONObject(0)?.optString("department_id").orEmpty()
                            if (dept.isNotBlank()) {
                                departmentCatalog = rows(ClassMateAuthApi.rows("courses", "select=id,course_code,course_title,course_type,credit&department_id=eq.$dept&order=course_code"))
                            }
                        }
                    }
                    if (version != generation) return@launch
                    updateSetupWizardCard()
                    renderCourseCards(currentSearchQuery)
                    val target=intent.getStringExtra("edit_target")
                    if(!openedTarget && mode=="catalog") { openedTarget=true; catalogPicker() }
                    else if(!openedTarget && !target.isNullOrBlank()) { openedTarget=true; courses.find {it.optString("offering_id")==target}?.let {courseForm(it)} }
                    else if(!openedTarget && mode=="courses" && !semesterAvailable) {
                        openedTarget = true
                        promptSelectRunningSemester { courseForm(null) }
                    }
                    else if(!openedTarget && mode=="courses" && courses.isEmpty() && semesterAvailable) {
                        openedTarget = true
                        MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity)
                            .setTitle("You haven't added courses yet")
                            .setMessage("Your batch doesn't have any courses configured for this active semester. Start by adding your first course and assigning its instructor.")
                            .setPositiveButton("Add Course") { _, _ -> courseForm(null) }
                            .setNegativeButton("Later", null)
                            .show()
                    }
                    if(!semesterAvailable) {
                        status.text = "No active semester set. Tap here to select your running semester."
                        status.setOnClickListener { promptSelectRunningSemester { } }
                    } else {
                        status.text = if(courses.isEmpty()) "No courses yet. Add your first course." else "${courses.size} courses · Changes stay within this batch"
                        status.setOnClickListener(null)
                    }
                }
            } catch(e: kotlinx.coroutines.CancellationException) { throw e }
            catch(e: Exception) { status.text="Could not load. Tap to retry."; status.setOnClickListener { load() } }
        }
    }

    private fun promptSelectRunningSemester(onSemesterActivated: () -> Unit = {}) {
        if (busy) return
        lifecycleScope.launch {
            try {
                val sems = rows(ClassMateAuthApi.rows("semesters", "select=id,semester_number,status&batch_id=eq.$batch&order=semester_number"))
                if (sems.isEmpty()) {
                    Toast.makeText(this@ClassMateConfigurationActivity, "No semesters found for this batch.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val items = sems.map { s ->
                    val num = s.optInt("semester_number")
                    val st = s.optString("status")
                    val lbl = ClassMateSemesterLabel.format(num)
                    if (st == "active") "$lbl  •  Currently Active ✓" else lbl
                }.toTypedArray()

                MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity)
                    .setTitle("Select Running Semester")
                    .setItems(items) { _, which ->
                        val chosen = sems[which]
                        val semNum = chosen.optInt("semester_number")
                        val semId = chosen.optString("id")
                        val st = chosen.optString("status")

                        if (st == "active") {
                            semesterAvailable = true
                            onSemesterActivated()
                            return@setItems
                        }

                        busy = true
                        status.visibility = View.VISIBLE
                        status.text = "Activating Semester $semNum…"
                        lifecycleScope.launch {
                            try {
                                ClassMateAuthApi.rpc("publish_semester", JSONObject().put("target_semester", semId))
                                ClassMateAcademicCache.clearSemesterScopedCaches(this@ClassMateConfigurationActivity, batch)
                                ClassMateAcademicCache.syncActiveSemester(this@ClassMateConfigurationActivity, batch, semId)
                                setResult(RESULT_OK)
                                Toast.makeText(this@ClassMateConfigurationActivity, "Semester $semNum is now active!", Toast.LENGTH_SHORT).show()
                                semesterAvailable = true
                                load()
                                onSemesterActivated()
                            } catch (e: Exception) {
                                Toast.makeText(this@ClassMateConfigurationActivity, "Failed to activate semester: ${com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e)}", Toast.LENGTH_LONG).show()
                            } finally {
                                busy = false
                            }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(this@ClassMateConfigurationActivity, "Could not load semesters: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private fun updateSetupWizardCard() {
        val card = wizardCard ?: return
        if (role == "teacher" || mode != "courses") {
            card.visibility = View.GONE
            return
        }
        card.visibility = View.VISIBLE
        card.removeAllViews()

        val step1Done = semesterAvailable
        val step2Done = courses.isNotEmpty()
        val step3Done = semesterAvailable && courses.isNotEmpty() && routineSlotCount > 0
        val completedCount = listOf(step1Done, step2Done, step3Done).count { it }
        val allDone = completedCount == 3

        val emerald = android.graphics.Color.parseColor("#10B981")
        val emeraldSoft = androidx.core.graphics.ColorUtils.setAlphaComponent(emerald, 24)
        val primary = getColor(R.color.cm_primary)
        val primarySoft = androidx.core.graphics.ColorUtils.setAlphaComponent(primary, 18)

        card.radius = dp(18).toFloat()
        card.strokeWidth = dp(1)
        card.strokeColor = if (allDone) androidx.core.graphics.ColorUtils.setAlphaComponent(emerald, 70) else getColor(R.color.cm_divider)
        card.setCardBackgroundColor(if (allDone) emeraldSoft else getColor(R.color.cm_surface))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(14))
        }

        // Compact header row with circular badge
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = allDone
            isFocusable = allDone
            if (allDone) setOnClickListener {
                checklistExpanded = !checklistExpanded
                updateSetupWizardCard()
            }
        }

        val iconCircle = TextView(this).apply {
            text = if (allDone) "✓" else "$completedCount/3"
            textSize = if (allDone) 14f else 11.5f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(if (allDone) android.graphics.Color.WHITE else primary)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (allDone) emerald else primarySoft)
            }
        }
        headerRow.addView(iconCircle, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) })

        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = if (allDone) "Setup Complete" else "Setup Checklist"
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(if (allDone) android.graphics.Color.parseColor("#065F46") else getColor(R.color.cm_text_primary))
        })
        titleCol.addView(TextView(this).apply {
            text = if (allDone) {
                "${if (activeSemesterNumber > 0) ClassMateSemesterLabel.medium(activeSemesterNumber) else "—"} · ${courses.size} courses · $routineSlotCount periods"
            } else {
                "${3 - completedCount} step${if (3 - completedCount == 1) "" else "s"} left to finish batch setup"
            }
            textSize = 12f
            setTextColor(if (allDone) android.graphics.Color.parseColor("#047857") else getColor(R.color.cm_text_secondary))
        })
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))

        if (allDone) {
            headerRow.addView(ImageView(this).apply {
                setImageResource(if (checklistExpanded) R.drawable.ic_chevron_down else R.drawable.ic_chevron_right)
                imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#047857"))
                rotation = if (checklistExpanded) 180f else 0f
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }, LinearLayout.LayoutParams(dp(30), dp(30)))
        }
        box.addView(headerRow)

        if (allDone && !checklistExpanded) {
            card.addView(box)
            return
        }

        // Subtle divider before step list
        box.addView(View(this).apply {
            setBackgroundColor(if (allDone) androidx.core.graphics.ColorUtils.setAlphaComponent(emerald, 45) else getColor(R.color.cm_divider))
        }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(6) })

        fun stepRow(stepTitle: String, done: Boolean, actionLabel: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            val dot = TextView(this).apply {
                text = if (done) "✓" else ""
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.WHITE)
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    if (done) setColor(emerald) else {
                        setColor(android.graphics.Color.TRANSPARENT)
                        setStroke(dp(1), getColor(R.color.cm_text_muted))
                    }
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
            row.addView(TextView(this).apply {
                text = stepTitle
                textSize = 13f
                setTypeface(null, if (done) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                setTextColor(getColor(if (done) R.color.cm_text_primary else R.color.cm_text_secondary))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply {
                text = actionLabel
                textSize = 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (done) android.graphics.Color.parseColor("#047857") else primary)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (done) androidx.core.graphics.ColorUtils.setAlphaComponent(emerald, 28) else primarySoft)
                    cornerRadius = dp(10).toFloat()
                }
            })
            box.addView(row)
        }

        stepRow(
            if (step1Done) {
                if (activeSemesterNumber > 0) "${ClassMateSemesterLabel.format(activeSemesterNumber)} active" else "Active semester set"
            } else "Activate running semester",
            step1Done,
            if (step1Done) "Switch" else "Select"
        ) { promptSelectRunningSemester {} }

        stepRow(
            if (step2Done) "${courses.size} courses configured" else "Add your batch courses",
            step2Done,
            if (step2Done) "Add more" else "+ Add"
        ) {
            if (semesterAvailable) courseForm(null) else promptSelectRunningSemester { courseForm(null) }
        }

        stepRow(
            if (step3Done) "Routine ready ($routineSlotCount periods)" else "Add class periods",
            step3Done,
            if (step3Done) "Done" else "Schedule"
        ) {
            if (step3Done) {
                checklistExpanded = false
                updateSetupWizardCard()
            } else {
                setResult(RESULT_OK)
                finish()
            }
        }

        card.addView(box)
    }

    private fun quickSelectCatalogCourses() {
        if (!semesterAvailable || busy) return
        lifecycleScope.launch {
            try {
                if (departmentCatalog.isEmpty()) {
                    val dept = ClassMateAuthApi.rows("batches", "select=department_id&id=eq.$batch").getJSONObject(0).getString("department_id")
                    departmentCatalog = rows(ClassMateAuthApi.rows("courses", "select=id,course_code,course_title,course_type,credit&department_id=eq.$dept&order=course_code"))
                }
                val existingCodes = courses.map { it.optString("course_code").replace(Regex("\\s+"), "").uppercase() }.toSet()
                val available = departmentCatalog.filter {
                    it.optString("course_code").replace(Regex("\\s+"), "").uppercase() !in existingCodes
                }
                if (available.isEmpty()) {
                    Toast.makeText(this@ClassMateConfigurationActivity, "All department catalog courses are already in this batch. Use + Add course for new ones.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val labels = available.map { "${it.optString("course_code")} · ${it.optString("course_title")}" }.toTypedArray()
                val checked = BooleanArray(available.size) { false }
                MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity)
                    .setTitle("Quick-select courses")
                    .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Add selected") { _, _ ->
                        val picked = available.filterIndexed { idx, _ -> checked[idx] }
                        if (picked.isEmpty()) return@setPositiveButton
                        busy = true
                        status.visibility = View.VISIBLE
                        status.text = "Adding ${picked.size} courses…"
                        lifecycleScope.launch {
                            var added = 0
                            var failed = 0
                            picked.forEach { c ->
                                val rawType = c.optString("course_type").lowercase()
                                val normalizedType = when (rawType) {
                                    "lab", "practical", "sessional" -> "lab"
                                    "theory" -> "theory"
                                    else -> "other"
                                }
                                val ok = runCatching {
                                    ClassMateAuthApi.rpc("add_batch_course", JSONObject()
                                        .put("target_batch", batch)
                                        .put("target_code", c.optString("course_code"))
                                        .put("target_title", c.optString("course_title"))
                                        .put("target_type", normalizedType)
                                        .put("target_credit", if (c.isNull("credit")) JSONObject.NULL else c.optDouble("credit"))
                                    )
                                }.isSuccess
                                if (ok) added++ else failed++
                            }
                            busy = false
                            setResult(RESULT_OK)
                            val msg = if (failed == 0) "Added $added courses! Tap any course to assign its teacher."
                            else "Added $added courses ($failed failed). Try adding failed ones manually."
                            Toast.makeText(this@ClassMateConfigurationActivity, msg, Toast.LENGTH_LONG).show()
                            load()
                        }
                    }
                    .show()
            } catch (e: Exception) {
                Toast.makeText(this@ClassMateConfigurationActivity, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun catalogPicker() {
        if(!semesterAvailable || busy) return
        lifecycleScope.launch {
            try {
                val dept=ClassMateAuthApi.rows("batches","select=department_id&id=eq.$batch").getJSONObject(0).getString("department_id")
                val catalog=rows(ClassMateAuthApi.rows("courses","select=id,course_code,course_title,course_type,credit&department_id=eq.$dept&order=course_code"))
                val f=ClassMateFormUi(this@ClassMateConfigurationActivity); val query=f.field("Search courses")
                val list=LinearLayout(this@ClassMateConfigurationActivity).apply { orientation=LinearLayout.VERTICAL }; f.panel.addView(list)
                val dialog=MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Shared course catalog").setView(f.scroll).setNegativeButton("Close",null).create()
                fun render() {
                    list.removeAllViews()
                    catalog.filter { (it.optString("course_code")+" "+it.optString("course_title")).contains(query.text.toString(),true) }.forEach { c ->
                        val row=LinearLayout(this@ClassMateConfigurationActivity).apply { gravity=Gravity.CENTER_VERTICAL }
                        row.addView(MaterialButton(this@ClassMateConfigurationActivity,null,com.google.android.material.R.attr.borderlessButtonStyle).apply {
                            text="${c.optString("course_code")} · ${c.optString("course_title")}"; isAllCaps=false; setOnClickListener { dialog.dismiss(); courseForm(null,c) }
                        },LinearLayout.LayoutParams(0,-2,1f))
                        if (role == "admin" || isServerOwner) row.addView(MaterialButton(this@ClassMateConfigurationActivity,null,com.google.android.material.R.attr.borderlessButtonStyle).apply {
                            text="⋮"; contentDescription="Manage shared course"; setOnClickListener { dialog.dismiss(); globalCourse(c) }
                        },LinearLayout.LayoutParams(dp(48),dp(48)))
                        list.addView(row)
                    }
                }
                query.doAfterTextChanged { render() }; render(); dialog.show()
            } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
        }
    }
    private fun promptAddNewTeacher(onCreated: (JSONObject) -> Unit) {
        val f = ClassMateFormUi(this)
        val nameField = f.field("Teacher full name *")
        val emailField = f.field("University email or Gmail (optional)").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        val error = f.status()
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Add teacher to directory")
            .setView(f.scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add", null)
            .create()
        dialog.show()
        dialog.getButton(-1).setOnClickListener {
            val tname = nameField.text.toString().trim()
            val temail = emailField.text.toString().trim()
            if (tname.length < 2) {
                error.visibility = View.VISIBLE
                error.text = "Enter a valid teacher name."
                return@setOnClickListener
            }
            lifecycleScope.launch {
                try {
                    dialog.getButton(-1).isEnabled = false
                    error.visibility = View.VISIBLE
                    error.text = "Saving…"
                    val dept = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            val b = ClassMateAuthApi.rows("batches", "select=department_id&id=eq.$batch").optJSONObject(0)
                            b?.optString("department_id")?.takeUnless { it.isBlank() } ?: ""
                        } catch (_: Exception) { "" }
                    }
                    val created = withContext(kotlinx.coroutines.Dispatchers.IO) {
                        ClassMateAuthApi.rpc("owner_create_teacher", JSONObject()
                            .put("target_department", dept)
                            .put("target_name", tname)
                            .put("target_email", if (temail.isBlank()) JSONObject.NULL else temail)
                        )
                    }
                    val obj = JSONObject()
                        .put("teacher_record_id", created.getString("id"))
                        .put("teacher_name", created.getString("full_name"))
                        .put("full_name", created.getString("full_name"))
                        .put("email", created.optString("email"))
                    dialog.dismiss()
                    Toast.makeText(this@ClassMateConfigurationActivity, "${created.getString("full_name")} added", Toast.LENGTH_SHORT).show()
                    onCreated(obj)
                } catch (e: Exception) {
                    error.visibility = View.VISIBLE
                    error.text = e.message ?: "Could not add teacher."
                    dialog.getButton(-1).isEnabled = true
                }
            }
        }
    }

    private fun showTeacherSearchBottomSheet(onTeacherSelected: (JSONObject) -> Unit) {
        lifecycleScope.launch {
            try {
                val arr = try {
                    JSONArray(ClassMateAuthApi.rpcText("assignable_teachers", JSONObject().put("target_batch", batch.takeIf { it.isNotBlank() } ?: JSONObject.NULL)))
                } catch (_: Exception) {
                    ClassMateAuthApi.rows("teacher_directory", "select=id,full_name,email,designation&order=full_name")
                }
                val options = rows(arr).map {
                    JSONObject(it.toString()).put("teacher_record_id", it.getString("id")).put("teacher_name", it.getString("full_name"))
                }
                if (options.isEmpty()) {
                    Toast.makeText(this@ClassMateConfigurationActivity, "No teachers found in directory.", Toast.LENGTH_LONG).show()
                    return@launch
                }

                val bottomSheetDialog = com.google.android.material.bottomsheet.BottomSheetDialog(this@ClassMateConfigurationActivity)
                val sheetView = LinearLayout(this@ClassMateConfigurationActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(14), dp(20), dp(24))
                }

                // Drag handle pill
                val handle = View(this@ClassMateConfigurationActivity).apply {
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(3).toFloat()
                        setColor(android.graphics.Color.parseColor("#CBD5E1"))
                    }
                }
                val handleLp = LinearLayout.LayoutParams(dp(44), dp(5)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(14)
                }
                sheetView.addView(handle, handleLp)

                // Title & Subtitle
                val title = TextView(this@ClassMateConfigurationActivity).apply {
                    text = "Choose Teacher from Directory"
                    textSize = 17f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.cm_text_primary))
                }
                sheetView.addView(title)

                val sub = TextView(this@ClassMateConfigurationActivity).apply {
                    text = "Search by teacher name, designation, or email"
                    textSize = 12f
                    setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.cm_text_secondary))
                    setPadding(0, dp(2), 0, dp(12))
                }
                sheetView.addView(sub)

                // Search Box
                val searchInput = com.google.android.material.textfield.TextInputEditText(this@ClassMateConfigurationActivity).apply {
                    hint = "Search faculty name or initial…"
                    textSize = 14f
                    maxLines = 1
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
                }
                val searchLayout = com.google.android.material.textfield.TextInputLayout(this@ClassMateConfigurationActivity, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
                    val r = dp(12).toFloat()
                    setBoxCornerRadii(r, r, r, r)
                    endIconMode = com.google.android.material.textfield.TextInputLayout.END_ICON_CLEAR_TEXT
                    startIconDrawable = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_search_modern)
                    addView(searchInput)
                }
                sheetView.addView(searchLayout, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

                // Scroll container
                val resultsScroll = ScrollView(this@ClassMateConfigurationActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, dp(340))
                }
                val resultsContainer = LinearLayout(this@ClassMateConfigurationActivity).apply {
                    orientation = LinearLayout.VERTICAL
                }
                resultsScroll.addView(resultsContainer)
                sheetView.addView(resultsScroll)

                fun renderList(query: String) {
                    resultsContainer.removeAllViews()
                    val q = query.trim().lowercase()
                    val filtered = if (q.isBlank()) options else options.filter { t ->
                        val n = clean(t, "teacher_name").lowercase()
                        val des = clean(t, "designation").lowercase()
                        val em = clean(t, "email").lowercase()
                        n.contains(q) || des.contains(q) || em.contains(q)
                    }

                    if (filtered.isEmpty()) {
                        val emptyTv = TextView(this@ClassMateConfigurationActivity).apply {
                            text = "No teachers found matching \"$query\""
                            gravity = Gravity.CENTER
                            textSize = 13f
                            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.cm_text_muted))
                            setPadding(dp(16), dp(32), dp(16), dp(32))
                        }
                        resultsContainer.addView(emptyTv)
                    } else {
                        filtered.forEach { t ->
                            val card = LinearLayout(this@ClassMateConfigurationActivity).apply {
                                orientation = LinearLayout.VERTICAL
                                isClickable = true
                                isFocusable = true
                                val typedValue = android.util.TypedValue()
                                theme.resolveAttribute(android.R.attr.selectableItemBackground, typedValue, true)
                                setBackgroundResource(typedValue.resourceId)
                                setPadding(dp(12), dp(10), dp(12), dp(10))
                                setOnClickListener {
                                    bottomSheetDialog.dismiss()
                                    onTeacherSelected(t)
                                }
                            }
                            val nameTv = TextView(this@ClassMateConfigurationActivity).apply {
                                text = clean(t, "teacher_name")
                                textSize = 15f
                                setTypeface(typeface, android.graphics.Typeface.BOLD)
                                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.cm_text_primary))
                            }
                            val des = clean(t, "designation")
                            val em = clean(t, "email")
                            val subtitleText = listOf(des.takeIf { it.isNotBlank() }, em.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" • ")
                            val subTv = TextView(this@ClassMateConfigurationActivity).apply {
                                text = subtitleText.ifBlank { "Faculty Member" }
                                textSize = 12f
                                setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.cm_text_secondary))
                                setPadding(0, dp(2), 0, 0)
                            }
                            card.addView(nameTv)
                            card.addView(subTv)
                            resultsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
                        }
                    }
                }

                searchInput.doAfterTextChanged { renderList(it?.toString().orEmpty()) }
                renderList("")

                val btnAddNew = MaterialButton(this@ClassMateConfigurationActivity, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                    text = "+ Add new teacher to directory"
                    isAllCaps = false
                    setOnClickListener {
                        bottomSheetDialog.dismiss()
                        promptAddNewTeacher { newT -> onTeacherSelected(newT) }
                    }
                }
                sheetView.addView(btnAddNew, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

                bottomSheetDialog.setContentView(sheetView)
                bottomSheetDialog.show()
            } catch (e: Exception) {
                Toast.makeText(this@ClassMateConfigurationActivity, "Could not load teachers: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun courseForm(current: JSONObject?, existing: JSONObject? = null) {
        if (editor?.isShowing == true || busy) return
        val initial = current ?: existing
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(24))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cm_surface))
                cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
            }
        }
        // Drag handle
        container.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cm_divider))
                cornerRadius = dp(2).toFloat()
            }
        }, LinearLayout.LayoutParams(dp(40), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(14)
        })
        // Header
        container.addView(TextView(this).apply {
            text = if (current == null) "Add Course" else "Edit Course"
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.cm_text_primary))
        })
        container.addView(TextView(this).apply {
            text = "Assign code, type, credits, and instructors for this batch"
            textSize = 12.5f
            setTextColor(getColor(R.color.cm_text_secondary))
            setPadding(0, dp(2), 0, dp(14))
        })

        val scroll = ScrollView(this).apply { isFillViewport = false }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)

        // Course type segmented toggle pills
        var isLabSelected = initial?.optString("course_type") in listOf("lab", "practical", "sessional") ||
            initial?.optString("course_title").orEmpty().trim().let {
                it.endsWith("lab", true) || it.endsWith("labs", true) ||
                    it.endsWith("practical", true) || it.endsWith("practicals", true) ||
                    it.endsWith("sessional", true)
            }

        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cm_card_alt))
                cornerRadius = dp(14).toFloat()
            }
        }
        val btnTheory = TextView(this).apply {
            text = "Theory"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
        }
        val btnLab = TextView(this).apply {
            text = "Lab / Practical"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
        }
        fun styleTypeToggle() {
            btnTheory.setTypeface(null, if (!isLabSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            btnTheory.setTextColor(getColor(if (!isLabSelected) R.color.cm_text_primary else R.color.cm_text_secondary))
            btnTheory.background = if (!isLabSelected) android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cm_surface))
                cornerRadius = dp(10).toFloat()
            } else null

            btnLab.setTypeface(null, if (isLabSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            btnLab.setTextColor(getColor(if (isLabSelected) R.color.cm_text_primary else R.color.cm_text_secondary))
            btnLab.background = if (isLabSelected) android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cm_surface))
                cornerRadius = dp(10).toFloat()
            } else null
        }
        btnTheory.setOnClickListener { isLabSelected = false; styleTypeToggle() }
        btnLab.setOnClickListener { isLabSelected = true; styleTypeToggle() }
        styleTypeToggle()
        typeRow.addView(btnTheory, LinearLayout.LayoutParams(0, -2, 1f))
        typeRow.addView(btnLab, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(typeRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        fun makeOutlined(hintText: String, value: String, maxLen: Int = 200, inputTypeVal: Int = android.text.InputType.TYPE_CLASS_TEXT): Pair<TextInputLayout, com.google.android.material.textfield.TextInputEditText> {
            val til = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
                hint = hintText
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                setBoxCornerRadii(dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat(), dp(14).toFloat())
            }
            val et = com.google.android.material.textfield.TextInputEditText(til.context).apply {
                setText(value)
                inputType = inputTypeVal
                setTextColor(getColor(R.color.cm_text_primary))
                filters = arrayOf(android.text.InputFilter.LengthFilter(maxLen))
                maxLines = 1
            }
            til.addView(et)
            return til to et
        }

        val (codeBox, code) = makeOutlined("Course code *", initial?.optString("course_code").orEmpty(), 30)
        val (creditBox, credit) = makeOutlined(
            "Credit",
            initial?.optString("credit")?.takeUnless { it == "null" }.orEmpty(),
            6,
            android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        val codeCreditRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        codeCreditRow.addView(codeBox, LinearLayout.LayoutParams(0, -2, 1.5f).apply { marginEnd = dp(8) })
        codeCreditRow.addView(creditBox, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(codeCreditRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val autoSuggestHint = TextView(this).apply {
            textSize = 12f
            setTextColor(getColor(R.color.cm_primary))
            visibility = View.GONE
            setPadding(dp(2), 0, 0, dp(8))
        }
        body.addView(autoSuggestHint)

        val (nameBox, name) = makeOutlined("Course title *", initial?.optString("course_title").orEmpty(), 200)
        body.addView(nameBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // Assigned Instructors
        val assignedTeachers = mutableListOf<Pair<String, String>>()
        val existingArr = current?.optJSONArray("assigned_teachers")
        if (existingArr != null) {
            for (i in 0 until existingArr.length()) {
                val item = existingArr.optJSONObject(i)
                val tid = item?.optString("id").orEmpty()
                val tname = item?.optString("name").orEmpty()
                if (tid.isNotBlank() && tname.isNotBlank()) assignedTeachers.add(tid to tname)
            }
        }
        if (assignedTeachers.isEmpty()) {
            val recId = current?.let { clean(it, "teacher_record_id") }.orEmpty()
            val recName = current?.let { clean(it, "teacher_name") }.orEmpty()
            if (recId.isNotBlank()) assignedTeachers.add(recId to recName)
        }

        body.addView(TextView(this).apply {
            text = "INSTRUCTORS (optional — assign now or later)"
            textSize = 10.5f
            letterSpacing = 0.06f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.cm_text_secondary))
        }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(6) })

        val teachersContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(teachersContainer)

        val addTeacherBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "+ Select Instructor from Directory"
            isAllCaps = false
            cornerRadius = dp(12)
            textSize = 13f
        }

        fun renderTeacherChips() {
            teachersContainer.removeAllViews()
            if (assignedTeachers.isEmpty()) {
                addTeacherBtn.text = "+ Select Instructor from Directory"
            } else {
                assignedTeachers.forEachIndexed { idx, pair ->
                    val chipRow = LinearLayout(this@ClassMateConfigurationActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), dp(10), dp(8), dp(10))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(getColor(R.color.cm_card_alt))
                            cornerRadius = dp(12).toFloat()
                        }
                    }
                    chipRow.addView(TextView(this@ClassMateConfigurationActivity).apply {
                        text = "${if (idx == 0) "Primary · " else "Co-Teacher · "}${pair.second}"
                        textSize = 13f
                        setTypeface(null, if (idx == 0) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                        setTextColor(getColor(R.color.cm_text_primary))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    chipRow.addView(ImageView(this@ClassMateConfigurationActivity).apply {
                        setImageResource(R.drawable.ic_close)
                        setColorFilter(getColor(R.color.cm_text_secondary))
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                        setOnClickListener {
                            assignedTeachers.removeAt(idx)
                            renderTeacherChips()
                        }
                    })
                    teachersContainer.addView(chipRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                }
                addTeacherBtn.text = "+ Add Co-Teacher"
            }
        }
        addTeacherBtn.setOnClickListener {
            showTeacherSearchBottomSheet { chosen ->
                val recordId = clean(chosen, "teacher_record_id")
                val teacherName = clean(chosen, "teacher_name")
                if (recordId.isNotBlank() && assignedTeachers.none { it.first == recordId }) {
                    assignedTeachers.add(recordId to teacherName)
                    renderTeacherChips()
                }
            }
        }
        renderTeacherChips()
        body.addView(addTeacherBtn, LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(10) })

        // Do NOT auto-fill from previous batches' catalog — course codes/titles can differ per batch.
        autoSuggestHint.visibility = View.GONE

        val error = TextView(this).apply {
            textSize = 12.5f
            setTextColor(getColor(R.color.cm_error))
            visibility = View.GONE
            setPadding(dp(2), dp(2), dp(2), dp(8))
        }
        body.addView(error)
        container.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Action row
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        var btnDelete: MaterialButton? = null
        if (current != null) {
            btnDelete = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "Delete"
                isAllCaps = false
                cornerRadius = dp(14)
                setTextColor(getColor(R.color.cm_error))
                strokeColor = android.content.res.ColorStateList.valueOf(getColor(R.color.cm_error))
                setOnClickListener {
                    sheet.dismiss()
                    deleteCourse(current)
                }
            }
            actionRow.addView(btnDelete, LinearLayout.LayoutParams(-2, dp(50)).apply { marginEnd = dp(10) })
        }
        val btnSave = MaterialButton(this).apply {
            text = if (current == null) "Add Course" else "Save Changes"
            isAllCaps = false
            cornerRadius = dp(14)
            textSize = 15f
        }
        actionRow.addView(btnSave, LinearLayout.LayoutParams(0, dp(50), 1f))
        container.addView(actionRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        sheet.setContentView(container)
        sheet.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()

        btnSave.setOnClickListener {
            if (busy) return@setOnClickListener
            val c = code.text.toString().trim()
            val n = name.text.toString().trim()
            val creditText = credit.text.toString().trim()
            val chosenType = if (isLabSelected) "lab" else "theory"

            if (c.length !in 2..30 || n.length !in 2..200) {
                error.visibility = View.VISIBLE
                error.text = "Enter a valid course code and title."
                return@setOnClickListener
            }
            val creditNum = creditText.toDoubleOrNull()
            if (creditText.isNotBlank() && (creditNum == null || creditNum !in 0.5..10.0)) {
                error.visibility = View.VISIBLE
                error.text = "Credit must be between 0.5 and 10.0."
                return@setOnClickListener
            }
            if (!ClassMateAcademicCache.online(this)) {
                error.visibility = View.VISIBLE
                error.text = "Connect to save changes."
                return@setOnClickListener
            }

            val primaryRecord = assignedTeachers.firstOrNull()?.first
            val primaryName = assignedTeachers.firstOrNull()?.second
            val recordsJson = if (assignedTeachers.isNotEmpty()) JSONArray(assignedTeachers.map { it.first }) else null

            busy = true; sheet.setCancelable(false)
            btnSave.isEnabled = false; btnDelete?.isEnabled = false
            btnSave.text = "Saving…"
            error.visibility = View.GONE
            lifecycleScope.launch {
                try {
                    ClassMateAuthApi.rpc("save_batch_course", JSONObject()
                        .put("target_batch", batch)
                        .put("target_offering", current?.optString("offering_id") ?: JSONObject.NULL)
                        .put("target_code", c)
                        .put("target_title", n)
                        .put("target_teacher_name", primaryName ?: JSONObject.NULL)
                        .put("target_teacher_record", primaryRecord ?: JSONObject.NULL)
                        .put("target_teacher_records", recordsJson ?: JSONObject.NULL)
                        .put("target_course_type", chosenType)
                        .put("target_credit", creditNum ?: JSONObject.NULL)
                        .put("target_catalog_course", existing?.optString("id") ?: JSONObject.NULL)
                    )
                    current?.optString("offering_id")?.takeIf { it.isNotBlank() }?.let { offId ->
                        ClassMateAcademicCache.renameCourse(this@ClassMateConfigurationActivity, setOf(offId), n, c)
                    }
                    setResult(RESULT_OK)
                    sheet.dismiss()
                    load()
                } catch (e: Exception) {
                    error.visibility = View.VISIBLE
                    error.text = e.message ?: "Could not save. Try again."
                } finally {
                    busy = false; sheet.setCancelable(true)
                    btnSave.isEnabled = true; btnDelete?.isEnabled = true
                    btnSave.text = if (current == null) "Add Course" else "Save Changes"
                }
            }
        }
    }
    private fun write(dialog: androidx.appcompat.app.AlertDialog,error: TextView,operation: suspend ()->Unit) {
        if(busy) return
        if(!ClassMateAcademicCache.online(this)) { error.visibility=View.VISIBLE; error.text="Connect to save changes."; return }
        busy=true; dialog.setCancelable(false); dialog.getButton(-1).isEnabled=false; error.visibility=View.VISIBLE; error.text="Saving…"
        lifecycleScope.launch {
            try { operation(); setResult(RESULT_OK); dialog.dismiss(); load() }
            catch(e: Exception) { error.text=e.message ?: "Could not save. Try again." }
            finally { busy=false; dialog.setCancelable(true); dialog.getButton(-1).isEnabled=true }
        }
    }
    private fun deleteCourse(c: JSONObject) {
        val f=ClassMateFormUi(this); f.label("Removes this course, its timetable routine, notices, and teacher assignments from this batch."); val error=f.status()
        val d=MaterialAlertDialogBuilder(this).setTitle("Delete ${c.optString("course_code")}? ").setView(f.scroll).setNegativeButton("Cancel",null).setPositiveButton("Delete",null).create(); d.show()
        d.getButton(-1).setOnClickListener { 
            val offeringId = c.optString("offering_id")
            if (offeringId.isBlank()) {
                error.visibility = View.VISIBLE
                error.text = "Invalid course offering ID."
                return@setOnClickListener
            }
            write(d,error,{
                ClassMateAuthApi.rpcText("remove_batch_course",JSONObject().put("target_offering",offeringId))
                ClassMateAcademicCache.removeCourse(this,setOf(offeringId))
            }) 
        }
    }
    private fun teacherForm(t: JSONObject) {
        if (role != "admin" && !isServerOwner || editor?.isShowing == true) return
        val f=ClassMateFormUi(this); val name=f.field("Teacher name").apply { setText(clean(t,"full_name")) }
        val email=f.field("University email or Gmail (optional)").apply { inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; setText(clean(t,"email")) }
        f.label("${t.optInt("course_count")} courses · ${clean(t,"course_names")}")
        f.label("Adding an email allows this teacher to sign in and access assigned courses.")
        f.panel.addView(MaterialButton(this,null,com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text="Assign a course"; isAllCaps=false; setOnClickListener { assignTeacher(t) }
        })
        if(clean(t,"email").isNotBlank()) f.panel.addView(MaterialButton(this,null,com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text="Disable teacher access"; isAllCaps=false; setOnClickListener {
                MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Disable teacher access?")
                    .setMessage("Existing teacher assignments will be deactivated.").setNegativeButton("Cancel",null).setPositiveButton("Disable") { _,_ ->
                        lifecycleScope.launch {
                            try { ClassMateAuthApi.rpc("set_teacher_allowlist",JSONObject().put("target_email",t.getString("email")).put("target_department",t.getString("department_id")).put("target_active",false)); setResult(RESULT_OK); Toast.makeText(this@ClassMateConfigurationActivity,"Teacher access disabled",Toast.LENGTH_SHORT).show() }
                            catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
                        }
                    }.show()
            }
        })
        val error=f.status(); val d=MaterialAlertDialogBuilder(this).setTitle("Teacher profile").setView(f.scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create(); editor=d; d.show()
        d.getButton(-1).setOnClickListener { write(d,error,{
            ClassMateAuthApi.rpc("owner_save_teacher",JSONObject().put("target_record",t.getString("id")).put("target_name",name.text.toString().trim()).put("target_email",email.text.toString().trim()))
        }) }
    }
    private fun addTeacher() = lifecycleScope.launch {
        try {
            val departments=rows(ClassMateAuthApi.rows("departments","select=id,name&order=name"))
            val f=ClassMateFormUi(this@ClassMateConfigurationActivity)
            val department=f.choice("Department",departments.map { it.optString("name") })
            val name=f.field("Teacher name"); val email=f.field("University email or Gmail (optional)")
            val error=f.status(); val d=MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Add teacher").setView(f.scroll).setNegativeButton("Cancel",null).setPositiveButton("Add teacher",null).create(); d.show()
            d.getButton(-1).setOnClickListener { write(d,error,{
                val dept=departments.getOrNull(department.selectedItemPosition) ?: throw IllegalArgumentException("Select a department")
                ClassMateAuthApi.rpc("owner_create_teacher",JSONObject().put("target_department",dept.getString("id")).put("target_name",name.text.toString().trim()).put("target_email",email.text.toString().trim()))
            }) }
        } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
    }
    private fun assignTeacher(t: JSONObject) = lifecycleScope.launch {
        try {
            val choices=rows(ClassMateCourses.catalog(batch))
            if(choices.isEmpty()) { Toast.makeText(this@ClassMateConfigurationActivity,"Configure courses in the selected batch first",Toast.LENGTH_LONG).show(); return@launch }
            MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Assign course · current batch").setItems(choices.map { "${it.optString("course_code")} · ${it.optString("course_title")}" }.toTypedArray()) { _,i ->
                lifecycleScope.launch {
                    try { ClassMateAuthApi.rpcText("owner_assign_teacher_record",JSONObject().put("target_record",t.getString("id")).put("target_offering",choices[i].getString("offering_id"))); setResult(RESULT_OK); load() }
                    catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
                }
            }.show()
        } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
    }
    private fun globalCourse(c: JSONObject) {
        MaterialAlertDialogBuilder(this).setTitle("Shared catalog course").setItems(arrayOf("Edit across batches","Delete across all batches")) { _,which ->
            if(which==0) {
                val f=ClassMateFormUi(this); f.label("Updates the shared catalog. Batch-specific edits remain preserved.")
                val code=f.field("Course code").apply { setText(c.optString("course_code")) }; val name=f.field("Course name").apply { setText(c.optString("course_title")) }; val e=f.status()
                val d=MaterialAlertDialogBuilder(this).setTitle("Edit shared course").setView(f.scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create(); d.show()
                d.getButton(-1).setOnClickListener { write(d,e,{ ClassMateAuthApi.rpc("edit_course",JSONObject().put("target_course",c.getString("id")).put("target_code",code.text.toString().trim()).put("target_title",name.text.toString().trim())) }) }
            } else lifecycleScope.launch {
                try {
                    val impact=ClassMateAuthApi.rpc("course_deletion_preview",JSONObject().put("target_course",c.getString("id")))
                    val f=ClassMateFormUi(this@ClassMateConfigurationActivity); f.label("Permanently deletes from ${impact.optInt("batches")} batches, ${impact.optInt("periods")} periods, ${impact.optInt("files")} files and ${impact.optInt("notices")} notices."); val e=f.status()
                    val d=MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Delete shared course?").setView(f.scroll).setNegativeButton("Cancel",null).setPositiveButton("Delete everywhere",null).create(); d.show()
                    d.getButton(-1).setOnClickListener { write(d,e,{
                        val ids=rows(ClassMateAuthApi.rows("semester_courses","select=id&course_id=eq.${c.getString("id")}")).map { it.getString("id") }.toSet()
                        ClassMateAuthApi.rpc("delete_global_course",JSONObject().put("target_course",c.getString("id")))
                        ClassMateAcademicCache.removeCourse(this@ClassMateConfigurationActivity,ids)
                    }) }
                } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
            }
        }.show()
    }
    private fun setupPeople() {
        val search=form.field("Search name, student ID or batch")
        search.filters=arrayOf(android.text.InputFilter.LengthFilter(100))
        val parent=form.scroll.parent as LinearLayout
        // Keep search fixed and use RecyclerView for the paginated roster.
        parent.removeView(form.scroll); parent.addView(form.panel.apply { (this.parent as? android.view.ViewGroup)?.removeView(this) },LinearLayout.LayoutParams(-1,-2))
        form.panel.addView(MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text="＋ Add batch override (Re-add)"; isAllCaps=false; cornerRadius=dp(14); setOnClickListener { overrideForm() }
        })
        val list=RecyclerView(this).apply { layoutManager=LinearLayoutManager(this@ClassMateConfigurationActivity); itemAnimator=null; setPadding(dp(16),dp(8),dp(16),dp(16)); clipToPadding=false }
        parent.addView(list,LinearLayout.LayoutParams(-1,0,1f)); val people=mutableListOf<JSONObject>(); var offset=0; var more=true; var loading=false; var searchJob: Job?=null; var query=""; var epoch=0
        val adapter=object: RecyclerView.Adapter<PersonHolder>() {
            override fun getItemCount()=people.size
            override fun onCreateViewHolder(p: android.view.ViewGroup,type: Int): PersonHolder {
                val row=LinearLayout(this@ClassMateConfigurationActivity).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(12),dp(12),dp(8),dp(12)); setBackgroundColor(getColor(R.color.cm_surface)) }
                val avatar=ImageView(this@ClassMateConfigurationActivity); row.addView(avatar,LinearLayout.LayoutParams(dp(44),dp(44)))
                val labels=LinearLayout(this@ClassMateConfigurationActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(12),0,dp(6),0) }
                val name=TextView(this@ClassMateConfigurationActivity).apply { textSize=16f; setTypeface(null,1); setTextColor(getColor(R.color.cm_text_primary)) }; val detail=TextView(this@ClassMateConfigurationActivity).apply { textSize=12f; setTextColor(getColor(R.color.cm_text_secondary)) }
                labels.addView(name); labels.addView(detail); row.addView(labels,LinearLayout.LayoutParams(0,-2,1f))
                val toggle=SwitchMaterial(this@ClassMateConfigurationActivity).apply { text="CR"; setTextColor(getColor(R.color.cm_text_primary)) }; row.addView(toggle)
                val card=MaterialCardView(this@ClassMateConfigurationActivity).apply { radius=dp(16).toFloat(); cardElevation=0f; setCardBackgroundColor(getColor(R.color.cm_surface)); clipToOutline=true; addView(row); layoutParams=RecyclerView.LayoutParams(-1,-2).apply { bottomMargin=dp(8) } }
                return PersonHolder(card,avatar,name,detail,toggle)
            }
            override fun onBindViewHolder(h: PersonHolder,pos: Int) {
                val p=people[pos]; h.name.text=clean(p,"full_name").ifBlank { "ClassMate member" }
                h.detail.text=listOf(clean(p,"student_id"),clean(p,"batch_name"),clean(p,"role"),clean(p,"verification_status"),if(p.optBoolean("is_cr")) clean(p,"cr_valid_until").takeIf { it.isNotBlank() }?.let { "CR until ${it.take(10)}" }.orEmpty() else "").filter { it.isNotBlank() }.joinToString(" · ")
                Glide.with(this@ClassMateConfigurationActivity).load(clean(p,"avatar_url").ifBlank { null }).circleCrop().placeholder(R.drawable.ic_default_avatar).into(h.avatar)
                h.toggle.setOnCheckedChangeListener(null); h.toggle.isChecked=p.optBoolean("is_cr"); h.toggle.visibility=if(clean(p,"role")=="student" && clean(p,"verification_status")=="active" && clean(p,"batch_id").isNotBlank()) View.VISIBLE else View.GONE
                h.toggle.contentDescription="CR access for ${h.name.text}"
                h.toggle.isEnabled=p.getString("profile_id") !in pendingCRChanges
                h.toggle.setOnCheckedChangeListener { _,checked ->
                    h.toggle.setOnCheckedChangeListener(null); h.toggle.isChecked=p.optBoolean("is_cr"); if(h.bindingAdapterPosition!=RecyclerView.NO_POSITION) notifyItemChanged(h.bindingAdapterPosition)
                    MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle(if(checked) "Assign class representative?" else "Revoke CR access?")
                        .setMessage("${h.name.text} · ${clean(p,"batch_name")}").setNegativeButton("Cancel",null).setPositiveButton("Confirm") { _,_ ->
                            val id=p.getString("profile_id")
                            if(!pendingCRChanges.add(id)) return@setPositiveButton
                            val curPos = h.bindingAdapterPosition
                            if (curPos != RecyclerView.NO_POSITION) notifyItemChanged(curPos)
                            lifecycleScope.launch {
                                try {
                                    val updated=ClassMateAuthApi.rpc(if(checked) "assign_cr" else "revoke_cr",JSONObject().put("target_profile",p.getString("profile_id")).apply { if(checked) put("target_batch",p.getString("batch_id")) })
                                    p.put("is_cr",updated.optBoolean("is_cr")); setResult(RESULT_OK)
                                } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
                                finally {
                                    pendingCRChanges.remove(id)
                                    val endPos = people.indexOfFirst { it.optString("profile_id") == id }
                                    if (endPos >= 0) notifyItemChanged(endPos) else notifyDataSetChanged()
                                }
                            }
                        }.show()
                }
                h.itemView.setOnClickListener { personDetails(p) }
            }
        }
        list.adapter=adapter
        fun fetch(reset: Boolean) {
            if(!reset && (loading || !more)) return
            if(reset) { epoch++; searchJob?.cancel(); people.clear(); offset=0; more=true; query=search.text.toString().trim(); adapter.notifyDataSetChanged() }
            val stamp=epoch; loading=true; status.visibility=View.VISIBLE; status.text="Loading people…"
            searchJob=lifecycleScope.launch {
                try {
                    if(reset) delay(250)
                    val result=rows(JSONArray(ClassMateAuthApi.rpcText("owner_people",JSONObject().put("query_text",query).put("result_offset",offset))))
                    if(stamp!=epoch) return@launch
                    people.addAll(result); offset+=result.size; more=result.size==50; adapter.notifyDataSetChanged(); status.text=if(people.isEmpty()) "No matching people" else "${people.size}${if(more) "+" else ""} people"
                } catch(e: kotlinx.coroutines.CancellationException) { throw e }
                catch(e: Exception) { status.text="Could not load people. Tap to retry." }
                finally { if(stamp==epoch) loading=false }
            }
        }
        search.doAfterTextChanged { fetch(true) }; status.setOnClickListener { fetch(people.isEmpty()) }
        list.addOnScrollListener(object: RecyclerView.OnScrollListener() { override fun onScrolled(r: RecyclerView,dx: Int,dy: Int) { if(dy>0 && (r.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()>=people.size-8) fetch(false) } })
        fetch(true)
    }
    private class PersonHolder(v: View,val avatar: ImageView,val name: TextView,val detail: TextView,val toggle: SwitchMaterial): RecyclerView.ViewHolder(v)
    private fun personDetails(p: JSONObject) {
        val f=ClassMateFormUi(this); f.label(listOf(clean(p,"student_id"),clean(p,"batch_name"),clean(p,"verification_status"),if(p.optBoolean("is_cr")) clean(p,"cr_valid_until").takeIf { it.isNotBlank() }?.let { "CR until ${it.take(10)}" }.orEmpty() else "").filter { it.isNotBlank() }.joinToString(" · "))
        val b=MaterialAlertDialogBuilder(this).setTitle(clean(p,"full_name")).setView(f.scroll).setNegativeButton("Close",null)
        if(clean(p,"role")=="student" && clean(p,"verification_status")=="active") {
            b.setNeutralButton("Batch override") { _,_ -> overrideForm(clean(p,"student_id"),clean(p,"batch_id")) }
            b.show()
        } else if(clean(p,"role")=="student" && clean(p,"verification_status") in setOf("pending","rejected") && clean(p,"profile_source")=="manual") {
            val id=f.field("Corrected student ID").apply { setText(clean(p,"student_id")) }; val error=f.status()
            b.setPositiveButton("Approve",null)
            if(clean(p,"verification_status")=="pending") b.setNeutralButton("Reject",null)
            lifecycleScope.launch {
                try {
                    val dept=ClassMateAuthApi.rows("profiles","select=department_id&id=eq.${p.getString("profile_id")}").optJSONObject(0)?.let { clean(it,"department_id") }.orEmpty()
                    val batches=rows(ClassMateAuthApi.rows("batches","select=id,batch_number,academic_session&is_active=eq.true${if(dept.isNotBlank()) "&department_id=eq.$dept" else ""}&order=batch_number"))
                    val choice=f.choice("Batch",batches.map { "Batch ${it.optInt("batch_number")} · Session ${ClassMateAcademicSession.format(it.optInt("academic_session"))}" })
                    val d=b.create(); d.show()
                    d.getButton(-1).setOnClickListener {
                        val batch=batches.getOrNull(choice.selectedItemPosition) ?: return@setOnClickListener
                        if(busy) return@setOnClickListener
                        busy=true; d.getButton(-1).isEnabled=false
                        lifecycleScope.launch {
                            try { ClassMateAuthApi.rpc("approve_student_profile",JSONObject().put("target_profile",p.getString("profile_id")).put("corrected_student_id",id.text.toString().trim()).put("target_batch",batch.getString("id")).put("corrected_session",batch.optInt("academic_session"))); setResult(RESULT_OK); d.dismiss(); recreate() }
                            catch(e: Exception) { error.visibility=View.VISIBLE; error.text=e.message }
                            finally { busy=false; d.getButton(-1).isEnabled=true }
                        }
                    }
                    d.getButton(-3)?.setOnClickListener {
                        val reason=ClassMateFormUi(this@ClassMateConfigurationActivity); val input=reason.field("Reason"); val e=reason.status()
                        val reject=MaterialAlertDialogBuilder(this@ClassMateConfigurationActivity).setTitle("Reject profile").setView(reason.scroll).setNegativeButton("Cancel",null).setPositiveButton("Reject",null).create(); reject.show()
                        reject.getButton(-1).setOnClickListener { if(!busy) { busy=true; reject.getButton(-1).isEnabled=false; lifecycleScope.launch {
                            try { ClassMateAuthApi.rpc("reject_student_profile",JSONObject().put("target_profile",p.getString("profile_id")).put("reason",input.text.toString().trim())); setResult(RESULT_OK); reject.dismiss(); d.dismiss(); recreate() }
                            catch(ex: Exception) { e.visibility=View.VISIBLE; e.text=ex.message }
                            finally { busy=false; reject.getButton(-1).isEnabled=true }
                        } } }
                    }
                } catch(e: Exception) { Toast.makeText(this@ClassMateConfigurationActivity,e.message,Toast.LENGTH_LONG).show() }
            }
        } else b.show()
    }
    private fun overrideForm(prefillStudentId: String?=null,prefillBatchId: String?=null,currentOverride: JSONObject?=null) {
        if(editor?.isShowing==true || busy) return
        val f=ClassMateFormUi(this)
        f.label("Assigns a specific batch to a student, overriding their default cohort. Works with university email or student ID.")
        val studentId=f.field("University Email or Student ID").apply {
            hint = "e.g. ce23045@mbstu.ac.bd or CE23045"
            setText(prefillStudentId ?: currentOverride?.optString("email").takeUnless { it.isNullOrBlank() } ?: currentOverride?.optString("student_id").orEmpty())
            filters=arrayOf(android.text.InputFilter.LengthFilter(60))
        }
        val reason=f.field("Reason (optional, e.g. Semester drop)").apply {
            setText(currentOverride?.optString("reason").orEmpty())
            filters=arrayOf(android.text.InputFilter.LengthFilter(100))
        }
        val error=f.status()
        val builder=MaterialAlertDialogBuilder(this)
            .setTitle(if(currentOverride!=null) "Edit batch override" else "Add batch override")
            .setView(f.scroll)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Save",null)
        if(currentOverride!=null) builder.setNeutralButton("Delete",null)
        lifecycleScope.launch {
            try {
                val canPickAnyBatch = isServerOwner || role == "admin"
                val batchFilter = if (!canPickAnyBatch && batch.isNotBlank()) "&id=eq.$batch" else ""
                val batches=rows(ClassMateAuthApi.rows("batches","select=id,batch_number,academic_session,department_id&is_active=eq.true$batchFilter&order=batch_number"))
                if (batches.isEmpty()) {
                    Toast.makeText(this@ClassMateConfigurationActivity, "No active batch available for overrides.", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val depts=rows(ClassMateAuthApi.rows("departments","select=id,code&is_active=eq.true")).associate { it.getString("id") to it.getString("code").uppercase() }
                val targetBatchId=prefillBatchId ?: currentOverride?.optString("effective_batch_id").orEmpty().ifBlank { batch }
                val initialIndex=batches.indexOfFirst { it.optString("id")==targetBatchId }.coerceAtLeast(0)
                val choice = if (canPickAnyBatch && batches.size > 1) {
                    f.choice("Effective batch", batches.map {
                        val d=depts[it.optString("department_id")] ?: "Dept"
                        "$d Batch ${it.optInt("batch_number")} · Session ${ClassMateAcademicSession.format(it.optInt("academic_session"))}"
                    }).also { if (initialIndex < batches.size) it.setSelection(initialIndex) }
                } else {
                    val only = batches.first()
                    val d = depts[only.optString("department_id")] ?: "Dept"
                    f.label("Effective batch: $d Batch ${only.optInt("batch_number")} · Session ${ClassMateAcademicSession.format(only.optInt("academic_session"))}")
                    null
                }
                val dialog=builder.create()
                dialog.show()
                dialog.getButton(-1).setOnClickListener {
                    val chosenBatch=if (choice != null) batches.getOrNull(choice.selectedItemPosition) else batches.firstOrNull()
                    chosenBatch ?: return@setOnClickListener
                    val sid=studentId.text.toString().trim()
                    if(sid.length<4) {
                        error.visibility=View.VISIBLE; error.text="Enter a valid university email or student ID"; return@setOnClickListener
                    }
                    if(busy) return@setOnClickListener
                    busy=true; dialog.getButton(-1).isEnabled=false
                    lifecycleScope.launch {
                        try {
                            ClassMateAuthApi.rpc("set_batch_override",JSONObject()
                                .put("target_student_id",sid)
                                .put("target_batch",chosenBatch.getString("id"))
                                .put("target_reason",reason.text.toString().trim()))
                            setResult(RESULT_OK); dialog.dismiss()
                            if(mode=="overrides") load()
                            else Toast.makeText(this@ClassMateConfigurationActivity,"Override saved for $sid",Toast.LENGTH_SHORT).show()
                        } catch(e: Exception) {
                            error.visibility=View.VISIBLE; error.text=com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e)
                        } finally {
                            busy=false; dialog.getButton(-1).isEnabled=true
                        }
                    }
                }
                dialog.getButton(-3)?.setOnClickListener {
                    val sid=currentOverride?.optString("email").takeUnless { it.isNullOrBlank() }
                        ?: currentOverride?.optString("student_id")
                        ?: studentId.text.toString().trim()
                    val oid=currentOverride?.optString("id").orEmpty()
                    if(busy) return@setOnClickListener
                    busy=true
                    lifecycleScope.launch {
                        try {
                            ClassMateAuthApi.rpc("delete_batch_override",JSONObject()
                                .put("target_student_id",sid)
                                .put("target_override_id", oid.ifBlank { JSONObject.NULL }))
                            setResult(RESULT_OK); dialog.dismiss()
                            if(mode=="overrides") load()
                        } catch(e: Exception) {
                            error.visibility=View.VISIBLE; error.text=com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e)
                        } finally { busy=false }
                    }
                }
            } catch(e: Exception) {
                Toast.makeText(this@ClassMateConfigurationActivity,com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(e),Toast.LENGTH_LONG).show()
            }
        }
    }
}
