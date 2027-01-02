package com.shuaib.classmate.activities

import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.repeatOnLifecycle







import androidx.compose.runtime.getValue



import androidx.compose.runtime.setValue







import android.Manifest



import android.content.pm.PackageManager



import android.content.Intent



import android.net.Uri



import android.os.Build



import android.os.Bundle



import android.view.View



import android.view.ViewGroup



import android.widget.Button



import android.widget.EditText

import android.widget.ImageView



import android.widget.LinearLayout



import android.widget.HorizontalScrollView



import android.widget.ScrollView



import android.widget.TextView



import android.widget.Toast

import android.widget.ProgressBar



import android.widget.Spinner



import android.widget.ArrayAdapter



import android.graphics.Typeface



import android.view.Gravity



import androidx.activity.result.contract.ActivityResultContracts



import androidx.appcompat.app.AlertDialog



import androidx.appcompat.app.AppCompatActivity



import androidx.core.content.ContextCompat



import androidx.lifecycle.lifecycleScope



import com.google.android.gms.auth.api.signin.GoogleSignIn



import com.google.android.gms.auth.api.signin.GoogleSignInOptions



import com.google.android.gms.common.api.ApiException



import com.google.firebase.messaging.FirebaseMessaging



import com.shuaib.classmate.BuildConfig



import com.shuaib.classmate.R



import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi



import com.shuaib.classmate.ui.GlassBottomNavView



import com.shuaib.classmate.utils.AppPreferences



import com.google.android.material.card.MaterialCardView



import java.time.LocalDate



import kotlinx.coroutines.launch



import org.json.JSONArray



import org.json.JSONObject







/** Academic client backed by Supabase Auth and the classmate RLS schema. */



class ClassMateAuthActivity : AppCompatActivity() {



    var composeSelectedTab by androidx.compose.runtime.mutableStateOf(com.shuaib.classmate.ui.ClassMateTab.TIMETABLE)

    val defaultBottomNavTabs: List<com.shuaib.classmate.ui.ClassMateTab> = listOf(
        com.shuaib.classmate.ui.ClassMateTab.TIMETABLE,
        com.shuaib.classmate.ui.ClassMateTab.NOTICES,
        com.shuaib.classmate.ui.ClassMateTab.COURSES,
        com.shuaib.classmate.ui.ClassMateTab.UPCOMING,
        com.shuaib.classmate.ui.ClassMateTab.SETTINGS
    )

    var showWhatsNewSheet by androidx.compose.runtime.mutableStateOf(false)

    val composeTabOrderState = androidx.compose.runtime.mutableStateListOf<com.shuaib.classmate.ui.ClassMateTab>().apply {
        addAll(defaultBottomNavTabs)
    }

    private fun loadSavedBottomNavTabs(): List<com.shuaib.classmate.ui.ClassMateTab> {
        val raw = AppPreferences(this).getBottomNavTabOrderRaw()
        val parsed = raw.split(",")
            .mapNotNull { token ->
                runCatching { com.shuaib.classmate.ui.ClassMateTab.valueOf(token.trim()) }.getOrNull()
            }
            .filter { it in defaultBottomNavTabs }
            .distinct()
        val missing = defaultBottomNavTabs.filter { it !in parsed }
        return (parsed + missing).ifEmpty { defaultBottomNavTabs }
    }

    private fun saveBottomNavTabs(newOrder: List<com.shuaib.classmate.ui.ClassMateTab>) {
        val clean = (newOrder.filter { it in defaultBottomNavTabs }.distinct() +
            defaultBottomNavTabs.filter { it !in newOrder }).ifEmpty { defaultBottomNavTabs }
        composeTabOrderState.clear()
        composeTabOrderState.addAll(clean)
        AppPreferences(this).setBottomNavTabOrderRaw(clean.joinToString(",") { it.name })
        Toast.makeText(this, "Tab order saved. ${clean.first().defaultTitle} opens first.", Toast.LENGTH_SHORT).show()
    }



    var composeNavVisible by androidx.compose.runtime.mutableStateOf(true)



    val composeBadgeMap = androidx.compose.runtime.mutableStateMapOf<com.shuaib.classmate.ui.ClassMateTab, com.shuaib.classmate.ui.NavBadge>()















    fun setComposeBadge(tab: com.shuaib.classmate.ui.ClassMateTab, badge: com.shuaib.classmate.ui.NavBadge?) {
        if (badge == null) {
            composeBadgeMap.remove(tab)
            findViewById<GlassBottomNavView>(R.id.classmate_home_nav)?.removeBadge(tab.id)
        } else {
            composeBadgeMap[tab] = badge
            findViewById<GlassBottomNavView>(R.id.classmate_home_nav)?.let { nav ->
                val b = nav.getOrCreateBadge(tab.id)
                b.isVisible = true
                b.backgroundColor = androidx.core.content.ContextCompat.getColor(this, R.color.cm_unread_dot)
                when (badge) {
                    is com.shuaib.classmate.ui.NavBadge.Count -> b.number = badge.count
                    is com.shuaib.classmate.ui.NavBadge.Dot -> b.clearNumber()
                }
            }
        }
    }







    fun getQuickActionsForTab(tab: com.shuaib.classmate.ui.ClassMateTab): List<com.shuaib.classmate.ui.TabQuickAction> {

        val role = profile?.optString("role")

        val isTeacher = role == "teacher"

        val isAdmin = role == "admin" || profile?.optBoolean("is_server_owner") == true

        val isCr = profile?.optBoolean("is_cr") == true



        return when (tab) {

            com.shuaib.classmate.ui.ClassMateTab.TIMETABLE -> {

                if (isTeacher) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Academic Calendar",

                            subtitle = "Holidays, exam schedules & semesters",

                            iconRes = R.drawable.ic_academic_cap,

                            onClick = { startActivity(Intent(this, AcademicCalendarActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Bus Schedule",

                            subtitle = "Campus transport timing & routes",

                            iconRes = R.drawable.ic_bus,

                            onClick = { startActivity(Intent(this, BusScheduleManagementActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Take Attendance",

                            subtitle = "RFID & roll call session",

                            iconRes = R.drawable.ic_edit,

                            onClick = { academicScreens.triggerRfidAttendanceDialog() }

                        )

                    )

                } else {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Academic Calendar",

                            subtitle = "Holidays, exam schedules & semesters",

                            iconRes = R.drawable.ic_academic_cap,

                            onClick = { startActivity(Intent(this, AcademicCalendarActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Bus Schedule",

                            subtitle = "Campus transport timing & routes",

                            iconRes = R.drawable.ic_bus,

                            onClick = { startActivity(Intent(this, BusScheduleManagementActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "ClassMate AI",

                            subtitle = "Ask AI about routine and course updates",

                            iconRes = R.drawable.ic_timetable,

                            onClick = { startActivity(Intent(this, ClassMateAiActivity::class.java)) }

                        ),

                        if (isAdmin || isCr) {

                            com.shuaib.classmate.ui.TabQuickAction(

                                title = "Add Routine Period",

                                subtitle = "Schedule a class slot for your batch",

                                iconRes = R.drawable.ic_edit,

                                onClick = { openPeriodEditor(null, LocalDate.now().dayOfWeek.value % 7) }

                            )

                        } else null

                    )

                }

            }



            com.shuaib.classmate.ui.ClassMateTab.NOTICES -> {
                fun switchToNoticesThen(action: () -> Unit) {
                    selectedTab = R.id.nav_notices
                    composeSelectedTab = com.shuaib.classmate.ui.ClassMateTab.NOTICES
                    renderHomeTab(R.id.nav_notices)
                    window.decorView.postDelayed({ action() }, 180)
                }

                if (isTeacher || isAdmin || isCr) {
                    listOf(
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Create Poll",
                            subtitle = "Start a quick vote in Notices",
                            iconRes = R.drawable.ic_composer_poll,
                            onClick = { switchToNoticesThen { academicScreens.openQuickPollInNotices() } }
                        ),
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Cancel Class",
                            subtitle = "Notify batch about a cancelled class",
                            iconRes = R.drawable.ic_notice,
                            onClick = { switchToNoticesThen { academicScreens.openCancelClassInNotices() } }
                        ),
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Course Materials",
                            subtitle = "Upload slides, PDFs, or notes",
                            iconRes = R.drawable.ic_composer_material,
                            onClick = { switchToNoticesThen { academicScreens.openCourseMaterialsFromShortcut() } }
                        ),
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Tests",
                            subtitle = "Post a CT, quiz, assignment, or lab",
                            iconRes = R.drawable.ic_upcoming,
                            onClick = { switchToNoticesThen { academicScreens.openPostTestSheetInNotices() } }
                        ),
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Search Notices",
                            subtitle = "Find notices by keyword or sender",
                            iconRes = R.drawable.ic_search_modern,
                            onClick = { switchToNoticesThen { academicScreens.openNoticeSearch(null) } }
                        )
                    )
                } else {
                    listOf(
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Class Cancellations",
                            subtitle = "View cancelled classes",
                            iconRes = R.drawable.ic_notice,
                            onClick = { switchToNoticesThen { academicScreens.openNoticeSearch("cancelled") } }
                        ),
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Search Notices",
                            subtitle = "Find notices by keyword or sender",
                            iconRes = R.drawable.ic_search_modern,
                            onClick = { switchToNoticesThen { academicScreens.openNoticeSearch(null) } }
                        )
                    )
                }
            }





            com.shuaib.classmate.ui.ClassMateTab.BATCH -> {

                if (isTeacher) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Attendance Roster",

                            subtitle = "Enrolled students & course attendance",

                            iconRes = R.drawable.ic_users,

                            onClick = {

                                selectedTab = R.id.nav_friends

                                composeSelectedTab = com.shuaib.classmate.ui.ClassMateTab.BATCH

                                renderHomeTab(R.id.nav_friends)

                            }

                        )

                    )

                } else if (isAdmin || isCr) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Batch Fund",

                            subtitle = "Track contributions, balances & ledger",

                            iconRes = R.drawable.ic_batch_friends,

                            onClick = { startActivity(Intent(this, ClassMateBatchFundActivity::class.java).putExtra("batch_id", selectedBatchId).putExtra("batch_label", selectedBatchLabel)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Record Fund Entry",

                            subtitle = "Add student deposit or batch expense",

                            iconRes = R.drawable.ic_edit,

                            onClick = {

                                startActivity(Intent(this, ClassMateBatchFundActivity::class.java).putExtra("batch_id", selectedBatchId).putExtra("batch_label", selectedBatchLabel).putExtra("open_record_dialog", true))

                            }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Blood Network",

                            subtitle = "Emergency donor search & requests",

                            iconRes = R.drawable.ic_blood_drop,

                            onClick = { startActivity(Intent(this, ClassMateBloodActivity::class.java)) }

                        )

                    )

                } else {

                    // Regular Student

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Batch Fund",

                            subtitle = "View contributions & fund balance",

                            iconRes = R.drawable.ic_batch_friends,

                            onClick = { startActivity(Intent(this, ClassMateBatchFundActivity::class.java).putExtra("batch_id", selectedBatchId).putExtra("batch_label", selectedBatchLabel)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Blood Network",

                            subtitle = "Emergency donor search & requests",

                            iconRes = R.drawable.ic_blood_drop,

                            onClick = { startActivity(Intent(this, ClassMateBloodActivity::class.java)) }

                        )

                    )

                }

            }



            com.shuaib.classmate.ui.ClassMateTab.COURSES -> {

                val canManage = isAdmin || isTeacher || isCr

                listOfNotNull(

                    com.shuaib.classmate.ui.TabQuickAction(

                        title = "All Course Files",

                        subtitle = "Handouts, notes, slides and lab resources",

                        iconRes = R.drawable.ic_library_filled,

                        onClick = {

                            courseFilesLauncher.launch(

                                Intent(this, ClassMateCourseFilesActivity::class.java)

                                    .putExtra("course_id", "")

                                    .putExtra("course_name", "All Course Files")

                                    .putExtra("batch_id", selectedBatchId)

                                    .putExtra("profile_id", userId)

                                    .putExtra("can_manage", canManage)

                                    .putExtra("role", profile?.optString("role"))

                                    .putExtra("is_cr", profile?.optBoolean("is_cr") == true)

                            )

                        }

                    ),

                    if (canManage) {

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Upload Course File",

                            subtitle = "Share lecture slides, notes, or drive link",

                            iconRes = R.drawable.ic_file_generic,

                            onClick = { showUploadForm() }

                        )

                    } else null

                )

            }



            com.shuaib.classmate.ui.ClassMateTab.TRANSIT -> {

                listOfNotNull(

                    com.shuaib.classmate.ui.TabQuickAction(

                        title = "MBSTU Bus Schedule",

                        subtitle = "Campus transport timing, stops & routes",

                        iconRes = R.drawable.ic_bus_filled,

                        onClick = { startActivity(Intent(this, BusScheduleManagementActivity::class.java)) }

                    ),

                    com.shuaib.classmate.ui.TabQuickAction(

                        title = "Live Bus Radar",

                        subtitle = "Track active MBSTU buses on map",

                        iconRes = R.drawable.ic_bus_outline,

                        onClick = { selectHomeTab(R.id.nav_transit) }

                    )

                )

            }



            com.shuaib.classmate.ui.ClassMateTab.SETTINGS -> {

                if (isAdmin) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Batch Administration",

                            subtitle = "Courses, routine, teachers & roster",

                            iconRes = R.drawable.ic_academic_cap,

                            onClick = { openManage() }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Admin Panel",

                            subtitle = "System configurations & batch controls",

                            iconRes = R.drawable.ic_nav_settings,

                            onClick = { startActivity(Intent(this, AdminPanelActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "User Management",

                            subtitle = "Verify students, teachers & assign CR roles",

                            iconRes = R.drawable.ic_users,

                            onClick = { startActivity(Intent(this, UserManagementActivity::class.java)) }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Switch Batch",

                            subtitle = "Change running academic batch",

                            iconRes = R.drawable.ic_nav_settings_outline,

                            onClick = { showBatchPicker() }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Edit Profile",

                            subtitle = "Update name, student ID or phone",

                            iconRes = R.drawable.ic_profile_outline,

                            onClick = { editPersonalProfile() }

                        )

                    )

                } else if (isTeacher) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Switch Batch",

                            subtitle = "Change running academic batch",

                            iconRes = R.drawable.ic_nav_settings_outline,

                            onClick = { showBatchPicker() }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Edit Profile",

                            subtitle = "Update name, teacher ID or phone",

                            iconRes = R.drawable.ic_profile_outline,

                            onClick = { editPersonalProfile() }

                        )

                    )

                } else if (isCr) {

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Batch Administration",

                            subtitle = "Courses, routine, teachers & roster",

                            iconRes = R.drawable.ic_academic_cap,

                            onClick = { openManage() }

                        ),

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Edit Profile",

                            subtitle = "Update name, student ID or phone",

                            iconRes = R.drawable.ic_profile_outline,

                            onClick = { editPersonalProfile() }

                        )

                    )

                } else {

                    // CR & Regular Student

                    listOfNotNull(

                        com.shuaib.classmate.ui.TabQuickAction(

                            title = "Edit Profile",

                            subtitle = "Update name, student ID or phone",

                            iconRes = R.drawable.ic_profile_outline,

                            onClick = { editPersonalProfile() }

                        )

                    )

                }

            }

            com.shuaib.classmate.ui.ClassMateTab.UPCOMING -> {
                if (isAdmin || isCr || isTeacher) {
                    listOfNotNull(
                        com.shuaib.classmate.ui.TabQuickAction(
                            title = "Post Test",
                            subtitle = "Create CT, assignment, quiz or lab",
                            iconRes = R.drawable.ic_upcoming,
                            onClick = {
                                selectHomeTab(R.id.nav_upcoming)
                                academicScreens.openPostAssessmentSheet()
                            }
                        )
                    )
                } else emptyList()
            }
        }

    }

    fun showTabQuickActionsDialog(tab: com.shuaib.classmate.ui.ClassMateTab) {

        if (isFinishing || isDestroyed) return

        val actions = getQuickActionsForTab(tab)

        if (actions.isEmpty()) return

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(

            this,

            R.style.Theme_ClassMate_BottomSheetDialog

        )

        val view = layoutInflater.inflate(R.layout.dialog_nav_tab_shortcuts, null)

        val tabTitle = if (tab == com.shuaib.classmate.ui.ClassMateTab.BATCH) {

            if (profile?.optString("role") == "teacher") "Students" else "Batch"

        } else {

            tab.defaultTitle

        }

        view.findViewById<TextView>(R.id.tvShortcutSheetTitle).text = "$tabTitle Shortcuts"

        view.findViewById<View>(R.id.btnCloseShortcutSheet).setOnClickListener { dialog.dismiss() }

        val listContainer = view.findViewById<LinearLayout>(R.id.layoutShortcutsList)

        listContainer.removeAllViews()

        for (action in actions) {

            val itemView = layoutInflater.inflate(R.layout.item_nav_tab_shortcut, listContainer, false)

            itemView.findViewById<TextView>(R.id.tvShortcutTitle).text = action.title

            val subtitleView = itemView.findViewById<TextView>(R.id.tvShortcutSubtitle)

            if (!action.subtitle.isNullOrBlank()) {

                subtitleView.visibility = View.VISIBLE

                subtitleView.text = action.subtitle

            } else {

                subtitleView.visibility = View.GONE

            }

            val iconView = itemView.findViewById<android.widget.ImageView>(R.id.ivShortcutIcon)

            if (action.iconRes != null) {

                iconView.setImageResource(action.iconRes)

                iconView.visibility = View.VISIBLE

            } else {

                iconView.visibility = View.GONE

            }

            itemView.setOnClickListener {

                dialog.dismiss()

                action.onClick()

            }

            listContainer.addView(itemView)

        }

        dialog.setContentView(view)

        dialog.show()

    }

    private lateinit var content: LinearLayout



    private lateinit var status: TextView



    private lateinit var profileView: TextView



    private lateinit var resultView: TextView



    private lateinit var actions: LinearLayout



    private lateinit var academicCards: LinearLayout



    private lateinit var homeHost: LinearLayout



    private lateinit var academicScreens: ClassMateAcademicScreensSupabase



    private lateinit var friendsScreen: ClassMateFriendsScreen

    private lateinit var transitScreen: com.shuaib.classmate.transit.ClassMateTransitScreen



    internal var profile: JSONObject? = null



    private var userId: String = ""



    private var askedNotificationPermission = false



    private var homeShown = false



    private var revealAfterAuth = false



    private var welcomeStep = 0



    private var welcomeDialog: AlertDialog? = null
    private var studentBanDialog: AlertDialog? = null



    private var welcomePreparing = false



    private val welcomeProgress by lazy { getSharedPreferences("classmate_welcome_${BuildConfig.CLASSMATE_ENV}", MODE_PRIVATE) }







    private fun profileComplete(account: JSONObject): Boolean =



        !account.isNull("profile_completed_at") && account.optString("profile_completed_at").isNotBlank()







    private fun notificationChannelDisabled(): Boolean =
        com.shuaib.classmate.utils.ClassMateNotificationChannels.isGeneralChannelDisabled(this)







    private fun notificationsEnabled(): Boolean =



        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&



        androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled() &&



        !notificationChannelDisabled() && AppPreferences(this).isNotificationsEnabled()







    private fun openNotificationSettings() {



        val intent = if (Build.VERSION.SDK_INT >= 26 && notificationChannelDisabled()) {



            Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)



                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, com.shuaib.classmate.utils.ClassMateNotificationChannels.CHANNEL_GENERAL)



        } else Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)



        startActivity(intent.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))



    }







    private fun launchNotificationPermissionRequest() {
        if (Build.VERSION.SDK_INT >= 33) {
            AppPreferences(this).setHasRequestedNotificationPermission(true)
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun startWelcomeFlow(firstStep: Int = 1) {



        if(userId.isBlank()) return



        welcomeProgress.edit().putInt(userId,firstStep).apply()



        welcomeStep=firstStep; revealAfterAuth=firstStep>0



    }







    private fun restoreWelcomeProgress(id: String) {



        val persisted=if(welcomeProgress.contains(id)) welcomeProgress.getInt(id,0) else null



        welcomeStep=ClassMateWelcomeProgress.restore(persisted,welcomeStep)



        revealAfterAuth=welcomeStep>0



    }







    private fun moveWelcomeStep(expected: Int,next: Int): Boolean {



        val current=welcomeProgress.getInt(userId,welcomeStep)



        if(!ClassMateWelcomeProgress.canMove(current,expected)) return false



        // A successful save must advance even if theme changes destroyed this activity.



        // showStep checks the lifecycle before displaying the next dialog.



        welcomeProgress.edit().putInt(userId,next).apply()



        welcomeStep=next; revealAfterAuth=next>0



        return true



    }



    private var tabAnimating = false



    private var authBusy = false



    private var teacherSignIn = false



    private var manageSection = "courses"



    private var profileValidated = false



    private var pendingCallNumber: String? = null



    private val callPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->



        pendingCallNumber?.let { launchPhoneCall(it,granted) }



        pendingCallNumber=null



    }







    private fun callFriend(phone: String) {



        val digits = phone.filter { it.isDigit() }

        val targetPhone = when {

            phone.startsWith("+") && digits.length in 8..15 -> "+$digits"

            digits.startsWith("8801") && digits.length == 13 -> "+$digits"

            digits.startsWith("01") && digits.length == 11 -> "+88$digits"

            digits.length in 7..15 -> if (digits.startsWith("88")) "+$digits" else "+88$digits"

            else -> phone.trim()

        }

        if (targetPhone.isBlank()) return



        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED) launchPhoneCall(targetPhone,true)



        else { pendingCallNumber=targetPhone; callPermission.launch(Manifest.permission.CALL_PHONE) }



    }



    private fun launchPhoneCall(phone: String,allowed: Boolean) {



        try { startActivity(Intent(if(allowed) Intent.ACTION_CALL else Intent.ACTION_DIAL,Uri.parse("tel:$phone"))) }



        catch (_: Exception) { Toast.makeText(this,"Could not open your phone app",Toast.LENGTH_SHORT).show() }



    }



    private var welcomeUi: ClassMateWelcomeUi? = null



    private var signInCardViews: ClassMateWelcomeUi.SignInCardViews? = null



    private var manageOpen = false



    private var selectedTab = R.id.nav_timetable



    private var selectedBatchId = ""



    private var selectedBatchLabel = ""



    private var selectedDay = LocalDate.now().dayOfWeek.value % 7







    private val periodEditorLauncher = registerForActivityResult(



        ActivityResultContracts.StartActivityForResult()



    ) { result ->



        if (result.resultCode == RESULT_OK) {



            if(homeShown) academicScreens.invalidateLibrary()



            ClassMateAcademicCache.invalidateSchedules(this, userId, selectedBatchId)



            if (homeShown) renderHomeTab(selectedTab)



        }



    }







    private fun openPeriodEditor(slot: JSONObject? = null, selectedDayOverride: Int? = null) {



        val intent = Intent(this, ClassMatePeriodEditorActivity::class.java)



            .putExtra("batch_id", selectedBatchId)



            .putExtra("batch_label", selectedBatchLabel)



            .putExtra("role", profile?.optString("role"))



            .putExtra("profile_id", profile?.optString("id"))



            .putExtra("day", slot?.optInt("day_of_week") ?: selectedDayOverride ?: selectedDay)



        slot?.let {



            intent.putExtra("edit_id", it.optString("id"))



                .putExtra("start", it.optString("start_time"))



                .putExtra("end", it.optString("end_time"))



        }



        periodEditorLauncher.launch(intent)



    }







    private val configurationLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->



        if(result.resultCode==RESULT_OK && homeShown) {



            academicScreens.invalidateLibrary()



            ClassMateAcademicCache.invalidateSchedules(this,userId,selectedBatchId)



            renderHomeTab(if(manageOpen) R.id.nav_manage else selectedTab)



        }



    }



    private fun openConfiguration(mode: String="courses", editTarget: String="") {



        configurationLauncher.launch(ClassMateCourses.intent(this,selectedBatchId,selectedBatchLabel,



            profile?.optString("role").orEmpty(),userId,mode).putExtra("edit_target",editTarget))



    }



    private fun openManage() {

        val p = profile ?: return

        val isServerOwner = p.optBoolean("is_server_owner")

        val isTeacher = p.optString("role") == "teacher"

        val isCr = p.optBoolean("is_cr")

        val isAdmin = p.optString("role") == "admin" || isServerOwner

        if (!isServerOwner && !isTeacher && !isCr && !isAdmin) return

        val intent = Intent(this, ClassMateBatchAdminActivity::class.java).apply {

            putExtra("batch_id", selectedBatchId)

            putExtra("batch_label", selectedBatchLabel)

            putExtra("role", p.optString("role"))

            putExtra("profile_id", userId)

            putExtra("is_server_owner", isServerOwner)

            putExtra("is_cr", isCr)

        }

        startActivity(intent)

    }







    private val notificationPermission = registerForActivityResult(



        ActivityResultContracts.RequestPermission()



    ) { granted ->



        AppPreferences(this).setHasRequestedNotificationPermission(true)
        AppPreferences(this).setNotificationsEnabled(granted)

        if (granted) {



            registerFcmToken()



            if(homeShown) {
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.init(this)
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.applyToWindow(this)
            com.shuaib.classmate.update.ClassMateWhatsNewDialog.showIfUpdated(this)
            com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this)
        }



            if (notificationChannelDisabled()) openNotificationSettings()



        }



        if (!granted) status.text = "Notifications are off. Allow them in Android settings to receive class updates."



        if(homeShown && selectedTab==R.id.nav_profile) renderHomeTab(selectedTab)

        if (homeShown && !isFinishing) {
            window.decorView.postDelayed({
                if (homeShown && !isFinishing) {
                    com.shuaib.classmate.ui.ClassMateStartupPrompts.maybeRun(
                        this,
                        onRequestNotificationPermission = ::launchNotificationPermissionRequest,
                        onOpenNotificationSettings = { openNotificationSettings() },
                        onCheckoutComplete = { showComposeWelcomeIfNeeded() }
                    )
                }
            }, 450)
        }



    }







    private val courseFilesLauncher = registerForActivityResult(



        ActivityResultContracts.StartActivityForResult()) {



        if (homeShown && selectedTab == R.id.nav_pdf) {



            academicScreens.invalidateLibrary()



            ClassMateAcademicCache.invalidateSchedules(this, userId, selectedBatchId)



            renderHomeTab(selectedTab)



        }



    }







    private val inlineNoticePhotoPicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()
    ) { uris: List<android.net.Uri> ->
        if (uris.isNotEmpty() && ::academicScreens.isInitialized) {
            academicScreens.addInlineNoticeAttachments(uris, isImage = true)
        }
    }

    private val inlineNoticeFilePicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()
    ) { uris: List<android.net.Uri> ->
        if (uris.isNotEmpty() && ::academicScreens.isInitialized) {
            academicScreens.addInlineNoticeAttachments(uris, isImage = false)
        }
    }

    fun pickInlineNoticePhotos() {
        inlineNoticePhotoPicker.launch("image/*")
    }

    fun pickInlineNoticeFile() {
        inlineNoticeFilePicker.launch("*/*")
    }

    private val avatarImagePicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        if (uri != null) {
            uploadProfilePhoto(uri)
        }
    }

    private val googleLauncher = registerForActivityResult(



        ActivityResultContracts.StartActivityForResult()



    ) { result ->



        signInCardViews?.setLoading(false)



        try {



            val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)



                .getResult(ApiException::class.java)



            val idToken = account.idToken ?: error("Google returned no ID token")



            if (!teacherSignIn && !account.email.orEmpty().endsWith("@mbstu.ac.bd", true))



                error("Student sign-in requires your @mbstu.ac.bd university email. Approved teachers should use Teacher sign-in.")



            signInCardViews?.setLoading(true)



            runAction("Signing in") {



                val auth = ClassMateAuthApi.signInWithGoogleIdToken(idToken)



                userId = auth.getJSONObject("user").getString("id")



                // Check before initialization creates a profile. Device-local history



                // cannot distinguish existing users signing in on a new phone.



                val existing = ClassMateAuthApi.rows("profiles", "select=id,profile_completed_at&id=eq.$userId&limit=1").optJSONObject(0)



                startWelcomeFlow(ClassMateWelcomeProgress.afterSignIn(existing==null,



                    existing?.let { profileComplete(it) } ?: false, notificationsEnabled()))



                loadProfile()



            }



        } catch (error: Exception) {



            signInCardViews?.setLoading(false)



            authBusy = false



            status.text = if (error is ApiException && error.statusCode == 12501)



                "Sign-in cancelled. Continue whenever you’re ready."



            else "Could not sign in. Use your university account or an admin-approved teacher Gmail. ${error.message.orEmpty()}"



        }



    }







    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()



        ClassMateAuthApi.attach(applicationContext)

        com.shuaib.classmate.ui.design.ClassMateColorThemeManager.init(this)
        theme.applyStyle(
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.overlayResFor(
                com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme
            ),
            true
        )

        if (!ClassMateAuthApi.hasSavedSession()) delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM



        super.onCreate(savedInstanceState)

        // Request the device's highest native refresh rate (e.g., 120Hz) at full physical resolution
        runCatching {
            val curDisplay = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            }
            val currentMode = curDisplay?.mode
            val bestMode = curDisplay?.supportedModes
                ?.filter { currentMode == null || (it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight) }
                ?.maxByOrNull { it.refreshRate }
            if (bestMode != null && (currentMode == null || bestMode.refreshRate > currentMode.refreshRate + 0.5f || window.attributes.preferredDisplayModeId != bestMode.modeId)) {
                val attrs = window.attributes
                attrs.preferredDisplayModeId = bestMode.modeId
                window.attributes = attrs
            }
        }



        welcomeStep = savedInstanceState?.getInt("welcome_step") ?: 0



        teacherSignIn = savedInstanceState?.getBoolean("teacher_sign_in") ?: false



        pendingCallNumber=savedInstanceState?.getString("pending_call_number")



        selectedBatchId = savedInstanceState?.getString("selected_batch_id").orEmpty()



        selectedBatchLabel = savedInstanceState?.getString("selected_batch_label").orEmpty()



        val savedOrder = loadSavedBottomNavTabs()
        composeTabOrderState.clear()
        composeTabOrderState.addAll(savedOrder)
        selectedTab = savedInstanceState?.getInt("selected_tab") ?: savedOrder.first().id
        composeSelectedTab = com.shuaib.classmate.ui.ClassMateTab.fromId(selectedTab) ?: savedOrder.first()



        revealAfterAuth = savedInstanceState?.getBoolean("identity_reveal") ?: false



        ClassMateAuthApi.attach(applicationContext)



        val openTab = intent.getStringExtra("OPEN_TAB")
        val targetAssessmentId = intent.getStringExtra("EXTRA_ASSESSMENT_ID")
        val initialNoticeId = intent.getStringExtra("TARGET_NOTICE_ID")
            ?: intent.getStringExtra("noticeId")
            ?: intent.getStringExtra("notice_id")
            ?: if (openTab == "notices") intent.getStringExtra("record_id") else null
        if (openTab == "upcoming" || !targetAssessmentId.isNullOrBlank()) {
            selectedTab = R.id.nav_upcoming
        } else if (openTab == "notices" || !initialNoticeId.isNullOrBlank()) {
            selectedTab = R.id.nav_notices
        } else if (openTab == "bus_schedule") {
            com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = true
            selectedTab = R.id.nav_timetable
        } else if (openTab in setOf("library", "courses")) selectedTab = R.id.nav_pdf



        val cachedHome = if (ClassMateAuthApi.hasSavedSession()) ClassMateAcademicCache.home(this) else null



        if (cachedHome != null) {



            profile = cachedHome.optJSONObject("profile")



            userId = profile?.optString("id").orEmpty()



            selectedBatchId = cachedHome.optString("batch"); selectedBatchLabel = cachedHome.optString("label")



            if (profile?.optString("verification_status") == "active" && userId.isNotBlank() && selectedBatchId.isNotBlank()) {



                profile?.let { ClassMateAuthApi.saveNotificationIdentity(it) }



                // Render the last synced home first; revalidate the session in the background.



                status = TextView(this); profileView = TextView(this); resultView = TextView(this); actions = LinearLayout(this)



                showHome(); renderHomeTab(selectedTab)
                maybeTriggerSpotlightTour()

                if (!targetAssessmentId.isNullOrBlank()) {
                    window.decorView.postDelayed({
                        if (::academicScreens.isInitialized) {
                            academicScreens.openDirectAssessment(targetAssessmentId)
                            academicScreens.openAssessmentBottomSheetInPlace(targetAssessmentId)
                        }
                    }, 450)
                }

                if (!initialNoticeId.isNullOrBlank()) {
                    window.decorView.postDelayed({
                        if (::academicScreens.isInitialized) {
                            academicScreens.openDirectNotice(initialNoticeId)
                        }
                    }, 450)
                }

                if (intent.getBooleanExtra("OPEN_RFID_ATTENDANCE", false)) {



                    window.decorView.post { academicScreens.triggerRfidAttendanceDialog() }



                }



                if (ClassMateAcademicCache.online(this)) {



                    reconnecting = true



                    lifecycleScope.launch {



                        try { loadProfile() }



                        catch (_: Exception) { if (!ClassMateAuthApi.hasSavedSession()) signOut() }



                        finally { reconnecting = false }



                    }



                }



                return



            }



        }



        showSignInScreen()



        if (!ClassMateAuthApi.configured) {



            status.text = "Supabase URL or public client key is missing from this build."



        } else {



            lifecycleScope.launch {



                authBusy = true



                status.text = "Restoring session…"



                if (ClassMateAuthApi.restoreSession()) {



                    runCatching { loadProfile() }



                        .onFailure {



                            authBusy = false



                            status.text = "Session restore failed: ${it.message}"



                            welcomeUi?.action("Retry profile setup", parent = actions) {



                                runAction("Loading profile") { loadProfile() }



                            }



                            welcomeUi?.action("Use another edumail", false, actions) { signOut() }



                        }



                } else {



                    authBusy = false



                    status.text = ""



                }



            }



        }



    }







    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null



    private var reconnecting = false



    override fun onStart() {



        super.onStart()



        val manager = getSystemService(android.net.ConnectivityManager::class.java)



        val callback = object : android.net.ConnectivityManager.NetworkCallback() {



            override fun onAvailable(network: android.net.Network) {



                runOnUiThread {



                    if(homeShown && profileValidated && ClassMateAuthApi.accessToken!=null) registerFcmToken()



                    if (homeShown && !reconnecting && ClassMateAuthApi.accessToken == null) {



                        reconnecting = true



                        lifecycleScope.launch { try { loadProfile() } catch (_: Exception) { if (!ClassMateAuthApi.hasSavedSession()) signOut() } finally { reconnecting = false } }



                    }



                }



            }



        }



        networkCallback = callback

        runCatching { manager.registerDefaultNetworkCallback(callback) }



    }



    override fun onStop() {



        networkCallback?.let { cb ->
            runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(cb) }
        }



        networkCallback = null



        super.onStop()
        if (!isChangingConfigurations && !com.shuaib.classmate.ui.ClassMateStartupPrompts.isAwaitingSystemResult()) {
            com.shuaib.classmate.ui.ClassMateStartupPrompts.resetSessionPrompts()
        }

    }







    override fun onSaveInstanceState(outState: Bundle) {



        outState.putBoolean("teacher_sign_in", teacherSignIn)



        outState.putInt("welcome_step", welcomeStep)



        outState.putString("pending_call_number",pendingCallNumber)



        outState.putString("selected_batch_id", selectedBatchId)



        outState.putString("selected_batch_label", selectedBatchLabel)



        outState.putInt("selected_tab", selectedTab)



        outState.putBoolean("identity_reveal", revealAfterAuth)



        super.onSaveInstanceState(outState)



    }







    private fun showSignInScreen() {



        homeShown = false



        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM



        val ui = ClassMateWelcomeUi(this)



        welcomeUi = ui; content = ui.content







        var isFacultySelected = false







        val openUrl = { url: String ->
            val parsedUri = Uri.parse(url)
            try {
                androidx.browser.customtabs.CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(this, parsedUri)
            } catch (_: Exception) {
                try {
                    val viewIntent = Intent(Intent.ACTION_VIEW, parsedUri)
                        .addCategory(Intent.CATEGORY_BROWSABLE)
                    val externalPkg = packageManager.queryIntentActivities(viewIntent, 0)
                        .firstOrNull { it.activityInfo?.packageName != packageName }
                        ?.activityInfo?.packageName
                    if (externalPkg != null) {
                        viewIntent.`package` = externalPkg
                        startActivity(viewIntent)
                    } else {
                        Toast.makeText(this, url, Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(this, url, Toast.LENGTH_SHORT).show()
                }
            }
        }







        val cardViews = ui.renderSignInWebCard(



            onRoleSelected = { isFaculty ->



                isFacultySelected = isFaculty



                teacherSignIn = isFaculty



                signInCardViews?.requirementText?.text = if (isFaculty) "Requires verified mail account" else "Requires @mbstu.ac.bd account"



            },



            onGoogleSignIn = {



                signIn(isFacultySelected)



            },



            onAboutClick = { openUrl("https://classmatebd.vercel.app/about") },



            onPrivacyClick = { openUrl("https://classmatebd.vercel.app/privacy") },



            onTermsClick = { openUrl("https://classmatebd.vercel.app/terms") }



        )



        signInCardViews = cardViews







        status = cardViews.statusText



        actions = cardViews.actionsContainer



        profileView = TextView(this).apply { visibility = View.GONE }



        resultView = TextView(this).apply { visibility = View.GONE }



        ui.animateEntrance()



    }







    private fun googleClient(teacher: Boolean = false) = GoogleSignIn.getClient(this,



        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)



            .requestIdToken(getString(R.string.default_web_client_id)).requestEmail()



            .apply { if (!teacher) setHostedDomain("mbstu.ac.bd") }.build())







    private fun signIn(teacher: Boolean = false) {



        if (!ClassMateAuthApi.configured || authBusy) return



        authBusy = true



        teacherSignIn = teacher



        signInCardViews?.setLoading(true)



        status.text = if(teacher) "Choose your approved teacher Google account…" else "Choose your @mbstu.ac.bd Google account…"



        val client = googleClient(teacher)



        client.signOut().addOnCompleteListener { googleLauncher.launch(client.signInIntent) }



    }







    private fun signOut() {
        profileValidated=false



        welcomeDialog?.dismiss(); welcomeDialog=null; welcomeStep=0; revealAfterAuth=false



        if (ClassMateAuthApi.accessToken == null || !ClassMateAcademicCache.online(this)) {



            ClassMateAuthApi.signOut(); homeShown = false; profile = null; userId = ""; selectedBatchId = ""; selectedBatchLabel = ""; authBusy = false



            googleClient().signOut(); showSignInScreen(); return



        }



        status.text = "Signing out…"



        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->



            lifecycleScope.launch {



                val result = runCatching {



                    if (task.isSuccessful && !task.result.isNullOrBlank())



                        ClassMateAuthApi.unregisterDeviceToken(task.result)



                }



                ClassMateAuthApi.signOut()



                homeShown = false



                profile = null



                userId = ""



                selectedBatchId = ""



                selectedBatchLabel = ""



                revealAfterAuth = false



                authBusy = false



                profileView.text = ""



                resultView.text = ""



                actions.removeAllViews()



                googleClient().signOut().addOnCompleteListener {



                    showSignInScreen()



                    status.text = if (result.isSuccess) "Signed out."



                        else "Signed out. Device notification removal failed: ${result.exceptionOrNull()?.message}"



                }



            }



        }



    }







    private suspend fun loadProfile() {



        var loaded = ClassMateAuthApi.initializeProfile()



        if(teacherSignIn && loaded.optString("role")!="teacher") {



            ClassMateAuthApi.signOut(); authBusy=false



            error("This account is not approved as a teacher. Ask your administrator to approve this email and assign a course.")



        }



        teacherSignIn=false



        if (loaded.optString("role") == "student" && loaded.isNull("department_id")) {



            val prefix = Regex("^([a-z]+)[0-9]{2}[0-9]{3,4}@mbstu\\.ac\\.bd$")



                .matchEntire(loaded.optString("email").lowercase())?.groupValues?.get(1)



            if (prefix != null) {



                val departments = ClassMateAuthApi.rows("departments",



                    "select=id,email_prefix&is_active=eq.true")



                val matches = (0 until departments.length()).map { departments.getJSONObject(it) }



                    .filter { it.optString("email_prefix") == prefix }



                if (matches.size == 1) {



                    loaded = ClassMateAuthApi.rpc("complete_student_onboarding",



                        JSONObject().put("selected_department", matches.single().getString("id")))



                    userId=loaded.getString("id")



                }



            }



        }



        val isServerOwner = runCatching {



            ClassMateAuthApi.rpcText("is_owner", JSONObject()).trim() == "true"



        }.getOrDefault(false)



        loaded.put("is_server_owner", isServerOwner)

        if (showStudentBanGate()) return



        authBusy = false



        profile = loaded



        profileValidated = true



        ClassMateAuthApi.saveNotificationIdentity(loaded)



        userId = loaded.getString("id")



        restoreWelcomeProgress(userId)



        val isTeacher = loaded.optString("role") == "teacher"



        if (isTeacher) startWelcomeFlow(0)



        val resumedStep=ClassMateWelcomeProgress.resume(welcomeStep,profileComplete(loaded),notificationsEnabled())



        if(resumedStep!=welcomeStep) startWelcomeFlow(resumedStep)



        if (loaded.optString("verification_status") == "active") {



            if (isServerOwner || isTeacher) {



                if (selectedBatchId.isBlank()) {



                    showBatchPicker()



                    return



                } else {



                    if (selectedBatchLabel.isBlank()) resolveBatchLabel(selectedBatchId)



                    if (!homeShown) showHome()



                    renderHomeTab(selectedTab)
                    maybeTriggerSpotlightTour()

                }



            } else {



                selectedBatchId = loaded.optString("batch_id").takeUnless { it == "null" }.orEmpty()



                if (selectedBatchId.isBlank()) error("Active student has no assigned batch")



                if (selectedBatchLabel.isBlank()) resolveBatchLabel(selectedBatchId)



                if (!homeShown) showHome()



                renderHomeTab(selectedTab)
                maybeTriggerSpotlightTour()

            }



            if (AppPreferences(this).isNotificationsEnabled())



                runCatching { com.shuaib.classmate.services.ClassMateNoticeReminderScheduler.restore(this, userId) }



            ClassMateAuthApi.saveNotificationIdentity(loaded)



            if (revealAfterAuth || welcomeStep > 0) {



                if (welcomeStep == 0) welcomeStep = 1



                showIdentityReveal(loaded)



            } else {
                registerFcmToken()
                window.decorView.postDelayed({
                    if (homeShown && !isFinishing) requestNotificationPermissionIfNeeded()
                }, 800)
            }







        } else {



            ClassMateAcademicCache.clear(this)



            showProfilePending(loaded)



            renderActions(loaded)



        }



    }

    private suspend fun showStudentBanGate(): Boolean {
        val ban = runCatching { ClassMateAuthApi.rpc("active_student_ban", JSONObject()) }.getOrNull()
        if (ban == null || ban.isNull("ends_at")) return false
        if (studentBanDialog?.isShowing != true) {
            val density = resources.displayMetrics.density
            fun dp(value: Int) = (value * density).toInt()
            fun textView(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(typeface, Typeface.BOLD)
                setLineSpacing(dp(3).toFloat(), 1f)
            }
            fun infoSection(title: String, body: String, warning: Boolean = false) = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(17), dp(15), dp(17), dp(15))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(getColor(if (warning) R.color.cm_notice_deadline_bg else R.color.cm_bg_secondary))
                    cornerRadius = dp(17).toFloat()
                    if (warning) setStroke(dp(1), getColor(R.color.cm_notice_deadline_text))
                }
                addView(textView(title.uppercase(), 10f, getColor(if (warning) R.color.cm_notice_deadline_text else R.color.cm_text_muted), true))
                addView(textView(body, if (warning) 15f else 14f, getColor(R.color.cm_text_primary), warning).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) }
                })
            }
            val accessReturn = runCatching {
                java.time.Instant.parse(ban.optString("ends_at")).atZone(java.time.ZoneId.of("Asia/Dhaka"))
                    .format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMM yyyy · h:mm a")) + " · Bangladesh time"
            }.getOrElse { ban.optString("ends_at").replace("T", " ").take(16) }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(24), dp(24), dp(22))
                addView(TextView(this@ClassMateAuthActivity).apply {
                    text = "!"; gravity = Gravity.CENTER; textSize = 25f
                    setTypeface(typeface, Typeface.BOLD); setTextColor(getColor(R.color.cm_error))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(getColor(R.color.cm_notice_deadline_bg))
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(58), dp(58)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(15) }
                })
                addView(textView("CLASSMATE ACCESS PAUSED", 10f, getColor(R.color.cm_error), true).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f })
                addView(textView("You’re temporarily banned", 24f, getColor(R.color.cm_text_primary), true).apply {
                    gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
                })
                addView(textView("Your account access is restricted until the ban expires or is lifted by your batch CR or an administrator.", 14f, getColor(R.color.cm_text_muted)).apply {
                    gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(19) }
                })
                addView(infoSection("Reason for this ban", ban.optString("reason").takeIf { it.isNotBlank() } ?: "No reason was provided. Ask your batch CR or an administrator for details.", true))
                addView(infoSection("Access expected to return", accessReturn).apply {
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
                })
                addView(textView("Need a review? Contact your batch CR or a ClassMate administrator. This screen will close automatically as soon as your access is restored.", 12f, getColor(R.color.cm_text_muted)).apply {
                    gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(17) }
                })
            }
            val dialogContent = ScrollView(this).apply {
                isFillViewport = true
                addView(MaterialCardView(this@ClassMateAuthActivity).apply {
                    radius = dp(26).toFloat(); strokeWidth = dp(1)
                    strokeColor = getColor(R.color.cm_border)
                    setCardBackgroundColor(getColor(R.color.cm_surface)); cardElevation = dp(18).toFloat()
                    addView(content)
                })
            }
            val dialogHeight = (resources.displayMetrics.heightPixels * 0.84f).toInt()
            studentBanDialog = AlertDialog.Builder(this)
                .setView(dialogContent).setCancelable(false).create().also { dialog ->
                    dialog.setCanceledOnTouchOutside(false)
                    dialog.show()
                    dialog.window?.apply {
                        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                        setLayout((resources.displayMetrics.widthPixels - dp(40)).coerceAtMost(dp(440)), dialogHeight)
                    }
                }
            lifecycleScope.launch {
                while (!isFinishing && studentBanDialog?.isShowing == true) {
                    kotlinx.coroutines.delay(5000)
                    val latest = runCatching { ClassMateAuthApi.rpc("active_student_ban", JSONObject()) }.getOrNull()
                    if (latest == null || latest.isNull("ends_at")) {
                        studentBanDialog?.dismiss()
                        studentBanDialog = null
                        if (!isFinishing) runCatching { loadProfile() }
                        break
                    }
                }
            }
        }
        return true
    }

    fun pickProfilePhoto() {
        avatarImagePicker.launch("image/*")
    }

    fun uploadProfilePhoto(uri: android.net.Uri) {
        val uid = userId.ifBlank { profile?.optString("id").orEmpty() }
        if (uid.isBlank()) {
            android.widget.Toast.makeText(this, "Profile not ready for upload", android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        val progressDialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Uploading photo")
            .setMessage("Optimizing and saving to your profile...")
            .setCancelable(false)
            .create()
        progressDialog.show()

        lifecycleScope.launch {
            val result = com.shuaib.classmate.utils.ClassMateProfileAvatarManager.uploadAvatar(this@ClassMateAuthActivity, uri, uid)
            progressDialog.dismiss()
            result.onSuccess { (url, updated) ->
                android.widget.Toast.makeText(this@ClassMateAuthActivity, "Profile photo updated!", android.widget.Toast.LENGTH_SHORT).show()
                if (updated.optString("id") == uid) {
                    profile = updated
                    ClassMateAcademicCache.saveHome(this@ClassMateAuthActivity, updated, selectedBatchId, selectedBatchLabel)
                }
                if (homeShown && selectedTab == R.id.nav_profile) {
                    renderHomeTab(selectedTab)
                }
            }.onFailure { err ->
                android.widget.Toast.makeText(this@ClassMateAuthActivity, "Upload failed: ${err.message}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    fun removeProfilePhoto() {
        val progressDialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Removing photo")
            .setMessage("Clearing profile picture...")
            .setCancelable(false)
            .create()
        progressDialog.show()

        lifecycleScope.launch {
            val result = com.shuaib.classmate.utils.ClassMateProfileAvatarManager.removeAvatar()
            progressDialog.dismiss()
            result.onSuccess { updated ->
                android.widget.Toast.makeText(this@ClassMateAuthActivity, "Profile photo removed", android.widget.Toast.LENGTH_SHORT).show()
                val uid = userId.ifBlank { profile?.optString("id").orEmpty() }
                if (updated.optString("id") == uid) {
                    profile = updated
                    ClassMateAcademicCache.saveHome(this@ClassMateAuthActivity, updated, selectedBatchId, selectedBatchLabel)
                }
                if (homeShown && selectedTab == R.id.nav_profile) {
                    renderHomeTab(selectedTab)
                }
            }.onFailure { err ->
                android.widget.Toast.makeText(this@ClassMateAuthActivity, "Failed to remove photo: ${err.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun maybeTriggerSpotlightTour() {
        if (studentBanDialog?.isShowing == true) return
        val currentPhoto = profile?.optString("avatar_url").takeUnless { it.isNullOrBlank() || it == "null" }
            ?: com.google.android.gms.auth.api.signin.GoogleSignIn.getLastSignedInAccount(this)?.photoUrl?.toString()?.takeUnless { it.isBlank() }
        if (currentPhoto.isNullOrBlank() && com.shuaib.classmate.utils.ClassMateProfileAvatarManager.shouldPrompt(this)) {
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed && homeShown && studentBanDialog?.isShowing != true) {
                    com.shuaib.classmate.utils.ClassMateProfileAvatarManager.promptAddProfilePhoto(this) {
                        pickProfilePhoto()
                    }
                }
            }, 1200)
        }
    }

    private fun maybeShowFeatureGuide() {}

    private fun showProfilePending(loaded: JSONObject) {



        homeShown = false



        val ui = ClassMateWelcomeUi(this)



        welcomeUi = ui



        content = ui.content



        ui.orbit()



        val needsDepartment = loaded.isNull("department_id")



        val rejected = loaded.optString("verification_status") == "rejected"



        ui.title(when {



            rejected -> "Your profile\nneeds a review."



            needsDepartment -> "Let’s find\nyour batch."



            else -> "Your account.\nOne step closer."



        })



        ui.text(loaded.optString("email"))



        status = ui.text(when {



            rejected -> "Your profile needs a review: ${loaded.optString("rejection_reason")}. Contact your administrator for help."



            needsDepartment -> "Your edumail is verified. Choose your department to finish setting up your academic profile."



            else -> "Your details have been submitted. An administrator will verify your profile before you enter your batch."



        })



        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE



        profileView = ui.text("").apply { visibility = View.GONE }



        resultView = ui.text("").apply { visibility = View.GONE }



        actions = ui.panel()



        ui.action("Use another edumail", false) { signOut() }



        ui.animateEntrance()



    }







    private suspend fun showIdentityReveal(loaded: JSONObject) {



        if (welcomePreparing || welcomeDialog?.isShowing == true || !homeShown || welcomeStep == 0) return



        welcomePreparing=true



        val batch: JSONObject?



        val department: JSONObject?



        try {



            batch=selectedBatchId.takeIf { it.isNotBlank() }?.let { id -> runCatching {



                ClassMateAuthApi.rows("batches", "select=batch_number,academic_session,department_id&id=eq.$id&limit=1").optJSONObject(0)



            }.getOrNull() }



            val departmentId=batch?.optString("department_id") ?: loaded.optString("department_id")



            department=departmentId.takeUnless { it.isBlank() || it=="null" }?.let { id -> runCatching {



                ClassMateAuthApi.rows("departments", "select=name,code&id=eq.$id&limit=1").optJSONObject(0)



            }.getOrNull() }



        } finally { welcomePreparing=false }



        fun showStep() {



            restoreWelcomeProgress(userId)



            val resumedStep=ClassMateWelcomeProgress.resume(welcomeStep,profileComplete(profile ?: loaded),notificationsEnabled())



            if(resumedStep!=welcomeStep) startWelcomeFlow(resumedStep)



            if (isDestroyed || isFinishing || !homeShown || welcomeStep==0 || welcomeDialog?.isShowing==true) return



            val shownStep=welcomeStep

            val permission=Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED

            if(shownStep==3) {
                notificationOfferShown=true
                if (Build.VERSION.SDK_INT >= 33 && !permission) {
                    val prefs = AppPreferences(this)
                    val previouslyAsked = prefs.hasRequestedNotificationPermission()
                    if (!previouslyAsked || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                        prefs.setHasRequestedNotificationPermission(true)
                        moveWelcomeStep(shownStep, 0)
                        welcomeDialog?.dismiss()
                        welcomeDialog = null
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        return
                    }
                }
            }



            welcomeDialog=ClassMateWelcomeDialogs.show(this,shownStep,profile ?: loaded,batch,department,



                notificationsEnabled(),



                continueFlow={



                    if(moveWelcomeStep(shownStep,shownStep+1)) {



                        welcomeDialog=null



                        window.decorView.post { showStep() }



                    }



                },



                enable={



                    if(moveWelcomeStep(shownStep,0)) {



                        welcomeDialog=null



                        AppPreferences(this).setNotificationsEnabled(true)



                        if(Build.VERSION.SDK_INT>=33 && !permission) {



                            val previouslyAsked=welcomeProgress.getBoolean("notification_permission_requested",false)



                            if(previouslyAsked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openNotificationSettings()



                            else {



                                welcomeProgress.edit().putBoolean("notification_permission_requested",true).apply()



                                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)



                            }



                        } else { registerFcmToken(); if(!notificationsEnabled()) openNotificationSettings() }



                    }



                },



                skip={ if(moveWelcomeStep(shownStep,0)) { welcomeDialog=null; AppPreferences(this).setNotificationsEnabled(false); window.decorView.postDelayed({ if(homeShown && !isFinishing) com.shuaib.classmate.ui.ClassMateStartupPrompts.maybeShowBusWidgetPrompt(this) }, 450) } },



                onProfileUpdated={ updated -> updatePersonalProfile(updated) }



            )



        }



        // Welcome / Semester dialog is deferred until after permissions & widget checkout complete
    }

    private fun showComposeWelcomeIfNeeded() {
        if (isFinishing || isDestroyed || !homeShown) return
        val activeProfile = profile ?: return
        val force = welcomeStep > 0
        if (force) {
            moveWelcomeStep(welcomeStep, 0)
        }
        com.shuaib.classmate.ui.ClassMateWelcomeComposeDialog.maybeShow(
            activity = this,
            profile = activeProfile,
            batchId = selectedBatchId,
            batchLabel = selectedBatchLabel,
            departmentName = "",
            forceShow = force,
            onSemesterConfigured = { _, _ ->
                if (homeShown && !isFinishing) {
                    renderHomeTab(selectedTab)
                }
            }
        )
    }







    override fun onDestroy() {



        welcomeDialog?.dismiss()



        welcomeDialog=null



        super.onDestroy()



    }







    suspend fun resolveBatchLabel(id: String) {



        if (id.isBlank()) return



        runCatching {



            val batch = ClassMateAuthApi.rows("batches", "select=batch_number,academic_session,department_id,departments(code)&id=eq.$id&limit=1").optJSONObject(0)



            if (batch != null) {



                val deptCode = batch.optJSONObject("departments")?.optString("code")?.uppercase() ?: "MBSTU"



                val bNum = batch.optInt("batch_number")



                val sess = ClassMateAcademicSession.format(batch.optInt("academic_session"))



                selectedBatchLabel = "$deptCode Batch $bNum · Session $sess"



                profile?.let { ClassMateAcademicCache.saveHome(this, it, selectedBatchId, selectedBatchLabel) }



            }



        }



    }







    fun updatePersonalProfileFromScreen(updated: JSONObject) {



        if(updated.optString("id")!=userId) return



        profile=updated



        ClassMateAuthApi.saveNotificationIdentity(updated)



        ClassMateAcademicCache.saveHome(this,updated,selectedBatchId,selectedBatchLabel)



    }







    fun updateSelectedBatchLabel(label: String) {



        if (label.isNotBlank()) {



            selectedBatchLabel = label



            profile?.let { ClassMateAcademicCache.saveHome(this, it, selectedBatchId, selectedBatchLabel) }



        }



    }







    fun refreshProfileFromScreen(onComplete: (Boolean) -> Unit) {



        lifecycleScope.launch {



            try {



                val loaded = ClassMateAuthApi.initializeProfile()



                if (loaded.optString("id") == userId) {



                    profile = loaded



                    ClassMateAuthApi.saveNotificationIdentity(loaded)



                    val targetBatchId = selectedBatchId.ifBlank { loaded.optString("batch_id") }



                    if (targetBatchId.isNotBlank()) {



                        selectedBatchId = targetBatchId



                        resolveBatchLabel(targetBatchId)



                    }



                    ClassMateAcademicCache.saveHome(this@ClassMateAuthActivity, loaded, selectedBatchId, selectedBatchLabel)



                }



                onComplete(true)



            } catch (e: Exception) {



                onComplete(false)



            }



        }



    }







    private fun updatePersonalProfile(updated: JSONObject) {



        if(updated.optString("id")!=userId) return



        profile=updated



        ClassMateAuthApi.saveNotificationIdentity(updated)



        ClassMateAcademicCache.saveHome(this,updated,selectedBatchId,selectedBatchLabel)



    }







    private fun editPersonalProfile() {



        val account=profile ?: return



        ClassMateProfileDetailsDialog.show(this,account,false) { updated ->



            updatePersonalProfile(updated)



            if(homeShown && selectedTab==R.id.nav_profile) renderHomeTab(selectedTab)

        if (homeShown && !isFinishing) {
            window.decorView.postDelayed({
                if (homeShown && !isFinishing) {
                    com.shuaib.classmate.ui.ClassMateStartupPrompts.maybeRun(
                        this,
                        onRequestNotificationPermission = ::launchNotificationPermissionRequest,
                        onOpenNotificationSettings = { openNotificationSettings() },
                        onCheckoutComplete = { showComposeWelcomeIfNeeded() }
                    )
                }
            }, 450)
        }



        }



    }







    private fun showHome() {



        delegate.localNightMode = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_UNSPECIFIED



        welcomeUi = null



        setContentView(R.layout.activity_classmate_home)



        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)

        window.statusBarColor = android.graphics.Color.TRANSPARENT

        window.navigationBarColor = android.graphics.Color.TRANSPARENT

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {

            window.isNavigationBarContrastEnforced = false

        }



        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {

            val lightTheme = resources.configuration.uiMode and

                android.content.res.Configuration.UI_MODE_NIGHT_MASK != android.content.res.Configuration.UI_MODE_NIGHT_YES

            isAppearanceLightStatusBars = lightTheme

            isAppearanceLightNavigationBars = lightTheme

        }



        homeShown = true

        com.shuaib.classmate.ui.ClassMateStartupPrompts.resetSessionPrompts()

        window.decorView.postDelayed({
            if(homeShown && !isFinishing) {
                com.shuaib.classmate.ui.ClassMateStartupPrompts.maybeRun(
                    this,
                    onRequestNotificationPermission = ::launchNotificationPermissionRequest,
                    onOpenNotificationSettings = { openNotificationSettings() },
                    onCheckoutComplete = { showComposeWelcomeIfNeeded() }
                )
                if(notificationsEnabled()) com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this)
            }
        }, 800)



        ClassMateAcademicCache.saveHome(this, profile ?: JSONObject(), selectedBatchId, selectedBatchLabel)



        homeHost = findViewById(R.id.classmate_home_content)

        content = homeHost



        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(homeHost) { view, insets ->

            val statusBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())

            view.setPadding(0, 0, 0, 0)
            academicScreens.onStatusBarInset(statusBars.top)

            insets

        }



        academicScreens = ClassMateAcademicScreensSupabase(



            this, lifecycleScope, { selectedBatchId }, { selectedBatchLabel },



            { profile ?: JSONObject() },



            { showNoticeForm() }, { showUploadForm() }, { file -> openFileEditor(file) }, { signOut() },



            { showBatchPicker() }, { slot, day -> openPeriodEditor(slot, day) },



            { bus, kind -> showBusScheduleDialog(bus,kind) },



            { courseId, courseName, canManage ->



                courseFilesLauncher.launch(Intent(this, ClassMateCourseFilesActivity::class.java)



                    .putExtra("course_id", courseId).putExtra("course_name", courseName)



                    .putExtra("batch_id", selectedBatchId).putExtra("profile_id", userId).putExtra("can_manage", canManage)



                    .putExtra("role", profile?.optString("role")).putExtra("is_cr", profile?.optBoolean("is_cr") == true))



            },



            { editPersonalProfile() }, { openManage() }, { openConfiguration() }, { enableNotificationsFromProfile() },



            { aiLauncher.launch(Intent(this,ClassMateAiActivity::class.java).putExtra("batch_id",selectedBatchId).putExtra("profile_id",userId)) },



            {



                unreadActivity?.clearNoticeBadge()



                unreadActivity?.refresh()



            }



        )



        if(unreadActivity==null) unreadActivity=ClassMateUnreadActivity(this,{selectedBatchId},{userId},{selectedTab==R.id.nav_friends && !manageOpen},{profile?.optString("role")!="teacher"})



        unreadActivity?.refresh()



        friendsScreen=ClassMateFriendsScreen(this,lifecycleScope,{ selectedBatchId },{ phone -> callFriend(phone) },{profile?.optString("role")=="teacher"})

        transitScreen = com.shuaib.classmate.transit.ClassMateTransitScreen(this, lifecycleScope)



        val nav = findViewById<GlassBottomNavView>(R.id.classmate_home_nav)



        val baseBottomMargin = resources.getDimensionPixelSize(R.dimen.bottom_nav_bottom_margin)



        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(nav) { view, insets ->



            val bottomInset = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom



            val lp = view.layoutParams as? android.view.ViewGroup.MarginLayoutParams



            if (lp != null) {



                lp.bottomMargin = baseBottomMargin + bottomInset



                view.layoutParams = lp



            }



            insets



        }



        val showBatch = selectedBatchId.isNotBlank() && profile?.optString("verification_status") == "active"
        nav.menu.findItem(R.id.nav_friends)?.isVisible = false
        nav.menu.findItem(R.id.nav_transit)?.isVisible = false
        nav.menu.findItem(R.id.nav_friends)?.title = if (profile?.optString("role") == "teacher") "Students" else "Batch"



        nav.menu.findItem(R.id.nav_manage)?.isVisible = false



        if(nav.menu.findItem(selectedTab)?.isVisible!=true) selectedTab=R.id.nav_timetable



        nav.selectedItemId = selectedTab



        handleDeepLinkIntent(intent)







        val blurBackdrop = findViewById<com.shuaib.classmate.ui.FrostedGlassBackdropView>(R.id.classmate_home_blur_backdrop)
        blurBackdrop?.visibility = View.GONE

        val composeNav = findViewById<androidx.compose.ui.platform.ComposeView>(R.id.classmate_home_compose_nav)



        composeNav?.setContent {



            val role = profile?.optString("role")



            val isTeacher = role == "teacher"



            val showBatch = selectedBatchId.isNotBlank() && profile?.optString("verification_status") == "active"

            val visibleTabs = composeTabOrderState.toList()



            val fromProfile = profile?.optString("avatar_url").takeUnless { it.isNullOrBlank() || it.equals("null", true) }
                ?: profile?.optString("photo_url").takeUnless { it.isNullOrBlank() || it.equals("null", true) }
            val fromGoogle = com.google.android.gms.auth.api.signin.GoogleSignIn.getLastSignedInAccount(this)?.photoUrl?.toString()?.takeUnless { it.isBlank() }
            val fromFirebase = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.photoUrl?.toString()?.takeUnless { it.isBlank() }
            val userAvatarUrl = fromProfile ?: fromGoogle ?: fromFirebase
            val userName = profile?.optString("full_name").orEmpty()

            val onTabSelectedAction: (com.shuaib.classmate.ui.ClassMateTab) -> Unit = { tab ->
                if (tab == composeSelectedTab) {
                    homeHost.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvNotices)?.let { rv ->
                        // Chronological feed: newest notices live at the bottom
                        val count = rv.adapter?.itemCount ?: 0
                        if (count > 0) rv.smoothScrollToPosition(count - 1)
                    }
                    homeHost.findViewById<androidx.core.widget.NestedScrollView>(R.id.nestedScrollView)?.smoothScrollTo(0, 0)
                    homeHost.findViewById<androidx.core.widget.NestedScrollView>(R.id.scrollProfile)?.smoothScrollTo(0, 0)
                } else {
                    composeNavVisible = true
                    composeSelectedTab = tab
                    selectedTab = tab.id
                    if (nav.menu.findItem(tab.id) != null && nav.selectedItemId != tab.id) {
                        nav.selectedItemId = tab.id
                    }
                    if (tab != com.shuaib.classmate.ui.ClassMateTab.UPCOMING) {
                        composeBadgeMap.remove(tab)
                    }
                    renderHomeTab(tab.id)
                }
            }

            if (AppPreferences(this@ClassMateAuthActivity).isTelegramBottomBarEnabled()) {
                com.shuaib.classmate.ui.design.TelegramFloatingBottomBar(
                    selectedTab = composeSelectedTab,
                    onTabSelected = onTabSelectedAction,
                    visibleTabs = visibleTabs,
                    batchTabTitle = if (isTeacher) "Students" else "Batch",
                    badges = composeBadgeMap,
                    isVisible = composeNavVisible,
                    userAvatarUrl = userAvatarUrl,
                    userName = userName,
                    onTabsReordered = { newOrder ->
                        saveBottomNavTabs(newOrder)
                    }
                )
            } else {
                com.shuaib.classmate.ui.ClassMateFloatingNavigationBar(
                    selectedTab = composeSelectedTab,
                    onTabSelected = onTabSelectedAction,
                    visibleTabs = visibleTabs,
                    batchTabTitle = if (isTeacher) "Students" else "Batch",
                    badges = composeBadgeMap,
                    isVisible = composeNavVisible,
                    userAvatarUrl = userAvatarUrl,
                    userName = userName,
                    onTabLongClick = { /* Long-press shortcuts disabled; use drag-to-reorder */ },
                    onQuickActionRequest = { emptyList() }
                )
            }



        androidx.compose.runtime.LaunchedEffect(Unit) {
            val prefs = AppPreferences(this@ClassMateAuthActivity)
            val currentVer = com.shuaib.classmate.BuildConfig.VERSION_CODE.toLong()
            if (prefs.lastSeenWhatsNewVersion() < currentVer) {
                showWhatsNewSheet = true
            }
        }

        if (showWhatsNewSheet) {
            com.shuaib.classmate.ui.WhatsNewBottomSheet(
                versionName = com.shuaib.classmate.BuildConfig.VERSION_NAME,
                onDismiss = {
                    showWhatsNewSheet = false
                    AppPreferences(this@ClassMateAuthActivity)
                        .setLastSeenWhatsNewVersion(com.shuaib.classmate.BuildConfig.VERSION_CODE.toLong())
                },
                isDark = AppPreferences(this@ClassMateAuthActivity).isAppInDarkMode(this@ClassMateAuthActivity)
            )
        }

        androidx.compose.runtime.LaunchedEffect(selectedBatchId) {
            if (selectedBatchId.isNotBlank()) {
                val repo = com.shuaib.classmate.repositories.AssessmentRepository.getInstance(this@ClassMateAuthActivity)
                repo.loadAssessments(selectedBatchId)
                repo.assessmentsFlow.collect { list ->
                    val pendingCount = list.count { !it.isPast() }
                    setComposeBadge(
                        com.shuaib.classmate.ui.ClassMateTab.UPCOMING,
                        if (pendingCount > 0) com.shuaib.classmate.ui.NavBadge.Count(pendingCount) else null
                    )
                }
            }
        }

        }



        val swipeHost = homeHost as com.shuaib.classmate.ui.ClassMateSwipeTabsHost

        fun destination(direction: Int): Int? {
            val activeNavTabs = composeTabOrderState.map { it.id }
            val currentIndex = activeNavTabs.indexOf(selectedTab)
            if (currentIndex == -1) return null
            return activeNavTabs.getOrNull(currentIndex + direction)
        }

        swipeHost.canSwipe = { direction -> !manageOpen && destination(direction) != null }

        // Interactive Telegram-style left-to-right swipe from the first tab pulls open the left sidebar!
        swipeHost.onLeftDrawerDragStart = {
            val firstTabId = composeTabOrderState.firstOrNull()?.id ?: R.id.nav_timetable
            val allow = !manageOpen && selectedTab == firstTabId && profile != null
            if (allow) {
                com.shuaib.classmate.ui.ClassMateHamburgerSheet.beginDragOpen(
                    activity = this@ClassMateAuthActivity,
                    scope = lifecycleScope,
                    batchId = { selectedBatchId },
                    batchLabel = { selectedBatchLabel },
                    profile = { profile ?: JSONObject() }
                )
            }
            allow
        }
        swipeHost.onLeftDrawerDragMove = { dx ->
            com.shuaib.classmate.ui.ClassMateHamburgerSheet.updateDragOpen(dx)
        }
        swipeHost.onLeftDrawerDragEnd = { dx, vx ->
            com.shuaib.classmate.ui.ClassMateHamburgerSheet.endDragOpen(dx, vx)
        }



        swipeHost.onSwipe = { direction -> destination(direction)?.let { next ->



            swipeHost.animate().cancel(); swipeHost.alpha=1f; swipeHost.translationX=0f



            nav.selectedItemId=next



            composeSelectedTab = com.shuaib.classmate.ui.ClassMateTab.fromId(next) ?: com.shuaib.classmate.ui.ClassMateTab.TIMETABLE



            composeBadgeMap.remove(composeSelectedTab)



            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) {



                return@let



            }



            tabAnimating=true



            swipeHost.translationX=direction*12f*resources.displayMetrics.density; swipeHost.alpha=0.92f



            swipeHost.animate().translationX(0f).alpha(1f).setDuration(110).withEndAction { tabAnimating=false }.start()



        } }


        nav.setOnItemSelectedListener { item ->



            if(item.itemId==selectedTab) return@setOnItemSelectedListener true



            if (item.itemId != selectedTab) {



                com.shuaib.classmate.ui.ClassMateHaptics.selection(nav)



            }



            if(tabAnimating) {



                swipeHost.animate().cancel(); swipeHost.alpha=1f; swipeHost.translationX=0f; tabAnimating=false



            }



            selectedTab = item.itemId



            renderHomeTab(selectedTab)



            true



        }



        val uploadChip = findViewById<View>(R.id.uploadProgressChip)

        val uploadChipText = findViewById<TextView>(R.id.uploadChipText)

        val uploadChipProgress = findViewById<ProgressBar>(R.id.uploadChipProgress)

        if (!homeCollectorsStarted) {
            homeCollectorsStarted = true
            lifecycleScope.launch {

            com.shuaib.classmate.workers.LibraryUploadManager.uploadState.collect { prog ->

                if (uploadChip == null) return@collect

                if (prog != null && (prog.status == com.shuaib.classmate.workers.LibraryUploadManager.Status.UPLOADING ||

                            prog.status == com.shuaib.classmate.workers.LibraryUploadManager.Status.QUEUED ||

                            prog.status == com.shuaib.classmate.workers.LibraryUploadManager.Status.WAITING_FOR_NETWORK)) {

                    uploadChip.visibility = View.VISIBLE

                    uploadChipText?.text = "${prog.title} · ${prog.percent}%"

                    uploadChipProgress?.progress = prog.percent

                    uploadChipProgress?.isIndeterminate = (prog.status != com.shuaib.classmate.workers.LibraryUploadManager.Status.UPLOADING)

                } else if (prog?.status == com.shuaib.classmate.workers.LibraryUploadManager.Status.COMPLETED) {

                    uploadChip.visibility = View.VISIBLE

                    uploadChipText?.text = "Upload complete!"

                    uploadChipProgress?.isIndeterminate = false

                    uploadChipProgress?.progress = 100

                    academicScreens.invalidateLibrary()

                    kotlinx.coroutines.delay(2500)

                    uploadChip.visibility = View.GONE

                    com.shuaib.classmate.workers.LibraryUploadManager.clearState()

                } else {

                    uploadChip.visibility = View.GONE

                }

            }

        }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                com.shuaib.classmate.fcm.ClassMateInAppPush.events.collect { event ->
                    if (event.kind in setOf("notice", "notice_updated", "notice_deleted") && ::academicScreens.isInitialized) {
                        academicScreens.refreshNoticesLive()
                    }
                    if (event.kind in setOf("notice_updated", "notice_deleted")) return@collect
                    val cleanTitle = event.title.ifBlank { "ClassMate update" }
                    val cleanBody = event.body.ifBlank { "New update available" }
                    val message = "$cleanTitle: $cleanBody"
                    val rootView = findViewById<android.view.View>(android.R.id.content) ?: window.decorView
                    val snackbar = com.google.android.material.snackbar.Snackbar.make(
                        rootView,
                        message,
                        com.google.android.material.snackbar.Snackbar.LENGTH_LONG
                    )
                    snackbar.setAction("View") {
                        when (event.openTab) {
                            "upcoming" -> {
                                selectHomeTab(R.id.nav_upcoming)
                                event.recordId?.let { aid ->
                                    window.decorView.postDelayed({
                                        if (::academicScreens.isInitialized) {
                                            academicScreens.openDirectAssessment(aid)
                                            academicScreens.openAssessmentBottomSheetInPlace(aid)
                                        }
                                    }, 300)
                                }
                            }
                            "library" -> {
                                selectHomeTab(R.id.nav_pdf)
                            }
                            "blood" -> {
                                event.recordId?.let { reqId ->
                                    startActivity(Intent(this@ClassMateAuthActivity, ClassMateBloodActivity::class.java).putExtra("request_id", reqId))
                                }
                            }
                            "fund" -> {
                                startActivity(Intent(this@ClassMateAuthActivity, ClassMateBatchFundActivity::class.java).putExtra("batch_id", selectedBatchId))
                            }
                            else -> {
                                selectHomeTab(R.id.nav_notices)
                                event.recordId?.let { nid ->
                                    window.decorView.postDelayed({
                                        if (::academicScreens.isInitialized) {
                                            academicScreens.openDirectNotice(nid)
                                        }
                                    }, 300)
                                }
                            }
                        }
                    }
                    snackbar.show()
                }
            }
        }
        }

    }







    private fun showBatchPicker() {



        val role = profile?.optString("role")



        val isTeacher = role == "teacher"



        val isServerOwner = profile?.optBoolean("is_server_owner") == true



        if (!isServerOwner && !isTeacher) {



            return



        }



        homeShown = false



        val ui = ClassMateWelcomeUi(this)



        welcomeUi = ui



        content = ui.content



        ui.orbit(true)



        ui.text(if (isTeacher) "TEACHER WORKSPACE" else "ADMIN WORKSPACE", 11f)



        ui.title("Choose your\nclassroom.")



        ui.text(if (isTeacher) "Choose your classroom. Your assigned batches appear below." else "Choose a running batch.")



        status = ui.text("Finding your batches…")



        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE



        profileView = ui.text("").apply { visibility = View.GONE }



        resultView = ui.text("").apply { visibility = View.GONE }



        actions = ui.panel()



        ui.animateEntrance()



        lifecycleScope.launch {



            runCatching {



                val batches = JSONArray(ClassMateAuthApi.rpcText("available_batches",JSONObject()))



                val codes = (0 until batches.length()).associate { i ->



                    val b=batches.getJSONObject(i)



                    b.getString("department_id") to b.getJSONObject("departments").getString("code").uppercase()



                }



                actions.removeAllViews()



                var count = 0



                for (i in 0 until batches.length()) {



                    val batch = batches.getJSONObject(i)



                    val id = batch.getString("id")



                    val label = "${codes[batch.getString("department_id")] ?: "Department"} " +



                        "Batch ${batch.getInt("batch_number")} · Session ${ClassMateAcademicSession.format(batch.getInt("academic_session"))}"



                    ui.action("$label  →", false, actions) {



                        selectedBatchId = id



                        selectedBatchLabel = label



                        selectedTab = R.id.nav_timetable



                        runAction("Opening batch") { loadProfile() }



                    }



                    count++



                }



                status.text = if (count == 0) "No running batches available. Teachers: ask your administrator to assign an active course to your account." else "$count running ${if (count == 1) "batch" else "batches"} available"



                ui.action("Sign out", false, actions) { signOut() }



            }.onFailure {



                status.text = "Could not load running batches: ${it.message}"



                ui.action("Try again", parent = actions) { showBatchPicker() }



                ui.action("Sign out", false, actions) { signOut() }



            }



        }



    }







    fun selectHomeTab(tabId: Int) {
        val tab = com.shuaib.classmate.ui.ClassMateTab.fromId(tabId) ?: return
        composeNavVisible = true
        composeSelectedTab = tab
        selectedTab = tabId
        composeBadgeMap.remove(tab)
        renderHomeTab(tabId)
    }



    fun setNavigationShown(show: Boolean) {
        if (::academicScreens.isInitialized) academicScreens.setNavigationShown(show)
    }

    private fun renderHomeTab(tab: Int) {
        if (!homeShown) return

        composeNavVisible = true
        selectedTab = tab
        if (::academicScreens.isInitialized) academicScreens.setNavigationShown(true)

        if (tab == R.id.nav_friends) {
            val isDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = !isDark
        }

        composeSelectedTab = com.shuaib.classmate.ui.ClassMateTab.fromId(tab) ?: com.shuaib.classmate.ui.ClassMateTab.TIMETABLE
        composeBadgeMap.remove(composeSelectedTab)

        findViewById<GlassBottomNavView>(R.id.classmate_home_nav).apply {
            removeBadge(tab)
            animate().cancel()
            translationY = 0f
            alpha = 1f
            if (menu.findItem(tab)?.isVisible == true && selectedItemId != tab) {
                selectedItemId = tab
            }
            val visibleItems = (0 until menu.size()).map { menu.getItem(it) }.filter { it.isVisible }
            val tabIdx = visibleItems.indexOfFirst { it.itemId == tab }
            if (tabIdx >= 0) {
                post { updateActiveTab(tabIdx, visibleItems.size) }
            }
        }

        val screenName = when (tab) {
            R.id.nav_timetable -> "Timetable"
            R.id.nav_notices -> "Notices"
            R.id.nav_upcoming -> "UpcomingAssessments"
            R.id.nav_pdf -> "CoursesLibrary"
            R.id.nav_transit -> "TransitTracker"
            R.id.nav_friends -> "Batchmates"
            R.id.nav_manage -> "AdminManage"
            else -> "Profile"
        }
        com.shuaib.classmate.utils.ClassMateAnalytics.logScreen(screenName)
        if (selectedBatchLabel.isNotBlank()) {
            com.shuaib.classmate.utils.ClassMateAnalytics.setUserBatch(selectedBatchLabel)
        }



        if (tab != R.id.nav_manage) {



            content = homeHost

            if (tab == R.id.nav_friends) {
                for (i in 0 until homeHost.childCount) {
                    homeHost.getChildAt(i).visibility = View.GONE
                }
                friendsScreen.render(homeHost, selectedBatchLabel)
                unreadActivity?.showUnseenRequest()
                return
            }

            if (tab == R.id.nav_transit) {
                academicScreens.render(tab, homeHost)
                return
            }

            academicScreens.render(tab, homeHost)
            findViewById<com.shuaib.classmate.ui.FrostedGlassBackdropView>(R.id.classmate_home_blur_backdrop)?.let { blur ->
                blur.post { blur.invalidateBackdrop() }
                blur.postDelayed({ blur.invalidateBackdrop() }, 200L)
            }
            return



        }



        homeHost.removeAllViews()



        val manageScroll = ScrollView(this)



        content = LinearLayout(this).apply {



            orientation = LinearLayout.VERTICAL



            val padding = (16 * resources.displayMetrics.density).toInt()



            setPadding(padding, padding, padding, padding)



        }



        manageScroll.addView(content)



        homeHost.addView(manageScroll, LinearLayout.LayoutParams(-1, -1))



        content.removeAllViews()



        val title = when (tab) {



            R.id.nav_notices -> "Notices"



            R.id.nav_pdf -> "Library"



            R.id.nav_profile -> "Profile"



            R.id.nav_manage -> "Manage"



            else -> "Timetable"



        }



        if (tab == R.id.nav_timetable) {



            label("${greeting()},", 15f)



            label(profile?.optString("full_name")?.substringBefore(' ')?.ifBlank { "ClassMate" }



                ?: "ClassMate", 25f)



            label(selectedBatchLabel.ifBlank { "Your timetable" }, 14f)



            showDaySelector()



        } else {



            val toolbar=com.google.android.material.appbar.MaterialToolbar(this).apply {



                this.title=title; setTitleTextColor(getColor(R.color.cm_text_primary)); setNavigationIcon(R.drawable.ic_chevron_left)



                navigationIcon?.setTint(getColor(R.color.cm_text_primary))



                setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }



            }



            content.addView(toolbar)



        }



        status = label("").apply { visibility = View.GONE }



        profileView = label("").apply { visibility = View.GONE }



        actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }



        if (tab == R.id.nav_timetable) resultView = label("")



        content.addView(actions)



        if (tab != R.id.nav_timetable) resultView = label("")



        academicCards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }



        content.addView(academicCards)







        val loaded = profile ?: return



        val role = loaded.optString("role")



        when (tab) {



            R.id.nav_notices -> {



                if (loaded.optBoolean("is_cr")) button("Post notice", actions) { showNoticeForm() }



                readRows("notices", "select=id,title,body,published_at&order=published_at.desc&limit=30", true)



            }



            R.id.nav_pdf -> {



                readRows("file_metadata",



                    "select=id,title,file_type,size_bytes,created_at&status=eq.active&order=created_at.desc&limit=50", true)



            }



            R.id.nav_profile -> {



                profileView.visibility = View.VISIBLE



                profileView.text = "Loading your profile…"



                lifecycleScope.launch { renderProfileDetails(loaded) }



                button("Refresh profile", actions) { runAction("Refreshing profile") { loadProfile() } }



                if (role == "admin" || role == "teacher")



                    button("Switch running batch", actions) { showBatchPicker() }



                button("Sign out", actions) { signOut() }



            }



            R.id.nav_manage -> {



                if (role !in setOf("admin", "teacher") && !loaded.optBoolean("is_cr")) return



                renderManageOverview(role)



            }



            else -> {



                button("Courses", actions) {



                    readRows("semester_courses", "select=*&limit=50", true)



                }



                button("Class changes", actions) {



                    readRows("class_changes", "select=*&limit=30", true)



                }



                button("Bus schedule", actions) {



                    readRows("bus_schedules", "select=*&limit=30")



                }



                readRows("routine_slots",



                    "select=semester_course_id,day_of_week,start_time,end_time,room,type" +



                        "&order=start_time.asc&day_of_week=eq.$selectedDay&limit=50", true)



            }



        }



    }







    private fun renderManageOverview(role: String) {



        val density = resources.displayMetrics.density



        label(selectedBatchLabel.ifBlank { "Current batch" }, 15f).apply {



            setTextColor(getColor(R.color.cm_text_secondary))



        }



        if(role=="teacher") {



            manageCard(actions,"My courses","Your assigned subjects in this batch") {



                runAction("Loading assigned courses") {



                    val list=JSONArray(ClassMateAuthApi.rpcText("batch_course_catalog",JSONObject().put("target_batch",selectedBatchId)))



                    val names=(0 until list.length()).map { val c=list.getJSONObject(it); "${c.optString("course_code")} · ${c.optString("course_title")}" }



                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("My courses").setBackground(ClassMateFeatureUi.surface(this)).setMessage(names.joinToString("\n\n").ifBlank {"Ask the admin to assign your courses."}).setPositiveButton("Close",null).show()



                }



            }



            fun teachingTab(tab:Int) { manageOpen=false;selectedTab=tab;findViewById<GlassBottomNavView>(R.id.classmate_home_nav).selectedItemId=tab;renderHomeTab(tab) }



            manageCard(actions,"My teaching schedule","View and edit your assigned periods") { teachingTab(R.id.nav_timetable) }



            manageCard(actions,"Course notices","Post updates or class cancellations") { teachingTab(R.id.nav_notices) }



            manageCard(actions,"Teaching resources","Share files for your courses") { teachingTab(R.id.nav_pdf) }



            return



        }



        val tabs = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false }



        val tabRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }



        tabs.addView(tabRow); actions.addView(tabs)



        val isServerOwner = profile?.optBoolean("is_server_owner") == true



        val sections=if(isServerOwner) listOf("courses" to "Courses", "catalog" to "Catalog", "teachers" to "Teachers", "people" to "People", "overrides" to "Overrides", "structure" to "Structure", "health" to "Health") else listOf("courses" to "Courses")



        if(sections.none { it.first==manageSection }) manageSection="courses"



        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }



        actions.addView(panel)



        fun renderSection() {



            panel.removeAllViews()



            when(manageSection) {



                "courses" -> manageCard(panel,"Manage courses","Add, edit and organize this batch's courses") { openConfiguration() }



                "catalog" -> manageCard(panel,"Shared course catalog","Choose, edit or delete courses across batches") { openConfiguration("catalog") }



                "teachers" -> manageCard(panel,"Teacher profiles","Approved emails, course assignments and teaching access") { openConfiguration("teachers") }



                "people" -> manageCard(panel,"People & approvals","Search accounts, review requests and assign representatives") { openConfiguration("people") }



                "overrides" -> manageCard(panel,"Batch overrides","Pre-register and manage semester drop / repeat student batch overrides") { openConfiguration("overrides") }



                "structure" -> {



                    manageCard(panel,"Batches & semesters","Create batches, publish semesters or clone a plan") { showManageMenu("Batches & semesters",listOf(1,4,9,13,14)) }



                    manageCard(panel,"Departments","Configure departments and student account rules") { showManageMenu("Departments",listOf(0,3,10)) }



                }



                "health" -> manageCard(panel,"System health","Delivery queue, database growth and hosting usage") { ClassMateHealthDialog.show(this,lifecycleScope) }



            }



            if(manageSection in setOf("courses","teachers")) {



                val section=manageSection; val batch=selectedBatchId



                lifecycleScope.launch {



                    try {



                        val data=JSONArray(ClassMateAuthApi.rpcText(if(section=="teachers") "owner_teachers" else "batch_course_catalog",if(section=="teachers") JSONObject() else JSONObject().put("target_batch",batch)))



                        if(!manageOpen || section!=manageSection || batch!=selectedBatchId || !panel.isAttachedToWindow) return@launch



                        for(i in 0 until data.length()) {



                            val item=data.getJSONObject(i)



                            val title=if(section=="teachers") item.optString("full_name") else item.optString("course_title")



                            val detail=if(section=="teachers") "${item.optInt("course_count")} courses" else listOf(item.optString("course_code"),item.optString("teacher_name").takeUnless { it=="null" }.orEmpty()).filter {it.isNotBlank()}.joinToString(" · ")



                            manageCard(panel,title,detail) { openConfiguration(if(section=="teachers") "teachers" else "courses",item.optString(if(section=="teachers") "id" else "offering_id")) }



                        }



                    } catch(_:Exception) { /* Editors offer their own retry and validation. */ }



                }



            }



        }



        sections.forEach { (key,title) ->



            val tab=ClassMateFeatureUi.button(this,title,manageSection==key) { manageSection=key; renderHomeTab(R.id.nav_manage) }



            tabRow.addView(tab,LinearLayout.LayoutParams(-2,(48*density).toInt()).apply { marginEnd=(6*density).toInt() })



        }



        renderSection()



        content.setPadding(content.paddingLeft, content.paddingTop,



            content.paddingRight, (32 * density).toInt())



    }







    private fun manageCard(parent: LinearLayout, title: String, subtitle: String,



                           action: () -> Unit) {



        val d = resources.displayMetrics.density



        val card = MaterialCardView(this).apply {



            radius = 20 * d



            strokeWidth = d.toInt().coerceAtLeast(1)



            strokeColor = getColor(R.color.cm_border)



            setCardBackgroundColor(getColor(R.color.cm_surface))



            cardElevation = 2 * d



            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {



                topMargin = (9 * d).toInt()



            }



            isClickable = true



            isFocusable = true



            setOnClickListener { action() }



        }



        val row = LinearLayout(this).apply {



            orientation = LinearLayout.HORIZONTAL



            gravity = Gravity.CENTER_VERTICAL



            setPadding((18*d).toInt(), (15*d).toInt(), (16*d).toInt(), (15*d).toInt())



        }



        row.addView(LinearLayout(this).apply {



            orientation = LinearLayout.VERTICAL



            addView(TextView(this@ClassMateAuthActivity).apply {



                text = title; textSize = 16f; setTypeface(null, Typeface.BOLD)



                setTextColor(getColor(R.color.cm_text_primary))



            })



            addView(TextView(this@ClassMateAuthActivity).apply {



                text = subtitle; textSize = 12f



                setTextColor(getColor(R.color.cm_text_secondary))



                setPadding(0, (3*d).toInt(), 0, 0)



            })



        }, LinearLayout.LayoutParams(0, -2, 1f))



        row.addView(TextView(this).apply {



            text = "›"; textSize = 27f; setTextColor(getColor(R.color.cm_primary))



            setPadding((12*d).toInt(), 0, 0, 0)



        })



        card.addView(row)



        parent.addView(card)



    }







    private fun loadManageCourses(host: LinearLayout) {



        val requestedBatch = selectedBatchId



        host.removeAllViews()



        val loading = TextView(this).apply {



            text = "Loading active courses…"



            setTextColor(getColor(R.color.cm_text_secondary))



        }



        host.addView(loading)



        lifecycleScope.launch {



            runCatching {



                val semester = ClassMateAuthApi.rows("semesters",



                    "select=id,semester_number&batch_id=eq.$requestedBatch&status=eq.active&limit=1")



                    .optJSONObject(0)



                val offerings = if (semester == null) JSONArray() else ClassMateAuthApi.rows(



                    "semester_courses", "select=id,course_id&semester_id=eq.${semester.getString("id")}")



                val catalog = ClassMateAuthApi.rows("courses",



                    "select=id,course_code,course_title,course_type&order=course_code")



                val assignedIds = if (profile?.optString("role") == "teacher") {



                    val assigned = ClassMateAuthApi.rows("teacher_course_assignments",



                        "select=semester_course_id&teacher_id=eq.$userId&active=eq.true")



                    (0 until assigned.length()).map {



                        assigned.getJSONObject(it).optString("semester_course_id") }.toSet()



                } else emptySet()



                Pair(Triple(semester, offerings, catalog), assignedIds)



            }.onSuccess { (loaded, assignedIds) ->



                val (semester, offerings, catalog) = loaded



                if (selectedTab != R.id.nav_manage || selectedBatchId != requestedBatch ||



                    !host.isAttachedToWindow) return@onSuccess



                host.removeAllViews()



                val undoPrefs = getSharedPreferences("classmate_semester_undo", MODE_PRIVATE)
                val undoPrevId = undoPrefs.getString("prev_id_$requestedBatch", "").orEmpty()
                val undoPrevNum = undoPrefs.getInt("prev_num_$requestedBatch", 0)
                val undoNewId = undoPrefs.getString("new_id_$requestedBatch", "").orEmpty()
                val canUndoSemester = undoPrevId.isNotBlank() &&
                    undoPrevNum > 0 &&
                    semester?.optString("id") == undoNewId

                val semActionRow = LinearLayout(this@ClassMateAuthActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, 12)
                }
                val publishBtn = com.google.android.material.button.MaterialButton(
                    this@ClassMateAuthActivity,
                    null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    text = if (semester == null) "Publish Semester" else "Publish New Semester"
                    isAllCaps = false
                    textSize = 12.5f
                    setOnClickListener {
                        pickRow(
                            "semesters",
                            "select=id,semester_number,status&batch_id=eq.$requestedBatch&status=neq.active&order=semester_number.asc",
                            "Publish semester",
                            { "Semester ${it.optInt("semester_number")}" }
                        ) { chosen ->
                            val newId = chosen.getString("id")
                            val newNum = chosen.optInt("semester_number")
                            AlertDialog.Builder(this@ClassMateAuthActivity)
                                .setTitle("Publish Semester $newNum")
                                .setMessage("Activate Semester $newNum for $selectedBatchLabel?")
                                .setPositiveButton("Publish") { _, _ ->
                                    runAction("Publishing semester") {
                                        val prevId = semester?.optString("id").orEmpty()
                                        val prevNum = semester?.optInt("semester_number") ?: 0
                                        ClassMateAuthApi.rpc(
                                            "publish_semester",
                                            JSONObject().put("target_semester", newId)
                                        )
                                        ClassMateAcademicCache.syncActiveSemester(
                                            this@ClassMateAuthActivity,
                                            requestedBatch,
                                            newId
                                        )
                                        if (prevId.isNotBlank() && prevNum > 0) {
                                            undoPrefs.edit()
                                                .putString("prev_id_$requestedBatch", prevId)
                                                .putInt("prev_num_$requestedBatch", prevNum)
                                                .putString("new_id_$requestedBatch", newId)
                                                .apply()
                                        }
                                        renderHomeTab(R.id.nav_manage)
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                }
                semActionRow.addView(publishBtn, LinearLayout.LayoutParams(0, -2, 1f))

                if (canUndoSemester) {
                    val undoBtn = com.google.android.material.button.MaterialButton(
                        this@ClassMateAuthActivity,
                        null,
                        com.google.android.material.R.attr.materialButtonOutlinedStyle
                    ).apply {
                        text = "Undo (Sem $undoPrevNum)"
                        isAllCaps = false
                        textSize = 12.5f
                        setTextColor(getColor(R.color.cm_error))
                        setOnClickListener {
                            AlertDialog.Builder(this@ClassMateAuthActivity)
                                .setTitle("Undo Semester Change")
                                .setMessage("Switch back to Semester $undoPrevNum?")
                                .setPositiveButton("Undo") { _, _ ->
                                    runAction("Reverting semester") {
                                        ClassMateAuthApi.rpc(
                                            "publish_semester",
                                            JSONObject().put("target_semester", undoPrevId)
                                        )
                                        ClassMateAcademicCache.syncActiveSemester(
                                            this@ClassMateAuthActivity,
                                            requestedBatch,
                                            undoPrevId
                                        )
                                        undoPrefs.edit()
                                            .remove("prev_id_$requestedBatch")
                                            .remove("prev_num_$requestedBatch")
                                            .remove("new_id_$requestedBatch")
                                            .apply()
                                        renderHomeTab(R.id.nav_manage)
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                    semActionRow.addView(
                        undoBtn,
                        LinearLayout.LayoutParams(-2, -2).apply { marginStart = 12 }
                    )
                }
                host.addView(semActionRow)

                if (semester == null) {



                    host.addView(TextView(this@ClassMateAuthActivity).apply {



                        text = "No active semester. Publish a semester before adding courses."



                        setTextColor(getColor(R.color.cm_text_secondary))



                    })



                    return@onSuccess



                }



                host.addView(TextView(this@ClassMateAuthActivity).apply {



                    text = "SEMESTER ${semester.optInt("semester_number")} · ${offerings.length()} COURSES"



                    textSize = 12f



                    setTypeface(null, Typeface.BOLD)



                    setTextColor(getColor(R.color.cm_primary))



                    setPadding(0, 8, 0, 4)



                })



                val byId = (0 until catalog.length()).associate { i ->



                    catalog.getJSONObject(i).let { it.optString("id") to it }



                }



                if (offerings.length() == 0) host.addView(TextView(this@ClassMateAuthActivity).apply {



                    text = "No courses yet. Add one to make it available throughout this batch."



                    setTextColor(getColor(R.color.cm_text_secondary))



                })



                val sorted = (0 until offerings.length()).map { offerings.getJSONObject(it) }



                    .sortedBy { byId[it.optString("course_id")]?.optString("course_code") }



                sorted.forEach { offering ->



                    val course = byId[offering.optString("course_id")] ?: return@forEach



                    val code = course.optString("course_code")



                    val title = course.optString("course_title")



                    manageCard(host, "$code · $title",



                        "${course.optString("course_type").replaceFirstChar { it.uppercase() }}  •  Tap for options") {



                        val canEditContent = profile?.optString("role") != "teacher" ||



                            offering.optString("id") in assignedIds



                        val options = (if (canEditContent)



                            listOf("View course files", "Edit timetable", "Remove from batch")



                        else listOf("View course files", "Remove from batch")).toMutableList().apply {



                            if (profile?.optString("role") == "admin") add(1, "Edit course details")



                        }.toTypedArray()



                        AlertDialog.Builder(this@ClassMateAuthActivity)



                            .setTitle("$code · $title")



                            .setItems(options) { _, item ->



                                when (options[item]) {



                                    "View course files" -> courseFilesLauncher.launch(Intent(this@ClassMateAuthActivity,



                                        ClassMateCourseFilesActivity::class.java)



                                        .putExtra("course_id", offering.optString("id"))



                                        .putExtra("course_name", title)



                                        .putExtra("batch_id", requestedBatch).putExtra("profile_id", userId)



                                        .putExtra("can_manage", canEditContent).putExtra("role", profile?.optString("role")).putExtra("is_cr", profile?.optBoolean("is_cr") == true))



                                    "Edit course details" -> showEditCourseDialog(course)



                                    "Edit timetable" -> openPeriodEditor()



                                    "Remove from batch" -> confirmRemoveBatchCourse(



                                        offering.optString("id"), "$code · $title")



                                }



                            }.show()



                    }



                }



            }.onFailure { loading.text = "Could not load courses: ${it.message}" }



        }



    }







    private fun showEditCourseDialog(course: JSONObject, onSaved: (() -> Unit)? = null) {



        if(profile?.optString("role") != "admin") return



        val form=ClassMateFormUi(this)



        form.label("Changes apply everywhere this course is used.")



        val code=form.field("Course code").apply { setText(course.optString("course_code")); inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS; filters=arrayOf(android.text.InputFilter.LengthFilter(30)) }



        val name=form.field("Course name").apply { setText(course.optString("course_title")); filters=arrayOf(android.text.InputFilter.LengthFilter(200)) }



        val error=form.status()



        val dialog=com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("Edit course details")



            .setView(form.scroll).setNegativeButton("Cancel",null).setPositiveButton("Save changes",null).create()



        dialog.show()



        var saving=false



        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {



            if(saving) return@setOnClickListener



            val newCode=code.text.toString().trim().uppercase(java.util.Locale.ROOT)



            val newName=name.text.toString().trim()



            if(newCode.length !in 2..30) { code.error="Enter a course code (2–30 characters)"; return@setOnClickListener }



            if(newName.length !in 2..200) { name.error="Enter a course name (2–200 characters)"; return@setOnClickListener }



            if(!ClassMateAcademicCache.online(this)) { error.visibility=View.VISIBLE; error.text="Connect to save course details."; return@setOnClickListener }



            saving=true; code.isEnabled=false; name.isEnabled=false; dialog.setCancelable(false)



            dialog.getButton(-1).isEnabled=false; dialog.getButton(-2).isEnabled=false



            error.visibility=View.VISIBLE; error.text="Saving…"



            lifecycleScope.launch {



                try {



                    val result=ClassMateAuthApi.rpc("edit_course",JSONObject().put("target_course",course.getString("id")).put("target_code",newCode).put("target_title",newName))



                    val updated=result.getJSONObject("course")



                    val ids=result.getJSONArray("offering_ids")



                    ClassMateAcademicCache.renameCourse(this@ClassMateAuthActivity,(0 until ids.length()).map { ids.getString(it) }.toSet(),updated.getString("course_title"),updated.getString("course_code"))



                    academicScreens.invalidateLibrary()



                    dialog.dismiss()



                    if(homeShown && selectedTab==R.id.nav_manage) renderHomeTab(selectedTab)



                    Toast.makeText(this@ClassMateAuthActivity,"Course updated",Toast.LENGTH_SHORT).show()



                    onSaved?.invoke()



                } catch(e:Exception) { error.text=e.message ?: "Could not save. Your changes are still here." }



                finally { saving=false; code.isEnabled=true; name.isEnabled=true; dialog.setCancelable(true); dialog.getButton(-1).isEnabled=true; dialog.getButton(-2).isEnabled=true }



            }



        }



    }







    private fun showAddBatchCourse() {



        if (selectedBatchId.isBlank()) return



        AlertDialog.Builder(this).setTitle("Add a course")



            .setItems(arrayOf("Choose an existing course", "Create a new course")) { _, choice ->



                if (choice == 0) chooseExistingBatchCourse() else showNewBatchCourseDialog()



            }.show()



    }







    private fun chooseExistingBatchCourse() {



        runAction("Loading department courses") {



            val batch = ClassMateAuthApi.rows("batches",



                "select=department_id&id=eq.$selectedBatchId&limit=1").optJSONObject(0)



                ?: error("Batch is unavailable")



            val courses = ClassMateAuthApi.rows("courses",



                "select=id,course_code,course_title,course_type,credit&department_id=eq.${batch.getString("department_id")}&order=course_code")



            val form=ClassMateFormUi(this@ClassMateAuthActivity)



            form.label(if(courses.length()==0) "No courses in this catalog yet. Create a new course to get started." else "Shared department catalog · select a course to add it to this batch")



            val dialog=com.google.android.material.dialog.MaterialAlertDialogBuilder(this@ClassMateAuthActivity)



                .setTitle("Department courses").setView(form.scroll).setNegativeButton("Done",null)



                .setPositiveButton("New course") { _,_ -> showNewBatchCourseDialog() }.create()



            for(index in 0 until courses.length()) {



                val course=courses.getJSONObject(index)



                val row=LinearLayout(this@ClassMateAuthActivity).apply {



                    gravity=android.view.Gravity.CENTER_VERTICAL



                    setPadding(0,12,0,12)



                }



                val name=TextView(this@ClassMateAuthActivity).apply {



                    text="${course.optString("course_code")} · ${course.optString("course_title")}"



                    textSize=15f; setTextColor(getColor(R.color.cm_text_primary)); minHeight=(48*resources.displayMetrics.density).toInt()



                    gravity=android.view.Gravity.CENTER_VERTICAL



                    contentDescription="Add $text to this batch"



                    setOnClickListener {



                        dialog.dismiss()



                        saveBatchCourse(course.optString("course_code"),course.optString("course_title"),course.optString("course_type"),course.optDouble("credit").takeIf { !it.isNaN() })



                    }



                }



                row.addView(name,LinearLayout.LayoutParams(0,-2,1f))



                if(profile?.optString("role")=="admin") {



                    val menu=TextView(this@ClassMateAuthActivity).apply {



                        text="⋮"; textSize=24f; gravity=android.view.Gravity.CENTER; setTextColor(getColor(R.color.cm_text_primary))



                        contentDescription="Manage ${course.optString("course_title")}"



                        setOnClickListener {



                            com.google.android.material.dialog.MaterialAlertDialogBuilder(this@ClassMateAuthActivity)



                                .setTitle(course.optString("course_title"))



                                .setItems(arrayOf("Edit course details","Delete from all batches")) { _, action ->



                                    dialog.dismiss()



                                    if(action==0) showEditCourseDialog(course) { chooseExistingBatchCourse() }



                                    else confirmGlobalCourseDeletion(course)



                                }.show()



                        }



                    }



                    row.addView(menu,LinearLayout.LayoutParams((48*resources.displayMetrics.density).toInt(),(48*resources.displayMetrics.density).toInt()))



                }



                form.panel.addView(row)



            }



            dialog.show()



        }



    }







    private fun confirmGlobalCourseDeletion(course: JSONObject) {



        if(profile?.optString("role")!="admin") return



        runAction("Checking linked course data") {



            val impact=ClassMateAuthApi.rpc("course_deletion_preview",JSONObject().put("target_course",course.getString("id")))



            com.google.android.material.dialog.MaterialAlertDialogBuilder(this@ClassMateAuthActivity)



                .setTitle("Permanently delete this course?")



                .setMessage("${course.optString("course_code")} · ${course.optString("course_title")}\n\nThis removes the course from ${impact.optInt("batches")} batches, ${impact.optInt("periods")} periods, ${impact.optInt("files")} files and ${impact.optInt("notices")} notices, plus teacher assignments and class changes. This cannot be undone.")



                .setNegativeButton("Cancel",null)



                .setPositiveButton("Delete everywhere") { _,_ ->



                    runAction("Deleting course everywhere") {



                        val offeringIds=mutableSetOf<String>()



                        var offset=0



                        do {



                            val chunk=ClassMateAuthApi.rows("semester_courses","select=id&course_id=eq.${course.getString("id")}&order=id&limit=1000&offset=$offset")



                            for(i in 0 until chunk.length()) offeringIds.add(chunk.getJSONObject(i).getString("id"))



                            offset+=chunk.length()



                        } while(chunk.length()==1000)



                        ClassMateAuthApi.deleteGlobalCourse(course.getString("id"))



                        ClassMateAcademicCache.removeCourse(this@ClassMateAuthActivity,offeringIds)



                        academicScreens.invalidateLibrary()



                        academicScreens.invalidateNotices()



                        if(homeShown && selectedTab==R.id.nav_manage) renderHomeTab(selectedTab)



                        Toast.makeText(this@ClassMateAuthActivity,"Course and linked records deleted",Toast.LENGTH_LONG).show()



                        chooseExistingBatchCourse()



                    }



                }.show()



        }



    }







    private fun showNewBatchCourseDialog() {



        val d = resources.displayMetrics.density



        val panel = LinearLayout(this).apply {



            orientation = LinearLayout.VERTICAL



            setPadding((22*d).toInt(), (10*d).toInt(), (22*d).toInt(), 0)



        }



        fun field(hintText: String): EditText = EditText(this).also {



            it.hint = hintText



            it.isSingleLine = true



            panel.addView(it, LinearLayout.LayoutParams(-1, -2))



        }



        val code = field("Course code, e.g. CSE2105")



        val title = field("Course title")



        val type = Spinner(this).apply {



            adapter = ArrayAdapter(this@ClassMateAuthActivity,



                android.R.layout.simple_spinner_dropdown_item, arrayOf("Theory", "Lab", "Other"))



            panel.addView(this, LinearLayout.LayoutParams(-1, (50*d).toInt()))



        }



        val credit = field("Credits (optional)").apply {



            inputType = android.text.InputType.TYPE_CLASS_NUMBER or



                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL



        }



        val dialog = AlertDialog.Builder(this).setTitle("New batch course")



            .setView(panel).setPositiveButton("Add course", null)



            .setNegativeButton("Cancel", null).create()



        dialog.setOnShowListener {



            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {



                val enteredCode = code.text.toString().trim().uppercase()



                val enteredTitle = title.text.toString().trim()



                val enteredCredit = credit.text.toString().trim().toDoubleOrNull()



                when {



                    enteredCode.length !in 2..30 -> code.error = "Enter a course code"



                    enteredTitle.length !in 2..200 -> title.error = "Enter a course title"



                    credit.text.isNotBlank() && (enteredCredit == null || enteredCredit !in 0.01..30.0) ->



                        credit.error = "Enter credits between 0 and 30"



                    else -> {



                        dialog.dismiss()



                        saveBatchCourse(enteredCode, enteredTitle,



                            arrayOf("theory", "lab", "other")[type.selectedItemPosition], enteredCredit)



                    }



                }



            }



        }



        dialog.show()



    }







    private fun saveBatchCourse(code: String, title: String, type: String, credit: Double?) {



        val batch = selectedBatchId



        runAction("Adding course") {



            ClassMateAuthApi.rpc("add_batch_course", JSONObject()



                .put("target_batch", batch).put("target_code", code)



                .put("target_title", title).put("target_type", type)



                .put("target_credit", credit ?: JSONObject.NULL))



            academicScreens.invalidateLibrary()



            ClassMateAcademicCache.invalidateSchedules(this, userId, batch)



            if (selectedBatchId == batch && selectedTab == R.id.nav_manage)



                renderHomeTab(R.id.nav_manage)



        }



    }







    private fun confirmRemoveBatchCourse(offeringId: String, name: String) {



        AlertDialog.Builder(this).setTitle("Remove $name?")



            .setMessage("This removes its timetable periods, assignments, and course notices from this batch. Delete its library files first. This cannot be undone.")



            .setPositiveButton("Remove course") { _, _ -> runAction("Removing course") {



                ClassMateAuthApi.rpcText("remove_batch_course",



                    JSONObject().put("target_offering", offeringId))



                academicScreens.invalidateLibrary()



                ClassMateAcademicCache.invalidateSchedules(this, userId, selectedBatchId)



                if (selectedTab == R.id.nav_manage) renderHomeTab(R.id.nav_manage)



            } }.setNegativeButton("Cancel", null).show()



    }







    private suspend fun renderProfileDetails(loaded: JSONObject) {



        val departmentId = loaded.optString("department_id").takeUnless { it == "null" }.orEmpty()



        val batchId = loaded.optString("batch_id").takeUnless { it == "null" }.orEmpty()



        val department = if (departmentId.isNotBlank()) runCatching {



            ClassMateAuthApi.rows("departments", "select=name&id=eq.$departmentId")



                .optJSONObject(0)?.optString("name")



        }.getOrNull() else null



        val batch = if (batchId.isNotBlank()) runCatching {



            ClassMateAuthApi.rows("batches", "select=batch_number&id=eq.$batchId")



                .optJSONObject(0)?.optInt("batch_number")



        }.getOrNull() else null



        val semester = if (batchId.isNotBlank()) runCatching {



            ClassMateAuthApi.rows("semesters", "select=semester_number&batch_id=eq.$batchId&status=eq.active")



                .optJSONObject(0)?.optInt("semester_number")



        }.getOrNull() else null



        if (!homeShown || selectedTab != R.id.nav_profile) return



        profileView.text = buildString {



            appendLine(loaded.optString("full_name"))



            appendLine(loaded.optString("email"))



            appendLine("Role: ${loaded.optString("role")}")



            appendLine("Status: ${loaded.optString("verification_status")}")



            if (department != null) appendLine("Department: $department")



            if (!loaded.isNull("student_id")) appendLine("Student ID: ${loaded.optString("student_id")}")



            if (!loaded.isNull("academic_session")) appendLine("Academic session: ${ClassMateAcademicSession.format(loaded.optString("academic_session"))}")



            if (batch != null) appendLine("Batch: $batch")



            if (semester != null) appendLine("Current semester: $semester")



            if (loaded.optString("role") == "student")



                appendLine("CR: ${if (loaded.optBoolean("is_cr")) "Active" else "No"}")



        }



    }







    private fun greeting(): String = when (java.time.LocalTime.now().hour) {



        in 5..11 -> "Good Morning"



        in 12..16 -> "Good Afternoon"



        in 17..20 -> "Good Evening"



        else -> "Good Night"



    }







    private fun showDaySelector() {



        val days = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")



        val row = LinearLayout(this)



        days.forEachIndexed { index, day ->



            val view = layoutInflater.inflate(R.layout.item_day_card, row, false)



            view.findViewById<TextView>(R.id.tvDayShort).text = day



            view.findViewById<TextView>(R.id.tvDayDate).text =



                LocalDate.now().minusDays(



                    (LocalDate.now().dayOfWeek.value % 7 - index).toLong()



                ).dayOfMonth.toString()



            if (index == selectedDay) {



                view.setBackgroundResource(R.drawable.bg_day_card_selected)



                view.findViewById<View>(R.id.vDayIndicator).visibility = View.VISIBLE



            }



            view.setOnClickListener { selectedDay = index; renderHomeTab(R.id.nav_timetable) }



            row.addView(view)



        }



        content.addView(HorizontalScrollView(this).apply {



            isHorizontalScrollBarEnabled = false



            addView(row)



        })



    }















    private fun renderActions(loaded: JSONObject) {



        actions.removeAllViews()



        welcomeUi?.let { ui ->



            if (loaded.optString("verification_status") != "active") {



                if (loaded.optString("role") == "student" && loaded.isNull("department_id"))



                    ui.action("Choose my department  →", parent = actions) { showDepartments() }



                ui.action("Check profile status", false, actions) { runAction("Checking profile") { loadProfile() } }



                return



            }



        }



        button("Refresh profile", actions) { runAction("Loading profile") { loadProfile() } }



        val role = loaded.optString("role")



        val state = loaded.optString("verification_status")



        if (role == "student" && loaded.isNull("department_id")) {



            button("Choose department / complete onboarding", actions) { showDepartments() }



            return



        }



        if (state != "active") return



        button("Notices", actions) {



            readRows("notices", "select=id,title,body,published_at&order=published_at.desc&limit=30")



        }



        button("Class changes", actions) { readRows("class_changes", "select=*&limit=30") }



        button("Routine", actions) {



            readRows("routine_slots", "select=semester_course_id,day_of_week,start_time,end_time,room,type" +



                "&order=day_of_week.asc,start_time.asc&limit=50")



        }



        button("Courses", actions) { readRows("semester_courses", "select=*&limit=50") }



        button("Files", actions) { showFiles() }



        button("Bus schedule", actions) { readRows("bus_schedules", "select=*&limit=30") }



        if (role == "admin" || role == "teacher" || loaded.optBoolean("is_cr")) {



            button("Post batch notice", actions) { showNoticeForm() }



            button("Upload protected file", actions) { showUploadForm() }



        }



        if (role == "admin" || role == "teacher")



            button("Post class change", actions) { showClassChangeForm() }



        if (role == "admin") {



            button("Manage: departments, batches, pending users", actions) { showManageMenu() }



        }



    }







    private var unreadActivity: ClassMateUnreadActivity? = null
    private var homeCollectorsStarted = false







    override fun onNewIntent(intent: Intent) {



        super.onNewIntent(intent)



        setIntent(intent)



        val openTab = intent.getStringExtra("OPEN_TAB")
        val targetAssessmentId = intent.getStringExtra("EXTRA_ASSESSMENT_ID")
        val targetNoticeId = intent.getStringExtra("TARGET_NOTICE_ID")
            ?: intent.getStringExtra("noticeId")
            ?: intent.getStringExtra("notice_id")
            ?: if (openTab == "notices") intent.getStringExtra("record_id") else null

        if (openTab == "upcoming" || !targetAssessmentId.isNullOrBlank()) {
            selectedTab = R.id.nav_upcoming
            renderHomeTab(selectedTab)
            val aid = targetAssessmentId ?: targetNoticeId
            if (!aid.isNullOrBlank()) {
                window.decorView.postDelayed({
                    if (::academicScreens.isInitialized) {
                        academicScreens.openDirectAssessment(aid)
                        academicScreens.openAssessmentBottomSheetInPlace(aid)
                    }
                }, 400)
            }
        } else if (openTab == "notices" || !targetNoticeId.isNullOrBlank()) {
            selectedTab = R.id.nav_notices
            renderHomeTab(selectedTab)
            if (!targetNoticeId.isNullOrBlank()) {
                window.decorView.postDelayed({
                    if (::academicScreens.isInitialized) {
                        academicScreens.openDirectNotice(targetNoticeId)
                    }
                }, 400)
            }
        } else if (openTab == "bus_schedule") {
            com.shuaib.classmate.widget.BusScheduleWidget.pendingOpenBusMode = true
            selectedTab = R.id.nav_timetable
            renderHomeTab(selectedTab)
            window.decorView.post {
                findViewById<android.view.View>(R.id.btnToggleBus)?.performClick()
            }
        } else if (openTab in setOf("library", "courses")) {



            selectedTab = R.id.nav_pdf



            renderHomeTab(selectedTab)



            if (intent.getBooleanExtra("OPEN_RFID_ATTENDANCE", false)) {



                window.decorView.post { academicScreens.triggerRfidAttendanceDialog() }



            }



        }



        handleDeepLinkIntent(intent)



    }







    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 9901) {
            val isGranted = grantResults.isNotEmpty() && grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
            val webView = findViewById<android.webkit.WebView>(R.id.transit_webview)
            webView?.post {
                webView.evaluateJavascript("if (window.__onLocationPermissionResult) { window.__onLocationPermissionResult(" + isGranted + "); }", null)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::academicScreens.isInitialized) {
            academicScreens.onPause()
        }
    }

    override fun onResume() {



        super.onResume()

        if (com.shuaib.classmate.ui.design.ClassMateColorThemeManager.needsMainRecreate) {
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.needsMainRecreate = false
            val restart = Intent(this, ClassMateAuthActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra("open_tab", "timetable")
            }
            finish()
            startActivity(restart)
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            return
        }



        composeNavVisible = true

        if (::academicScreens.isInitialized) {

            academicScreens.onResume()

            academicScreens.setNavigationShown(true)

        }



        unreadActivity?.refresh()



        if(homeShown && selectedTab==R.id.nav_profile) renderHomeTab(selectedTab)

        if (homeShown && !isFinishing) {
            window.decorView.postDelayed({
                if (homeShown && !isFinishing) {
                    com.shuaib.classmate.ui.ClassMateStartupPrompts.maybeRun(
                        this,
                        onRequestNotificationPermission = ::launchNotificationPermissionRequest,
                        onOpenNotificationSettings = { openNotificationSettings() },
                        onCheckoutComplete = { showComposeWelcomeIfNeeded() }
                    )
                }
            }, 450)
        }



        if(homeShown && ClassMateAuthApi.hasSavedSession()) lifecycleScope.launch { runCatching { ClassMateAuthApi.rpc("touch_presence", JSONObject()) } }



        // Profile setup belongs to explicit sign-in, never ordinary app resumes.



        if(homeShown && ClassMateAuthApi.hasSavedSession()) {
            val offered=requestNotificationPermissionIfNeeded(); registerFcmToken()
            if(!offered) com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this)
        }



    }







    override fun dispatchTouchEvent(ev: android.view.MotionEvent?): Boolean {
        if (ev != null) {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    findViewById<com.shuaib.classmate.ui.FrostedGlassBackdropView>(R.id.classmate_home_blur_backdrop)?.notifyScroll()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    findViewById<com.shuaib.classmate.ui.FrostedGlassBackdropView>(R.id.classmate_home_blur_backdrop)?.postDelayed({
                        findViewById<com.shuaib.classmate.ui.FrostedGlassBackdropView>(R.id.classmate_home_blur_backdrop)?.invalidateBackdrop()
                    }, 50L)
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    companion object {
        private var sessionNotificationOfferShown = false
    }

    private var notificationOfferShown: Boolean
        get() = sessionNotificationOfferShown
        set(value) { sessionNotificationOfferShown = value }

    private fun requestNotificationPermissionIfNeeded(force: Boolean = false): Boolean {
        if (!force && notificationOfferShown) return false
        if (isFinishing || isDestroyed) return false

        val osPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val osNotificationsOn = androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
        val prefs = AppPreferences(this)

        // If the user already granted notification permission at the OS level and the channel is active,
        // keep in-app preference in sync and never re-prompt (e.g. after Dark/Light theme recreation).
        if (osPermissionGranted && osNotificationsOn && !notificationChannelDisabled()) {
            if (!prefs.isNotificationsEnabled()) {
                prefs.setNotificationsEnabled(true)
            }
            registerFcmToken()
            return false
        }

        if (notificationsEnabled()) {
            registerFcmToken()
            return false
        }
        val isAndroid13Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        if (isAndroid13Plus) {
            val notGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

            if (notGranted) {
                notificationOfferShown = true
                val hasPreviouslyRequested = prefs.hasRequestedNotificationPermission()
                val isPermanentlyDenied = hasPreviouslyRequested &&
                        !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

                if (isPermanentlyDenied) {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle("Enable Notifications")
                        .setMessage("Notifications are disabled for ClassMate. Allow notifications in system settings to receive routine changes, notices, and class updates.")
                        .setPositiveButton("Open Settings") { _, _ -> openNotificationSettings() }
                        .setNegativeButton("Later") { _, _ ->
                            com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this)
                        }
                        .show()
                } else {
                    prefs.setHasRequestedNotificationPermission(true)
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                return true
            }
        }

        if (!notificationsEnabled()) {
            notificationOfferShown = true
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Stay updated")
                .setMessage("Enable notifications for notices, class changes, blood requests and app updates.")
                .setPositiveButton("Enable") { _, _ -> enableNotificationsFromProfile() }
                .setNegativeButton("Later") { _, _ ->
                    com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this)
                }
                .show()
            return true
        }

        return false
    }

    private fun offerNotificationPermission(): Boolean = requestNotificationPermissionIfNeeded()

    private fun registerFcmToken() {



        if (!AppPreferences(this).isNotificationsEnabled() || !androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) return



        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return



        if(notificationRegistrationBusy) return



        notificationRegistrationBusy=true



        FirebaseMessaging.getInstance().token.addOnFailureListener {



            notificationRegistrationBusy=false



            findViewById<TextView>(R.id.tvNotificationStatus)?.text="Could not connect. Tap to retry."



        }.addOnSuccessListener { token ->



            if (token.isNotBlank() && ClassMateAuthApi.hasSavedSession()) {



                lifecycleScope.launch {



                    runCatching {



                        if(AppPreferences(this@ClassMateAuthActivity).isNotificationsEnabled()) {



                            ClassMateAuthApi.registerDeviceToken(token)



                            if(!AppPreferences(this@ClassMateAuthActivity).isNotificationsEnabled()) ClassMateAuthApi.unregisterDeviceToken(token)



                        }



                    }



                        .onFailure { findViewById<TextView>(R.id.tvNotificationStatus)?.text="Could not connect. Tap to retry." }



                        .onSuccess { findViewById<TextView>(R.id.tvNotificationStatus)?.text="Notices and academic updates" }



                    notificationRegistrationBusy=false



                }



            } else notificationRegistrationBusy=false



        }



    }



    private var notificationRegistrationBusy=false



    private fun enableNotificationsFromProfile() {
        AppPreferences(this).setNotificationsEnabled(true)
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            val asked=AppPreferences(this).hasRequestedNotificationPermission()
            if(asked && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openNotificationSettings()
            else { AppPreferences(this).setHasRequestedNotificationPermission(true); notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        } else if(!notificationsEnabled()) openNotificationSettings()
        else { registerFcmToken(); com.shuaib.classmate.update.UpdateCoordinator.promptOnOpen(this) }
    }







    private fun showDepartments() {



        runAction("Loading departments") {



            val departments = ClassMateAuthApi.rows(



                "departments", "select=id,name,code,email_prefix,session_offset&is_active=eq.true&order=name"



            )



            if (departments.length() == 0) error("No active departments")



            val names = Array(departments.length()) { departments.getJSONObject(it).getString("name") }



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle("Select department")



                .setItems(names) { _, which -> onboard(departments.getJSONObject(which)) }



                .show()



        }



    }







    private fun onboard(department: JSONObject) {



        val id = department.getString("id")



        if (!department.isNull("email_prefix")) {



            AlertDialog.Builder(this).setTitle("Confirm department")



                .setMessage("Use ${department.getString("name")}? Your student ID, session, and batch will be calculated by the server from your university email.")



                .setPositiveButton("Continue") { _, _ ->



                    runAction("Completing onboarding") {



                        ClassMateAuthApi.rpc("complete_student_onboarding",



                            JSONObject().put("selected_department", id))



                        loadProfile()



                    }



                }.setNegativeButton("Cancel", null).show()



        } else {



            form("Manual department request", listOf("Student ID", "Running batch", "Academic session (e.g. 24-25)")) { values ->



                runAction("Submitting for verification") {



                    ClassMateAuthApi.rpc("complete_student_onboarding", JSONObject()



                        .put("selected_department", id)



                        .put("entered_student_id", values[0])



                        .put("entered_batch_number", values[1].toInt())



                        .put("entered_session", ClassMateAcademicSession.end(values[2])))



                    loadProfile()



                }



            }



        }



    }







    private fun readRows(table: String, query: String, forCurrentBatch: Boolean = false) {



        val targetResult = resultView



        val targetStatus = status



        val targetCards = if (forCurrentBatch) academicCards else null



        val batchAtRequest = selectedBatchId



        val title = when (table) {



            "routine_slots" -> "timetable"



            "semester_courses" -> "courses"



            "file_metadata" -> "library"



            "class_changes" -> "class changes"



            "bus_schedules" -> "bus schedule"



            else -> table



        }



        runAction("Loading $title") {



            val scopedQuery = if (forCurrentBatch) {



                check(selectedBatchId.isNotBlank()) { "Select a batch first" }



                when (table) {



                    "notices", "file_metadata", "class_changes" -> "$query&batch_id=eq.$selectedBatchId"



                    "semester_courses", "routine_slots" -> {



                        val semesters = ClassMateAuthApi.rows("semesters",



                            "select=id&batch_id=eq.$selectedBatchId&status=eq.active&limit=1")



                        if (semesters.length() == 0) "$query&id=eq.00000000-0000-0000-0000-000000000000"



                        else if (table == "semester_courses")



                            "$query&semester_id=eq.${semesters.getJSONObject(0).getString("id")}" 



                        else {



                            val courses = ClassMateAuthApi.rows("semester_courses",



                                "select=id&semester_id=eq.${semesters.getJSONObject(0).getString("id")}")



                            val ids = (0 until courses.length()).map { courses.getJSONObject(it).getString("id") }



                            if (ids.isEmpty()) "$query&id=eq.00000000-0000-0000-0000-000000000000"



                            else "$query&semester_course_id=in.(${ids.joinToString(",")})"



                        }



                    }



                    else -> query



                }



            } else query



            val rows = ClassMateAuthApi.rows(table, scopedQuery)



            if (forCurrentBatch && (!homeShown || selectedBatchId != batchAtRequest ||



                    targetCards !== academicCards)) return@runAction



            val emptyMessage = when (table) {



                "notices" -> "No notices yet."



                "routine_slots" -> "No timetable is published yet."



                "semester_courses" -> "No courses are published yet."



                "file_metadata" -> "No academic files yet."



                "class_changes" -> "No class changes yet."



                "bus_schedules" -> "No bus schedule is available yet."



                else -> "No $table visible to this account."



            }



            if (forCurrentBatch && table in setOf("notices", "routine_slots", "semester_courses",



                    "file_metadata", "class_changes")) {



                targetResult.text = if (rows.length() == 0) emptyMessage else ""



                renderAcademicCards(table, rows, targetCards!!)



            } else targetResult.text = if (rows.length() == 0) emptyMessage



                else formatAcademicRows(table, rows)



            targetStatus.text = ""



            targetStatus.visibility = View.GONE



        }



    }







    private suspend fun renderAcademicCards(table: String, rows: JSONArray, target: LinearLayout) {



        target.removeAllViews()



        val courseNames = if (table == "routine_slots" || table == "semester_courses") {



            val courses = ClassMateCourses.catalog(selectedBatchId)



            (0 until courses.length()).associate { i ->



                val course = courses.getJSONObject(i)



                course.getString("id") to "${course.getString("course_code")} · ${course.getString("course_title")}"



            }



        } else emptyMap()



        val offeringNames = if (table == "routine_slots") {



            val offerings = ClassMateAuthApi.rows("semester_courses", "select=id,course_id")



            (0 until offerings.length()).associate { i ->



                val offering = offerings.getJSONObject(i)



                offering.getString("id") to (courseNames[offering.getString("course_id")] ?: "Course")



            }



        } else emptyMap()



        for (i in 0 until rows.length()) {



            val row = rows.getJSONObject(i)



            val heading = when (table) {



                "notices", "file_metadata" -> row.optString("title")



                "routine_slots" -> offeringNames[row.optString("semester_course_id")] ?: "Class"



                "semester_courses" -> courseNames[row.optString("course_id")] ?: "Course"



                else -> row.optString("kind").replace('_', ' ').replaceFirstChar { it.uppercase() }



            }



            val detail = when (table) {



                "notices" -> row.optString("body")



                "file_metadata" -> "${row.optString("file_type")} · ${row.optLong("size_bytes") / 1024} KB"



                "routine_slots" -> "${row.optString("start_time").take(5)}–${row.optString("end_time").take(5)}" +



                    " · ${row.optString("room")} · ${row.optString("type")}" 



                "class_changes" -> "${row.optString("effective_date")} · ${row.optString("details")}" 



                else -> "Current semester"



            }



            val card = MaterialCardView(this).apply {



                radius = 20 * resources.displayMetrics.density



                cardElevation = 2 * resources.displayMetrics.density



                setCardBackgroundColor(ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_surface))



                strokeColor = ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_border)



                strokeWidth = (resources.displayMetrics.density).toInt()



                val margin = (8 * resources.displayMetrics.density).toInt()



                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,



                    ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, margin, 0, margin) }



            }



            val body = LinearLayout(this).apply {



                orientation = LinearLayout.VERTICAL



                val padding = (18 * resources.displayMetrics.density).toInt()



                setPadding(padding, padding, padding, padding)



            }



            body.addView(TextView(this).apply {



                text = heading



                textSize = 17f



                setTextColor(ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_text_primary))



                setTypeface(null, android.graphics.Typeface.BOLD)



            })



            body.addView(TextView(this).apply {



                text = detail



                textSize = 14f



                setTextColor(ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_text_secondary))



            })



            card.addView(body)



            if (table == "file_metadata") card.setOnClickListener {



                runAction("Opening protected file") {



                    startActivity(Intent(Intent.ACTION_VIEW,



                        Uri.parse(ClassMateAuthApi.signedResource(row.getString("id")))))



                }



            }



            target.addView(card)



        }



    }







    private suspend fun formatAcademicRows(table: String, rows: JSONArray): String {



        val courseNames = if (table == "semester_courses" || table == "routine_slots") {



            val courses = ClassMateAuthApi.rows("courses",



                "select=id,course_code,course_title&order=course_code")



            (0 until courses.length()).associate { i ->



                val course = courses.getJSONObject(i)



                course.getString("id") to



                    "${course.getString("course_code")} · ${course.getString("course_title")}"



            }



        } else emptyMap()



        if (table == "semester_courses") {



            return buildString {



                appendLine("${rows.length()} active course(s)")



                for (i in 0 until rows.length()) {



                    val row = rows.getJSONObject(i)



                    appendLine("\n${courseNames[row.optString("course_id")] ?: "Course"}")



                }



            }



        }



        val routineCourseNames = if (table == "routine_slots") {



            val semesterCourses = ClassMateAuthApi.rows("semester_courses", "select=id,course_id")



            (0 until semesterCourses.length()).associate { i ->



                val offering = semesterCourses.getJSONObject(i)



                offering.getString("id") to



                    (courseNames[offering.getString("course_id")] ?: "Course")



            }



        } else emptyMap()



        if (table !in setOf("notices", "class_changes", "routine_slots", "bus_schedules", "file_metadata"))



            return rows.pretty(40)



        return buildString {



            appendLine("${rows.length()} visible item(s)")



            for (i in 0 until rows.length()) {



                val row = rows.getJSONObject(i)



                appendLine()



                when (table) {



                    "notices" -> {



                        appendLine(row.optString("title"))



                        appendLine(row.optString("body"))



                        appendLine(row.optString("published_at").replace('T', ' ').take(16))



                    }



                    "class_changes" -> {



                        appendLine("${row.optString("kind").replace('_', ' ')} · ${row.optString("effective_date")}")



                        appendLine(row.optString("details"))



                    }



                    "routine_slots" -> {



                        val day = arrayOf("Sunday", "Monday", "Tuesday", "Wednesday",



                            "Thursday", "Friday", "Saturday")



                        appendLine("${day.getOrElse(row.optInt("day_of_week", -1)) { "Day" }} · " +



                            "${row.optString("start_time").take(5)}–${row.optString("end_time").take(5)}")



                        appendLine(routineCourseNames[row.optString("semester_course_id")] ?: "Course")



                        appendLine("${row.optString("type")} · ${row.optString("room")}")



                    }



                    "bus_schedules" -> {



                        appendLine("${row.optString("route_name")} · ${row.optString("departure_time")}")



                        appendLine("${row.optString("origin")} → ${row.optString("destination")}")



                    }



                    "file_metadata" -> {



                        appendLine(row.optString("title"))



                        appendLine("${row.optString("file_type")} · ${row.optLong("size_bytes") / 1024} KB")



                    }



                }



            }



        }



    }







    private fun showFiles() {



        runAction("Loading files") {



            val rows = ClassMateAuthApi.rows("file_metadata",



                "select=id,title,file_type,size_bytes,created_at&status=eq.active&batch_id=eq.$selectedBatchId&order=created_at.desc&limit=50")



            resultView.text = if (rows.length() == 0) "No files visible to this account." else rows.pretty(50)



            if (rows.length() > 0) {



                val titles = Array(rows.length()) { rows.getJSONObject(it).optString("title") }



                AlertDialog.Builder(this@ClassMateAuthActivity).setTitle("Open protected file")



                    .setItems(titles) { _, which ->



                        val id = rows.getJSONObject(which).getString("id")



                        runAction("Getting signed link") {



                            val url = ClassMateAuthApi.signedResource(id)



                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))



                        }



                    }.show()



            }



        }



    }







    private fun chooseBatch(onSelected: (String) -> Unit) {



        if (selectedBatchId.isNotBlank()) {



            onSelected(selectedBatchId)



            return



        }



        runAction("Loading available batches") {



            val batches = ClassMateAuthApi.rows("batches",



                "select=id,batch_number,academic_session,department_id&is_active=eq.true&order=batch_number")



            if (batches.length() == 0) error("No active batch is visible to this account")



            val departments = ClassMateAuthApi.rows("departments", "select=id,code")



            val codes = (0 until departments.length()).associate { i ->



                departments.getJSONObject(i).getString("id") to



                    departments.getJSONObject(i).getString("code").uppercase()



            }



            val labels = Array(batches.length()) { i ->



                val batch = batches.getJSONObject(i)



                "${codes[batch.getString("department_id")] ?: "Department"} batch " +



                    "${batch.getInt("batch_number")} · session ${ClassMateAcademicSession.format(batch.getInt("academic_session"))}"



            }



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle("Choose batch")



                .setItems(labels) { _, index ->



                    onSelected(batches.getJSONObject(index).getString("id"))



                }.show()



        }



    }







    private fun chooseActiveCourse(batchId: String, onSelected: (String) -> Unit) {



        runAction("Loading active courses") {



            val semesters = ClassMateAuthApi.rows("semesters",



                "select=id&batch_id=eq.$batchId&status=eq.active&limit=1")



            if (semesters.length() == 0) error("This batch has no active semester")



            val semesterId = semesters.getJSONObject(0).getString("id")



            val semesterCourses = ClassMateAuthApi.rows("semester_courses",



                "select=id,course_id&semester_id=eq.$semesterId")



            val available = if (profile?.optString("role") == "teacher") {



                val assignments = ClassMateAuthApi.rows("teacher_course_assignments",



                    "select=semester_course_id&teacher_id=eq.$userId&active=eq.true")



                val assignedIds = (0 until assignments.length()).map { i ->



                    assignments.getJSONObject(i).getString("semester_course_id")



                }.toSet()



                (0 until semesterCourses.length()).map { semesterCourses.getJSONObject(it) }



                    .filter { it.getString("id") in assignedIds }



            } else (0 until semesterCourses.length()).map { semesterCourses.getJSONObject(it) }



            if (available.isEmpty()) error("No assigned active course is available")



            val courses = ClassMateCourses.catalog(selectedBatchId)



            val names = (0 until courses.length()).associate { i ->



                val course = courses.getJSONObject(i)



                course.getString("id") to



                    "${course.getString("course_code")} · ${course.getString("course_title")}"



            }



            val labels = available.map { names[it.getString("course_id")] ?: "Course" }.toTypedArray()



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle("Choose active course")



                .setItems(labels) { _, index -> onSelected(available[index].getString("id")) }



                .show()



        }



    }







    private val publishLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->



        if (result.resultCode == RESULT_OK && homeShown) {



            val createdJson = result.data?.getStringExtra("created_notice")?.let { raw ->



                runCatching { JSONObject(raw) }.getOrNull()



            }



            if (createdJson != null) {



                academicScreens.onNoticeCreated(createdJson)



                if (selectedTab != R.id.nav_notices) {



                    selectedTab = R.id.nav_notices



                    findViewById<GlassBottomNavView>(R.id.classmate_home_nav).selectedItemId = R.id.nav_notices



                }



            } else {



                academicScreens.invalidateLibrary()



                academicScreens.invalidateNotices()



                ClassMateAcademicCache.invalidateSchedules(this, userId, selectedBatchId)



                renderHomeTab(selectedTab)
                maybeTriggerSpotlightTour()

            }



        }



    }



    private val aiLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->



        if(result.resultCode==RESULT_OK && homeShown) {



            academicScreens.invalidateLibrary()



            academicScreens.invalidateNotices()



            ClassMateAcademicCache.invalidateSchedules(this,userId,selectedBatchId)



            renderHomeTab(selectedTab)



        }



    }



    private fun openPublishPage(upload: Boolean) = chooseBatch { batchId ->



        publishLauncher.launch(Intent(this, ClassMatePublishActivity::class.java)



            .putExtra("batch_id", batchId).putExtra("batch_label", selectedBatchLabel)



            .putExtra("role", profile?.optString("role")).putExtra("profile_id", userId)



            .putExtra("upload", upload))



    }



    private fun openFileEditor(file: JSONObject) {



        publishLauncher.launch(Intent(this, ClassMatePublishActivity::class.java)



            .putExtra("batch_id", selectedBatchId).putExtra("batch_label", selectedBatchLabel).putExtra("role", profile?.optString("role"))



            .putExtra("profile_id", userId).putExtra("upload", true).putExtra("resource", file.toString()))



    }



    private fun showNoticeForm() = openPublishPage(false)



    private fun showUploadForm() = openPublishPage(true)







    private fun showClassChangeForm() {



        chooseBatch { batchId -> chooseActiveCourse(batchId) { courseId ->



            val kinds = arrayOf("Cancel a class", "Reschedule", "Change room", "Change time")



            val codes = arrayOf("cancelled", "rescheduled", "room_changed", "time_changed")



            AlertDialog.Builder(this).setTitle("Class change")



                .setItems(kinds) { _, kind ->



                    if (kind == 0) {



                        AlertDialog.Builder(this).setTitle("When is the class cancelled?")



                            .setItems(arrayOf("Today", "Tomorrow")) { _, day ->



                                runAction("Posting cancellation") {



                                    ClassMateAuthApi.rpc("post_cancellation_notice", JSONObject()



                                        .put("target_batch", batchId).put("target_course", courseId)



                                        .put("change_date", LocalDate.now().plusDays(day.toLong()).toString()))



                                    selectedTab = R.id.nav_notices



                                    renderHomeTab(selectedTab)



                                }



                            }.show()



                    } else {



                        val today = LocalDate.now()



                        android.app.DatePickerDialog(this, { _, year, month, day ->



                            val date = LocalDate.of(year, month + 1, day)



                            form(kinds[kind], listOf("What changed?")) { values ->



                                if (values[0].isBlank()) {



                                    Toast.makeText(this, "Describe the change", Toast.LENGTH_SHORT).show()



                                } else runAction("Posting class change") {



                                    ClassMateAuthApi.rpc("post_class_change", JSONObject()



                                        .put("target_batch", batchId).put("target_course", courseId)



                                        .put("change_kind", codes[kind])



                                        .put("change_date", date.toString())



                                        .put("change_details", values[0]))



                                    resultView.text = "Class change posted."



                                }



                            }



                        }, today.year, today.monthValue - 1, today.dayOfMonth).show()



                    }



                }



                .show()



        } }



    }







    private fun showManageMenu(section: String = "Manage", selected: List<Int>? = null) {



        val actions = arrayOf("View departments", "View batches", "View pending users",



            "Create department", "Create batch", "Approve student", "Reject student",



            "Assign CR", "Revoke CR", "Publish semester", "Configure department",



            "Allowlist teacher", "Assign teacher to course", "Clone semester",



            "View semesters", "View courses", "View roster", "View teacher assignments",



            "Create course", "Add semester course", "Add routine slot", "Save bus schedule")



        val options = selected?.map { actions[it] }?.toTypedArray() ?: actions



        AlertDialog.Builder(this).setTitle(section).setItems(options) { _, optionIndex ->



            val index = selected?.get(optionIndex) ?: optionIndex



            when (index) {



                0 -> showManageRecords("Departments", "departments",



                    "select=name,code,is_active,email_prefix,session_offset&order=name") {



                    "${it.optString("name")} · ${it.optString("code").uppercase()}" to



                        if (it.optBoolean("is_active")) "Active" else "Inactive"



                }



                1 -> showManageRecords("Batches", "batches",



                    "select=batch_number,academic_session,is_active&order=batch_number") {



                    "Batch ${it.optInt("batch_number")}" to



                        "Session ${ClassMateAcademicSession.format(it.optInt("academic_session"))} · ${if (it.optBoolean("is_active")) "Active" else "Inactive"}"



                }



                2 -> showManageRecords("Pending students", "profiles",



                    "select=full_name,email,student_id,verification_status&verification_status=eq.pending") {



                    it.optString("full_name").ifBlank { it.optString("email") } to



                        "${it.optString("email")} · ${it.optString("student_id")}"



                }



                3 -> adminForm("Create department", "create_department", listOf("Name", "Code"),



                    listOf("target_name", "target_code"))



                4 -> pickRow("departments", "select=id,name&is_active=eq.true&order=name",



                    "Choose department", { it.optString("name") }) { department ->



                    form("Create batch in ${department.optString("name")}",



                        listOf("Batch number", "Academic session (e.g. 24-25)", "Running semester (1-8, optional)")) { values ->



                        runAction("Creating batch") {



                            ClassMateAuthApi.rpc("create_batch", JSONObject()



                                .put("target_department", department.getString("id"))



                                .put("target_batch_number", values[0].toInt())



                                .put("target_session", ClassMateAcademicSession.end(values[1]))



                                .put("target_initial_semester", values.getOrNull(2)?.toIntOrNull() ?: JSONObject.NULL))



                            renderHomeTab(R.id.nav_manage)



                        }



                    }



                }



                5 -> pickRow("profiles", "select=id,email,student_id,academic_session,department_id&verification_status=eq.pending",



                    "Choose pending student", { it.optString("email") }) { student ->



                    pickRow("batches", "select=id,batch_number,academic_session&department_id=eq.${student.getString("department_id")}&is_active=eq.true",



                        "Choose verified batch", { "Batch ${it.optInt("batch_number")} · Session ${ClassMateAcademicSession.format(it.optInt("academic_session"))}" }) { batch ->



                        form("Approve ${student.optString("email")}", listOf("Student ID", "Session"),



                            listOf(student.optString("student_id"), ClassMateAcademicSession.format(batch.optString("academic_session")))) { values ->



                            runAction("Approving student") {



                                ClassMateAuthApi.rpc("approve_student_profile", JSONObject()



                                    .put("target_profile", student.getString("id"))



                                    .put("corrected_student_id", values[0])



                                    .put("target_batch", batch.getString("id"))



                                    .put("corrected_session", ClassMateAcademicSession.end(values[1])))



                                resultView.text = "Student approved."



                            }



                        }



                    }



                }



                6 -> pickRow("profiles", "select=id,email&verification_status=eq.pending",



                    "Choose pending student", { it.optString("email") }) { student ->



                    form("Reject ${student.optString("email")}", listOf("Reason")) { values ->



                        runAction("Rejecting student") {



                            ClassMateAuthApi.rpc("reject_student_profile", JSONObject()



                                .put("target_profile", student.getString("id"))



                                .put("reason", values[0]))



                            resultView.text = "Student rejected."



                        }



                    }



                }



                7 -> pickRow("profiles", "select=id,email,batch_id&role=eq.student&verification_status=eq.active",



                    "Choose student", { it.optString("email") }) { student ->



                    AlertDialog.Builder(this).setTitle("Assign ${student.optString("email")} as CR")



                        .setItems(arrayOf("Until revoked", "For 30 days", "For 90 days")) { _, duration ->



                            val expiry = when (duration) {



                                1 -> java.time.Instant.now().plus(30, java.time.temporal.ChronoUnit.DAYS).toString()



                                2 -> java.time.Instant.now().plus(90, java.time.temporal.ChronoUnit.DAYS).toString()



                                else -> null



                            }



                            runAction("Assigning CR") {



                                ClassMateAuthApi.rpc("assign_cr", JSONObject()



                                    .put("target_profile", student.getString("id"))



                                    .put("target_batch", student.getString("batch_id"))



                                    .put("valid_until", expiry ?: JSONObject.NULL))



                                resultView.text = "CR access assigned to ${student.optString("email")}."



                            }



                        }.show()



                }



                8 -> pickRow("profiles", "select=id,email&is_cr=eq.true", "Choose CR",



                    { it.optString("email") }) { student ->



                    runAction("Revoking CR") {



                        ClassMateAuthApi.rpc("revoke_cr", JSONObject()



                            .put("target_profile", student.getString("id")))



                        resultView.text = "CR access revoked."



                    }



                }



                9 -> pickRow("semesters", "select=id,semester_number&batch_id=eq.$selectedBatchId&status=eq.not_started",



                    "Choose semester to publish", { "Semester ${it.optInt("semester_number")}" }) { semester ->



                    AlertDialog.Builder(this).setTitle("Publish semester ${semester.optInt("semester_number")}")



                        .setMessage("This activates the semester for its batch and completes the previous active semester.")



                        .setPositiveButton("Publish") { _, _ ->



                            runAction("Publishing semester") {



                                ClassMateAuthApi.rpc("publish_semester", JSONObject()



                                    .put("target_semester", semester.getString("id")))



                                resultView.text = "Semester ${semester.optInt("semester_number")} is now active."



                                renderHomeTab(R.id.nav_manage)



                            }



                        }.setNegativeButton("Cancel", null).show()



                }



                10 -> pickRow("departments", "select=id,name,email_prefix,session_offset,is_active&order=name",



                    "Choose department", { it.optString("name") }) { department ->



                    form("Configure ${department.optString("name")}",



                        listOf("Email prefix (optional)", "Session offset (optional)"),



                        listOf(department.optString("email_prefix").takeUnless { it == "null" }.orEmpty(),



                            department.optString("session_offset").takeUnless { it == "null" }.orEmpty())) { v ->



                        AlertDialog.Builder(this).setTitle("Department status")



                            .setItems(arrayOf("Active", "Inactive")) { _, selectedStatus ->



                                runAction("Configuring department") {



                                    ClassMateAuthApi.rpc("configure_department", JSONObject()



                                        .put("target_department", department.getString("id"))



                                        .put("target_prefix", v[0])



                                        .put("target_offset", v[1].toIntOrNull() ?: JSONObject.NULL)



                                        .put("target_active", selectedStatus == 0))



                                    renderHomeTab(R.id.nav_manage)



                                }



                            }.show()



                    }



                }



                11 -> pickRow("departments", "select=id,name&order=name", "Choose department",



                    { it.optString("name") }) { department ->



                    form("Teacher sign-in email", listOf("University email or Gmail")) { v ->



                        AlertDialog.Builder(this).setTitle("Teacher access")



                            .setItems(arrayOf("Allow teacher", "Remove access")) { _, choice ->



                                runAction("Updating teacher access") {



                                    ClassMateAuthApi.rpc("set_teacher_allowlist", JSONObject()



                                        .put("target_email", v[0])



                                        .put("target_department", department.getString("id"))



                                        .put("target_active", choice == 0))



                                    resultView.text = "Teacher access updated."



                                }



                            }.show()



                    }



                }



                12 -> pickRow("profiles",



                    "select=id,full_name,email&role=eq.teacher&verification_status=eq.active&order=full_name",



                    "Choose teacher", { it.optString("full_name").ifBlank { it.optString("email") } }) { teacher ->



                    chooseActiveCourse(selectedBatchId) { courseId ->



                        runAction("Assigning teacher") {



                            ClassMateAuthApi.rpc("assign_teacher_to_course", JSONObject()



                                .put("target_teacher", teacher.getString("id"))



                                .put("target_semester_course", courseId))



                            renderHomeTab(R.id.nav_manage)



                        }



                    }



                }



                13 -> pickRow("semesters",



                    "select=id,semester_number,status&batch_id=eq.$selectedBatchId&status=in.(active,completed)&order=semester_number",



                    "Copy from semester", { "Semester ${it.optInt("semester_number")} · ${it.optString("status")}" }) { source ->



                    pickRow("semesters",



                        "select=id,semester_number&batch_id=eq.$selectedBatchId&status=eq.not_started&order=semester_number",



                        "Copy into draft semester", { "Semester ${it.optInt("semester_number")}" }) { target ->



                        AlertDialog.Builder(this).setTitle("Copy semester plan?")



                            .setMessage("Copy courses, timetable periods, and teacher assignments into semester ${target.optInt("semester_number")}. The destination must be empty.")



                            .setPositiveButton("Copy") { _, _ -> runAction("Cloning semester") {



                                ClassMateAuthApi.rpcText("clone_semester", JSONObject()



                                    .put("from_id", source.getString("id"))



                                    .put("to_id", target.getString("id")))



                                resultView.text = "Semester plan copied."



                            } }.setNegativeButton("Cancel", null).show()



                    }



                }



                14 -> showManageRecords("Semesters", "semesters",



                    "select=semester_number,status&batch_id=eq.$selectedBatchId&order=semester_number") {



                    "Semester ${it.optInt("semester_number")}" to it.optString("status").replace('_', ' ')



                }



                15 -> renderHomeTab(R.id.nav_manage)



                16 -> showManageRecords("People", "profiles",



                    "select=full_name,email,role,verification_status,is_cr&order=email") {



                    it.optString("full_name").ifBlank { it.optString("email") } to



                        "${it.optString("role")}${if (it.optBoolean("is_cr")) " · CR" else ""} · ${it.optString("verification_status")}" 



                }



                17 -> showTeacherAssignments()



                18, 19 -> showAddBatchCourse()



                20 -> openPeriodEditor()



                21 -> showBusScheduleManager()



            }



        }.show()



    }







    private fun adminForm(title: String, rpc: String, labels: List<String>,



                          keys: List<String>, numeric: Set<Int> = emptySet()) {



        form(title, labels) { values ->



            runAction(title) {



                val args = JSONObject()



                values.forEachIndexed { index, value ->



                    args.put(keys[index], if (value.isBlank()) JSONObject.NULL



                        else if (index in numeric) value.toInt() else value)



                }



                ClassMateAuthApi.rpc(rpc, args)



                resultView.text = "$title saved."



            }



        }



    }







    private fun showManageRecords(title: String, table: String, query: String,



                                  display: (JSONObject) -> Pair<String, String>) {



        runAction("Loading $title") {



            val rows = ClassMateAuthApi.rows(table, query)



            if (rows.length() == 0) error("No $title available")



            val descriptions = (0 until rows.length()).map { display(rows.getJSONObject(it)) }



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle(title)



                .setItems(descriptions.map { (name, detail) -> "$name\n$detail" }.toTypedArray()) {



                    _, position ->



                    val (name, detail) = descriptions[position]



                    AlertDialog.Builder(this@ClassMateAuthActivity).setTitle(name)



                        .setMessage(detail).setPositiveButton("Done", null).show()



                }.setNegativeButton("Close", null).show()



        }



    }







    private fun showTeacherAssignments() {



        runAction("Loading teacher assignments") {



            val assignments = ClassMateAuthApi.rows("teacher_course_assignments",



                "select=teacher_id,semester_course_id&active=eq.true&limit=100")



            val people = ClassMateAuthApi.rows("profiles", "select=id,full_name,email&role=eq.teacher")



            val offerings = ClassMateAuthApi.rows("semester_courses", "select=id,course_id")



            val courses = ClassMateCourses.catalog(selectedBatchId)



            val teachersById = (0 until people.length()).associate { i ->



                people.getJSONObject(i).let { it.optString("id") to



                    it.optString("full_name").ifBlank { it.optString("email") } }



            }



            val offeringsById = (0 until offerings.length()).associate { i ->



                offerings.getJSONObject(i).let { it.optString("id") to it.optString("course_id") }



            }



            val coursesById = (0 until courses.length()).associate { i ->



                courses.getJSONObject(i).let { it.optString("id") to



                    "${it.optString("course_code")} · ${it.optString("course_title")}" }



            }



            val labels = (0 until assignments.length()).map { i ->



                assignments.getJSONObject(i).let { a ->



                    "${teachersById[a.optString("teacher_id")] ?: "Teacher"}\n" +



                        (offeringsById[a.optString("semester_course_id")]?.let { coursesById[it] }



                            ?: "Course")



                }



            }



            if (labels.isEmpty()) error("No teacher assignments yet")



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle("Teacher assignments")



                .setItems(labels.toTypedArray(), null).setPositiveButton("Done", null).show()



        }



    }







    private fun showBusScheduleManager() {



        AlertDialog.Builder(this).setTitle("Bus schedule")



            .setItems(arrayOf("Add a route", "Edit a route")) { _, choice ->



                if (choice == 0) showBusScheduleDialog(null)



                else pickRow("bus_schedules",



                    "select=id,route_name,departure_time,origin,destination,weekdays,notes,active&order=departure_time",



                    "Choose route", { "${it.optString("route_name")} · ${it.optString("departure_time").take(5)}" }) {



                    showBusScheduleDialog(it)



                }



            }.show()



    }







    private val busEditorLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->



        if (result.resultCode == RESULT_OK) {



            ClassMateAcademicCache.invalidateSchedules(this, userId, selectedBatchId)



            if (homeShown) renderHomeTab(selectedTab)



        }



    }



    private fun showBusScheduleDialog(existing: JSONObject?,dayKind: String?=null) {



        busEditorLauncher.launch(Intent(this, ClassMateBusEditorActivity::class.java).putExtra("day_kind",dayKind).putExtra("profile_id", userId).putExtra("batch_id", selectedBatchId).apply { existing?.let { putExtra("bus", it.toString()) } })



    }







    private fun pickRow(table: String, query: String, title: String,



                        display: (JSONObject) -> String, onSelected: (JSONObject) -> Unit) {



        runAction("Loading $title") {



            val rows = ClassMateAuthApi.rows(table, query)



            if (rows.length() == 0) error("No matching records")



            val choices = Array(rows.length()) { display(rows.getJSONObject(it)) }



            AlertDialog.Builder(this@ClassMateAuthActivity).setTitle(title)



                .setItems(choices) { _, index -> onSelected(rows.getJSONObject(index)) }.show()



        }



    }







    private fun form(title: String, labels: List<String>, initial: List<String> = emptyList(),



                     submit: (List<String>) -> Unit) {



        val d = resources.displayMetrics.density



        val panel = LinearLayout(this).apply {



            orientation = LinearLayout.VERTICAL



            setPadding((22*d).toInt(), (8*d).toInt(), (22*d).toInt(), (8*d).toInt())



        }



        val fields = labels.mapIndexed { index, label ->



            EditText(this).apply {



                hint = label



                setText(initial.getOrNull(index) ?: "")



                setSingleLine(label != "Body")



                if (label.contains("email", true)) inputType = android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or



                    android.text.InputType.TYPE_CLASS_TEXT



                if (label.contains("number", true) ||



                    label.contains("offset", true)) inputType = android.text.InputType.TYPE_CLASS_NUMBER



                panel.addView(TextView(this@ClassMateAuthActivity).apply {



                    text = label



                    textSize = 12f



                    setTypeface(null, Typeface.BOLD)



                    setTextColor(getColor(R.color.cm_text_secondary))



                    setPadding(0, (12*d).toInt(), 0, 0)



                })



                panel.addView(this, ViewGroup.LayoutParams.MATCH_PARENT,



                    ViewGroup.LayoutParams.WRAP_CONTENT)



            }



        }



        AlertDialog.Builder(this).setTitle(title)



            .setView(ScrollView(this).apply { addView(panel) })



            .setPositiveButton("Save") { _, _ -> submit(fields.map { it.text.toString().trim() }) }



            .setNegativeButton("Cancel", null).show()



    }











    private fun runAction(label: String, action: suspend () -> Unit) {



        if (ClassMateAuthApi.accessToken == null && label != "Signing in") {



            status.visibility = View.VISIBLE



            status.text = "Sign in first."



            return



        }



        status.visibility = View.VISIBLE



        status.text = "$label…"



        lifecycleScope.launch {



            runCatching { action() }



                .onSuccess {



                    if (status.text == "$label…") status.text = "$label complete."



                    if (homeShown && selectedTab != R.id.nav_manage)



                        android.widget.Toast.makeText(this@ClassMateAuthActivity,



                            "$label complete.", android.widget.Toast.LENGTH_SHORT).show()



                }



                .onFailure {



                    authBusy = false



                    signInCardViews?.setLoading(false)



                    status.text = if(label=="Signing in" && teacherSignIn) "Teacher sign-in could not finish. Your Google email must be approved by an administrator and assigned to a course. Check your account or ask the administrator for help." else "$label failed: ${it.message}"



                    if (!homeShown && ClassMateAuthApi.accessToken != null) {



                        actions.removeAllViews()



                        welcomeUi?.action("Retry profile setup", parent = actions) {



                            runAction("Loading profile") { loadProfile() }



                        }



                        welcomeUi?.action("Use another edumail", false, actions) { signOut() }



                    }



                    if (homeShown)



                        android.widget.Toast.makeText(this@ClassMateAuthActivity,



                            status.text, android.widget.Toast.LENGTH_LONG).show()



                }



        }



    }







    private fun JSONArray.pretty(limit: Int): String = buildString {



        appendLine("${length()} visible record(s)")



        for (i in 0 until minOf(length(), limit)) appendLine(getJSONObject(i).toString(2))



    }







    private fun label(text: String, size: Float = 16f): TextView = TextView(this).also {



        it.text = text



        it.textSize = size



        it.setPadding(0, 8, 0, 8)



        content.addView(it)



    }







    private fun button(text: String, parent: LinearLayout = content, action: () -> Unit) {



        val margin = (7 * resources.displayMetrics.density).toInt()



        val padding = (18 * resources.displayMetrics.density).toInt()



        val card = MaterialCardView(this).apply {



            radius = 18 * resources.displayMetrics.density



            cardElevation = 2 * resources.displayMetrics.density



            setCardBackgroundColor(ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_surface))



            strokeColor = ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_border)



            strokeWidth = (resources.displayMetrics.density).toInt()



            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,



                ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(0, margin, 0, margin) }



            isClickable = true



            isFocusable = true



            setOnClickListener { action() }



        }



        card.addView(TextView(this).apply {



            this.text = text



            textSize = 16f



            setTextColor(ContextCompat.getColor(this@ClassMateAuthActivity, R.color.cm_text_primary))



            setTypeface(null, android.graphics.Typeface.BOLD)



            setPadding(padding, padding, padding, padding)



        })



        parent.addView(card)



    }





    private fun handleDeepLinkIntent(targetIntent: Intent?) {

        if (targetIntent?.getStringExtra("open_tab") == "transit" || targetIntent?.getStringExtra("tab") == "transit") {

            targetIntent.removeExtra("open_tab")

            targetIntent.removeExtra("tab")

            startActivity(Intent(this, ClassMateTransitActivity::class.java))

            return

        }

        val uri = targetIntent?.data ?: return
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val path = uri.path.orEmpty()
        val fragment = uri.fragment.orEmpty()

        val isWebMatch = (scheme == "https" || scheme == "http") &&
            (host == "classmatebd.vercel.app" || host.endsWith(".vercel.app") || host == "classmate.com" || host == "classmate-app.com")
        val isCustomScheme = scheme == "classmate"

        if (isWebMatch || isCustomScheme) {
            val queryFile = uri.getQueryParameter("file") ?: uri.getQueryParameter("id")
            val queryNotice = uri.getQueryParameter("notice")

            val noticeId = when {
                isCustomScheme && (host == "notice" || host == "n") -> {
                    path.removePrefix("/").split("?")[0].split("/")[0].trim().ifBlank { null }
                }
                isCustomScheme && path.startsWith("/n/") -> {
                    path.removePrefix("/n/").split("?")[0].split("/")[0].trim().ifBlank { null }
                }
                !queryNotice.isNullOrBlank() -> queryNotice.trim()
                path.startsWith("/n/") -> path.removePrefix("/n/").split("?")[0].split("/")[0].trim().ifBlank { null }
                path.startsWith("/notice/") -> path.removePrefix("/notice/").split("?")[0].split("/")[0].trim().ifBlank { null }
                fragment.startsWith("notices/") -> fragment.removePrefix("notices/").split("?")[0].trim().ifBlank { null }
                else -> null
            }

            if (!noticeId.isNullOrBlank()) {
                targetIntent.data = null
                selectHomeTab(R.id.nav_notices)
                window.decorView.postDelayed({
                    if (::academicScreens.isInitialized) {
                        academicScreens.openDirectNotice(noticeId)
                    }
                }, 400)
                return
            }



            val fileId = when {

                queryFile != null && queryFile.length == 36 -> queryFile

                path.startsWith("/r/") -> path.removePrefix("/r/").trim()

                fragment.startsWith("library/") -> fragment.removePrefix("library/").split("?")[0].trim()

                fragment.startsWith("courses/") -> fragment.removePrefix("courses/").split("?")[0].trim()

                fragment.contains("file=") -> {

                    fragment.substringAfter("file=").substringBefore("&").trim()

                }

                else -> null

            }



            if (!fileId.isNullOrBlank()) {

                targetIntent.data = null

                window.decorView.postDelayed({

                    if (::academicScreens.isInitialized) {

                        academicScreens.openDirectResource(fileId)

                    }

                }, 400)

            }

        }

    }

}



