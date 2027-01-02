package com.shuaib.classmate.workers

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

object LibraryUploadManager {
    data class Task(
        val id: String,
        val filePath: String,
        val fileName: String,
        val batchId: String,
        val courseId: String,
        val courseName: String,
        val title: String,
        val mimeType: String,
        val sizeBytes: Long,
        val category: String,
        val createdAt: Long = System.currentTimeMillis(),
        val retryCount: Int = 0,
        val lastError: String? = null,
        val failed: Boolean = false
    )

    enum class Status {
        QUEUED,
        UPLOADING,
        COMPLETED,
        FAILED,
        WAITING_FOR_NETWORK
    }

    data class Progress(
        val taskId: String,
        val title: String,
        val percent: Int,
        val uploadedBytes: Long,
        val totalBytes: Long,
        val status: Status,
        val error: String? = null
    )

    private val _uploadState = MutableStateFlow<Progress?>(null)
    val uploadState: StateFlow<Progress?> = _uploadState.asStateFlow()

    // Telegram-style multi-file reactive state: tracks EVERY active Course Material upload simultaneously
    private val _pendingTasks = MutableStateFlow<List<Task>>(emptyList())
    val pendingTasks: StateFlow<List<Task>> = _pendingTasks.asStateFlow()

    private val _taskProgress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val taskProgress: StateFlow<Map<String, Progress>> = _taskProgress.asStateFlow()

    private val _completedEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val completedEvents: SharedFlow<String> = _completedEvents.asSharedFlow()

    private val _completedNotices = MutableSharedFlow<JSONObject>(extraBufferCapacity = 16)
    val completedNotices: SharedFlow<JSONObject> = _completedNotices.asSharedFlow()

    fun emitCompletedNotice(noticeJson: JSONObject) {
        _completedNotices.tryEmit(noticeJson)
    }

    private val _queueSignal = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    internal fun queueSignal(): kotlinx.coroutines.channels.ReceiveChannel<Unit> = _queueSignal
    internal fun pokeWorker() { _queueSignal.trySend(Unit) }

    private const val QUEUE_FILE = "pending_library_uploads/queue.json"

    private fun queueFile(context: Context): File {
        val dir = File(context.filesDir, "pending_library_uploads")
        if (!dir.exists()) dir.mkdirs()
        return File(context.filesDir, QUEUE_FILE)
    }

    @Synchronized
    fun getPendingTasks(context: Context): List<Task> {
        val file = queueFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<Task>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(Task(
                    id = obj.getString("id"),
                    filePath = obj.getString("file_path"),
                    fileName = obj.getString("file_name"),
                    batchId = obj.getString("batch_id"),
                    courseId = obj.getString("course_id"),
                    courseName = obj.optString("course_name"),
                    title = obj.getString("title"),
                    mimeType = obj.getString("mime_type"),
                    sizeBytes = obj.getLong("size_bytes"),
                    category = obj.getString("category"),
                    createdAt = obj.optLong("created_at", System.currentTimeMillis()),
                    retryCount = obj.optInt("retry_count", 0),
                    lastError = if (obj.has("last_error") && !obj.isNull("last_error")) obj.getString("last_error") else null,
                    failed = obj.optBoolean("failed", false)
                ))
            }
            list
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun saveTasks(context: Context, tasks: List<Task>) {
        val file = queueFile(context)
        val arr = JSONArray()
        for (t in tasks) {
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("file_path", t.filePath)
                put("file_name", t.fileName)
                put("batch_id", t.batchId)
                put("course_id", t.courseId)
                put("course_name", t.courseName)
                put("title", t.title)
                put("mime_type", t.mimeType)
                put("size_bytes", t.sizeBytes)
                put("category", t.category)
                put("created_at", t.createdAt)
                put("retry_count", t.retryCount)
                if (t.lastError != null) put("last_error", t.lastError)
                put("failed", t.failed)
            })
        }
        file.writeText(arr.toString())
        _pendingTasks.value = tasks
    }

    fun hasPendingTasks(context: Context): Boolean {
        return getPendingTasks(context).isNotEmpty()
    }

    @Synchronized
    fun recordRetry(context: Context, taskId: String, error: String?): Int {
        val tasks = getPendingTasks(context).toMutableList()
        val index = tasks.indexOfFirst { it.id == taskId }
        if (index == -1) return 0
        val target = tasks[index]
        val newCount = target.retryCount + 1
        tasks[index] = target.copy(retryCount = newCount, lastError = error)
        saveTasks(context, tasks)
        return newCount
    }

    fun isOnline(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    fun triggerImmediateUpload(context: Context) {
        LibraryUploadWorker.enqueue(context.applicationContext, immediate = true)
    }

    fun enqueueUpload(
        context: Context,
        uri: Uri,
        fileName: String,
        batchId: String,
        courseId: String,
        courseName: String,
        title: String,
        mimeType: String,
        sizeBytes: Long,
        category: String = "notes"
    ): String {
        val taskId = UUID.randomUUID().toString()
        val dir = File(context.filesDir, "pending_library_uploads").apply { mkdirs() }
        val ext = fileName.substringAfterLast('.', "dat")
        val localFile = File(dir, "${taskId}_upload.$ext")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(localFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("Failed to read file from storage")

        val actualSize = if (localFile.length() > 0) localFile.length() else sizeBytes

        val task = Task(
            id = taskId,
            filePath = localFile.absolutePath,
            fileName = fileName,
            batchId = batchId,
            courseId = courseId,
            courseName = courseName,
            title = title,
            mimeType = mimeType,
            sizeBytes = actualSize,
            category = category,
            createdAt = System.currentTimeMillis(),
            retryCount = 0
        )

        synchronized(this) {
            val tasks = getPendingTasks(context).toMutableList()
            tasks.add(task)
            saveTasks(context, tasks)
        }

        val queuedProg = Progress(
            taskId = taskId,
            title = title,
            percent = 0,
            uploadedBytes = 0L,
            totalBytes = actualSize,
            status = Status.QUEUED
        )
        _uploadState.value = queuedProg
        _taskProgress.value = _taskProgress.value + (taskId to queuedProg)

        LibraryUploadWorker.enqueue(context, immediate = true)
        pokeWorker()
        return taskId
    }

    private val cancelledIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val pendingRetryIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val activeJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val activeCalls = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CopyOnWriteArrayList<okhttp3.Call>>()

    fun consumeRetryRequested(taskId: String): Boolean = pendingRetryIds.remove(taskId)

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

    fun notifyPhase(taskId: String, title: String, label: String, percent: Int = 0) {
        if (taskId in cancelledIds) return
        val current = _taskProgress.value[taskId]
        val prog = Progress(
            taskId = taskId,
            title = title,
            percent = percent.coerceIn(0, 100),
            uploadedBytes = current?.uploadedBytes ?: 0L,
            totalBytes = current?.totalBytes ?: 0L,
            status = Status.UPLOADING,
            error = label
        )
        _uploadState.value = prog
        _taskProgress.value = _taskProgress.value + (taskId to prog)
    }

    fun notifyProgress(taskId: String, title: String, percent: Int, uploadedBytes: Long, totalBytes: Long) {
        if (taskId in cancelledIds) return
        val prog = Progress(
            taskId = taskId,
            title = title,
            percent = percent,
            uploadedBytes = uploadedBytes,
            totalBytes = totalBytes,
            status = Status.UPLOADING
        )
        _uploadState.value = prog
        _taskProgress.value = _taskProgress.value + (taskId to prog)
    }

    fun notifyWaitingForNetwork(taskId: String, title: String) {
        val current = _taskProgress.value[taskId] ?: _uploadState.value
        val prog = Progress(
            taskId = taskId,
            title = title,
            percent = current?.percent ?: 0,
            uploadedBytes = current?.uploadedBytes ?: 0L,
            totalBytes = current?.totalBytes ?: 0L,
            status = Status.WAITING_FOR_NETWORK
        )
        _uploadState.value = prog
        _taskProgress.value = _taskProgress.value + (taskId to prog)
    }

    fun completeTask(context: Context, taskId: String) {
        val task = synchronized(this) {
            val tasks = getPendingTasks(context).toMutableList()
            val target = tasks.firstOrNull { it.id == taskId }
            if (target != null) {
                tasks.remove(target)
                saveTasks(context, tasks)
                runCatching { File(target.filePath).delete() }
            }
            target
        }
        val current = _taskProgress.value[taskId] ?: _uploadState.value
        _taskProgress.value = _taskProgress.value - taskId
        _uploadState.value = Progress(
            taskId = taskId,
            title = task?.title ?: current?.title.orEmpty(),
            percent = 100,
            uploadedBytes = current?.totalBytes ?: 0L,
            totalBytes = current?.totalBytes ?: 0L,
            status = Status.COMPLETED
        )
        _completedEvents.tryEmit(taskId)
    }

    /** Marks a task as failed WITHOUT removing it so the user sees a Telegram-style Retry / Remove bubble. */
    fun failTask(context: Context, taskId: String, error: String?) {
        val task = synchronized(this) {
            val tasks = getPendingTasks(context).toMutableList()
            val idx = tasks.indexOfFirst { it.id == taskId }
            val target = if (idx >= 0) {
                val updated = tasks[idx].copy(failed = true, lastError = error)
                tasks[idx] = updated
                saveTasks(context, tasks)
                updated
            } else null
            target
        }
        val current = _taskProgress.value[taskId]
        val failedProg = Progress(
            taskId = taskId,
            title = task?.title ?: current?.title.orEmpty(),
            percent = current?.percent ?: 0,
            uploadedBytes = current?.uploadedBytes ?: 0L,
            totalBytes = current?.totalBytes ?: 0L,
            status = Status.FAILED,
            error = error
        )
        _taskProgress.value = _taskProgress.value + (taskId to failedProg)
        _uploadState.value = failedProg
    }

    /** Retries a failed Course Material upload in place without re-picking the file. */
    fun retryTask(context: Context, taskId: String) {
        cancelledIds.remove(taskId)
        pendingRetryIds.add(taskId)
        val task = synchronized(this) {
            val tasks = getPendingTasks(context).toMutableList()
            val idx = tasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            val updated = tasks[idx].copy(failed = false, retryCount = 0, lastError = null)
            tasks[idx] = updated
            saveTasks(context, tasks)
            updated
        }
        val queuedProg = Progress(
            taskId = taskId,
            title = task.title,
            percent = 0,
            uploadedBytes = 0L,
            totalBytes = task.sizeBytes,
            status = Status.QUEUED
        )
        _taskProgress.value = _taskProgress.value + (taskId to queuedProg)
        _uploadState.value = queuedProg
        LibraryUploadWorker.enqueue(context, immediate = true)
        pokeWorker()
    }

    fun clearState() {
        _uploadState.value = null
    }

    /** Cancels a queued or active Course Material upload immediately, aborts its HTTP call & coroutine, removes its bubble, and leaves sibling uploads untouched. */
    fun cancelTask(context: Context, taskId: String) {
        cancelledIds.add(taskId)
        activeCalls.remove(taskId)?.forEach { call -> runCatching { call.cancel() } }
        activeJobs.remove(taskId)?.cancel()
        synchronized(this) {
            val tasks = getPendingTasks(context).toMutableList()
            val target = tasks.firstOrNull { it.id == taskId }
            if (target != null) {
                tasks.remove(target)
                saveTasks(context, tasks)
                runCatching { File(target.filePath).delete() }
            }
        }
        _taskProgress.value = _taskProgress.value - taskId
        if (_uploadState.value?.taskId == taskId) {
            _uploadState.value = null
        }
        pokeWorker()
    }
}
