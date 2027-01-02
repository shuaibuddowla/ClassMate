package com.shuaib.classmate.activities

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.Selection
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.method.ArrowKeyMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.doOnLayout
import com.shuaib.classmate.R
import com.shuaib.classmate.utils.ThemeColors
import java.util.regex.Pattern
import kotlin.math.hypot

internal object ClassMateNoticeText {
    const val MAX_PREVIEW_LINES = 10
    const val SUFFIX_MORE = "… see more"
    const val SUFFIX_LESS = "  see less"

    val BOLD_PATTERN: Pattern = Pattern.compile("(?<=(?:^|[\\s(\\[{\"'`]))(?:\\*\\*|\\*)([^\\s\\*](?:[^\\*\n]*?[^\\s\\*])?)(?:\\*\\*|\\*)(?=(?:$|[\\s)\\]}'\",.!?`]))")
    val ITALIC_PATTERN: Pattern = Pattern.compile("(?<=(?:^|[\\s(\\[{\"'`]))_([^\\s_](?:[^_\n]*?[^\\s_])?)_(?=(?:$|[\\s)\\]}'\",.!?`]))")
    val STRIKE_PATTERN: Pattern = Pattern.compile("(?<=(?:^|[\\s(\\[{\"'`]))(?:~~|~)([^\\s~](?:[^~\n]*?[^\\s~])?)(?:~~|~)(?=(?:$|[\\s)\\]}'\",.!?`]))")
    val MONO_PATTERN: Pattern = Pattern.compile("(?<=(?:^|[\\s(\\[{\"'`]))(?:```|`)([^\\s`\n](?:[^`\n]*?[^\\s`\n])?)(?:```|`)(?=(?:$|[\\s)\\]}'\",.!?`]))")
    val BULLET_LINE_PATTERN: Pattern = Pattern.compile("(?m)^(\\s*)(?:[-*])\\s+")

    val WEB_URL_PATTERN: Pattern = Pattern.compile(
        "(?:https?://|www\\.)[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-]|" +
            "\\b[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?)*\\." +
            "(?:com|org|net|edu|gov|mil|app|dev|io|co|me|bd|ai|tech|xyz|info|biz|tv|cc|live|online|site|page|link|store|cloud|space|uk|us|ca|de|in|eu|au|fr|jp|gg|so|gl|ly|to|mobi|pro|name|asia|int|arpa)" +
            "(?::[0-9]{1,5})?(?:/[a-zA-Z0-9+&@#/%?=~_|!:,.;-]*[a-zA-Z0-9+&@#/%=~_|-]|(?!/))",
        Pattern.CASE_INSENSITIVE
    )

    fun isExpandable(body: String): Boolean {
        return body.count { it == '\n' } >= (MAX_PREVIEW_LINES - 1) || body.length > 280
    }

    fun normalizeUrl(rawUrl: String): String {
        return if (!rawUrl.startsWith("http://", ignoreCase = true) &&
            !rawUrl.startsWith("https://", ignoreCase = true)
        ) {
            "https://$rawUrl"
        } else {
            rawUrl
        }
    }

    fun openExternalUrl(context: Context, rawUrl: String) {
        try {
            val normalized = normalizeUrl(rawUrl)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Cannot open link: $rawUrl", Toast.LENGTH_SHORT).show()
        }
    }

    fun createSafeUrlSpan(view: View, rawUrl: String): ClickableSpan {
        return object : ClickableSpan() {
            override fun onClick(widget: View) {
                openExternalUrl(widget.context, rawUrl)
            }

            override fun updateDrawState(ds: TextPaint) {
                ds.color = view.context.getColor(R.color.cm_primary)
                ds.isUnderlineText = true
            }
        }
    }

    fun parseMarkup(context: Context, rawText: String, isForNotification: Boolean = false): SpannableStringBuilder {
        if (rawText.isBlank()) return SpannableStringBuilder("")

        // 1. Normalize bullet prefixes at start of lines (- or * followed by space)
        val normalizedText = BULLET_LINE_PATTERN.matcher(rawText).replaceAll("$1• ")
        val builder = SpannableStringBuilder(normalizedText)

        // 2. Monospace: ```code``` or `code`
        if (isForNotification) {
            applyInlineMarkup(builder, MONO_PATTERN) {
                listOf(
                    TypefaceSpan("monospace"),
                    RelativeSizeSpan(0.92f)
                )
            }
        } else {
            val isDark = ThemeColors.isDark(context)
            val monoBgColor = if (isDark) 0xFF27272A.toInt() else 0xFFF4F4F5.toInt()
            val monoTextColor = if (isDark) 0xFFE4E4E7.toInt() else 0xFF27272A.toInt()

            applyInlineMarkup(builder, MONO_PATTERN) {
                listOf(
                    TypefaceSpan("monospace"),
                    BackgroundColorSpan(monoBgColor),
                    ForegroundColorSpan(monoTextColor),
                    RelativeSizeSpan(0.92f)
                )
            }
        }

        // 3. Bold: *bold* or **bold**
        applyInlineMarkup(builder, BOLD_PATTERN) {
            listOf(StyleSpan(Typeface.BOLD))
        }

        // 4. Italic: _italic_
        applyInlineMarkup(builder, ITALIC_PATTERN) {
            listOf(StyleSpan(Typeface.ITALIC))
        }

        // 5. Strikethrough: ~strike~ or ~~strike~~
        applyInlineMarkup(builder, STRIKE_PATTERN) {
            listOf(StrikethroughSpan())
        }

        return builder
    }

    private fun applyInlineMarkup(
        builder: SpannableStringBuilder,
        pattern: Pattern,
        createSpans: () -> List<Any>
    ) {
        var offset = 0
        val matcher = pattern.matcher(builder)
        while (offset < builder.length && matcher.find(offset)) {
            val matchStart = matcher.start()
            val matchEnd = matcher.end()
            val content = matcher.group(1) ?: ""
            builder.replace(matchStart, matchEnd, content)
            val contentEnd = matchStart + content.length
            for (span in createSpans()) {
                builder.setSpan(span, matchStart, contentEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            offset = contentEnd
            matcher.reset(builder)
        }
    }

    fun styled(view: TextView, text: String, query: String): SpannableStringBuilder {
        val result = parseMarkup(view.context, text)
        val textStr = result.toString()
        val matcher = WEB_URL_PATTERN.matcher(textStr)
        val linkColor = view.context.getColor(R.color.cm_primary)
        while (matcher.find()) {
            val start = matcher.start()
            val end = matcher.end()
            val rawUrl = matcher.group()
            result.setSpan(
                createSafeUrlSpan(view, rawUrl),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            result.setSpan(
                ForegroundColorSpan(linkColor),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            result.setSpan(
                UnderlineSpan(),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        if (query.isNotBlank()) {
            val highlightBg = 0xFFFDE047.toInt() // Crisp yellow highlighter ink
            val highlightText = 0xFF111827.toInt() // High-contrast dark ink on yellow
            val tokens = query.trim().split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .sortedByDescending { it.length }
            for (token in tokens) {
                var from = 0
                while (from < textStr.length) {
                    val found = textStr.indexOf(token, from, ignoreCase = true)
                    if (found < 0) break
                    result.setSpan(
                        BackgroundColorSpan(highlightBg),
                        found,
                        found + token.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    result.setSpan(
                        ForegroundColorSpan(highlightText),
                        found,
                        found + token.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    from = found + token.length
                }
            }
        }
        return result
    }

    abstract class ToggleExpandSpan : ClickableSpan()

    fun createLayout(
        text: CharSequence,
        paint: TextPaint,
        width: Int,
        includePad: Boolean = false,
        spacingAdd: Float = 0f,
        spacingMult: Float = 1f
    ): Layout {
        val safeWidth = width.coerceAtLeast(1)
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
                .setIncludePad(includePad)
                .setLineSpacing(spacingAdd, spacingMult)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(
                text, paint, safeWidth,
                Layout.Alignment.ALIGN_NORMAL,
                spacingMult, spacingAdd,
                includePad
            )
        }
    }

    fun measureLineCount(view: TextView, text: CharSequence, width: Int): Int {
        if (width <= 0 || text.isEmpty()) return 0
        return createLayout(
            text, view.paint, width,
            view.includeFontPadding, view.lineSpacingExtra, view.lineSpacingMultiplier
        ).lineCount
    }

    fun findSpanAt(widget: TextView, buffer: Spanned, touchX: Float, touchY: Float): ClickableSpan? {
        val layout = widget.layout ?: return null
        if (layout.lineCount == 0 || layout.height <= 0) return null
        val density = widget.resources.displayMetrics.density
        val haloPx = (18f * density).toInt()
        val x = touchX.toInt() - widget.totalPaddingLeft + widget.scrollX
        val y = touchY.toInt() - widget.totalPaddingTop + widget.scrollY

        // 1. Generous priority hit-test for "... see more" / "  see less" ToggleExpandSpan
        val toggleSpans = buffer.getSpans(0, buffer.length, ToggleExpandSpan::class.java)
        for (toggle in toggleSpans) {
            val start = buffer.getSpanStart(toggle)
            val end = buffer.getSpanEnd(toggle)
            if (start < 0 || end <= start || start >= buffer.length) continue
            val startLine = layout.getLineForOffset(start.coerceAtMost(buffer.length - 1))
            val endLine = layout.getLineForOffset((end - 1).coerceIn(0, buffer.length - 1))
            val topBound = layout.getLineTop(startLine) - haloPx
            val bottomBound = layout.getLineBottom(endLine) + haloPx
            if (y in topBound..bottomBound) {
                val startX = layout.getPrimaryHorizontal(start)
                val lineRight = maxOf(layout.getLineRight(endLine), widget.width.toFloat())
                // If toggle wrapped across 2 lines or user tapped anywhere from toggle start to bubble's right edge
                if (startLine != endLine || (x >= (startX - haloPx).toInt() && x <= (lineRight + haloPx).toInt())) {
                    return toggle
                }
            }
        }

        // 2. Standard hit-test for inline web URL spans
        if (y < -haloPx || y > layout.height + haloPx) return null
        val line = layout.getLineForVertical(y.coerceIn(0, layout.height - 1))
        val lineLeft = layout.getLineLeft(line)
        val lineRight = layout.getLineRight(line)
        if (x < lineLeft - haloPx || x > lineRight + haloPx) return null
        val clampedX = x.toFloat().coerceIn(lineLeft, lineRight)
        val off = layout.getOffsetForHorizontal(line, clampedX)
        val spans = buffer.getSpans(0, buffer.length, ClickableSpan::class.java)
        return spans.firstOrNull {
            val start = buffer.getSpanStart(it)
            val end = buffer.getSpanEnd(it)
            off in start until end || (off == end && off > start)
        } ?: spans.firstOrNull {
            val start = buffer.getSpanStart(it)
            val end = buffer.getSpanEnd(it)
            (off - 1) in start until end
        }
    }

    class SelectableLinkMovementMethod : android.text.method.BaseMovementMethod() {
        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L

        override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
            val action = event.actionMasked
            val slop = (ViewConfiguration.get(widget.context).scaledTouchSlop * 1.5f)

            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = System.currentTimeMillis()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dist = hypot(event.x - downX, event.y - downY)
                    val elapsed = System.currentTimeMillis() - downTime
                    if (dist <= slop && elapsed < 550L) {
                        val link = findSpanAt(widget, buffer, event.x, event.y)
                            ?: findSpanAt(widget, buffer, downX, downY)
                        if (link != null) {
                            Selection.removeSelection(buffer)
                            link.onClick(widget)
                            return true
                        }
                        return false
                    }
                }
            }
            return false
        }
    }

    fun newMovementMethod(): android.text.method.MovementMethod = SelectableLinkMovementMethod()

    fun bind(
        view: TextView,
        body: String,
        query: String,
        isExpanded: Boolean,
        onToggleExpand: () -> Unit,
        onActivateSelection: (() -> Unit)? = null,
        maxTextWidthPx: Int = 0,
        onActivateSelectionAt: ((rawX: Float, rawY: Float) -> Unit)? = null
    ) {
        view.setTextIsSelectable(false)
        view.setLinkTextColor(view.context.getColor(R.color.cm_primary))
        view.ellipsize = null

        val hasSelectionHandler = onActivateSelection != null || onActivateSelectionAt != null
        if (hasSelectionHandler) {
            // WhatsApp gesture mode:
            // - Touching a ClickableSpan ("… see more", "see less", or URL) fires immediately on single-tap UP (0ms delay!)
            // - Touching plain text: single tap = nothing; double-tap (on UP) or long-press = selection & reaction bar at finger.
            view.movementMethod = null
            view.isClickable = true
            view.isLongClickable = true
            val slop = ViewConfiguration.get(view.context).scaledTouchSlop * 1.6f
            var downX = 0f
            var downY = 0f
            var downRawX = 0f
            var downRawY = 0f
            var downTime = 0L
            var downSpan: ClickableSpan? = null
            var longPressTriggered = false
            var pendingDoubleTap = false

            fun fireSelection(rx: Float, ry: Float) {
                if (onActivateSelectionAt != null) {
                    onActivateSelectionAt.invoke(rx, ry)
                } else {
                    onActivateSelection?.invoke()
                }
            }

            val detector = GestureDetector(
                view.context,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent): Boolean = true

                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        if (downSpan == null) {
                            downRawX = e.rawX
                            downRawY = e.rawY
                            pendingDoubleTap = true
                        }
                        return true
                    }

                    override fun onLongPress(e: MotionEvent) {
                        longPressTriggered = true
                        pendingDoubleTap = false
                        downSpan = null
                        fireSelection(e.rawX, e.rawY)
                    }
                }
            )
            view.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        downRawX = event.rawX
                        downRawY = event.rawY
                        downTime = System.currentTimeMillis()
                        longPressTriggered = false
                        val sp = view.text as? Spanned
                        downSpan = if (sp != null) findSpanAt(view, sp, event.x, event.y) else null
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (hypot(event.x - downX, event.y - downY) > slop) {
                            downSpan = null
                            pendingDoubleTap = false
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        downSpan = null
                        pendingDoubleTap = false
                    }
                }

                detector.onTouchEvent(event)

                if (event.actionMasked == MotionEvent.ACTION_UP && !longPressTriggered) {
                    val moved = hypot(event.x - downX, event.y - downY)
                    val elapsed = System.currentTimeMillis() - downTime
                    val sp = view.text as? Spanned
                    val hitSpan = downSpan ?: if (sp != null && moved <= slop) findSpanAt(view, sp, event.x, event.y) else null
                    if (hitSpan != null && moved <= slop && elapsed < 550L) {
                        pendingDoubleTap = false
                        downSpan = null
                        if (sp is Spannable) Selection.removeSelection(sp)
                        hitSpan.onClick(view)
                        return@setOnTouchListener true
                    }
                    if (pendingDoubleTap && moved <= slop) {
                        pendingDoubleTap = false
                        val rx = downRawX
                        val ry = downRawY
                        view.post { fireSelection(rx, ry) }
                        return@setOnTouchListener true
                    }
                    downSpan = null
                    pendingDoubleTap = false
                }
                true
            }
        } else {
            view.setOnTouchListener(null)
            view.movementMethod = newMovementMethod()
            view.isClickable = true
            view.isLongClickable = true
        }

        val knownContentWidth = (maxTextWidthPx - view.compoundPaddingLeft - view.compoundPaddingRight)

        if (isExpanded) {
            view.maxLines = Int.MAX_VALUE
            val formatExpanded = { width: Int ->
                val full = styled(view, body, query)
                val lineCount = if (width > 50) measureLineCount(view, full, width) else (body.count { it == '\n' } + 1)
                if (lineCount > MAX_PREVIEW_LINES) {
                    val result = SpannableStringBuilder(full).append(SUFFIX_LESS)
                    val toggleSpan = object : ToggleExpandSpan() {
                        override fun onClick(widget: View) = onToggleExpand()
                        override fun updateDrawState(ds: TextPaint) {
                            ds.color = view.context.getColor(R.color.cm_primary)
                            ds.isUnderlineText = false
                            ds.isFakeBoldText = true
                        }
                    }
                    result.setSpan(
                        toggleSpan,
                        result.length - SUFFIX_LESS.length,
                        result.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    view.setText(result, TextView.BufferType.SPANNABLE)
                } else {
                    view.setText(full, TextView.BufferType.SPANNABLE)
                }
            }

            val tag = Any()
            view.tag = tag
            if (knownContentWidth > 50) {
                formatExpanded(knownContentWidth)
                return
            }

            val currentWidth = (view.width - view.totalPaddingLeft - view.totalPaddingRight)
            if (currentWidth > 50) {
                formatExpanded(currentWidth)
            } else {
                view.text = styled(view, body, query)
                view.doOnLayout { v ->
                    if (view.tag !== tag) return@doOnLayout
                    val measuredWidth = (v.width - (v as TextView).totalPaddingLeft - v.totalPaddingRight)
                    if (measuredWidth > 50) {
                        v.post { if (view.tag === tag) formatExpanded(measuredWidth) }
                    }
                }
            }
            return
        }

        // Collapsed mode: pre-truncated via StaticLayout; allow +1 guard line so OEM font metrics never clip SUFFIX_MORE
        view.maxLines = MAX_PREVIEW_LINES + 1

        val formatCollapsed = { width: Int ->
            val fullStyled = styled(view, body, query)
            val lineCount = measureLineCount(view, fullStyled, width)
            if (lineCount > MAX_PREVIEW_LINES) {
                val layout = createLayout(
                    fullStyled, view.paint, width,
                    view.includeFontPadding, view.lineSpacingExtra, view.lineSpacingMultiplier
                )
                val targetLine = (MAX_PREVIEW_LINES - 1).coerceAtMost(layout.lineCount - 1)
                val lineEnd = layout.getLineEnd(targetLine).coerceAtMost(fullStyled.length)

                fun makeCandidate(cutoff: Int): SpannableStringBuilder {
                    var safeCutoff = cutoff.coerceIn(0, fullStyled.length)
                    if (safeCutoff > 0 && Character.isHighSurrogate(fullStyled[safeCutoff - 1])) safeCutoff--
                    val textStr = fullStyled.toString()
                    val matcher = WEB_URL_PATTERN.matcher(textStr)
                    while (matcher.find()) {
                        if (safeCutoff in (matcher.start() + 1)..matcher.end()) {
                            safeCutoff = matcher.start()
                            break
                        }
                    }
                    while (safeCutoff > 0 && textStr[safeCutoff - 1].isWhitespace()) {
                        safeCutoff--
                    }
                    val candidate = SpannableStringBuilder(fullStyled.subSequence(0, safeCutoff)).append(SUFFIX_MORE)
                    val toggleSpan = object : ToggleExpandSpan() {
                        override fun onClick(widget: View) = onToggleExpand()
                        override fun updateDrawState(ds: TextPaint) {
                            ds.color = view.context.getColor(R.color.cm_primary)
                            ds.isUnderlineText = false
                            ds.isFakeBoldText = true
                        }
                    }
                    candidate.setSpan(
                        toggleSpan,
                        candidate.length - SUFFIX_MORE.length,
                        candidate.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    return candidate
                }

                val safeBufferPx = (28f * view.resources.displayMetrics.density).toInt().coerceAtLeast(24)
                val safeWidth = (width - safeBufferPx).coerceAtLeast(1)
                var low = 0
                var high = lineEnd
                while (low < high) {
                    val mid = (low + high + 1) / 2
                    val candidate = makeCandidate(mid)
                    val candidateLines = measureLineCount(view, candidate, safeWidth)
                    if (candidateLines <= MAX_PREVIEW_LINES) {
                        low = mid
                    } else {
                        high = mid - 1
                    }
                }
                view.setText(makeCandidate(low), TextView.BufferType.SPANNABLE)
            } else {
                view.setText(fullStyled, TextView.BufferType.SPANNABLE)
            }
        }

        val tag = Any()
        view.tag = tag
        if (knownContentWidth > 50) {
            formatCollapsed(knownContentWidth)
            return
        }

        val currentWidth = (view.width - view.totalPaddingLeft - view.totalPaddingRight)
        if (currentWidth > 50) {
            formatCollapsed(currentWidth)
        } else {
            view.text = styled(view, body, query)
            view.doOnLayout { v ->
                if (view.tag !== tag) return@doOnLayout
                val measuredWidth = (v.width - (v as TextView).totalPaddingLeft - v.totalPaddingRight)
                if (measuredWidth > 50) {
                    v.post { if (view.tag === tag) formatCollapsed(measuredWidth) }
                }
            }
        }
    }
}
