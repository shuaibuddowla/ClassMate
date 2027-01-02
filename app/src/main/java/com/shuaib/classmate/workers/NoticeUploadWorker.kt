package com.shuaib.classmate.workers

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shuaib.classmate.data.remote.supabase.ClassMateAuthApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager worker for Notices:
 *  - Batches `prepare` into ONE Edge Function request for all remaining attachments.
 *  - Uploads up to 3 attachments concurrently with throttled progress updates.
 *  - Remembers uploaded attachments so retries never re-upload completed files.
 *  - Uses `client_request_id` so retries never create duplicate notices.
 *  - Runs ClassMate AI in FULL without blocking posting:
 *      * In parallel with attachment uploads when files are attached.
 *      * Otherwise posts immediately with `Batch Notice` / `Class Notice` + exact raw text,
 *        then silently calls `enrich_notice_ai` with full AI response time (no duplicate push!).
 */
class NoticeUploadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val initialTasks = NoticeUploadManager.getPendingTasks(applicationContext)
        if (initialTasks.isEmpty()) {
            NoticeUploadManager.setStatus(0, "")
            return Result.success()
        }

        try {
            ClassMateAuthApi.attach(applicationContext)
            if (ClassMateAuthApi.hasSavedSession()) {
                ClassMateAuthApi.restoreSession()
            }
        } catch (_: Exception) {}

        var hasTransientError = false
        val attemptedInThisRun = mutableSetOf<String>()

        while (true) {
            val batch = NoticeUploadManager.getPendingTasks(applicationContext)
                .filter { it.id !in attemptedInThisRun && !it.failed }
            if (batch.isEmpty()) break

            for (task in batch) {
                attemptedInThisRun.add(task.id)
                if (NoticeUploadManager.isCancelled(task.id)) continue
                val remainingCount = NoticeUploadManager.getPendingTasks(applicationContext)
                    .count { !it.failed }
                try {
                    coroutineScope {
                        val taskJob = async {
                            processTask(task, remainingCount)
                        }
                        NoticeUploadManager.registerJob(task.id, taskJob)
                        try {
                            taskJob.await()
                        } finally {
                            NoticeUploadManager.clearCalls(task.id)
                            NoticeUploadManager.unregisterJob(task.id)
                        }
                    }
                    if (!NoticeUploadManager.isCancelled(task.id)) {
                        NoticeUploadManager.completeTask(applicationContext, task.id)
                    }
                } catch (_: CancellationException) {
                    android.util.Log.d("NoticeUpload", "Task ${task.id} cancelled by user")
                } catch (e: Throwable) {
                    if (NoticeUploadManager.isCancelled(task.id)) {
                        android.util.Log.d("NoticeUpload", "Task ${task.id} cancelled by user")
                        continue
                    }
                    android.util.Log.e("NoticeUpload", "Task ${task.id} failed: ${e.javaClass.simpleName}: ${e.message}", e)
                    if (isFatalError(e)) {
                        NoticeUploadManager.failTask(applicationContext, task.id, e.message)
                    } else {
                        val retries = NoticeUploadManager.recordRetry(applicationContext, task.id, e.message)
                        if (retries >= 6) {
                            NoticeUploadManager.failTask(applicationContext, task.id, e.message)
                        } else {
                            hasTransientError = true
                            val online = NoticeUploadManager.isOnline(applicationContext)
                            val waitLabel = if (online) "Retrying…" else "Waiting for internet"
                            NoticeUploadManager.setTaskProgress(task.id, 0, waitLabel, waiting = !online)
                            NoticeUploadManager.setStatus(
                                activeCount = remainingCount,
                                message = if (online) "Upload failed, retrying…" else "Waiting for internet to post notice…",
                                waiting = !online
                            )
                            if (!online) break
                        }
                    }
                }
            }
            if (!NoticeUploadManager.isOnline(applicationContext)) break
        }

        val left = NoticeUploadManager.getPendingTasks(applicationContext).count { !it.failed }
        if (left == 0) {
            NoticeUploadManager.setStatus(0, "")
        }
        return if (hasTransientError) Result.retry() else Result.success()
    }

    private suspend fun processTask(task: NoticeUploadManager.Task, remainingCount: Int) = coroutineScope {
        var committedId = task.committedNoticeId

        // Launch ClassMate AI in parallel immediately so it gets FULL response time
        val aiDeferred = if (task.rawBody.isNotBlank() && !task.aiEnriched) {
            async {
                runCatching {
                    val response = ClassMateAuthApi.ai(
                        JSONObject()
                            .put("mode", "auto_notice")
                            .put("batch_id", task.batchId)
                            .put("request_id", UUID.randomUUID().toString())
                            .put("text", task.effectiveBody)
                    )
                    val result = response.optJSONObject("result")
                    val title = result?.optString("title")?.trim().orEmpty()
                    val body = result?.optString("body")?.replace("\r\n", "\n")?.trim().orEmpty()
                    Pair(title, body)
                }.getOrNull()
            }
        } else {
            null
        }

        // Phase 1: Upload any pending attachments (batch prepare ONCE + up to 3 concurrent PUTs)
        if (NoticeUploadManager.isCancelled(task.id)) return@coroutineScope
        val pendingAtts = task.attachments.filter { it.uploadedStorageKey.isNullOrBlank() }
        if (committedId == null && pendingAtts.isNotEmpty()) {
            val missing = pendingAtts.firstOrNull { !File(it.localPath).exists() }
            if (missing != null) {
                throw IllegalStateException("Selected attachment file is no longer available.")
            }

            NoticeUploadManager.setTaskProgress(task.id, 5, "Preparing…")
            NoticeUploadManager.setStatus(
                remainingCount,
                if (pendingAtts.size == 1) "Preparing ${pendingAtts.first().fileName}…"
                else "Preparing ${pendingAtts.size} attachments…"
            )

            val filesPayload = JSONArray()
            pendingAtts.forEach { att ->
                filesPayload.put(
                    JSONObject()
                        .put("file_name", att.fileName)
                        .put("mime_type", att.mimeType)
                        .put("size_bytes", att.sizeBytes)
                )
            }
            val preparedItems = ClassMateAuthApi.prepareNoticeAttachmentsBatch(filesPayload)
            if (preparedItems.length() != pendingAtts.size) {
                throw IllegalStateException("Could not prepare all attachments.")
            }

            val sem = Semaphore(3)
            val progressMap = ConcurrentHashMap<String, Int>()
            val totalAtts = pendingAtts.size

            pendingAtts.mapIndexed { idx, att ->
                async {
                    sem.withPermit {
                        if (NoticeUploadManager.isCancelled(task.id)) {
                            throw CancellationException("Upload cancelled by user")
                        }
                        val slot = preparedItems.getJSONObject(idx)
                        val storageKey = slot.getString("storage_key")
                        val uploadUrl = slot.getString("upload_url")
                        val publicUrl = slot.optString("public_url")
                        val resolvedName = slot.optString("file_name").ifBlank { att.fileName }
                        val resolvedMime = slot.optString("mime_type").ifBlank { att.mimeType }
                        val file = File(att.localPath)

                        ClassMateAuthApi.uploadPreparedNoticeAttachment(
                            stagedFile = file,
                            uploadUrl = uploadUrl,
                            mimeType = resolvedMime,
                            onCallCreated = { call ->
                                NoticeUploadManager.registerCall(task.id, call)
                            }
                        ) { pct ->
                            if (NoticeUploadManager.isCancelled(task.id)) {
                                throw CancellationException("Upload cancelled by user")
                            }
                            progressMap[att.id] = pct
                            val avg = (progressMap.values.sum() / totalAtts).coerceIn(0, 100)
                            val label = if (totalAtts == 1) "Uploading ${att.fileName} $pct%"
                            else "Uploading $totalAtts attachments… $avg%"
                            NoticeUploadManager.setTaskProgress(task.id, avg, "Uploading $avg%")
                            NoticeUploadManager.setStatus(remainingCount, label)
                        }

                        if (NoticeUploadManager.isCancelled(task.id)) {
                            throw CancellationException("Upload cancelled by user")
                        }

                        NoticeUploadManager.updateAttachmentUploaded(
                            context = applicationContext,
                            taskId = task.id,
                            attachmentId = att.id,
                            storageKey = storageKey,
                            publicUrl = publicUrl,
                            resolvedFileName = resolvedName,
                            resolvedMimeType = resolvedMime
                        )

                        // Cache uploaded PDF locally & pre-render Page-1 preview so sender sees instant preview + Open state
                        if (resolvedMime.equals("application/pdf", ignoreCase = true) || resolvedName.endsWith(".pdf", ignoreCase = true)) {
                            runCatching {
                                val cacheDir = File(applicationContext.cacheDir, "notice_files").apply { mkdirs() }
                                val cachedPdf = File(cacheDir, com.shuaib.classmate.notices.NoticeFileDownloader.safeFileName(resolvedName, "pdf"))
                                if (file.exists() && file.length() > 0L) {
                                    file.copyTo(cachedPdf, overwrite = true)
                                    com.shuaib.classmate.notices.NoticeFileDownloader.recordDownloadedFile(
                                        context = applicationContext,
                                        logicalKey = null,
                                        suggestedFileName = resolvedName,
                                        actualFileName = cachedPdf.name
                                    )
                                    com.shuaib.classmate.notices.PdfPreviewRenderer.loadOrRender(
                                        context = applicationContext,
                                        logicalKey = publicUrl.ifBlank { resolvedName },
                                        suggestedFileName = cachedPdf.name,
                                        declaredMime = "application/pdf"
                                    )
                                }
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        // Phase 2: Commit notice immediately (use AI result ONLY if already done; never stall posting!)
        if (NoticeUploadManager.isCancelled(task.id)) return@coroutineScope
        var mergedAiIntoInitialPost = false
        if (committedId == null) {
            val aiReady = if (aiDeferred != null && aiDeferred.isCompleted) aiDeferred.await() else null
            val smartFallbackTitle = buildSmartAttachmentTitle(task)
            val finalTitle = if (task.rawBody.isBlank()) {
                smartFallbackTitle
            } else {
                aiReady?.first?.takeIf { it.isNotBlank() } ?: task.fallbackTitle
            }
            val finalBody = if (task.rawBody.isBlank()) {
                ""
            } else {
                aiReady?.second?.takeIf { it.isNotBlank() } ?: task.rawBody
            }
            if (aiReady != null && (aiReady.first.isNotBlank() || aiReady.second.isNotBlank())) {
                mergedAiIntoInitialPost = true
            }

            val latestTask = NoticeUploadManager.getPendingTasks(applicationContext)
                .firstOrNull { it.id == task.id } ?: task

            val stagedAttachments = JSONArray()
            latestTask.attachments.forEach { att ->
                val key = att.uploadedStorageKey ?: return@forEach
                stagedAttachments.put(
                    JSONObject()
                        .put("storage_key", key)
                        .put("file_name", att.fileName)
                        .put("mime_type", att.mimeType)
                        .put("size_bytes", att.sizeBytes)
                        .put("url", att.uploadedUrl ?: "")
                )
            }

            NoticeUploadManager.setTaskProgress(task.id, 98, "Posting…")
            NoticeUploadManager.setStatus(remainingCount, "Posting notice…")
            val postRes = ClassMateAuthApi.rpc(
                "post_notice",
                JSONObject()
                    .put("target_batch", task.batchId)
                    .put("target_course", task.courseId ?: JSONObject.NULL)
                    .put("notice_title", finalTitle)
                    .put("notice_body", finalBody)
                    .put("target_attachments", stagedAttachments)
                    .put("client_request_id", task.clientRequestId)
            )
            val createdObj = postRes.optJSONObject("notice") ?: postRes
            committedId = createdObj.optString("id").takeIf { it.isNotBlank() }
            if (!committedId.isNullOrBlank()) {
                NoticeUploadManager.markCommitted(applicationContext, task.id, committedId, cleanupFiles = true)
            }
            NoticeUploadManager.emitPublished(postRes)
        }

        // Phase 3: Give ClassMate AI FULL time to finish and silently enrich title & formatting (no duplicate push)
        if (!NoticeUploadManager.isCancelled(task.id) && !mergedAiIntoInitialPost && aiDeferred != null && !committedId.isNullOrBlank()) {
            val aiResult = aiDeferred.await()
            val aiTitle = aiResult?.first?.takeIf { it.isNotBlank() }
            val aiBody = aiResult?.second?.takeIf { it.isNotBlank() }
            if (aiTitle != null || aiBody != null) {
                runCatching {
                    ClassMateAuthApi.rpc(
                        "enrich_notice_ai",
                        JSONObject()
                            .put("target_id", committedId)
                            .put("target_title", aiTitle ?: task.fallbackTitle)
                            .put("target_body", aiBody ?: task.rawBody)
                    )
                    NoticeUploadManager.emitEnriched()
                }
            }
        }
    }

    private fun buildSmartAttachmentTitle(task: NoticeUploadManager.Task): String {
        if (task.attachments.isEmpty()) return task.fallbackTitle.ifBlank { "Batch Notice" }
        val imgCount = task.attachments.count { it.isImage }
        val fileCount = task.attachments.size - imgCount
        return when {
            imgCount == 1 && fileCount == 0 -> "📷 Photo"
            imgCount > 1 && fileCount == 0 -> "📷 $imgCount Photos"
            imgCount == 0 && fileCount == 1 -> "📄 ${task.attachments.first().fileName.replace('_', ' ').substringBeforeLast('.').ifBlank { "Document" }}"
            imgCount == 0 && fileCount > 1 -> "📎 $fileCount Files"
            else -> "📎 $imgCount Photos, $fileCount ${if (fileCount == 1) "File" else "Files"}"
        }
    }

    private fun isFatalError(e: Throwable): Boolean {
        if (e is IllegalArgumentException || e is IllegalStateException) return true
        val msg = e.message.orEmpty()
        if (msg.contains("Session expired", ignoreCase = true)) return true
        if (msg.contains("permission denied", ignoreCase = true)) return true
        if (msg.contains("Unauthorized", ignoreCase = true)) return true
        if (msg.contains("403:", ignoreCase = true)) return true
        if (msg.contains("no longer available", ignoreCase = true)) return true
        return false
    }

    companion object {
        const val UNIQUE_WORK_NAME = "NoticeUploadWorker"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<NoticeUploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
