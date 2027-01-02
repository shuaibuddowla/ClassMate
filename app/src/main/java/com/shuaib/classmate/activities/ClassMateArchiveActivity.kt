package com.shuaib.classmate.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.shuaib.classmate.R
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import com.shuaib.classmate.ui.design.TelegramSwipeBack
import com.shuaib.classmate.ui.design.TgCellRow
import com.shuaib.classmate.ui.design.TgFloatingHeaderBar
import com.shuaib.classmate.ui.design.TgGroupedSection
import com.shuaib.classmate.ui.design.TgIconBadge
import com.shuaib.classmate.ui.design.TgPalette
import com.shuaib.classmate.ui.design.tgBounceOnTouch
import com.shuaib.classmate.utils.ThemeColors
import com.shuaib.classmate.utils.overrideCloseTransition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Native Jetpack Compose screen for BOTH:
 * - **CSE Archive** (`EXTRA_MODE = "archive"`):
 *   Batches (course count only) -> Smart Semester Selector + Find -> Courses (with years) -> Files
 * - **Question Bank** (`EXTRA_MODE = "questions"`):
 *   Smart Semester Selector + Find -> Courses (with years) -> Files
 *
 * File/link adding is web-only. Role-based management (`admin`, `teacher`, `is_server_owner`, `is_cr`) unlocks Delete.
 */
class ClassMateArchiveActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "EXTRA_MODE"
        const val MODE_ARCHIVE = "archive"
        const val MODE_QUESTIONS = "questions"
        const val EXTRA_ROLE = "EXTRA_ROLE"
        const val EXTRA_IS_OWNER = "EXTRA_IS_OWNER"
        const val EXTRA_IS_CR = "EXTRA_IS_CR"
        const val EXTRA_BATCH_ID = "EXTRA_BATCH_ID"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_ARCHIVE
        val isQuestionsMode = mode == MODE_QUESTIONS
        val role = intent.getStringExtra(EXTRA_ROLE).orEmpty()
        val isOwner = intent.getBooleanExtra(EXTRA_IS_OWNER, false)
        val isCr = intent.getBooleanExtra(EXTRA_IS_CR, false)
        val canManage = role in setOf("admin", "teacher") || isOwner || isCr

        val isDark = ThemeColors.isDark(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        setContent {
            val colors = if (isDark) {
                darkColorScheme(
                    background = colorResource(R.color.cm_bg),
                    surface = colorResource(R.color.cm_surface_elevated),
                    primary = colorResource(R.color.cm_primary),
                    onBackground = colorResource(R.color.cm_text_primary),
                    onSurface = colorResource(R.color.cm_text_primary)
                )
            } else {
                lightColorScheme(
                    background = colorResource(R.color.cm_bg_secondary),
                    surface = colorResource(R.color.cm_surface),
                    primary = colorResource(R.color.cm_primary),
                    onBackground = colorResource(R.color.cm_text_primary),
                    onSurface = colorResource(R.color.cm_text_primary)
                )
            }

            MaterialTheme(colorScheme = colors) {
                ArchiveScreenContent(
                    isDark = isDark,
                    isQuestionsMode = isQuestionsMode,
                    canManage = canManage,
                    onBack = {
                        finish()
                        overrideCloseTransition()
                    },
                    onOpenUrl = { url, title ->
                        val displayTitle = title.trim().ifBlank { "ClassMate file" }
                        ClassMateFileActionSheet.show(
                            context = this@ClassMateArchiveActivity,
                            title = displayTitle,
                            subtitle = if (isQuestionsMode) "Question Bank" else "CSE Archive",
                            fileUrl = url,
                            fileName = displayTitle
                        ) {
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                Toast.makeText(this@ClassMateArchiveActivity, "Could not open link", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onToast = { msg ->
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }

        window.decorView.post {
            TelegramSwipeBack.attach(this)
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
                overrideCloseTransition()
            }
        })
    }
}

private data class ArchiveFileItem(
    val id: String,
    val title: String,
    val courseCode: String,
    val courseTitle: String,
    val section: String,
    val questionType: String,
    val examYear: String,
    val batchNumber: Int,
    val semesterNumber: Int,
    val fileUrl: String,
    val storageKey: String,
    val fileType: String
)

private fun batchLabel(batchNumber: Int): String =
    if (batchNumber > 0) "Batch $batchNumber" else "General"

private fun ordinal(n: Int): String = when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

private fun semesterLabel(sem: Int): String =
    if (sem in 1..16) {
        val year = (sem + 1) / 2
        val term = if (sem % 2 == 1) 1 else 2
        "${ordinal(year)} Year ${ordinal(term)} Semester"
    } else {
        "General / Other"
    }

private fun semesterShortLabel(sem: Int): String = semesterLabel(sem)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveScreenContent(
    isDark: Boolean,
    isQuestionsMode: Boolean,
    canManage: Boolean,
    onBack: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val pageBg = if (isDark) TgPalette.bg else TgPalette.bgSecondary
    val cardBg = if (isDark) TgPalette.surfaceElevated else TgPalette.surface
    val accentColor = if (isQuestionsMode) Color(0xFF7C3AED) else Color(0xFF2563EB)

    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var allFiles by remember { mutableStateOf<List<ArchiveFileItem>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("all") } // all | notes | ct | final

    // Navigation state:
    // CSE Archive: selectedBatch == null -> Batches list
    //              selectedBatch != null && committedSemester == null -> Semester picker + Find
    //              committedSemester != null && selectedCourseCode == null -> Courses list
    //              selectedCourseCode != null -> Files list
    // Question Bank: committedSemester == null -> Semester picker + Find
    //                committedSemester != null && selectedCourseCode == null -> Courses list
    //                selectedCourseCode != null -> Files list
    var selectedBatch by remember { mutableStateOf<Int?>(null) }
    var pendingSemester by remember { mutableStateOf<Int?>(null) }
    var committedSemester by remember { mutableStateOf<Int?>(null) }
    var selectedCourseCode by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<ArchiveFileItem?>(null) }

    fun loadFiles() {
        isLoading = true
        errorMsg = null
        scope.launch {
            try {
                val section = if (isQuestionsMode) "questions" else "all"
                val args = JSONObject()
                    .put("target_batch", JSONObject.NULL)
                    .put("target_semester_number", JSONObject.NULL)
                    .put("target_course_code", JSONObject.NULL)
                    .put("target_section", section)
                    .put("target_question_type", JSONObject.NULL)
                    .put("target_exam_year", JSONObject.NULL)
                    .put("target_search", JSONObject.NULL)
                    .put("page_limit", 500)

                val rawText = withContext(Dispatchers.IO) {
                    ClassMateAuthApi.rpcText("department_archive_files", args)
                }
                val arr = JSONArray(rawText.ifBlank { "[]" })
                val parsed = mutableListOf<ArchiveFileItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    parsed.add(
                        ArchiveFileItem(
                            id = o.optString("id"),
                            title = o.optString("title").ifBlank { o.optString("file_name").ifBlank { "Untitled" } },
                            courseCode = o.optString("course_code").ifBlank { "GENERAL" }.uppercase(),
                            courseTitle = o.optString("course_title").ifBlank { o.optString("course_code") },
                            section = o.optString("section").lowercase(),
                            questionType = o.optString("question_type").lowercase(),
                            examYear = o.optString("exam_year").takeUnless { it == "null" }.orEmpty(),
                            batchNumber = o.optInt("batch_number", 0),
                            semesterNumber = o.optInt("semester_number", 0),
                            fileUrl = o.optString("external_url")
                                .ifBlank { o.optString("file_url") }
                                .takeUnless { it == "null" }
                                .orEmpty(),
                            storageKey = o.optString("storage_key").takeUnless { it == "null" }.orEmpty(),
                            fileType = o.optString("file_type").lowercase()
                        )
                    )
                }
                allFiles = parsed
            } catch (e: Exception) {
                errorMsg = e.message ?: "Could not load archive files."
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadFiles() }

    fun navigateUp() {
        when {
            searchQuery.isNotBlank() -> searchQuery = ""
            selectedCourseCode != null -> selectedCourseCode = null
            committedSemester != null -> {
                pendingSemester = committedSemester
                committedSemester = null
            }
            !isQuestionsMode && selectedBatch != null -> {
                selectedBatch = null
                pendingSemester = null
                committedSemester = null
            }
            else -> onBack()
        }
    }

    val canNavigateInternally = searchQuery.isNotBlank() ||
        selectedCourseCode != null ||
        committedSemester != null ||
        (!isQuestionsMode && selectedBatch != null)

    BackHandler(enabled = canNavigateInternally) {
        navigateUp()
    }

    // Apply type filter (All / Notes / CT / Final)
    val typeFilteredFiles = remember(allFiles, selectedType) {
        allFiles.filter { f ->
            when (selectedType) {
                "notes" -> f.section != "questions"
                "ct" -> f.questionType == "ct"
                "final" -> f.questionType == "final"
                else -> true
            }
        }
    }

    // Scope files to selected batch (for CSE Archive)
    val batchScopedFiles = remember(typeFilteredFiles, isQuestionsMode, selectedBatch) {
        if (isQuestionsMode || selectedBatch == null) {
            typeFilteredFiles
        } else {
            typeFilteredFiles.filter { it.batchNumber == selectedBatch }
        }
    }

    // Available semesters within current scope (only semesters that actually have files!)
    val availableSemesters = remember(batchScopedFiles) {
        batchScopedFiles.groupBy { it.semesterNumber }
            .entries
            .sortedWith(compareBy<Map.Entry<Int, List<ArchiveFileItem>>> { if (it.key > 0) 0 else 1 }.thenBy { it.key })
    }

    // Auto-preselect the first available semester when entering the selector
    LaunchedEffect(availableSemesters, selectedBatch, committedSemester) {
        if (committedSemester == null && availableSemesters.isNotEmpty()) {
            val validKeys = availableSemesters.map { it.key }
            if (pendingSemester == null || pendingSemester !in validKeys) {
                pendingSemester = validKeys.first()
            }
        }
    }

    // Files inside the chosen semester
    val semesterFiles = remember(batchScopedFiles, committedSemester) {
        if (committedSemester == null) emptyList()
        else batchScopedFiles.filter { it.semesterNumber == committedSemester }
    }

    // Batches summary for CSE Archive Step 1 (course count ONLY — no years)
    val batchEntries = remember(typeFilteredFiles) {
        typeFilteredFiles.groupBy { it.batchNumber }
            .entries
            .sortedWith(compareByDescending<Map.Entry<Int, List<ArchiveFileItem>>> { it.key })
    }

    // Courses summary for Step 3 (with exam years in subtitle!)
    val courseEntries = remember(semesterFiles) {
        semesterFiles.groupBy { it.courseCode }
            .entries
            .sortedBy { it.key }
    }

    // Files inside selected course for Step 4
    val courseFiles = remember(semesterFiles, selectedCourseCode) {
        if (selectedCourseCode == null) emptyList()
        else semesterFiles.filter { it.courseCode == selectedCourseCode }
    }

    // Instant search across current scope
    val searchResults = remember(batchScopedFiles, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) emptyList()
        else batchScopedFiles.filter { f ->
            f.title.lowercase().contains(q) ||
                f.courseCode.lowercase().contains(q) ||
                f.courseTitle.lowercase().contains(q) ||
                f.examYear.lowercase().contains(q) ||
                (f.batchNumber > 0 && "batch ${f.batchNumber}".contains(q))
        }
    }

    fun openFileItem(item: ArchiveFileItem) {
        if (item.fileUrl.isNotBlank() && item.fileUrl.startsWith("http")) {
            onOpenUrl(item.fileUrl, item.title)
            return
        }
        scope.launch {
            try {
                val signed = withContext(Dispatchers.IO) {
                    ClassMateAuthApi.signedResource(item.id)
                }
                if (signed.startsWith("http")) {
                    onOpenUrl(signed, item.title)
                } else {
                    onToast("File link unavailable")
                }
            } catch (e: Exception) {
                onToast(e.message ?: "Could not open file")
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            val curCourse = selectedCourseCode
            val curSem = committedSemester
            val curBatch = selectedBatch
            val headerTitle = when {
                searchQuery.isNotBlank() -> "Search Results"
                curCourse != null -> curCourse
                curSem != null -> {
                    if (!isQuestionsMode && curBatch != null) {
                        "${batchLabel(curBatch)} · ${semesterShortLabel(curSem)}"
                    } else {
                        semesterLabel(curSem)
                    }
                }
                !isQuestionsMode && curBatch != null -> batchLabel(curBatch)
                isQuestionsMode -> "Question Bank"
                else -> "CSE Archive"
            }

            val headerSubtitle = when {
                searchQuery.isNotBlank() -> "${searchResults.size} matching file(s)"
                selectedCourseCode != null -> "${courseFiles.size} file(s)"
                committedSemester != null -> "${courseEntries.size} course(s) available"
                !isQuestionsMode && selectedBatch != null -> "Select a semester to browse courses"
                isQuestionsMode -> "Select a semester to browse papers"
                else -> "Grouped by batch"
            }

            TgFloatingHeaderBar(
                title = headerTitle,
                subtitle = headerSubtitle,
                backgroundColor = pageBg,
                navigationIcon = {
                    IconButton(
                        onClick = { navigateUp() },
                        modifier = Modifier.tgBounceOnTouch(0.88f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = "Back",
                            tint = TgPalette.textPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { loadFiles() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = "Refresh",
                            tint = TgPalette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        if (isQuestionsMode) "Search course code, title or year..." else "Search batch, course or file...",
                        fontSize = 13.5.sp
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )

            // Filter Chips
            val typeChips = if (isQuestionsMode) {
                listOf("all" to "All", "final" to "Final", "ct" to "CT")
            } else {
                listOf("all" to "All", "notes" to "Notes", "ct" to "CT", "final" to "Final")
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                typeChips.forEach { (key, label) ->
                    val active = selectedType == key
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (active) accentColor.copy(alpha = 0.16f) else cardBg,
                        modifier = Modifier.clickable { selectedType = key }
                    ) {
                        Text(
                            text = label,
                            color = if (active) accentColor else TgPalette.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = accentColor)
                    }
                }

                errorMsg != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(errorMsg.orEmpty(), color = TgPalette.textSecondary, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { loadFiles() }) { Text("Retry") }
                        }
                    }
                }

                // Instant Search Results view
                searchQuery.isNotBlank() -> {
                    if (searchResults.isEmpty()) {
                        EmptyArchiveMessage("No matching files found for \"$searchQuery\".")
                    } else {
                        FileListSection(
                            files = searchResults,
                            header = "${searchResults.size} Matching Files",
                            cardBg = cardBg,
                            isDark = isDark,
                            canManage = canManage,
                            onOpen = ::openFileItem,
                            onDelete = { pendingDelete = it }
                        )
                    }
                }

                // Step 1 (CSE Archive only): Batches list (NO years — course count only!)
                !isQuestionsMode && selectedBatch == null -> {
                    if (batchEntries.isEmpty()) {
                        EmptyArchiveMessage("No archive files found.")
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item { Spacer(modifier = Modifier.height(2.dp)) }
                            item {
                                TgGroupedSection(
                                    header = "${batchEntries.size} Batches",
                                    containerColor = cardBg
                                ) {
                                    batchEntries.forEachIndexed { idx, (batchNum, items) ->
                                        val courseCount = items.map { it.courseCode }.distinct().size
                                        val subtitle = "$courseCount ${if (courseCount == 1) "course" else "courses"}"
                                        TgCellRow(
                                            title = batchLabel(batchNum),
                                            subtitle = subtitle,
                                            trailingText = "${items.size}",
                                            showDivider = idx < batchEntries.lastIndex,
                                            onClick = {
                                                selectedBatch = batchNum
                                                pendingSemester = null
                                                committedSemester = null
                                                selectedCourseCode = null
                                            },
                                            leading = {
                                                TgIconBadge(
                                                    backgroundColor = accentColor.copy(alpha = if (isDark) 0.22f else 0.12f)
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_academic_cap),
                                                        contentDescription = null,
                                                        tint = accentColor,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            },
                                            trailing = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_chevron_right),
                                                    contentDescription = null,
                                                    tint = TgPalette.textMuted,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(24.dp)) }
                        }
                    }
                }

                // Step 2 (both CSE Archive after picking a batch & Question Bank entry):
                // Smart Semester Selector + Find Button
                committedSemester == null -> {
                    if (availableSemesters.isEmpty()) {
                        EmptyArchiveMessage(
                            if (isQuestionsMode) "No question papers available yet."
                            else "No files available for ${batchLabel(selectedBatch ?: 0)}."
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            item { Spacer(modifier = Modifier.height(4.dp)) }
                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = cardBg,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "Select Semester",
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TgPalette.textPrimary
                                            )
                                            Text(
                                                text = if (isQuestionsMode) {
                                                    "Only semesters with uploaded question papers are shown below."
                                                } else {
                                                    "Choose an available semester in ${batchLabel(selectedBatch ?: 0)} to browse its courses."
                                                },
                                                fontSize = 13.sp,
                                                color = TgPalette.textSecondary
                                            )
                                        }

                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            availableSemesters.chunked(2).forEach { rowItems ->
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    rowItems.forEach { (sem, items) ->
                                                        val isSelected = pendingSemester == sem
                                                        val courseCount = items.map { it.courseCode }.distinct().size
                                                        val pillBg = if (isSelected) {
                                                            accentColor.copy(alpha = if (isDark) 0.28f else 0.14f)
                                                        } else {
                                                            pageBg
                                                        }
                                                        val borderColor = if (isSelected) {
                                                            accentColor
                                                        } else {
                                                            TgPalette.textMuted.copy(alpha = 0.22f)
                                                        }
                                                        Column(
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .clip(RoundedCornerShape(14.dp))
                                                                .background(pillBg)
                                                                .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                                                .clickable { pendingSemester = sem }
                                                                .padding(horizontal = 12.dp, vertical = 12.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text(
                                                                text = semesterShortLabel(sem),
                                                                fontSize = 13.sp,
                                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                                color = if (isSelected) accentColor else TgPalette.textPrimary,
                                                                lineHeight = 16.5.sp,
                                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                            )
                                                            Spacer(modifier = Modifier.height(3.dp))
                                                            Text(
                                                                text = "$courseCount ${if (courseCount == 1) "course" else "courses"} · ${items.size} file${if (items.size == 1) "" else "s"}",
                                                                fontSize = 10.5.sp,
                                                                color = if (isSelected) accentColor.copy(alpha = 0.9f) else TgPalette.textSecondary,
                                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                                            )
                                                        }
                                                    }
                                                    if (rowItems.size == 1) {
                                                        Spacer(modifier = Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }

                                        val selectedStats = availableSemesters.firstOrNull { it.key == pendingSemester }?.value
                                        val examYears = selectedStats
                                            ?.mapNotNull { it.examYear.takeIf { y -> y.isNotBlank() } }
                                            ?.distinct()
                                            ?.sorted()
                                            .orEmpty()
                                        if (examYears.isNotEmpty()) {
                                            Text(
                                                text = "Available years: ${examYears.joinToString(", ")}",
                                                fontSize = 12.sp,
                                                color = TgPalette.textSecondary
                                            )
                                        }

                                        Button(
                                            onClick = {
                                                val chosen = pendingSemester
                                                if (chosen == null) {
                                                    onToast("Select a semester first")
                                                } else {
                                                    committedSemester = chosen
                                                    selectedCourseCode = null
                                                }
                                            },
                                            enabled = pendingSemester != null,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = accentColor,
                                                contentColor = Color.White
                                            ),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                        ) {
                                            Text(
                                                text = if (isQuestionsMode) "Find All Questions" else "Find All Files",
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(24.dp)) }
                        }
                    }
                }

                // Step 3: Courses List inside selected semester (shows exam years in subtitle!)
                selectedCourseCode == null -> {
                    if (courseEntries.isEmpty()) {
                        EmptyArchiveMessage("No courses found for this semester.")
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item { Spacer(modifier = Modifier.height(2.dp)) }
                            item {
                                TgGroupedSection(
                                    header = "${courseEntries.size} Courses · ${semesterShortLabel(committedSemester ?: 0)}",
                                    containerColor = cardBg
                                ) {
                                    courseEntries.forEachIndexed { idx, (code, items) ->
                                        val firstTitle = items.firstOrNull()?.courseTitle ?: code
                                        val years = items.mapNotNull { it.examYear.takeIf { y -> y.isNotBlank() } }.distinct().sorted()
                                        val subtitle = buildString {
                                            append(firstTitle)
                                            if (years.isNotEmpty()) append(" · ${years.joinToString(", ")}")
                                        }
                                        TgCellRow(
                                            title = code,
                                            subtitle = subtitle,
                                            trailingText = "${items.size}",
                                            showDivider = idx < courseEntries.lastIndex,
                                            onClick = { selectedCourseCode = code },
                                            leading = {
                                                TgIconBadge(
                                                    backgroundColor = accentColor.copy(alpha = if (isDark) 0.22f else 0.12f)
                                                ) {
                                                    Icon(
                                                        painter = painterResource(R.drawable.ic_academic_cap),
                                                        contentDescription = null,
                                                        tint = accentColor,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            },
                                            trailing = {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_chevron_right),
                                                    contentDescription = null,
                                                    tint = TgPalette.textMuted,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(24.dp)) }
                        }
                    }
                }

                // Step 4: Files List for selected course
                else -> {
                    if (courseFiles.isEmpty()) {
                        EmptyArchiveMessage("No files found for $selectedCourseCode.")
                    } else {
                        FileListSection(
                            files = courseFiles,
                            header = "${courseFiles.size} Files · $selectedCourseCode",
                            cardBg = cardBg,
                            isDark = isDark,
                            canManage = canManage,
                            onOpen = ::openFileItem,
                            onDelete = { pendingDelete = it }
                        )
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog (Admin / Teacher / CR)
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete file?") },
            text = { Text("Remove \"${target.title}\" from ${if (isQuestionsMode) "Question Bank" else "CSE Archive"}?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    ClassMateAuthApi.rpc("delete_archive_file", JSONObject().put("target_file", target.id))
                                }
                                onToast("Deleted")
                                loadFiles()
                            } catch (e: Exception) {
                                onToast(e.message ?: "Delete failed")
                            }
                        }
                    }
                ) {
                    Text("Delete", color = Color(0xFFEF4444))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EmptyArchiveMessage(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = TgPalette.textSecondary, fontSize = 14.5.sp)
    }
}

@Composable
private fun FileListSection(
    files: List<ArchiveFileItem>,
    header: String,
    cardBg: Color,
    isDark: Boolean,
    canManage: Boolean,
    onOpen: (ArchiveFileItem) -> Unit,
    onDelete: (ArchiveFileItem) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(modifier = Modifier.height(2.dp)) }
        item {
            TgGroupedSection(
                header = header,
                containerColor = cardBg
            ) {
                files.forEachIndexed { idx, file ->
                    val badge = buildString {
                        append(file.courseCode)
                        if (file.questionType.isNotBlank()) append(" · ${file.questionType.uppercase()}")
                        if (file.examYear.isNotBlank()) append(" · ${file.examYear}")
                        if (file.batchNumber > 0) append(" · Batch ${file.batchNumber}")
                    }
                    TgCellRow(
                        title = file.title,
                        subtitle = badge,
                        showDivider = idx < files.lastIndex,
                        onClick = { onOpen(file) },
                        leading = {
                            TgIconBadge(
                                backgroundColor = Color(0xFF0D9488).copy(alpha = if (isDark) 0.22f else 0.12f)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_pdf),
                                    contentDescription = null,
                                    tint = if (isDark) Color(0xFF2DD4BF) else Color(0xFF0D9488),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        trailing = {
                            if (canManage) {
                                IconButton(
                                    onClick = { onDelete(file) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_delete),
                                        contentDescription = "Delete",
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}
