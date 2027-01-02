package com.shuaib.classmate.ui

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuaib.classmate.R
import com.shuaib.classmate.activities.ClassMateAcademicCache
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class SemesterOption(
    val id: String,
    val number: Int,
    val status: String
)

/**
 * Clean Jetpack Compose Welcome & Semester Setup/Progress dialog.
 * Shown AFTER permissions and widget checkout are completed.
 */
object ClassMateWelcomeComposeDialog {
    private const val PREFS = "classmate_welcome_state"
    private var activeDialog: ComponentDialog? = null
    private var isFetching = false

    fun clearIfHost(activity: android.app.Activity) {
        val dlg = activeDialog ?: return
        val ctx = dlg.context
        if (ctx === activity || (ctx is android.content.ContextWrapper && ctx.baseContext === activity)) {
            runCatching { if (dlg.isShowing) dlg.dismiss() }
            activeDialog = null
        }
    }

    fun maybeShow(
        activity: AppCompatActivity,
        profile: JSONObject?,
        batchId: String,
        batchLabel: String,
        departmentName: String,
        forceShow: Boolean = false,
        onSemesterConfigured: (semesterId: String, semesterNumber: Int) -> Unit = { _, _ -> }
    ) {
        if (activity.isFinishing || activity.isDestroyed || batchId.isBlank()) return
        if (isFetching || activeDialog?.isShowing == true) return
        isFetching = true

        activity.lifecycleScope.launch {
            try {
                val semRows = withContext(Dispatchers.IO) {
                    runCatching {
                        ClassMateAuthApi.rows(
                            "semesters",
                            "select=id,semester_number,status&batch_id=eq.$batchId&order=semester_number.asc"
                        )
                    }.getOrNull()
                } ?: return@launch

                val options = mutableListOf<SemesterOption>()
                for (i in 0 until semRows.length()) {
                    val o = semRows.optJSONObject(i) ?: continue
                    options.add(
                        SemesterOption(
                            id = o.optString("id"),
                            number = o.optInt("semester_number"),
                            status = o.optString("status")
                        )
                    )
                }

                val activeSem = options.firstOrNull { it.status == "active" }
                val isCr = profile?.optBoolean("is_cr") == true ||
                    profile?.optBoolean("is_interim_cr") == true ||
                    profile?.optString("role") == "admin"

                val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val lastWelcomedSem = prefs.getInt("welcomed_sem_$batchId", -1)
                val needsFirstCrSetup = activeSem == null && isCr && options.isNotEmpty()
                val isNewSemesterDeclared = activeSem != null && lastWelcomedSem != activeSem.number

                if (!forceShow && !needsFirstCrSetup && !isNewSemesterDeclared) return@launch

                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    if (activeDialog?.isShowing == true) return@withContext
                    val latestWelcomed = prefs.getInt("welcomed_sem_$batchId", -1)
                    if (!forceShow && !needsFirstCrSetup && activeSem != null && latestWelcomed == activeSem.number) {
                        return@withContext
                    }
                    val dialog = ComponentDialog(activity, android.R.style.Theme_Translucent_NoTitleBar).apply {
                        requestWindowFeature(Window.FEATURE_NO_TITLE)
                        setCancelable(!needsFirstCrSetup)
                        setCanceledOnTouchOutside(!needsFirstCrSetup)
                    }
                    dialog.window?.apply {
                        setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                        decorView.setBackgroundColor(AndroidColor.TRANSPARENT)
                        decorView.setPadding(0, 0, 0, 0)
                        setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                        setDimAmount(0.56f)
                        decorView.setViewTreeLifecycleOwner(activity)
                        decorView.setViewTreeViewModelStoreOwner(activity)
                        decorView.setViewTreeSavedStateRegistryOwner(activity)
                    }

                    val composeView = ComposeView(activity).apply {
                        setContent {
                            MaterialTheme {
                                WelcomeSemesterCard(
                                    fullName = profile?.optString("full_name")?.trim().orEmpty(),
                                    batchLabel = batchLabel.ifBlank { "Your Batch" },
                                    departmentName = departmentName.trim(),
                                    isFirstCr = profile?.optBoolean("is_interim_cr") == true ||
                                        (profile?.optBoolean("is_cr") == true && activeSem == null),
                                    activeSemester = activeSem,
                                    availableSemesters = options,
                                    needsFirstCrSetup = needsFirstCrSetup,
                                    onConfirmSetup = { chosen ->
                                        ClassMateAuthApi.rpc(
                                            "publish_semester",
                                            JSONObject().put("target_semester", chosen.id)
                                        )
                                        ClassMateAcademicCache.syncActiveSemester(activity, batchId, chosen.id)
                                        prefs.edit().putInt("welcomed_sem_$batchId", chosen.number).apply()
                                        withContext(Dispatchers.Main) {
                                            onSemesterConfigured(chosen.id, chosen.number)
                                            dialog.dismiss()
                                        }
                                    },
                                    onContinue = {
                                        activeSem?.let {
                                            prefs.edit().putInt("welcomed_sem_$batchId", it.number).apply()
                                        }
                                        dialog.dismiss()
                                    }
                                )
                            }
                        }
                    }
                    dialog.setContentView(composeView)
                    dialog.setOnDismissListener { if (activeDialog === dialog) activeDialog = null }
                    activeDialog = dialog
                    dialog.show()
                }
            } finally {
                isFetching = false
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeSemesterCard(
    fullName: String,
    batchLabel: String,
    departmentName: String,
    isFirstCr: Boolean,
    activeSemester: SemesterOption?,
    availableSemesters: List<SemesterOption>,
    needsFirstCrSetup: Boolean,
    onConfirmSetup: suspend (SemesterOption) -> Unit,
    onContinue: () -> Unit
) {
    val surfaceColor = colorResource(id = R.color.cm_surface)
    val bgColor = colorResource(id = R.color.cm_bg)
    val textPrimary = colorResource(id = R.color.cm_text_primary)
    val textSecondary = colorResource(id = R.color.cm_text_secondary)
    val primaryColor = colorResource(id = R.color.cm_primary)
    val onPrimaryColor = colorResource(id = R.color.cm_on_primary)
    val borderColor = colorResource(id = R.color.cm_border_glass)

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    var selected by remember {
        mutableStateOf(if (needsFirstCrSetup) null else activeSemester)
    }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val firstName = fullName.split(" ").firstOrNull()?.takeIf { it.isNotBlank() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                if (!needsFirstCrSetup) onContinue()
            }
            .padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = FastOutSlowInEasing))
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = surfaceColor,
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = 20.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = primaryColor.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.16f)),
                        modifier = Modifier.size(60.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_classmate_logo_current),
                                contentDescription = "ClassMate",
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = if (firstName != null) "Welcome, $firstName" else "Welcome to ClassMate",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = textPrimary,
                        textAlign = TextAlign.Center
                    )

                    if (isFirstCr) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "★ Interim CR · 14 Days",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF059669),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(5.dp))

                    val metaText = listOf(batchLabel, departmentName)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (metaText.isNotBlank()) {
                        Text(
                            text = metaText,
                            fontSize = 12.sp,
                            color = textSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (needsFirstCrSetup) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = bgColor,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = if (isFirstCr) "You're first in your batch!" else "Select running semester",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = textPrimary
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Pick which year & semester is currently running so everyone in $batchLabel gets the right workspace.",
                                    fontSize = 12.sp,
                                    color = textSecondary,
                                    lineHeight = 16.5.sp
                                )
                                Spacer(modifier = Modifier.height(12.dp))

                                val grouped = availableSemesters
                                    .sortedBy { it.number }
                                    .groupBy { com.shuaib.classmate.activities.ClassMateSemesterLabel.yearNumber(it.number) }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    grouped.forEach { (yr, semsInYear) ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = com.shuaib.classmate.activities.ClassMateSemesterLabel.yearLabel((yr - 1) * 2 + 1),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = textSecondary,
                                                modifier = Modifier.width(64.dp)
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                semsInYear.forEach { sem ->
                                                    val isSel = selected?.id == sem.id
                                                    Surface(
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = if (isSel) primaryColor else surfaceColor,
                                                        border = BorderStroke(1.dp, if (isSel) primaryColor else borderColor),
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .clickable(enabled = !busy) { selected = sem }
                                                    ) {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier.padding(vertical = 9.dp)
                                                        ) {
                                                            Text(
                                                                text = com.shuaib.classmate.activities.ClassMateSemesterLabel.termShort(sem.number),
                                                                fontSize = 12.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = if (isSel) onPrimaryColor else textPrimary
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (selected != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Next: add courses & routine from Batch Admin or the Timetable guide.",
                                fontSize = 11.5.sp,
                                color = textSecondary,
                                textAlign = TextAlign.Center
                            )
                        }

                        if (!errorMsg.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = errorMsg!!,
                                fontSize = 12.sp,
                                color = Color(0xFFDC2626),
                                textAlign = TextAlign.Center
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = {
                                val target = selected ?: return@Button
                                busy = true
                                errorMsg = null
                                scope.launch {
                                    runCatching {
                                        withContext(Dispatchers.IO) { onConfirmSetup(target) }
                                    }.onFailure { err ->
                                        busy = false
                                        errorMsg = err.message ?: "Could not activate semester."
                                    }
                                }
                            },
                            enabled = !busy && selected != null,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = onPrimaryColor
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    color = onPrimaryColor,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Activating…", fontWeight = FontWeight.Bold, color = onPrimaryColor)
                            } else {
                                Text(
                                    text = selected?.let {
                                        "Start ${com.shuaib.classmate.activities.ClassMateSemesterLabel.format(it.number)}"
                                    } ?: "Choose Your Semester",
                                    fontWeight = FontWeight.Bold,
                                    color = onPrimaryColor
                                )
                            }
                        }
                    } else {
                        // Clean Running Semester Card
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = bgColor,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(Color(0xFF10B981))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeSemester?.let {
                                            com.shuaib.classmate.activities.ClassMateSemesterLabel.format(it.number)
                                        } ?: "Your workspace is ready",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = textPrimary
                                    )
                                    Text(
                                        text = if (activeSemester != null) {
                                            "Running now · Routine, courses & notices are synced."
                                        } else {
                                            "Your batch routine and notices will appear once a semester is active."
                                        },
                                        fontSize = 12.sp,
                                        color = textSecondary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Button(
                            onClick = onContinue,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryColor,
                                contentColor = onPrimaryColor
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Text("Get Started", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = onPrimaryColor)
                        }
                    }
                }
            }
        }
    }
}
