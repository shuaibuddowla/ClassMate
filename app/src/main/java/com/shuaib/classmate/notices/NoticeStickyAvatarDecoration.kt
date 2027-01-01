package com.shuaib.classmate.notices

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.shuaib.classmate.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Telegram-style sticky / floating sender avatar for the Notices stream.
 *
 * For each contiguous incoming sender group (same sender on the same day):
 * - Rests beside the latest (bottom-most) message of that group.
 * - While scrolling upward through a multi-notice group (or tall notice) whose bottom is
 *   below the visible feed area, floats smoothly above the bottom bar/composer so the
 *   reader always knows who posted the notices on screen.
 * - Smoothly hands off without overlap when the top of the current group meets the
 *   previous group or previous day's messages scrolling in from above.
 */
class NoticeStickyAvatarDecoration(
    private val adapter: NoticeFeedAdapter
) : RecyclerView.ItemDecoration() {

    companion object {
        private val AVATAR_BG_PALETTE = intArrayOf(
            Color.parseColor("#00A884"),
            Color.parseColor("#2563EB"),
            Color.parseColor("#7C3AED"),
            Color.parseColor("#DB2777"),
            Color.parseColor("#D97706"),
            Color.parseColor("#059669"),
            Color.parseColor("#0891B2"),
            Color.parseColor("#EA580C")
        )
    }

    private val circleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val initialsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val shaderMatrix = Matrix()

    private val bitmapCache = object : LruCache<String, Bitmap>(48) {}
    private val inFlightUrls = HashSet<String>()

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val lm = parent.layoutManager as? LinearLayoutManager ?: return
        val rows = adapter.currentList
        if (rows.isEmpty()) return

        val firstVis = lm.findFirstVisibleItemPosition()
        val lastVis = lm.findLastVisibleItemPosition()
        if (firstVis == RecyclerView.NO_POSITION || lastVis == RecyclerView.NO_POSITION) return

        val density = parent.resources.displayMetrics.density
        val avatarSizePx = 25f * density
        val radius = avatarSizePx * 0.5f
        val avatarLeftPx = 6f * density
        val centerX = avatarLeftPx + radius

        borderPaint.strokeWidth = (0.6f * density).coerceAtLeast(1f)
        borderPaint.color = ContextCompat.getColor(parent.context, R.color.cm_notice_premium_stroke)
        initialsPaint.textSize = 10f * density

        val stickyBottomLimitY = (parent.height - parent.paddingBottom - 4f * density)
            .coerceAtLeast(parent.paddingTop + avatarSizePx)
        val stickyAvatarTopY = stickyBottomLimitY - avatarSizePx

        val currentUser = adapter.currentUserId.trim()
        var idx = firstVis.coerceAtLeast(0)
        val maxIdx = lastVis.coerceAtMost(rows.lastIndex)

        val processedGroupStarts = HashSet<Int>()

        while (idx <= maxIdx) {
            val row = rows.getOrNull(idx)
            if (row !is NoticeFeedRow.NoticeCard || isOutgoing(row.model, currentUser)) {
                idx++
                continue
            }

            // Walk backward to the exact start of this contiguous incoming sender+day group
            var groupStart = idx
            while (groupStart > 0) {
                val cur = rows[groupStart] as? NoticeFeedRow.NoticeCard ?: break
                if (cur.isFirstInGroup) break
                val prev = rows[groupStart - 1] as? NoticeFeedRow.NoticeCard ?: break
                if (isOutgoing(prev.model, currentUser)) break
                groupStart--
            }

            // Walk forward to the exact end of this contiguous incoming sender+day group
            var groupEnd = idx
            while (groupEnd < rows.lastIndex) {
                val next = rows[groupEnd + 1] as? NoticeFeedRow.NoticeCard ?: break
                if (next.isFirstInGroup || isOutgoing(next.model, currentUser)) break
                groupEnd++
            }

            if (processedGroupStarts.add(groupStart)) {
                val representative = (rows[groupEnd] as NoticeFeedRow.NoticeCard).model
                val groupTopY = resolveBubbleTopY(lm, groupStart, density) ?: Float.NEGATIVE_INFINITY
                val groupBottomY = resolveBubbleBottomY(lm, groupEnd, density) ?: Float.POSITIVE_INFINITY

                if (groupBottomY > groupTopY) {
                    val restingTopY = groupBottomY - avatarSizePx
                    val clampedTopY = maxOf(groupTopY, min(restingTopY, stickyAvatarTopY))

                    if (clampedTopY + avatarSizePx >= 0f && clampedTopY <= parent.height) {
                        val centerY = clampedTopY + radius
                        drawAvatarCircle(
                            canvas = canvas,
                            parent = parent,
                            model = representative,
                            cx = centerX,
                            cy = centerY,
                            radius = radius
                        )
                    }
                }
            }

            idx = groupEnd + 1
        }
    }

    private fun isOutgoing(model: NoticePresentationModel, cleanCurrentUser: String): Boolean {
        return cleanCurrentUser.isNotBlank() && model.authorId.trim() == cleanCurrentUser
    }

    private fun resolveBubbleTopY(lm: LinearLayoutManager, adapterPos: Int, density: Float): Float? {
        val itemView = lm.findViewByPosition(adapterPos) ?: return null
        val card = itemView.findViewById<View>(R.id.cardRoot)
        if (card != null) {
            return (itemView.top + offsetTopRelativeTo(card, itemView)).toFloat() + (1f * density)
        }
        return (itemView.top + itemView.paddingTop).toFloat()
    }

    private fun resolveBubbleBottomY(lm: LinearLayoutManager, adapterPos: Int, density: Float): Float? {
        val itemView = lm.findViewByPosition(adapterPos) ?: return null
        val card = itemView.findViewById<View>(R.id.cardRoot)
        if (card != null && card.height > 0) {
            return (itemView.top + offsetTopRelativeTo(card, itemView) + card.height).toFloat()
        }
        return (itemView.bottom - itemView.paddingBottom).toFloat()
    }

    private fun offsetTopRelativeTo(descendant: View, ancestor: View): Int {
        var top = descendant.top
        var p = descendant.parent
        while (p is View && p !== ancestor) {
            top += p.top
            p = p.parent
        }
        return top
    }

    private fun drawAvatarCircle(
        canvas: Canvas,
        parent: RecyclerView,
        model: NoticePresentationModel,
        cx: Float,
        cy: Float,
        radius: Float
    ) {
        val avatarUrl = model.authorAvatarUrl?.trim().orEmpty()
        val cachedBitmap = if (avatarUrl.startsWith("https://")) bitmapCache.get(avatarUrl) else null

        if (cachedBitmap != null && !cachedBitmap.isRecycled && cachedBitmap.width > 0 && cachedBitmap.height > 0) {
            val shader = BitmapShader(cachedBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val diameter = radius * 2f
            val scale = maxOf(diameter / cachedBitmap.width.toFloat(), diameter / cachedBitmap.height.toFloat())
            val dx = (cx - radius) - (cachedBitmap.width * scale - diameter) * 0.5f
            val dy = (cy - radius) - (cachedBitmap.height * scale - diameter) * 0.5f
            shaderMatrix.reset()
            shaderMatrix.setScale(scale, scale)
            shaderMatrix.postTranslate(dx, dy)
            shader.setLocalMatrix(shaderMatrix)
            bitmapPaint.shader = shader
            canvas.drawCircle(cx, cy, radius, bitmapPaint)
            bitmapPaint.shader = null
        } else {
            if (avatarUrl.startsWith("https://")) {
                requestAvatarBitmap(parent, avatarUrl, (radius * 2f).toInt().coerceAtLeast(48))
            }
            val cleanName = model.authorName.trim()
            val colorKey = model.authorId.ifBlank { cleanName.ifBlank { model.id } }
            circleFillPaint.color = AVATAR_BG_PALETTE[abs(colorKey.hashCode()) % AVATAR_BG_PALETTE.size]
            canvas.drawCircle(cx, cy, radius, circleFillPaint)

            val initials = extractInitials(cleanName)
            val textOffsetY = (initialsPaint.descent() + initialsPaint.ascent()) * 0.5f
            canvas.drawText(initials, cx, cy - textOffsetY, initialsPaint)
        }

        canvas.drawCircle(cx, cy, radius, borderPaint)
    }

    private fun extractInitials(cleanName: String): String {
        val parts = cleanName.split("\\s+".toRegex()).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "C"
            parts.size == 1 -> parts[0].take(1).uppercase(Locale.ENGLISH)
            else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.ENGLISH)
        }
    }

    private fun requestAvatarBitmap(parent: RecyclerView, url: String, sizePx: Int) {
        if (!inFlightUrls.add(url)) return
        val appContext = parent.context.applicationContext
        Glide.with(appContext)
            .asBitmap()
            .load(url)
            .override(sizePx, sizePx)
            .centerCrop()
            .diskCacheStrategy(DiskCacheStrategy.ALL)
            .into(object : CustomTarget<Bitmap>(sizePx, sizePx) {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    inFlightUrls.remove(url)
                    bitmapCache.put(url, resource)
                    parent.postInvalidateOnAnimation()
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    inFlightUrls.remove(url)
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    inFlightUrls.remove(url)
                }
            })
    }
}
