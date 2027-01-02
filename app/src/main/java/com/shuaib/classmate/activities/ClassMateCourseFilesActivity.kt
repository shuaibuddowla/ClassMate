package com.shuaib.classmate.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.browser.customtabs.CustomTabsIntent
import org.json.JSONArray
import com.shuaib.classmate.R
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import com.shuaib.classmate.databinding.ActivityClassmateCourseFilesBinding
import com.shuaib.classmate.databinding.ItemCourseFileBinding
import com.shuaib.classmate.models.PdfFile
import com.shuaib.classmate.utils.FileVisuals
import com.shuaib.classmate.utils.applyClickAnimation
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.Instant
import java.util.Locale

/** Dedicated, locally searchable and shimmer-animated view of every file in one course. */
class ClassMateCourseFilesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityClassmateCourseFilesBinding
    private val courseId by lazy { intent.getStringExtra("course_id").orEmpty() }
    private val batchId by lazy { intent.getStringExtra("batch_id").orEmpty() }
    private val courseName by lazy { intent.getStringExtra("course_name").orEmpty() }
    private val canEdit by lazy { intent.getStringExtra("role") == "admin" || intent.getBooleanExtra("is_cr", false) }
    private val canManage by lazy { intent.getBooleanExtra("can_manage", false) }
    private val canUpload by lazy {
        canManage || canEdit || intent.getStringExtra("role") in setOf("admin", "teacher") || intent.getBooleanExtra("is_cr", false)
    }

    private val editLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            setResult(RESULT_OK)
            loadFiles(showShimmer = false)
        }
    }

    private val files = mutableListOf<JSONObject>()
    private var filtered = emptyList<JSONObject>()
    private var search = ""
    private lateinit var adapter: FileAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ClassMateAuthApi.attach(applicationContext)

        if (courseId.isBlank() && batchId.isBlank()) {
            finish()
            return
        }

        binding = ActivityClassmateCourseFilesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupSystemBars()
        setupHeader()
        setupSearch()
        setupRecyclerView()

        binding.swipeRefresh.setOnRefreshListener {
            loadFiles(showShimmer = false)
        }

        loadFiles(showShimmer = true)
    }

    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) !=
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLayout) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupHeader() {
        binding.tvCourseTitle.text = courseName.ifBlank { "Course Materials" }
        binding.tvFileCount.text = "Loading files…"

        binding.btnAddFile.isVisible = canUpload
        binding.btnAddFile.applyClickAnimation {
            openUploadFile()
        }

        binding.btnEmptyAddFile.applyClickAnimation {
            openUploadFile()
        }

        binding.btnBack.applyClickAnimation {
            finish()
        }
    }

    private fun setupSearch() {
        com.shuaib.classmate.ui.search.ClassMateSearchUi.attach(
            container = binding.searchContainer,
            input = binding.etSearch,
            icon = binding.ivSearchIcon,
            clearButton = binding.ivClearSearch,
            onQueryChanged = { raw ->
                search = raw.trim()
                if (::adapter.isInitialized) {
                    showFiles()
                }
            }
        )
    }

    private fun setupRecyclerView() {
        adapter = FileAdapter()
        binding.rvFiles.apply {
            layoutManager = LinearLayoutManager(this@ClassMateCourseFilesActivity)
            adapter = this@ClassMateCourseFilesActivity.adapter
        }
    }

    private fun loadFiles(showShimmer: Boolean): kotlinx.coroutines.Job = lifecycleScope.launch {
        val cacheScope = if (courseId.isBlank()) "batch_$batchId" else "course_$courseId"

        // Restore cached files immediately for instant 0ms offline display
        if (files.isEmpty()) {
            val cachedJson = ClassMateAcademicCache.read(this@ClassMateCourseFilesActivity, "course_files", cacheScope, "list")
            val cachedFiles = cachedJson?.optJSONArray("files")
            if (cachedFiles != null && cachedFiles.length() > 0) {
                files.clear()
                for (i in 0 until cachedFiles.length()) {
                    files.add(cachedFiles.getJSONObject(i))
                }
                showFiles()
            }
        }

        if (!ClassMateAcademicCache.online(this@ClassMateCourseFilesActivity)) {
            binding.shimmerView.stopShimmer()
            binding.shimmerView.isVisible = false
            binding.swipeRefresh.isRefreshing = false
            showFiles()
            return@launch
        }

        if (showShimmer && files.isEmpty()) {
            binding.shimmerView.isVisible = true
            binding.shimmerView.startShimmer()
            binding.rvFiles.isVisible = false
            binding.layoutEmptyState.isVisible = false
        } else {
            binding.swipeRefresh.isRefreshing = true
        }

        runCatching {
            val loaded = mutableListOf<JSONObject>()
            var offset = 0
            do {
                val page = ClassMateAuthApi.rows(
                    "file_metadata",
                    "select=id,title,category,size_bytes,created_at,semester_course_id,batch_id,file_type,link_url&" +
                        (if (courseId.isBlank()) "batch_id=eq.$batchId" else "semester_course_id=eq.$courseId") +
                        "&status=eq.active&order=created_at.desc&limit=500&offset=$offset"
                )
                for (i in 0 until page.length()) {
                    loaded.add(page.getJSONObject(i))
                }
                offset += page.length()
            } while (page.length() == 500)
            loaded
        }.onSuccess { loadedFiles ->
            binding.shimmerView.stopShimmer()
            binding.shimmerView.isVisible = false
            binding.swipeRefresh.isRefreshing = false

            files.clear()
            files.addAll(loadedFiles)
            ClassMateAcademicCache.save(
                this@ClassMateCourseFilesActivity,
                "course_files",
                cacheScope,
                "list",
                JSONObject().put("files", JSONArray(loadedFiles))
            )
            showFiles()
        }.onFailure { error ->
            binding.shimmerView.stopShimmer()
            binding.shimmerView.isVisible = false
            binding.swipeRefresh.isRefreshing = false
            if (files.isNotEmpty()) {
                showFiles()
            } else {
                val cachedJson = ClassMateAcademicCache.read(this@ClassMateCourseFilesActivity, "course_files", cacheScope, "list")
                val cachedFiles = cachedJson?.optJSONArray("files")
                if (cachedFiles != null && cachedFiles.length() > 0) {
                    files.clear()
                    for (i in 0 until cachedFiles.length()) {
                        files.add(cachedFiles.getJSONObject(i))
                    }
                    showFiles()
                } else {
                    binding.tvFileCount.text = "Offline · No connection"
                    val safeMsg = com.shuaib.classmate.utils.NetworkErrorSanitizer.sanitize(error)
                    binding.rvFiles.isVisible = false
                    binding.layoutEmptyState.isVisible = true
                    binding.tvEmptyTitle.text = "Unable to load files"
                    binding.tvEmptySubtitle.text = safeMsg
                    setEmptyButtonLabel("Try Again", R.drawable.ic_refresh)
                    binding.btnEmptyAddFile.isVisible = true
                    binding.btnEmptyAddFile.applyClickAnimation { loadFiles(showShimmer = true) }
                }
            }
        }
    }

    private fun setEmptyButtonLabel(label: String, @androidx.annotation.DrawableRes iconRes: Int) {
        for (i in 0 until binding.btnEmptyAddFile.childCount) {
            when (val child = binding.btnEmptyAddFile.getChildAt(i)) {
                is android.widget.ImageView -> child.setImageResource(iconRes)
                is android.widget.TextView -> child.text = label
            }
        }
    }

    private fun showFiles() {
        filtered = files.filter {
            search.isBlank() || it.optString("title").contains(search, true)
        }

        val total = filtered.size
        val isOnline = ClassMateAcademicCache.online(this)
        binding.tvFileCount.text = if (total == 0) "No files" else "$total ${if (total == 1) "file" else "files"}${if (!isOnline) " · Offline" else ""}"

        val isEmpty = filtered.isEmpty()
        binding.rvFiles.isVisible = !isEmpty
        binding.layoutEmptyState.isVisible = isEmpty

        if (isEmpty) {
            if (files.isEmpty()) {
                binding.tvEmptyTitle.text = "No files uploaded yet"
                binding.tvEmptySubtitle.text = "Materials, slides, and notes for this course will appear here."
                setEmptyButtonLabel("Add file", R.drawable.ic_add)
                binding.btnEmptyAddFile.isVisible = canUpload
                binding.btnEmptyAddFile.applyClickAnimation { openUploadFile() }
            } else {
                binding.tvEmptyTitle.text = "No matching files"
                binding.tvEmptySubtitle.text = "No files matching \"$search\" were found in this course."
                setEmptyButtonLabel("Clear Search", R.drawable.ic_close)
                binding.btnEmptyAddFile.isVisible = true
                binding.btnEmptyAddFile.applyClickAnimation { binding.etSearch.setText("") }
            }
        }

        adapter.submitFiles(filtered, search)
    }

    private fun openUploadFile() {
        editLauncher.launch(
            Intent(this, ClassMatePublishActivity::class.java)
                .putExtra("batch_id", batchId)
                .putExtra("upload", true)
                .putExtra("role", intent.getStringExtra("role"))
                .putExtra("profile_id", intent.getStringExtra("profile_id"))
                .putExtra("course_id", courseId)
        )
    }

    private fun openFile(file: JSONObject) = lifecycleScope.launch {
        val rawLink = file.optString("link_url").trim()
        val linkUrl = if (rawLink.isBlank() || rawLink.equals("null", ignoreCase = true)) "" else rawLink
        if (linkUrl.isNotBlank()) {
            val validUrl = if (linkUrl.startsWith("http://", true) || linkUrl.startsWith("https://", true)) linkUrl else "https://$linkUrl"
            val uri = Uri.parse(validUrl)
            val opened = runCatching {
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .apply {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    .launchUrl(this@ClassMateCourseFilesActivity, uri)
                true
            }.getOrElse { false }
            if (!opened) {
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }.onFailure {
                    Toast.makeText(this@ClassMateCourseFilesActivity, "Unable to open link: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
            return@launch
        }
        runCatching { ClassMateAuthApi.signedResource(file.getString("id")) }
            .onSuccess { signedUrl ->
                if (signedUrl.isNotBlank()) {
                    val fileTitle = file.optString("title").trim().ifBlank { "Course Material" }
                    ClassMateFileActionSheet.show(
                        context = this@ClassMateCourseFilesActivity,
                        title = fileTitle,
                        subtitle = "Course Material",
                        fileUrl = signedUrl,
                        fileName = fileTitle
                    ) {
                        val uri = Uri.parse(signedUrl)
                        val opened = runCatching {
                            CustomTabsIntent.Builder()
                                .setShowTitle(true)
                                .build()
                                .apply {
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                .launchUrl(this@ClassMateCourseFilesActivity, uri)
                            true
                        }.getOrElse { false }
                        if (!opened) {
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                            }.onFailure {
                                Toast.makeText(this@ClassMateCourseFilesActivity, "Unable to open file: ${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            .onFailure {
                Toast.makeText(this@ClassMateCourseFilesActivity, it.message, Toast.LENGTH_LONG).show()
            }
    }

    private fun deleteFile(file: JSONObject) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Permanently delete ${file.optString("title")}?")
            .setMessage("This removes the protected file, library entry, and linked notice. This cannot be undone.")
            .setPositiveButton("Delete permanently") { _, _ ->
                lifecycleScope.launch {
                    runCatching { ClassMateAuthApi.deleteResource(file.getString("id")) }
                        .onSuccess {
                            ClassMateAcademicCache.removeResourceNotice(
                                this@ClassMateCourseFilesActivity,
                                intent.getStringExtra("profile_id").orEmpty(),
                                batchId,
                                file.getString("id")
                            )
                            files.removeAll { it.optString("id") == file.optString("id") }
                            showFiles()
                            setResult(RESULT_OK)
                        }.onFailure {
                            Toast.makeText(this@ClassMateCourseFilesActivity, it.message, Toast.LENGTH_LONG).show()
                        }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private inner class FileAdapter : androidx.recyclerview.widget.ListAdapter<JSONObject, FileAdapter.Holder>(
        object : androidx.recyclerview.widget.DiffUtil.ItemCallback<JSONObject>() {
            override fun areItemsTheSame(oldItem: JSONObject, newItem: JSONObject): Boolean =
                oldItem.optString("id") == newItem.optString("id")

            override fun areContentsTheSame(oldItem: JSONObject, newItem: JSONObject): Boolean =
                oldItem.toString() == newItem.toString()
        }
    ) {
        private var lastQuery: String = ""

        fun submitFiles(items: List<JSONObject>, query: String) {
            val queryChanged = query != lastQuery
            lastQuery = query
            submitList(items.toList()) {
                if (queryChanged && itemCount > 0) {
                    notifyItemRangeChanged(0, itemCount)
                }
            }
        }

        inner class Holder(val itemBinding: ItemCourseFileBinding) : RecyclerView.ViewHolder(itemBinding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val itemBinding = ItemCourseFileBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Holder(itemBinding)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val file = getItem(position)
            val b = holder.itemBinding

            val title = file.optString("title")
            b.tvTitle.text = ClassMateNoticeText.styled(b.tvTitle, title, search)

            b.tvMaterialTag.isVisible = false

            val rawLink = file.optString("link_url").trim()
            val linkUrl = if (rawLink.isBlank() || rawLink.equals("null", ignoreCase = true)) "" else rawLink
            val isLink = file.optString("file_type") == "link" || linkUrl.isNotBlank()

            // Visuals using FileVisuals
            val tempPdf = PdfFile(
                id = file.optString("id"),
                title = title,
                fileType = file.optString("file_type").ifBlank { if (isLink) "link" else "pdf" },
                materialType = file.optString("category", "notes"),
                sizeBytes = file.optLong("size_bytes"),
                driveUrl = linkUrl
            )
            val visuals = FileVisuals.getVisuals(tempPdf)
            FileVisuals.applyVisuals(b.ivFileIcon, b.iconContainer, visuals)

            b.tvLabTag.isVisible = FileVisuals.isLabResource(tempPdf)

            // Metadata: Size & Relative Date
            val metaParts = mutableListOf<String>()
            if (isLink) {
                metaParts.add(if (FileVisuals.isGoogleDrive(linkUrl)) "Google Drive" else "External Link")
            } else {
                val formattedBytes = formatBytes(file.optLong("size_bytes"))
                if (formattedBytes.isNotBlank()) metaParts.add(formattedBytes)
            }
            val formattedTime = formatTime(file.optString("created_at"))
            if (formattedTime.isNotBlank()) metaParts.add(formattedTime)
            b.tvFileMeta.text = metaParts.joinToString(" • ")

            b.tvUploadedBy.isVisible = false
            b.btnFavorite.isVisible = false

            // Options / Delete
            b.btnOptions.isVisible = canManage
            b.btnOptions.applyClickAnimation {
                if (canEdit) {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(this@ClassMateCourseFilesActivity)
                        .setTitle("Manage file")
                        .setItems(arrayOf("Edit file details", "Delete permanently")) { _, choice ->
                            if (choice == 1) {
                                deleteFile(file)
                            } else {
                                editLauncher.launch(
                                    Intent(this@ClassMateCourseFilesActivity, ClassMatePublishActivity::class.java)
                                        .putExtra("batch_id", batchId)
                                        .putExtra("upload", true)
                                        .putExtra("role", intent.getStringExtra("role"))
                                        .putExtra("resource", file.toString())
                                )
                            }
                        }.show()
                } else {
                    deleteFile(file)
                }
            }

            b.root.applyClickAnimation {
                openFile(file)
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1) String.format(Locale.US, "%.1f MB", mb) else String.format(Locale.US, "%.0f KB", kb)
    }

    private fun formatTime(dateStr: String): String {
        if (dateStr.isBlank()) return ""
        return runCatching {
            val epoch = Instant.parse(dateStr).toEpochMilli()
            DateUtils.getRelativeTimeSpanString(
                epoch,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            ).toString()
        }.getOrDefault("")
    }

    override fun onDestroy() {
        binding.shimmerView.stopShimmer()
        super.onDestroy()
    }
}
