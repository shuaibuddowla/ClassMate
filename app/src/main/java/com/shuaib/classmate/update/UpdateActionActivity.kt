package com.shuaib.classmate.update

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shuaib.classmate.BuildConfig
import com.shuaib.classmate.databinding.DialogAppUpdateBinding
import com.shuaib.classmate.utils.AppPreferences
import kotlinx.coroutines.launch
import java.util.Locale

/** User-action bridge for update prompt, download progress, system confirmation, and permissions. */
class UpdateActionActivity : AppCompatActivity() {

    private val permissionResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT >= 26 && packageManager.canRequestPackageInstalls()) {
            checkAndPrompt()
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.action) {
            ACTION_CONFIRM -> {
                AppPreferences(this).setNeedsInstallerConfirmation(false)
                val confirmation = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra("confirmation", Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>("confirmation")
                if (confirmation != null) {
                    try {
                        startActivity(confirmation)
                    } catch (error: Exception) {
                        Toast.makeText(this, "Could not open Android installer", Toast.LENGTH_LONG).show()
                    }
                }
                finish()
            }
            ACTION_PERMISSION -> showPermissionExplanation()
            ACTION_MANDATORY -> checkAndPrompt(forceMandatory = true)
            else -> checkAndPrompt(forceMandatory = false)
        }
    }

    private fun checkAndPrompt(forceMandatory: Boolean = false) {
        val checkingDialog = AlertDialog.Builder(this)
            .setTitle("Checking for updates")
            .setMessage("Contacting ClassMate release server…")
            .setCancelable(false)
            .create()
        checkingDialog.show()

        lifecycleScope.launch {
            val result = runCatching { UpdateRepository(this@UpdateActionActivity).fetch() }
            checkingDialog.dismiss()
            if (isFinishing || isDestroyed) return@launch

            val metadata = result.getOrNull()
            if (metadata == null) {
                showResult("Unable to check for updates", result.exceptionOrNull()?.message ?: "Check your connection and try again.")
                return@launch
            }

            val installedCode = BuildConfig.VERSION_CODE.toLong()
            val isMandatory = forceMandatory || metadata.isMandatoryFor(installedCode)

            if (metadata.versionCode <= installedCode && !isMandatory) {
                showResult("You're up to date", "ClassMate ${BuildConfig.VERSION_NAME} is the latest version.")
                return@launch
            }

            if (isMandatory) {
                AppPreferences(this@UpdateActionActivity).setPendingMandatoryVersionCode(metadata.versionCode)
            }

            showUpdateDialog(metadata, isMandatory)
        }
    }

    private fun showUpdateDialog(metadata: UpdateMetadata, isMandatory: Boolean) {
        val binding = DialogAppUpdateBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(binding.root)
            .setCancelable(!isMandatory)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        if (isMandatory) {
            dialog.setCanceledOnTouchOutside(false)
            onBackPressedDispatcher.addCallback(this) {
                finishAffinity()
            }
        } else {
            dialog.setOnCancelListener { finish() }
        }

        binding.tvLocalVersionPill.text = "v${BuildConfig.VERSION_NAME}"
        binding.tvUpdateVersion.text = "v${metadata.versionName}"

        if (isMandatory) {
            binding.tvUpdateTitle.text = "Update Required"
            binding.tvUpdateSubtitle.text = "This version is no longer supported. Please update ClassMate to continue."
            binding.btnUpdateLater.visibility = View.GONE
        } else {
            binding.tvUpdateTitle.text = "New Update Available"
            binding.tvUpdateSubtitle.text = "A newer version of ClassMate is ready with new features, stability fixes, and improvements."
            binding.btnUpdateLater.visibility = View.VISIBLE
            binding.btnUpdateLater.setOnClickListener {
                dialog.dismiss()
                finish()
            }
        }

        binding.tvUpdateChangelog.text = formatReleaseNotesStyled(metadata.releaseNotes)

        binding.nsvChangelog.post {
            val maxPx = (150 * resources.displayMetrics.density).toInt()
            if (binding.nsvChangelog.height > maxPx) {
                binding.nsvChangelog.layoutParams.height = maxPx
                binding.nsvChangelog.requestLayout()
            }
        }

        val repository = UpdateRepository(this)
        val alreadyDownloaded = repository.hasDownloaded(metadata)
        val sizeMb = String.format(Locale.US, "%.1f MB", metadata.apkSize / (1024.0 * 1024.0))
        val formattedDate = runCatching {
            val instant = java.time.Instant.parse(metadata.releaseDate)
            java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
                .withZone(java.time.ZoneId.systemDefault())
                .format(instant)
        }.getOrElse { metadata.releaseDate.take(10) }

        binding.tvReleaseMeta.text = "$formattedDate · $sizeMb · Verified GitHub Release"
        binding.tvWhyUpdate.text = if (isMandatory) {
            "This update is required to keep your ClassMate data, notices, and batch sync working safely."
        } else {
            "Upgrade to get the latest ClassMate features, smoother performance, and important bug fixes."
        }

        fun syncActionButton(downloaded: Boolean) {
            binding.btnUpdateNow.text = if (downloaded) "Update Now" else "Download & Update ($sizeMb)"
        }
        syncActionButton(alreadyDownloaded)

        binding.btnUpdateNow.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                dialog.dismiss()
                showPermissionExplanation()
                return@setOnClickListener
            }

            val isReadyLocally = repository.hasDownloaded(metadata)
            binding.btnUpdateNow.isEnabled = false
            binding.btnUpdateLater.isEnabled = false
            binding.layoutDownloadProgress.visibility = View.VISIBLE
            binding.pbDownloadProgress.isIndeterminate = isReadyLocally
            if (!isReadyLocally) {
                binding.pbDownloadProgress.progress = 0
                binding.tvDownloadStage.text = "Starting download…"
                binding.tvDownloadProgressText.text = "0%"
                binding.btnUpdateNow.text = "Downloading…"
            } else {
                binding.tvDownloadStage.text = "Verifying package…"
                binding.tvDownloadProgressText.text = sizeMb
                binding.btnUpdateNow.text = "Verifying…"
            }

            lifecycleScope.launch {
                val result = runCatching {
                    UpdateCoordinator.run(
                        context = this@UpdateActionActivity,
                        manual = true,
                        onStage = { stage ->
                            runOnUiThread {
                                when (stage) {
                                    UpdateStage.DOWNLOADING -> {
                                        binding.pbDownloadProgress.isIndeterminate = false
                                        binding.tvDownloadStage.text = "Downloading update…"
                                    }
                                    UpdateStage.VERIFYING -> {
                                        binding.pbDownloadProgress.isIndeterminate = true
                                        binding.tvDownloadStage.text = "Verifying SHA-256…"
                                        binding.tvDownloadProgressText.text = "100% · $sizeMb"
                                        binding.btnUpdateNow.text = "Verifying…"
                                    }
                                    UpdateStage.PREPARING_INSTALL -> {
                                        binding.pbDownloadProgress.isIndeterminate = true
                                        binding.tvDownloadStage.text = "Preparing installer…"
                                        binding.tvDownloadProgressText.text = "Ready"
                                        binding.btnUpdateNow.text = "Update Now"
                                    }
                                }
                            }
                        }
                    ) { percent ->
                        runOnUiThread {
                            binding.pbDownloadProgress.isIndeterminate = false
                            binding.pbDownloadProgress.setProgressCompat(percent, true)
                            val downloadedMb = (metadata.apkSize * percent / 100.0) / (1024.0 * 1024.0)
                            val totalMb = metadata.apkSize / (1024.0 * 1024.0)
                            binding.tvDownloadStage.text = if (percent >= 100) "Download complete" else "Downloading update…"
                            binding.tvDownloadProgressText.text = String.format(
                                Locale.US,
                                "%d%% (%.1f / %.1f MB)",
                                percent, downloadedMb, totalMb
                            )
                            binding.btnUpdateNow.text = if (percent >= 100) "Update Now" else "Downloading $percent%…"
                        }
                    }
                }

                if (isFinishing || isDestroyed) return@launch

                val outcome = result.getOrNull()
                if (outcome is UpdateOutcome.Installing) {
                    binding.btnUpdateNow.text = "Installing…"
                    dialog.dismiss()
                    finish()
                } else if (outcome is UpdateOutcome.PermissionRequired) {
                    dialog.dismiss()
                    showPermissionExplanation()
                } else if (outcome is UpdateOutcome.WaitingForWifi) {
                    binding.btnUpdateNow.isEnabled = true
                    binding.btnUpdateLater.isEnabled = true
                    binding.layoutDownloadProgress.visibility = View.GONE
                    syncActionButton(repository.hasDownloaded(metadata))
                    showResult("Wi-Fi Required", "Connect to Wi-Fi to download this update, or turn off 'Wi-Fi only' in Profile.")
                } else if (result.isFailure) {
                    binding.btnUpdateNow.isEnabled = true
                    binding.btnUpdateLater.isEnabled = true
                    binding.layoutDownloadProgress.visibility = View.GONE
                    syncActionButton(repository.hasDownloaded(metadata))
                    showResult("Update Failed", result.exceptionOrNull()?.message ?: "Could not complete update. Please try again.")
                } else {
                    dialog.dismiss()
                    finish()
                }
            }
        }

        dialog.show()
        dialog.window?.let { window ->
            val displayMetrics = resources.displayMetrics
            val maxWidth = (400 * displayMetrics.density).toInt()
            val targetWidth = (displayMetrics.widthPixels * 0.90).toInt().coerceAtMost(maxWidth)
            window.setLayout(targetWidth, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun showPermissionExplanation() {
        if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) {
            checkAndPrompt()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Allow ClassMate to install its own updates")
            .setMessage("This permission is used only when installing an official ClassMate update.")
            .setPositiveButton("Open settings") { _, _ ->
                permissionResult.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                )
            }
            .setNegativeButton("Later") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun showResult(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        const val ACTION_PROMPT = "com.shuaib.classmate.update.PROMPT"
        const val ACTION_CONFIRM = "com.shuaib.classmate.update.CONFIRM"
        const val ACTION_PERMISSION = "com.shuaib.classmate.update.PERMISSION"
        const val ACTION_RETRY = "com.shuaib.classmate.update.RETRY"
        const val ACTION_CHECK = "com.shuaib.classmate.update.CHECK"
        const val ACTION_MANDATORY = "com.shuaib.classmate.update.MANDATORY"

        fun formatReleaseNotes(releaseNotes: List<String>): String {
            val allLines = releaseNotes
                .flatMap { it.split(Regex("""[\r\n]+""")) }
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .filterNot { line ->
                    line.startsWith("#") ||
                    line.startsWith("===") ||
                    line.startsWith("---") ||
                    line.contains("what's new", ignoreCase = true) ||
                    line.contains("release notes", ignoreCase = true) ||
                    line.contains("changelog", ignoreCase = true) ||
                    Regex("""^v?\d+\.\d+(\.\d+)?.*""", RegexOption.IGNORE_CASE).matches(line)
                }
                .map { line ->
                    line.removePrefix("- ")
                        .removePrefix("* ")
                        .removePrefix("• ")
                        .removePrefix("+ ")
                        .replace(Regex("""^\d+[\.\)]\s*"""), "")
                        .replace(Regex("""\*\*(.*?)\*\*"""), "$1")
                        .replace(Regex("""\*(.*?)\*"""), "$1")
                        .replace(Regex("""`([^`]+)`"""), "$1")
                        .replace(Regex("""\[(.*?)\]\(.*?\)"""), "$1")
                        .trim()
                }
                .filter { it.isNotBlank() }

            return if (allLines.isNotEmpty()) {
                allLines.joinToString("\n\n") { "•  $it" }
            } else {
                "•  Stability and performance enhancements.\n\n•  User interface refinements and bug fixes."
            }
        }

        /**
         * Categorizes release notes into crisp, scannable NEW / IMPROVED / FIXED sections
         * with tinted pill-like inline tags for an industry-standard Update Available dialog.
         */
        fun formatReleaseNotesStyled(releaseNotes: List<String>): CharSequence {
            val cleaned = formatReleaseNotes(releaseNotes)
                .split("\n\n")
                .map { it.removePrefix("•  ").trim() }
                .filter { it.isNotBlank() }

            val newItems = mutableListOf<String>()
            val fixedItems = mutableListOf<String>()
            val improvedItems = mutableListOf<String>()

            cleaned.forEach { item ->
                val lower = item.lowercase(Locale.US)
                when {
                    lower.startsWith("fix") || lower.contains("bug") || lower.contains("crash") ||
                        lower.contains("resolv") || lower.contains("repair") -> fixedItems.add(item)
                    lower.startsWith("add") || lower.startsWith("new") || lower.startsWith("introduc") ||
                        lower.contains("question bank") || lower.contains("cse archive") -> newItems.add(item)
                    else -> improvedItems.add(item)
                }
            }

            val builder = android.text.SpannableStringBuilder()
            fun appendGroup(label: String, color: Int, items: List<String>) {
                if (items.isEmpty()) return
                if (builder.isNotEmpty()) builder.append("\n\n")
                val headerStart = builder.length
                builder.append(label)
                builder.setSpan(
                    android.text.style.ForegroundColorSpan(color),
                    headerStart,
                    builder.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                builder.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    headerStart,
                    builder.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                builder.setSpan(
                    android.text.style.RelativeSizeSpan(0.84f),
                    headerStart,
                    builder.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                items.forEach { line ->
                    builder.append("\n")
                    val bulletStart = builder.length
                    builder.append("• ")
                    builder.setSpan(
                        android.text.style.ForegroundColorSpan(color),
                        bulletStart,
                        builder.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    builder.append(line)
                }
            }

            appendGroup("NEW FEATURES", 0xFF7C3AED.toInt(), newItems)
            appendGroup("IMPROVEMENTS", 0xFF2563EB.toInt(), improvedItems)
            appendGroup("BUG FIXES", 0xFF0D9488.toInt(), fixedItems)
            return builder
        }
    }
}
