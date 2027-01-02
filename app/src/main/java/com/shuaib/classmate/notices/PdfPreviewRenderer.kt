package com.shuaib.classmate.notices

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class PdfPreviewInfo(
    val thumbnail: Bitmap,
    val pageCount: Int
)

/**
 * Renders and caches lightweight Page-1 JPEG thumbnails for already-downloaded PDFs
 * using Android's built-in [PdfRenderer]. Zero server cost, zero extra bandwidth,
 * and instant offline display after a PDF is downloaded once.
 */
object PdfPreviewRenderer {

    private const val CACHE_DIR_NAME = "pdf_thumbs"
    private const val MAX_RENDER_WIDTH = 720
    private val memoryCache = android.util.LruCache<String, PdfPreviewInfo>(18)

    private fun hashKey(key: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val bytes = md.digest(key.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(20)
    }

    private fun thumbFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        return File(dir, "${hashKey(key)}.jpg")
    }

    private fun metaFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        return File(dir, "${hashKey(key)}.meta")
    }

    /** Fast in-memory check for RecyclerView bind without disk IO. */
    fun getCachedMemory(key: String): PdfPreviewInfo? = memoryCache.get(key)

    /**
     * Loads a cached thumbnail or renders Page 1 from the local downloaded PDF copy.
     * Returns null if the PDF is not yet downloaded locally or cannot be rendered.
     */
    suspend fun loadOrRender(
        context: Context,
        logicalKey: String,
        suggestedFileName: String,
        declaredMime: String? = null
    ): PdfPreviewInfo? = withContext(Dispatchers.IO) {
        val cacheKey = logicalKey.ifBlank { suggestedFileName }
        memoryCache.get(cacheKey)?.let { return@withContext it }

        val tFile = thumbFile(context, cacheKey)
        val mFile = metaFile(context, cacheKey)
        if (tFile.exists() && tFile.length() > 0L) {
            val bmp = BitmapFactory.decodeFile(tFile.absolutePath)
            val pages = runCatching { mFile.readText().trim().toInt() }.getOrDefault(0)
            if (bmp != null) {
                val info = PdfPreviewInfo(bmp, pages)
                memoryCache.put(cacheKey, info)
                return@withContext info
            }
        }

        val pfd = openLocalPdfPfd(context, suggestedFileName, declaredMime, logicalKey.takeIf { it.isNotBlank() })
            ?: return@withContext null

        pfd.use { descriptor ->
            runCatching {
                PdfRenderer(descriptor).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val srcW = page.width.coerceAtLeast(1)
                        val srcH = page.height.coerceAtLeast(1)
                        val targetW = MAX_RENDER_WIDTH.coerceAtLeast(240)
                        val scale = targetW.toFloat() / srcW.toFloat()
                        val targetH = (srcH * scale).toInt().coerceIn(240, 1100)
                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        runCatching {
                            FileOutputStream(tFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                            mFile.writeText(pageCount.toString())
                        }
                        val info = PdfPreviewInfo(bitmap, pageCount)
                        memoryCache.put(cacheKey, info)
                        info
                    }
                }
            }.onFailure { err ->
                android.util.Log.w("PdfPreview", "Failed rendering $suggestedFileName: ${err.message}")
            }.getOrNull()
        }
    }

    private fun openLocalPdfPfd(
        context: Context,
        suggestedFileName: String,
        declaredMime: String?,
        logicalKey: String?
    ): ParcelFileDescriptor? {
        val localFile = NoticeFileDownloader.findExistingLocalCacheFile(context, suggestedFileName, declaredMime, logicalKey)
            ?: NoticeFileDownloader.findExistingLocalCacheFile(context, suggestedFileName, declaredMime, null)
        if (localFile != null && localFile.exists() && localFile.length() > 0L) {
            return runCatching {
                ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull()
        }
        val publicUri: Uri = NoticeFileDownloader.findExistingPublicDownloadUri(context, suggestedFileName, declaredMime, logicalKey)
            ?: NoticeFileDownloader.findExistingPublicDownloadUri(context, suggestedFileName, declaredMime, null)
            ?: return null
        return runCatching {
            context.contentResolver.openFileDescriptor(publicUri, "r")
        }.getOrNull()
    }
}
