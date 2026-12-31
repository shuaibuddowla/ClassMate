package com.shuaib.classmate.ui

import android.Manifest
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.shuaib.classmate.R
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.widget.BusScheduleWidget

/**
 * Gradual, sequential startup coordinator:
 * 1) Notification permission rationale -> system prompt
 * 2) Exact alarm permission (if needed)
 * 3) Bus Schedule widget pin prompt
 * 4) Completion callback -> triggers Compose Welcome / Semester dialog
 */
object ClassMateStartupPrompts {
    private const val PREFS = "classmate_startup_prompts"
    private const val KEY_WIDGET_SHOWN = "bus_widget_prompt_shown"

    private var activeSheet: BottomSheetDialog? = null
    private var notifHandledThisSession = false
    private var alarmHandledThisSession = false
    private var awaitingSystemResult = false

    fun isAwaitingSystemResult(): Boolean = awaitingSystemResult

    fun clearIfHost(activity: android.app.Activity) {
        val sheet = activeSheet ?: return
        val ctx = sheet.context
        if (ctx === activity || (ctx is android.content.ContextWrapper && ctx.baseContext === activity)) {
            runCatching { if (sheet.isShowing) sheet.dismiss() }
            activeSheet = null
        }
    }

    fun resetSessionPrompts() {
        notifHandledThisSession = false
        alarmHandledThisSession = false
        awaitingSystemResult = false
    }

    fun maybeRun(
        activity: AppCompatActivity,
        onRequestNotificationPermission: () -> Unit,
        onOpenNotificationSettings: () -> Unit,
        onCheckoutComplete: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (activeSheet?.isShowing == true) return
        awaitingSystemResult = false

        // Step 1: Notifications permission (Android 13+) — prompt on every app entry while ungranted
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !notifHandledThisSession) {
                val appPrefs = AppPreferences(activity)
                val askedSystemBefore = appPrefs.hasRequestedNotificationPermission()
                val permanentlyDenied = askedSystemBefore &&
                    !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

                showSheet(
                    activity = activity,
                    iconRes = R.drawable.ic_notifications,
                    title = "Enable push notifications",
                    body = "ClassMate uses notifications to alert you immediately about cancelled classes, urgent batch notices, and upcoming exam deadlines.",
                    primaryLabel = if (permanentlyDenied) "Open Settings" else "Grant permission",
                    secondaryLabel = "Maybe later",
                    onPrimary = {
                        notifHandledThisSession = true
                        awaitingSystemResult = true
                        if (permanentlyDenied) {
                            onOpenNotificationSettings()
                        } else {
                            onRequestNotificationPermission()
                        }
                    },
                    onSecondary = {
                        notifHandledThisSession = true
                        activity.window.decorView.postDelayed({
                            maybeRunAlarmOrWidget(activity, onCheckoutComplete)
                        }, 320)
                    }
                )
                return
            }
        }

        maybeRunAlarmOrWidget(activity, onCheckoutComplete)
    }

    private fun maybeRunAlarmOrWidget(
        activity: AppCompatActivity,
        onCheckoutComplete: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (activeSheet?.isShowing == true) return

        // Step 2: Exact Alarms permission (Android 12+) — prompt on every app entry while ungranted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = activity.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            if (alarmManager != null && !alarmManager.canScheduleExactAlarms() &&
                !alarmHandledThisSession
            ) {
                showSheet(
                    activity = activity,
                    iconRes = R.drawable.ic_notifications,
                    title = "Allow exact assessment alarms",
                    body = "Allow exact alarms so your 24-hour and 2-hour exam & assignment reminders ring right on time.",
                    primaryLabel = "Grant permission",
                    secondaryLabel = "Maybe later",
                    onPrimary = {
                        alarmHandledThisSession = true
                        awaitingSystemResult = true
                        runCatching {
                            activity.startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.parse("package:${activity.packageName}")
                                }
                            )
                        }
                    },
                    onSecondary = {
                        alarmHandledThisSession = true
                        activity.window.decorView.postDelayed({
                            maybeShowBusWidgetPrompt(activity, onCheckoutComplete)
                        }, 320)
                    }
                )
                return
            }
        }

        maybeShowBusWidgetPrompt(activity, onCheckoutComplete)
    }

    fun maybeShowBusWidgetPrompt(
        activity: AppCompatActivity,
        onComplete: () -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (activeSheet?.isShowing == true) return

        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_WIDGET_SHOWN, false)) {
            onComplete()
            return
        }

        val appWidgetManager = AppWidgetManager.getInstance(activity)
        val existingIds = appWidgetManager.getAppWidgetIds(
            ComponentName(activity, BusScheduleWidget::class.java)
        )
        if (existingIds.isNotEmpty()) {
            prefs.edit().putBoolean(KEY_WIDGET_SHOWN, true).apply()
            onComplete()
            return
        }

        val supportsPin = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            appWidgetManager.isRequestPinAppWidgetSupported

        showSheet(
            activity = activity,
            iconRes = R.drawable.ic_bus,
            title = "Add Bus Schedule Widget",
            body = "Check the next MBSTU bus departure and live countdown right from your home screen without opening the app.",
            primaryLabel = if (supportsPin) "Add to Home Screen" else "Got it",
            secondaryLabel = "Maybe later",
            onPrimary = {
                prefs.edit().putBoolean(KEY_WIDGET_SHOWN, true).apply()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appWidgetManager.isRequestPinAppWidgetSupported) {
                    val requested = appWidgetManager.requestPinAppWidget(
                        ComponentName(activity, BusScheduleWidget::class.java),
                        null,
                        null
                    )
                    if (!requested) {
                        Toast.makeText(
                            activity,
                            "Long-press your home screen → Widgets → ClassMate → Bus Schedule",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        activity,
                        "Long-press your home screen → Widgets → ClassMate → Bus Schedule",
                        Toast.LENGTH_LONG
                    ).show()
                }
                activity.window.decorView.postDelayed({ onComplete() }, 400)
            },
            onSecondary = {
                prefs.edit().putBoolean(KEY_WIDGET_SHOWN, true).apply()
                activity.window.decorView.postDelayed({ onComplete() }, 250)
            }
        )
    }

    private fun showSheet(
        activity: AppCompatActivity,
        iconRes: Int,
        title: String,
        body: String,
        primaryLabel: String,
        secondaryLabel: String,
        onPrimary: () -> Unit,
        onSecondary: () -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val dialog = BottomSheetDialog(activity)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(24))
            background = GradientDrawable().apply {
                setColor(activity.getColor(R.color.cm_surface))
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
            }
        }

        val handle = android.view.View(activity).apply {
            background = GradientDrawable().apply {
                setColor(activity.getColor(R.color.cm_border))
                cornerRadius = dp(99).toFloat()
            }
        }
        root.addView(
            handle,
            LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(18)
            }
        )

        val iconWrap = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                setColor(activity.getColor(R.color.cm_primary_soft))
                cornerRadius = dp(16).toFloat()
            }
        }
        iconWrap.addView(
            ImageView(activity).apply {
                setImageResource(iconRes)
                setColorFilter(activity.getColor(R.color.cm_primary))
            },
            FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
        )
        root.addView(iconWrap, LinearLayout.LayoutParams(dp(52), dp(52)).apply { bottomMargin = dp(14) })

        root.addView(TextView(activity).apply {
            text = title
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(activity.getColor(R.color.cm_text_primary))
        })

        root.addView(TextView(activity).apply {
            text = body
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(activity.getColor(R.color.cm_text_secondary))
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(6)
            bottomMargin = dp(20)
        })

        root.addView(MaterialButton(activity).apply {
            text = primaryLabel
            isAllCaps = false
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            cornerRadius = dp(14)
            setBackgroundColor(activity.getColor(R.color.cm_primary))
            setTextColor(activity.getColor(R.color.cm_on_primary))
            setOnClickListener {
                dialog.dismiss()
                onPrimary()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)))

        root.addView(
            MaterialButton(
                activity,
                null,
                com.google.android.material.R.attr.borderlessButtonStyle
            ).apply {
                text = secondaryLabel
                isAllCaps = false
                textSize = 13.5f
                setTextColor(activity.getColor(R.color.cm_text_secondary))
                setOnClickListener {
                    dialog.dismiss()
                    onSecondary()
                }
            },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(4) }
        )

        dialog.setOnDismissListener {
            if (activeSheet === dialog) activeSheet = null
        }
        dialog.setContentView(root)
        activeSheet = dialog
        dialog.show()
    }
}
