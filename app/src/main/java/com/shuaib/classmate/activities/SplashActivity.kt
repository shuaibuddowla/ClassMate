package com.shuaib.classmate.activities

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import dagger.hilt.android.AndroidEntryPoint
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.shuaib.classmate.utils.AppContextManager
import com.shuaib.classmate.utils.AppPreferences
import com.shuaib.classmate.BuildConfig

@AndroidEntryPoint
class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private var hasNavigated = false
    private var isReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = AppPreferences(this)
        val isDark = prefs.isAppInDarkMode(this)

        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }

        // Instant Telegram-style zero-delay splash exit
        splashScreen.setOnExitAnimationListener { splashScreenView ->
            splashScreenView.remove()
        }

        val uri = intent.data
        if (uri != null && (uri.path?.startsWith("/c/") == true || uri.path?.startsWith("/card/") == true)) {
            isReady = true
            val nfcIntent = Intent(this, com.shuaib.classmate.nfc.NfcCardDispatcherActivity::class.java).apply {
                data = uri
                intent.extras?.let { putExtras(it) }
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            startActivity(nfcIntent)
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return
        }

        // Fast-path: jump straight into ClassMateAuthActivity on frame 0 without blocking on
        // redundant theme resets or synchronous init work (matches Telegram's zero-delay LaunchActivity).
        if (BuildConfig.CLASSMATE_AUTH_ENABLED) {
            isReady = true
            navigate(ClassMateAuthActivity::class.java)
            return
        }

        // Legacy Firebase routing keeps splash until route resolves
        splashScreen.setKeepOnScreenCondition { !isReady }
        AppContextManager.init(this)
        checkUserStatus()
    }

    private fun checkUserStatus() {
        if (BuildConfig.CLASSMATE_AUTH_ENABLED) {
            navigate(ClassMateAuthActivity::class.java)
            return
        }
        val auth = FirebaseAuth.getInstance()
        val prefs = AppPreferences(this)
        val currentUser = auth.currentUser

        if (!prefs.isOnboardingComplete()) {
            navigate(OnboardingActivity::class.java)
        } else if (currentUser != null) {
            if (BuildConfig.SUPABASE_URL.startsWith("https://") &&
                BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) {
                AppContextManager.attachUser(currentUser.uid)
                navigate(MainActivity::class.java)
            } else {
                fetchProfileAndRoute(currentUser.uid)
            }
        } else {
            navigate(LoginActivity::class.java)
        }
    }

    private fun fetchProfileAndRoute(uid: String) {
        val userRef = FirebaseFirestore.getInstance().collection("users").document(uid)

        val timeoutRunnable = Runnable {
            if (!hasNavigated) {
                AppContextManager.attachUser(uid)
                navigate(MainActivity::class.java)
            }
        }
        handler.postDelayed(timeoutRunnable, 3000)

        userRef.get(Source.CACHE)
            .addOnSuccessListener { cached ->
                if (cached.exists()) {
                    handler.removeCallbacks(timeoutRunnable)
                    routeFromProfile(cached, uid)
                } else {
                    fetchFromServer(userRef, uid, timeoutRunnable)
                }
            }
            .addOnFailureListener {
                fetchFromServer(userRef, uid, timeoutRunnable)
            }
    }

    private fun fetchFromServer(
        userRef: com.google.firebase.firestore.DocumentReference,
        uid: String,
        timeoutRunnable: Runnable
    ) {
        userRef.get(Source.SERVER)
            .addOnSuccessListener { doc ->
                handler.removeCallbacks(timeoutRunnable)
                if (doc.exists()) {
                    routeFromProfile(doc, uid)
                } else {
                    navigate(BatchSelectionActivity::class.java)
                }
            }
            .addOnFailureListener {
                handler.removeCallbacks(timeoutRunnable)
                AppContextManager.attachUser(uid)
                navigate(MainActivity::class.java)
            }
    }

    private fun routeFromProfile(document: DocumentSnapshot, uid: String) {
        try {
            val batchId = document.getString("batchId")?.trim() ?: ""
            if (batchId.isBlank()) {
                navigate(BatchSelectionActivity::class.java)
            } else {
                AppContextManager.resolveAndInitialize(uid, batchId) { _, _ ->
                    navigate(MainActivity::class.java)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("SplashActivity", "Error parsing profile: ${e.message}")
            navigate(BatchSelectionActivity::class.java)
        }
    }

    private fun navigate(destination: Class<*>) {
        if (hasNavigated || isFinishing) return
        hasNavigated = true
        isReady = true // Release system splash screen
        val navIntent = Intent(this, destination).apply {
            data = intent.data
            intent.extras?.let { putExtras(it) }
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        startActivity(navIntent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
