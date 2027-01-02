package com.shuaib.classmate.notices

import com.shuaib.classmate.workers.LibraryUploadManager
import com.shuaib.classmate.workers.NoticeUploadManager
import org.json.JSONObject

/**
 * Projects queued, in-flight, and failed outgoing uploads (Notices and Course Materials)
 * into optimistic chat bubbles at the bottom of the Notices stream.
 *
 * Extracted from ClassMateAcademicScreensSupabase.kt to keep upload bubble mapping
 * modular and easy to maintain.
 */
object NoticeOptimisticUploadMapper {

    fun buildOptimisticNoticeRows(
        activeBatch: String,
        authorId: String,
        authorName: String,
        authorRole: String,
        authorIsCr: Boolean
    ): List<NoticeFeedRow.NoticeCard> {
        val liveProgressMap = NoticeUploadManager.taskProgress.value
        return NoticeUploadManager.pendingTasks.value
            .filter { it.batchId == activeBatch && it.committedNoticeId.isNullOrBlank() }
            .map { task ->
                val prog = liveProgressMap[task.id]
                val isFailed = task.failed
                val localAtts = task.attachments.map { a ->
                    NoticeAttachmentItem(
                        id = a.id,
                        storageKey = "",
                        url = "file://${a.localPath}",
                        fileName = a.fileName,
                        fileType = a.mimeType,
                        sizeBytes = a.sizeBytes
                    )
                }
                val statusText = when {
                    isFailed -> "Failed · Tap to retry"
                    else -> prog?.label ?: "Preparing…"
                }
                NoticeFeedRow.NoticeCard(
                    model = NoticePresentationModel(
                        id = "optimistic_${task.id}",
                        title = task.fallbackTitle,
                        cleanBody = task.rawBody,
                        rawBody = task.rawBody,
                        rawPublishedAt = "",
                        publishedAtText = statusText,
                        authorId = authorId,
                        authorName = authorName.ifBlank { "You" },
                        authorRole = authorRole,
                        authorIsCr = authorIsCr,
                        authorAvatarUrl = null,
                        isResource = false,
                        isCancellation = false,
                        isPoll = false,
                        assessmentId = null,
                        resourceId = null,
                        classChangeId = null,
                        isReadByMe = true,
                        readCount = 0,
                        readerAvatars = emptyList(),
                        reactionCount = 0,
                        isLikedByMe = false,
                        commentsCount = 0,
                        isPinned = false,
                        translationText = null,
                        isTranslating = false,
                        isExpanded = false,
                        isUploading = !isFailed,
                        isUploadFailed = isFailed,
                        uploadProgressPct = if (isFailed) 0 else (prog?.pct ?: 0),
                        uploadStatusLabel = statusText,
                        poll = null,
                        attachments = localAtts,
                        rawJson = JSONObject()
                    ),
                    showTail = true,
                    showAvatar = false,
                    showAuthorHeader = false,
                    isFirstInGroup = false
                )
            }
    }

    fun buildOptimisticLibraryRows(
        activeBatch: String,
        authorId: String,
        authorName: String,
        authorRole: String,
        authorIsCr: Boolean
    ): List<NoticeFeedRow.NoticeCard> {
        val libProgressMap = LibraryUploadManager.taskProgress.value
        return LibraryUploadManager.pendingTasks.value
            .filter { it.batchId == activeBatch }
            .map { task ->
                val prog = libProgressMap[task.id]
                val isFailed = task.failed || prog?.status == LibraryUploadManager.Status.FAILED
                val statusText = when {
                    isFailed -> "Failed · Tap to retry"
                    prog?.status == LibraryUploadManager.Status.WAITING_FOR_NETWORK -> "Waiting for internet"
                    prog?.status == LibraryUploadManager.Status.UPLOADING -> {
                        val phase = prog.error
                        when {
                            phase == "Preparing…" || phase == "Finishing…" -> phase
                            prog.percent >= 100 -> "Finishing…"
                            prog.percent in 1..99 -> "Uploading ${prog.percent}%"
                            else -> "Preparing…"
                        }
                    }
                    prog?.status == LibraryUploadManager.Status.COMPLETED -> "Finishing…"
                    else -> "Preparing…"
                }
                val captionText = if (task.courseName.isNotBlank()) {
                    "Uploading course material for **${task.courseName}**"
                } else {
                    "Uploading course material…"
                }
                NoticeFeedRow.NoticeCard(
                    model = NoticePresentationModel(
                        id = "optimistic_lib_${task.id}",
                        title = task.title,
                        cleanBody = captionText,
                        rawBody = captionText,
                        rawPublishedAt = "",
                        publishedAtText = statusText,
                        authorId = authorId,
                        authorName = authorName.ifBlank { "You" },
                        authorRole = authorRole,
                        authorIsCr = authorIsCr,
                        authorAvatarUrl = null,
                        isResource = true,
                        isCancellation = false,
                        isPoll = false,
                        assessmentId = null,
                        resourceId = null,
                        classChangeId = null,
                        isReadByMe = true,
                        readCount = 0,
                        readerAvatars = emptyList(),
                        reactionCount = 0,
                        isLikedByMe = false,
                        commentsCount = 0,
                        isPinned = false,
                        translationText = null,
                        isTranslating = false,
                        isExpanded = false,
                        isUploading = !isFailed,
                        isUploadFailed = isFailed,
                        uploadProgressPct = if (isFailed) 0 else (prog?.percent ?: 0),
                        uploadStatusLabel = statusText,
                        poll = null,
                        attachments = listOf(
                            NoticeAttachmentItem(
                                id = task.id,
                                storageKey = "",
                                url = "file://${task.filePath}",
                                fileName = task.fileName,
                                fileType = task.mimeType,
                                sizeBytes = task.sizeBytes
                            )
                        ),
                        rawJson = JSONObject()
                    ),
                    showTail = true,
                    showAvatar = false,
                    showAuthorHeader = false,
                    isFirstInGroup = false
                )
            }
    }
}
