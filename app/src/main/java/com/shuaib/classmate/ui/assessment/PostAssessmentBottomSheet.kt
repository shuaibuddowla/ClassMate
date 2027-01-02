package com.shuaib.classmate.ui.assessment

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import com.shuaib.classmate.R
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.models.AssessmentItem
import com.shuaib.classmate.models.AssessmentType
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar

data class CourseChoice(
    val courseOfferingId: String,
    val courseCode: String,
    val courseTitle: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PostAssessmentBottomSheet(
    initialAssessment: AssessmentItem? = null,
    currentBatchId: String = "",
    availableCourses: List<CourseChoice>,
    routineLookup: (courseOfferingId: String, dayOfWeek: Int) -> Pair<String, String>?, // returns (startTime, room)
    onDismiss: () -> Unit,
    onSubmit: suspend (
        assessment: AssessmentItem,
        alsoPostNotice: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier,
    isDark: Boolean = isSystemInDarkTheme()
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedType by remember {
        mutableStateOf(initialAssessment?.assessmentType ?: AssessmentType.CLASS_TEST)
    }

    val allCourses = remember(availableCourses, initialAssessment) {
        val list = availableCourses.toMutableList()
        if (initialAssessment != null && (initialAssessment.courseId.isNotBlank() || initialAssessment.courseCode.isNotBlank())) {
            val exists = list.any { 
                (it.courseOfferingId.isNotBlank() && it.courseOfferingId == initialAssessment.courseId) ||
                (it.courseCode.isNotBlank() && it.courseCode.equals(initialAssessment.courseCode, ignoreCase = true))
            }
            if (!exists) {
                list.add(
                    0,
                    CourseChoice(
                        courseOfferingId = initialAssessment.courseId,
                        courseCode = initialAssessment.courseCode,
                        courseTitle = initialAssessment.courseTitle
                    )
                )
            }
        }
        list
    }

    var selectedCourse by remember(initialAssessment, allCourses) {
        mutableStateOf(
            if (initialAssessment != null) {
                allCourses.firstOrNull { it.courseOfferingId.isNotBlank() && it.courseOfferingId == initialAssessment.courseId }
                    ?: allCourses.firstOrNull { it.courseCode.isNotBlank() && it.courseCode.equals(initialAssessment.courseCode, ignoreCase = true) }
                    ?: allCourses.firstOrNull { it.courseTitle.isNotBlank() && it.courseTitle.equals(initialAssessment.courseTitle, ignoreCase = true) }
                    ?: if (initialAssessment.courseId.isNotBlank() || initialAssessment.courseCode.isNotBlank() || initialAssessment.courseTitle.isNotBlank()) {
                        CourseChoice(
                            courseOfferingId = initialAssessment.courseId,
                            courseCode = initialAssessment.courseCode,
                            courseTitle = initialAssessment.courseTitle
                        )
                    } else null
            } else null
        )
    }
    var courseDropdownExpanded by remember { mutableStateOf(false) }

    var title by remember { mutableStateOf(initialAssessment?.title.orEmpty()) }

    var deadlineDate by remember {
        mutableStateOf(initialAssessment?.deadlineDate.orEmpty())
    }

    var deadlineTime by remember {
        mutableStateOf(initialAssessment?.deadlineTime.orEmpty())
    }

    var room by remember { mutableStateOf(initialAssessment?.room.orEmpty()) }
    var syllabus by remember { mutableStateOf(initialAssessment?.syllabus.orEmpty()) }
    var alsoPostNotice by remember { mutableStateOf(initialAssessment == null) }
    var autoFilledFromRoutine by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val timeAndRoomUnlocked = initialAssessment != null || (selectedCourse != null && deadlineDate.isNotBlank())

    fun showLockedHint() {
        val msg = when {
            selectedCourse == null -> "Select course & date first — Time & Room autofill from your routine."
            deadlineDate.isBlank() -> "Select a date first — Time & Room autofill from your routine."
            else -> return
        }
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    // Smart Routine Auto-fill on Course or Date Change
    fun triggerRoutineAutofill(offeringId: String, dateStr: String) {
        if (offeringId.isBlank() || dateStr.isBlank()) return
        try {
            val date = LocalDate.parse(dateStr)
            val dayOfWeek = date.dayOfWeek.value % 7 // 0=Sun, 1=Mon...
            val match = routineLookup(offeringId, dayOfWeek)
            if (match != null) {
                if (match.first.isNotBlank()) deadlineTime = match.first
                if (match.second.isNotBlank()) room = match.second
                autoFilledFromRoutine = true
                android.widget.Toast.makeText(
                    context,
                    "Autofilled: ${match.first} · ${match.second}".trim().removeSuffix("·").trim() + " (editable)",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            } else {
                autoFilledFromRoutine = false
                android.widget.Toast.makeText(
                    context,
                    "No class on this day — Time & Room are optional & editable.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        } catch (_: Exception) {
            autoFilledFromRoutine = false
        }
    }

    fun formatCompactDate(iso: String): String {
        if (iso.isBlank()) return "Date"
        return runCatching {
            LocalDate.parse(iso).format(DateTimeFormatter.ofPattern("MMM d"))
        }.getOrDefault(iso)
    }

    fun showTimePicker() {
        val cal = Calendar.getInstance()
        var initHour = 10
        var initMinute = 0
        try {
            val trimmed = deadlineTime.trim().uppercase()
            val isPm = trimmed.contains("PM")
            val isAm = trimmed.contains("AM")
            val parts = trimmed.replace("AM", "").replace("PM", "").trim().split(":")
            if (parts.isNotEmpty()) {
                var h = parts[0].toInt()
                if (isPm && h < 12) h += 12
                if (isAm && h == 12) h = 0
                initHour = h
            }
            if (parts.size > 1) {
                initMinute = parts[1].toInt()
            }
        } catch (_: Exception) {}

        val dialogTheme = if (isDark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        TimePickerDialog(
            context,
            dialogTheme,
            { _, hourOfDay, minute ->
                val amPm = if (hourOfDay < 12) "AM" else "PM"
                val displayHour = when {
                    hourOfDay == 0 -> 12
                    hourOfDay > 12 -> hourOfDay - 12
                    else -> hourOfDay
                }
                deadlineTime = String.format(java.util.Locale.US, "%02d:%02d %s", displayHour, minute, amPm)
            },
            initHour,
            initMinute,
            false
        ).show()
    }

    // Trigger autofill only when both course and deadline date are selected
    LaunchedEffect(selectedCourse, deadlineDate) {
        val course = selectedCourse
        if (initialAssessment == null && course != null && deadlineDate.isNotBlank()) {
            triggerRoutineAutofill(course.courseOfferingId, deadlineDate)
        }
    }

    val assessmentTextFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = if (isDark) Color(0xFF131A2A) else Color.Transparent,
        unfocusedContainerColor = if (isDark) Color(0xFF131A2A) else Color.Transparent,
        focusedTextColor = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A),
        unfocusedTextColor = if (isDark) Color(0xFFF1F5F9) else Color(0xFF1E293B),
        focusedBorderColor = Color(0xFF6366F1),
        unfocusedBorderColor = if (isDark) Color(0x28FFFFFF) else Color(0x22000000),
        focusedPlaceholderColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8),
        unfocusedPlaceholderColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8),
        cursorColor = Color(0xFF6366F1)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        containerColor = if (isDark) Color(0xFF0B1120) else Color(0xFFFFFFFF),
        modifier = Modifier.statusBarsPadding(),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color(0x44FFFFFF) else Color(0x33000000))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp)
        ) {
            // Compact Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (initialAssessment == null) "Post Test" else "Edit Test",
                    fontSize = 18.5.sp,
                    fontFamily = PlusJakartaBold,
                    fontWeight = FontWeight.Bold,
                    color = AssessmentColors.primaryTextColor(isDark)
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = "Close",
                        tint = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 1. Single horizontal row of compact Type pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                AssessmentType.values().forEach { type ->
                    val isSelected = selectedType == type
                    val typeColor = Color(type.colorHex)

                    Surface(
                        onClick = { selectedType = type },
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) typeColor.copy(alpha = if (isDark) 0.28f else 0.14f) else (if (isDark) Color(0xFF131A2A) else Color(0xFFF1F5F9)),
                        border = BorderStroke(1.dp, if (isSelected) typeColor else (if (isDark) Color(0x24FFFFFF) else Color(0x14000000)))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(type.iconRes),
                                contentDescription = null,
                                tint = if (isSelected) typeColor else (if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)),
                                modifier = Modifier.size(12.5.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = type.shortName,
                                fontSize = 12.sp,
                                fontFamily = PlusJakartaBold,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) typeColor else (if (isDark) Color(0xFFE2E8F0) else Color(0xFF475569)),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. Select Course (compact single dropdown)
            Box {
                Surface(
                    onClick = { courseDropdownExpanded = true },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isDark) Color(0xFF131A2A) else Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, if (isDark) Color(0x28FFFFFF) else Color(0x20000000)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 13.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedCourse?.let { "${it.courseCode} · ${it.courseTitle}" }
                                ?: if (allCourses.isEmpty()) "No courses available" else "Select course",
                            fontSize = 13.5.sp,
                            fontFamily = PlusJakartaBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            color = if (selectedCourse != null) {
                                AssessmentColors.primaryTextColor(isDark)
                            } else {
                                if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
                            }
                        )
                        Text(text = "▼", fontSize = 10.sp, color = if (isDark) Color(0xFF94A3B8) else Color.Gray)
                    }
                }

                DropdownMenu(
                    expanded = courseDropdownExpanded,
                    onDismissRequest = { courseDropdownExpanded = false },
                    modifier = Modifier.background(if (isDark) Color(0xFF131A2A) else Color(0xFFFFFFFF))
                ) {
                    allCourses.forEach { course ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${course.courseCode} · ${course.courseTitle}",
                                    fontFamily = PlusJakartaBold,
                                    fontSize = 13.sp,
                                    color = if (isDark) Color(0xFFF8FAFC) else Color(0xFF1E293B)
                                )
                            },
                            onClick = {
                                selectedCourse = course
                                courseDropdownExpanded = false
                                if (deadlineDate.isNotBlank()) {
                                    triggerRoutineAutofill(course.courseOfferingId, deadlineDate)
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 3. Test Title / Topic (inline label via placeholder)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                placeholder = { Text("Topic / title (e.g. CT-2 on Ch 3 & 4)", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = assessmentTextFieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            // 4. Single ultra-compact row: Date | Time | Room — IDENTICAL 46dp rounded-rectangle boxes
            val fieldBg = if (isDark) Color(0xFF131A2A) else Color(0xFFF8FAFC)
            val unlockedBorder = if (isDark) Color(0x28FFFFFF) else Color(0x20000000)
            val activeAccent = Color(0xFF6366F1)
            val mutedFg = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
            val primaryFg = AssessmentColors.primaryTextColor(isDark)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Date (identical height/shape/weight)
                Surface(
                    onClick = {
                        val initialCalendar = Calendar.getInstance()
                        try {
                            val parsed = LocalDate.parse(deadlineDate)
                            initialCalendar.set(parsed.year, parsed.monthValue - 1, parsed.dayOfMonth)
                        } catch (_: Exception) {}

                        val dialogTheme = if (isDark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                        DatePickerDialog(
                            context,
                            dialogTheme,
                            { _, y, m, d ->
                                val chosen = LocalDate.of(y, m + 1, d).toString()
                                deadlineDate = chosen
                                selectedCourse?.let { triggerRoutineAutofill(it.courseOfferingId, chosen) }
                            },
                            initialCalendar.get(Calendar.YEAR),
                            initialCalendar.get(Calendar.MONTH),
                            initialCalendar.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = fieldBg,
                    border = BorderStroke(1.dp, if (deadlineDate.isNotBlank()) activeAccent.copy(alpha = 0.55f) else unlockedBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_calendar),
                            contentDescription = "Select date",
                            tint = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = formatCompactDate(deadlineDate),
                            fontSize = 12.5.sp,
                            fontFamily = PlusJakartaBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (deadlineDate.isNotBlank()) primaryFg else mutedFg
                        )
                    }
                }

                // Time (identical 46dp height, shape & weight — locked until Course + Date selected)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (timeAndRoomUnlocked) fieldBg else fieldBg.copy(alpha = 0.6f),
                    border = BorderStroke(
                        1.dp,
                        if (timeAndRoomUnlocked && deadlineTime.isNotBlank()) activeAccent.copy(alpha = 0.55f) else unlockedBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .let { mod ->
                            if (!timeAndRoomUnlocked) mod.clickable { showLockedHint() } else mod
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (timeAndRoomUnlocked) {
                            Icon(
                                painter = painterResource(R.drawable.ic_clock),
                                contentDescription = "Pick time",
                                tint = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5),
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { showTimePicker() }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            androidx.compose.foundation.text.BasicTextField(
                                value = deadlineTime,
                                onValueChange = { deadlineTime = it },
                                singleLine = true,
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    fontSize = 12.sp,
                                    color = primaryFg,
                                    fontFamily = PlusJakartaBold
                                ),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(activeAccent),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (deadlineTime.isBlank()) {
                                            Text("Time", fontSize = 12.sp, color = mutedFg, maxLines = 1)
                                        }
                                        inner()
                                    }
                                }
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_clock),
                                contentDescription = null,
                                tint = mutedFg.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Time",
                                fontSize = 12.5.sp,
                                color = mutedFg.copy(alpha = 0.75f),
                                maxLines = 1
                            )
                        }
                    }
                }

                // Room (identical 46dp height, shape & weight — locked until Course + Date selected)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (timeAndRoomUnlocked) fieldBg else fieldBg.copy(alpha = 0.6f),
                    border = BorderStroke(
                        1.dp,
                        if (timeAndRoomUnlocked && room.isNotBlank()) activeAccent.copy(alpha = 0.55f) else unlockedBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .let { mod ->
                            if (!timeAndRoomUnlocked) mod.clickable { showLockedHint() } else mod
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (timeAndRoomUnlocked) {
                            androidx.compose.foundation.text.BasicTextField(
                                value = room,
                                onValueChange = { room = it },
                                singleLine = true,
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    fontSize = 12.sp,
                                    color = primaryFg,
                                    fontFamily = PlusJakartaBold,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                ),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(activeAccent),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.Center) {
                                        if (room.isBlank()) {
                                            Text("Room", fontSize = 12.sp, color = mutedFg, maxLines = 1)
                                        }
                                        inner()
                                    }
                                }
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_location),
                                contentDescription = null,
                                tint = mutedFg.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Room",
                                fontSize = 12.5.sp,
                                color = mutedFg.copy(alpha = 0.75f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (!timeAndRoomUnlocked) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "Time & Room autofill after selecting course & date (both optional).",
                    fontSize = 11.sp,
                    color = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
                )
            } else if (autoFilledFromRoutine) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "Autofilled from routine · tap Time or Room to edit",
                    fontSize = 11.sp,
                    color = if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 6. Optional Syllabus / Notes
            OutlinedTextField(
                value = syllabus,
                onValueChange = { syllabus = it },
                placeholder = { Text("Syllabus or instructions (optional)", fontSize = 12.5.sp) },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(12.dp),
                colors = assessmentTextFieldColors,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 7. Compact toggle: Also post to Notices
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { alsoPostNotice = !alsoPostNotice }
                    .padding(vertical = 2.dp)
            ) {
                Checkbox(
                    checked = alsoPostNotice,
                    onCheckedChange = { alsoPostNotice = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF6366F1),
                        uncheckedColor = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
                    )
                )
                Text(
                    text = "Also post to Notices",
                    fontSize = 13.5.sp,
                    fontFamily = PlusJakartaBold,
                    fontWeight = FontWeight.Medium,
                    color = AssessmentColors.primaryTextColor(isDark)
                )
            }

            errorMessage?.let { msg ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = msg,
                    fontSize = 12.sp,
                    color = Color(0xFFEF4444),
                    fontFamily = PlusJakartaBold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 8. Submit Button
            Button(
                onClick = {
                    if (title.isBlank()) {
                        errorMessage = "Please enter a title."
                        return@Button
                    }
                    val chosenCourse = selectedCourse
                    if (chosenCourse == null) {
                        errorMessage = "Please select a course."
                        return@Button
                    }
                    if (deadlineDate.isBlank()) {
                        errorMessage = "Please select a date."
                        return@Button
                    }
                    errorMessage = null
                    isSubmitting = true

                    val validId = initialAssessment?.id?.ifBlank { java.util.UUID.randomUUID().toString() }
                        ?: java.util.UUID.randomUUID().toString()

                    val itemToSave = AssessmentItem(
                        id = validId,
                        batchId = initialAssessment?.batchId?.ifBlank { currentBatchId } ?: currentBatchId,
                        courseId = chosenCourse.courseOfferingId,
                        courseCode = chosenCourse.courseCode,
                        courseTitle = chosenCourse.courseTitle,
                        type = selectedType.code,
                        title = title.trim(),
                        deadlineDate = deadlineDate.trim(),
                        deadlineTime = deadlineTime.trim(),
                        room = room.trim(),
                        syllabus = syllabus.trim(),
                        noticeId = initialAssessment?.noticeId.orEmpty(),
                        postedBy = initialAssessment?.postedBy?.ifBlank { "CR / Admin" } ?: "CR / Admin",
                        createdAt = initialAssessment?.createdAt ?: System.currentTimeMillis(),
                        isMock = false
                    )

                    scope.launch {
                        try {
                            onSubmit(itemToSave, alsoPostNotice)
                            onDismiss()
                        } catch (e: Exception) {
                            errorMessage = e.message ?: "Failed to save test"
                        } finally {
                            isSubmitting = false
                        }
                    }
                },
                enabled = !isSubmitting,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF6366F1)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (initialAssessment == null) "Post Test" else "Save Changes",
                    fontFamily = PlusJakartaBold,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}
