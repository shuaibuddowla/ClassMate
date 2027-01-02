package com.shuaib.classmate.notices

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Downloads notice attachments (PDF, DOCX, PPTX, XLSX, ZIP, etc.) directly inside the app
 * with the exact uploaded filename:
 * 1. Saves a permanent copy into the user's public `Downloads/ClassMate/` folder via MediaStore.
 * 2. Keeps a fast cached copy in `cacheDir/notice_files/` for immediate FileProvider handoff.
 * 3. Opens via [Intent.ACTION_VIEW] with ClipData read grants so Google Drive and system pickers
 *    always launch cleanly on Android 11–16.
 */
object NoticeFileDownloader {

    private val EXT_MIME_MAP = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "zip" to "application/zip",
        "rar" to "application/x-rar-compressed",
        "7z" to "application/x-7z-compressed",
        "csv" to "text/csv",
        "txt" to "text/plain",
        "rtf" to "application/rtf",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "odp" to "application/vnd.oasis.opendocument.presentation"
    )

    fun resolveMimeType(fileName: String, rawMime: String? = null, file: File? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        EXT_MIME_MAP[ext]?.let { return it }
        val cleanRaw = rawMime?.substringBefore(';')?.trim()?.lowercase()
        if (!cleanRaw.isNullOrBlank() && cleanRaw != "*/*" && cleanRaw != "application/octet-stream") {
            return cleanRaw
        }
        val mapped = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        if (!mapped.isNullOrBlank()) return mapped
        if (file != null && file.exists() && file.length() >= 4) {
            return sniffMimeFromBytes(file) ?: "application/octet-stream"
        }
        return "application/octet-stream"
    }

    private fun sniffMimeFromBytes(file: File): String? = runCatching {
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) }
        when {
            header[0] == 0x25.toByte() && header[1] == 0x50.toByte() &&
                header[2] == 0x44.toByte() && header[3] == 0x46.toByte() -> "application/pdf"
            header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() -> "application/zip"
            else -> null
        }
    }.getOrNull()

    private fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("filename\\*\\s*=\\s*UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)
        if (utf8Match != null) {
            return runCatching { URLDecoder.decode(utf8Match.groupValues[1].trim().trim('"'), "UTF-8") }.getOrNull()
        }
        val plainMatch = Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)
        return plainMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun safeFileName(rawName: String, fallbackExt: String = "pdf"): String {
        val base = rawName.trim()
            .removePrefix("Resource:")
            .removePrefix("📚")
            .trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBefore('?')
            .replace(Regex("[<>:\"/\\\\|?*]"), "_")
            .trim()
        if (base.isBlank()) return "ClassMate_Document.$fallbackExt"
        return if (base.contains('.')) base else "$base.$fallbackExt"
    }

    private val downloadedCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private const val PREFS_NAME = "classmate_downloaded_files"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun recordDownloadedFile(
        context: Context,
        logicalKey: String?,
        suggestedFileName: String,
        actualFileName: String
    ) {
        val cleanSuggested = safeFileName(suggestedFileName)
        val cleanActual = safeFileName(actualFileName)
        downloadedCache[cleanSuggested] = true
        downloadedCache[cleanActual] = true
        val editor = prefs(context).edit()
            .putString(cleanSuggested, cleanActual)
            .putString(cleanActual, cleanActual)
        if (!logicalKey.isNullOrBlank()) {
            downloadedCache["key:$logicalKey"] = true
            editor.putString("key:$logicalKey", cleanActual)
        }
        editor.apply()
    }

    private fun resolveRecordedName(context: Context, suggestedFileName: String, declaredMime: String? = null, logicalKey: String? = null): String {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val p = prefs(context)
        if (!logicalKey.isNullOrBlank()) {
            p.getString("key:$logicalKey", null)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return p.getString(cleanSuggested, null)?.takeIf { it.isNotBlank() } ?: cleanSuggested
    }

    private fun forgetRecordedFile(context: Context, suggestedFileName: String, actualFileName: String, logicalKey: String? = null) {
        downloadedCache[suggestedFileName] = false
        downloadedCache[actualFileName] = false
        val editor = prefs(context).edit()
            .remove(suggestedFileName)
            .remove(actualFileName)
        if (!logicalKey.isNullOrBlank()) {
            downloadedCache["key:$logicalKey"] = false
            editor.remove("key:$logicalKey")
        }
        editor.apply()
    }

    /** Returns the cached local file if present and non-empty (does not touch MediaStore). */
    fun findExistingLocalCacheFile(
        context: Context,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null
    ): File? {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetName = resolveRecordedName(context, cleanSuggested, declaredMime, logicalKey)
        val cached = File(File(context.cacheDir, "notice_files"), targetName)
        return if (cached.exists() && cached.length() > 0L) cached else null
    }

    /** Returns the MediaStore / Downloads content Uri if present and non-empty. */
    fun findExistingPublicDownloadUri(
        context: Context,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null
    ): Uri? {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetName = resolveRecordedName(context, cleanSuggested, declaredMime, logicalKey)
        return findPublicDownloadUri(context, targetName)
            ?: if (targetName != cleanSuggested) findPublicDownloadUri(context, cleanSuggested) else null
    }

    /** Tries to open an already-downloaded copy from cache or Downloads/ClassMate/ with zero network calls. */
    suspend fun tryOpenExistingLocal(
        context: Context,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null
    ): Boolean {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetName = resolveRecordedName(context, cleanSuggested, declaredMime, logicalKey)
        val cached = File(File(context.cacheDir, "notice_files"), targetName)
        if (cached.exists() && cached.length() > 0L) {
            recordDownloadedFile(context, logicalKey, cleanSuggested, cached.name)
            val mime = resolveMimeType(cached.name, declaredMime, cached)
            withContext(Dispatchers.Main) {
                openLocalFileWithPicker(context, cached, mime)
            }
            return true
        }
        val publicUri = withContext(Dispatchers.IO) {
            findPublicDownloadUri(context, targetName)
                ?: if (targetName != cleanSuggested) findPublicDownloadUri(context, cleanSuggested) else null
        }
        if (publicUri != null) {
            recordDownloadedFile(context, logicalKey, cleanSuggested, targetName)
            val mime = resolveMimeType(targetName, declaredMime)
            withContext(Dispatchers.Main) {
                openContentUriWithPicker(context, publicUri, targetName, mime)
            }
            return true
        }
        forgetRecordedFile(context, cleanSuggested, targetName, logicalKey)
        return false
    }

    fun fallbackExtFor(suggestedFileName: String, declaredMime: String? = null): String {
        return suggestedFileName.substringAfterLast('.', "").lowercase().takeIf { it in EXT_MIME_MAP }
            ?: EXT_MIME_MAP.entries.firstOrNull { it.value.equals(declaredMime, ignoreCase = true) }?.key
            ?: "pdf"
    }

    private fun localCacheFile(context: Context, suggestedFileName: String, declaredMime: String? = null): File {
        val cleanName = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetDir = File(context.cacheDir, "notice_files")
        return File(targetDir, cleanName)
    }

    private fun findPublicDownloadUri(context: Context, fileName: String): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/ClassMate"
                resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.SIZE),
                    "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf(fileName, "$relPath%"),
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val size = cursor.getLong(1)
                        if (size > 0L) {
                            val id = cursor.getLong(0)
                            return@runCatching android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                id
                            )
                        }
                    }
                }
                null
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "ClassMate"
                )
                val file = File(dir, fileName)
                if (file.exists() && file.length() > 0L) Uri.fromFile(file) else null
            }
        }.getOrNull()
    }

    /** Fast check for UI binding (checks cache dir & persistent verified state). */
    fun isDownloadedFast(
        context: Context,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null
    ): Boolean {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetName = resolveRecordedName(context, cleanSuggested, declaredMime, logicalKey)
        val cached = File(File(context.cacheDir, "notice_files"), targetName)
        if (cached.exists() && cached.length() > 0L) {
            downloadedCache[cleanSuggested] = true
            downloadedCache[targetName] = true
            return true
        }
        if (!logicalKey.isNullOrBlank() && downloadedCache["key:$logicalKey"] == true) return true
        if (downloadedCache[targetName] == true) return true
        if (downloadedCache[cleanSuggested] == true) return true
        return prefs(context).contains(cleanSuggested) || (!logicalKey.isNullOrBlank() && prefs(context).contains("key:$logicalKey"))
    }

    /** Thorough check including public `Downloads/ClassMate/` (safe for IO threads). */
    fun isDownloadedOnStorage(
        context: Context,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null
    ): Boolean {
        val cleanSuggested = safeFileName(suggestedFileName, fallbackExtFor(suggestedFileName, declaredMime))
        val targetName = resolveRecordedName(context, cleanSuggested, declaredMime, logicalKey)
        val cached = File(File(context.cacheDir, "notice_files"), targetName)
        if (cached.exists() && cached.length() > 0L) {
            recordDownloadedFile(context, logicalKey, cleanSuggested, cached.name)
            return true
        }
        val existsInDownloads = findPublicDownloadUri(context, targetName) != null ||
            (targetName != cleanSuggested && findPublicDownloadUri(context, cleanSuggested) != null)
        if (existsInDownloads) {
            recordDownloadedFile(context, logicalKey, cleanSuggested, targetName)
            return true
        }
        forgetRecordedFile(context, cleanSuggested, targetName, logicalKey)
        return false
    }

    private fun openContentUriWithPicker(context: Context, contentUri: Uri, fileName: String, mimeType: String) {
        fun buildViewIntent(type: String): Intent {
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, type)
                clipData = ClipData.newUri(context.contentResolver, fileName, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val exactIntent = buildViewIntent(mimeType)
        if (context.packageManager.queryIntentActivities(exactIntent, 0).isNotEmpty()) {
            val chooser = Intent.createChooser(exactIntent, "Open $fileName").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(chooser) }.isSuccess) return
        }
        val wildcardIntent = buildViewIntent("*/*")
        val wildcardChooser = Intent.createChooser(wildcardIntent, "Open $fileName").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(wildcardChooser) }.isSuccess) return
        Toast.makeText(context, "No app found to open $fileName", Toast.LENGTH_LONG).show()
    }

    suspend fun downloadAndOpen(
        context: Context,
        downloadUrl: String,
        suggestedFileName: String,
        declaredMime: String? = null,
        logicalKey: String? = null,
        onProgress: (Int) -> Unit = {}
    ) {
        if (tryOpenExistingLocal(context, suggestedFileName, declaredMime, logicalKey)) {
            return
        }
        val fallbackExt = fallbackExtFor(suggestedFileName, declaredMime)
        val initialCleanName = safeFileName(suggestedFileName, fallbackExt)
        val targetDir = File(context.cacheDir, "notice_files").apply { mkdirs() }

        withContext(Dispatchers.Main) {
            Toast.makeText(context, "Downloading $initialCleanName…", Toast.LENGTH_SHORT).show()
        }

        val (downloadedFile, serverMime) = withContext(Dispatchers.IO) {
            val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                requestMethod = "GET"
            }
            var tmpFile: File? = null
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Server returned HTTP $code")
                }
                val contentDispName = parseContentDispositionFileName(conn.getHeaderField("Content-Disposition"))
                val contentTypeHeader = conn.contentType
                val preferredName = when {
                    suggestedFileName.isNotBlank() && !suggestedFileName.startsWith("ClassMate_File", true) && !suggestedFileName.startsWith("resource_", true) -> suggestedFileName
                    !contentDispName.isNullOrBlank() -> contentDispName
                    else -> suggestedFileName
                }
                val resolvedName = safeFileName(preferredName, fallbackExt)
                val finalFile = File(targetDir, resolvedName)
                tmpFile = File(targetDir, "$resolvedName.part")

                val contentLength = conn.contentLengthLong
                var downloadedBytes = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (contentLength > 0L) {
                                val pct = ((downloadedBytes * 100L) / contentLength).toInt().coerceIn(0, 100)
                                if (pct == 100 || pct - lastPct >= 2) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 0L) {
                    if (finalFile.exists()) finalFile.delete()
                    tmpFile.renameTo(finalFile)
                    finalFile to (declaredMime?.takeIf { it.isNotBlank() } ?: contentTypeHeader)
                } else {
                    throw IllegalStateException("Downloaded file was empty")
                }
            } catch (e: Exception) {
                runCatching { tmpFile?.delete() }
                throw e
            } finally {
                conn.disconnect()
            }
        }

        val resolvedMime = resolveMimeType(downloadedFile.name, serverMime, downloadedFile)
        recordDownloadedFile(context, logicalKey, initialCleanName, downloadedFile.name)

        // Save to user's visible phone storage (Downloads/ClassMate/)
        val savedToDownloads = withContext(Dispatchers.IO) {
            saveCopyToPublicDownloads(context, downloadedFile, resolvedMime)
        }

        withContext(Dispatchers.Main) {
            if (savedToDownloads) {
                Toast.makeText(
                    context,
                    "Saved to Downloads/ClassMate/${downloadedFile.name}",
                    Toast.LENGTH_SHORT
                ).show()
            }
            openLocalFileWithPicker(context, downloadedFile, resolvedMime)
        }
    }

    private fun saveCopyToPublicDownloads(context: Context, sourceFile: File, mimeType: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/ClassMate"
                // Avoid duplicate copies when re-opening the same notice attachment
                val existingCursor = resolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Downloads._ID),
                    "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf(sourceFile.name, "$relPath%"),
                    null
                )
                val alreadyExists = existingCursor?.use { it.moveToFirst() } == true
                if (alreadyExists) return true

                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, sourceFile.name)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output, bufferSize = 8192)
                    }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "ClassMate"
                ).apply { mkdirs() }
                val dest = File(dir, sourceFile.name)
                if (!dest.exists() || dest.length() == 0L) {
                    sourceFile.copyTo(dest, overwrite = true)
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        arrayOf(dest.absolutePath),
                        arrayOf(mimeType),
                        null
                    )
                }
                true
            }
        }.getOrDefault(false)
    }

    fun openLocalFileWithPicker(context: Context, file: File, mimeType: String) {
        val contentUri: Uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } catch (e: Exception) {
            Toast.makeText(context, "Could not share file: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        fun buildViewIntent(type: String): Intent {
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, type)
                clipData = ClipData.newUri(context.contentResolver, file.name, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

        val exactIntent = buildViewIntent(mimeType)
        val canHandleExact = context.packageManager.queryIntentActivities(exactIntent, 0).isNotEmpty()
        if (canHandleExact) {
            val chooser = Intent.createChooser(exactIntent, "Open ${file.name}").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(chooser) }.isSuccess) return
        }

        val docsIntent = buildViewIntent(mimeType).apply {
            setPackage("com.google.android.apps.docs")
        }
        if (runCatching { context.startActivity(docsIntent) }.isSuccess) return

        val wildcardIntent = buildViewIntent("*/*")
        val wildcardChooser = Intent.createChooser(wildcardIntent, "Open ${file.name}").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(wildcardChooser) }.isSuccess) return

        Toast.makeText(
            context,
            "No app found to open ${file.name}",
            Toast.LENGTH_LONG
        ).show()
    }
}
