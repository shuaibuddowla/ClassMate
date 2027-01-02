package com.shuaib.classmate.workers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent queue for outgoing Notices (including staged local copies of attachments)
 * so posting works seamlessly offline, survives app restarts, never duplicates a notice
 * (thanks to `client_request_id` idempotency), and resumes partial multi-file uploads
 * without re-uploading already completed files.
 */
object NoticeUploadManager {

    data class QueuedAttachment(
        val id: String,
        val localPath: String,
        val fileName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val isImage: Boolean,
        val uploadedStorageKey: String? = null,
        val uploadedUrl: String? = null
    )

    data class Task(
        val id: String,
        val batchId: String,
        val courseId: String?,
        val rawBody: String,
        val effectiveBody: String,
        val fallbackTitle: String,
        val clientRequestId: String,
        val attachments: List<QueuedAttachment>,
        val committedNoticeId: String? = null,
        val aiEnriched: Boolean = false,
        val createdAt: Long = System.currentTimeMillis(),
        val retryCount: Int = 0,
        val lastError: String? = null,
        val failed: Boolean = false
    )

    data class StatusUpdate(
        val activeCount: Int,
        val message: String,
        val isWaitingForNetwork: Boolean = false
    )

    data class LiveTaskProgress(
        val pct: Int,
        val label: String,
        val isWaiting: Boolean = false
    )

    private val _status = MutableStateFlow<StatusUpdate?>(null)
    val status: StateFlow<StatusUpdate?> = _status.asStateFlow()

    private val _pendingTasks = MutableStateFlow<List<Task>>(emptyList())
    val pendingTasks: StateFlow<List<Task>> = _pendingTasks.asStateFlow()

    private val _taskProgress = MutableStateFlow<Map<String, LiveTaskProgress>>(emptyMap())
    val taskProgress: StateFlow<Map<String, LiveTaskProgress>> = _taskProgress.asStateFlow()

    private val cancelledIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val activeJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val activeCalls = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CopyOnWriteArrayList<okhttp3.Call>>()

    fun registerJob(taskId: String, job: kotlinx.coroutines.Job) {
        activeJobs[taskId] = job
        if (taskId in cancelledIds) job.cancel()
    }

    fun unregisterJob(taskId: String) {
        activeJobs.remove(taskId)
    }

    fun registerCall(taskId: String, call: okhttp3.Call) {
        val list = activeCalls.computeIfAbsent(taskId) { java.util.concurrent.CopyOnWriteArrayList() }
        list.add(call)
        if (taskId in cancelledIds) {
            runCatching { call.cancel() }
        }
    }

    fun clearCalls(taskId: String) {
        activeCalls.remove(taskId)
    }

    fun isCancelled(taskId: String): Boolean = taskId in cancelledIds

    fun setTaskProgress(taskId: String, pct: Int, label: String, waiting: Boolean = false) {
        if (taskId in cancelledIds) return
        _taskProgress.value = _taskProgress.value + (taskId to LiveTaskProgress(pct.coerceIn(0, 100), label, waiting))
    }

    private fun clearTaskProgress(taskId: String) {
        if (_taskProgress.value.containsKey(taskId)) {
            _taskProgress.value = _taskProgress.value - taskId
        }
    }

    private val _noticePublished = MutableSharedFlow<JSONObject>(extraBufferCapacity = 8)
    val noticePublished: SharedFlow<JSONObject> = _noticePublished.asSharedFlow()

    private val _noticeEnriched = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val noticeEnriched: SharedFlow<Unit> = _noticeEnriched.asSharedFlow()

    private const val QUEUE_DIR = "pending_notice_uploads"
    private const val QUEUE_FILE = "pending_notice_uploads/queue.json"

    fun queueDir(context: Context): File = File(context.filesDir, QUEUE_DIR).apply { mkdirs() }
    private fun queueFile(context: Context): File = File(context.filesDir, QUEUE_FILE).also {
        it.parentFile?.mkdirs()
    }

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun setStatus(activeCount: Int, message: String, waiting: Boolean = false) {
        _status.value = if (activeCount <= 0 && message.isBlank()) {
            null
        } else {
            StatusUpdate(activeCount, message, waiting)
        }
    }

    fun emitPublished(noticeJson: JSONObject) {
        _noticePublished.tryEmit(noticeJson)
    }

    fun emitEnriched() {
        _noticeEnriched.tryEmit(Unit)
    }

    private fun JSONObject.optCleanString(key: String): String? {
        if (isNull(key)) return null
        val v = optString(key, "").trim()
        return v.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    @Synchronized
    fun getPendingTasks(context: Context): List<Task> {
        val file = queueFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val attsArr = obj.optJSONArray("attachments") ?: JSONArray()
                    val atts = buildList {
                        for (j in 0 until attsArr.length()) {
                            val a = attsArr.getJSONObject(j)
                            add(
                                QueuedAttachment(
                                    id = a.getString("id"),
                                    localPath = a.getString("local_path"),
                                    fileName = a.getString("file_name"),
                                    mimeType = a.getString("mime_type"),
                                    sizeBytes = a.getLong("size_bytes"),
                                    isImage = a.optBoolean("is_image", false),
                                    uploadedStorageKey = a.optCleanString("uploaded_storage_key"),
                                    uploadedUrl = a.optCleanString("uploaded_url")
                                )
                            )
                        }
                    }
                    add(
                        Task(
                            id = obj.getString("id"),
                            batchId = obj.getString("batch_id"),
                            courseId = obj.optCleanString("course_id"),
                            rawBody = obj.optString("raw_body"),
                            effectiveBody = obj.optString("effective_body"),
                            fallbackTitle = obj.optCleanString("fallback_title") ?: "Batch Notice",
                            clientRequestId = obj.getString("client_request_id"),
                            attachments = atts,
                            committedNoticeId = obj.optCleanString("committed_notice_id"),
                            aiEnriched = obj.optBoolean("ai_enriched", false),
                            createdAt = obj.optLong("created_at", System.currentTimeMillis()),
                            retryCount = obj.optInt("retry_count", 0),
                            lastError = obj.optCleanString("last_error"),
                            failed = obj.optBoolean("failed", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun saveTasks(context: Context, tasks: List<Task>) {
        val arr = JSONArray()
        for (t in tasks) {
            val attsArr = JSONArray()
            for (a in t.attachments) {
                attsArr.put(
                    JSONObject()
                        .put("id", a.id)
                        .put("local_path", a.localPath)
                        .put("file_name", a.fileName)
                        .put("mime_type", a.mimeType)
                        .put("size_bytes", a.sizeBytes)
                        .put("is_image", a.isImage)
                        .put("uploaded_storage_key", a.uploadedStorageKey ?: JSONObject.NULL)
                        .put("uploaded_url", a.uploadedUrl ?: JSONObject.NULL)
                )
            }
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("batch_id", t.batchId)
                    .put("course_id", t.courseId ?: JSONObject.NULL)
                    .put("raw_body", t.rawBody)
                    .put("effective_body", t.effectiveBody)
                    .put("fallback_title", t.fallbackTitle)
                    .put("client_request_id", t.clientRequestId)
                    .put("attachments", attsArr)
                    .put("committed_notice_id", t.committedNoticeId ?: JSONObject.NULL)
                    .put("ai_enriched", t.aiEnriched)
                    .put("created_at", t.createdAt)
                    .put("retry_count", t.retryCount)
                    .put("last_error", t.lastError ?: JSONObject.NULL)
                    .put("failed", t.failed)
            )
        }
        queueFile(context).writeText(arr.toString())
        _pendingTasks.value = tasks
    }

    @Synchronized
    fun enqueueTask(context: Context, task: Task) {
        val tasks = getPendingTasks(context).toMutableList()
        tasks.add(task)
        saveTasks(context, tasks)
        NoticeUploadWorker.enqueue(context)
    }

    @Synchronized
    fun updateAttachmentUploaded(
        context: Context,
        taskId: String,
        attachmentId: String,
        storageKey: String,
        publicUrl: String,
        resolvedFileName: String,
        resolvedMimeType: String
    ) {
        val tasks = getPendingTasks(context).map { t ->
            if (t.id != taskId) t else t.copy(
                attachments = t.attachments.map { a ->
                    if (a.id != attachmentId) a else a.copy(
                        uploadedStorageKey = storageKey,
                        uploadedUrl = publicUrl,
                        fileName = resolvedFileName.ifBlank { a.fileName },
                        mimeType = resolvedMimeType.ifBlank { a.mimeType }
                    )
                }
            )
        }
        saveTasks(context, tasks)
    }

    @Synchronized
    fun markCommitted(context: Context, taskId: String, noticeId: String, cleanupFiles: Boolean = true) {
        var filesToDelete: List<String> = emptyList()
        val tasks = getPendingTasks(context).map { t ->
            if (t.id != taskId) t else {
                if (cleanupFiles) filesToDelete = t.attachments.map { it.localPath }
                t.copy(committedNoticeId = noticeId)
            }
        }
        saveTasks(context, tasks)
        filesToDelete.forEach { path -> runCatching { File(path).delete() } }
    }

    @Synchronized
    fun completeTask(context: Context, taskId: String) {
        val remaining = mutableListOf<Task>()
        val filesToDelete = mutableListOf<String>()
        for (t in getPendingTasks(context)) {
            if (t.id == taskId) {
                filesToDelete.addAll(t.attachments.map { it.localPath })
            } else {
                remaining.add(t)
            }
        }
        saveTasks(context, remaining)
        clearTaskProgress(taskId)
        filesToDelete.forEach { path -> runCatching { File(path).delete() } }
    }

    /** Marks a notice upload as failed WITHOUT removing it so the user sees a Retry / Remove bubble. */
    @Synchronized
    fun failTask(context: Context, taskId: String, error: String? = null) {
        val tasks = getPendingTasks(context).map { t ->
            if (t.id != taskId) t else t.copy(failed = true, lastError = error ?: t.lastError ?: "Upload failed")
        }
        saveTasks(context, tasks)
        setTaskProgress(taskId, 0, "Failed · Tap to retry", waiting = false)
    }

    /** Retries a failed notice upload without losing staged files or caption. */
    @Synchronized
    fun retryTask(context: Context, taskId: String) {
        cancelledIds.remove(taskId)
        val tasks = getPendingTasks(context).map { t ->
            if (t.id != taskId) t else t.copy(failed = false, retryCount = 0, lastError = null)
        }
        saveTasks(context, tasks)
        setTaskProgress(taskId, 0, "Preparing…", waiting = false)
        NoticeUploadWorker.enqueue(context)
    }

    /** Cancels an active or queued notice upload immediately, aborts its HTTP calls & coroutine, and removes its bubble. */
    @Synchronized
    fun cancelTask(context: Context, taskId: String) {
        cancelledIds.add(taskId)
        activeCalls.remove(taskId)?.forEach { call -> runCatching { call.cancel() } }
        activeJobs.remove(taskId)?.cancel()
        completeTask(context, taskId)
    }

    @Synchronized
    fun recordRetry(context: Context, taskId: String, error: String?): Int {
        var count = 0
        val tasks = getPendingTasks(context).map { t ->
            if (t.id != taskId) t else {
                count = t.retryCount + 1
                t.copy(retryCount = count, lastError = error)
            }
        }
        saveTasks(context, tasks)
        return count
    }
}
