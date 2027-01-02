package com.shuaib.classmate.ui.search

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.shuaib.classmate.R
import com.shuaib.classmate.notices.NoticeBubbleDrawable
import com.shuaib.classmate.utils.ThemeColors
import org.json.JSONObject

/**
 * Unified animated search overlay shared between the Notices tab and Courses tab.
 *
 * Searches both Notices (title, body, keyword) and Courses/Files (code, name, title)
 * and renders matches with their native Notice bubble or Course card styling.
 */
object ClassMateUnifiedSearchOverlay {

    data class NoticeSearchItem(
        val id: String,
        val title: String,
        val body: String,
        val timeText: String,
        val isOutgoing: Boolean,
        val raw: JSONObject
    )

    data class CourseSearchItem(
        val id: String,
        val code: String,
        val title: String,
        val subtitle: String,
        val isFile: Boolean,
        val raw: JSONObject
    )

    fun show(
        activity: AppCompatActivity,
        initialQuery: String = "",
        notices: List<NoticeSearchItem>,
        courses: List<CourseSearchItem>,
        onSelectNotice: (NoticeSearchItem) -> Unit,
        onSelectCourse: (CourseSearchItem) -> Unit
    ) {
        val decorRoot = activity.window?.decorView as? ViewGroup ?: return
        decorRoot.findViewWithTag<View>(OVERLAY_TAG)?.let { decorRoot.removeView(it) }

        val context: Context = activity
        val density = context.resources.displayMetrics.density
        val dp = { n: Int -> (n * density).toInt() }
        val isDark = ThemeColors.isDark(context)

        val bgColor = ContextCompat.getColor(context, R.color.cm_bg)
        val surfaceColor = ContextCompat.getColor(context, R.color.cm_surface)
        val textPrimary = ContextCompat.getColor(context, R.color.cm_text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.cm_text_secondary)
        val textMuted = ContextCompat.getColor(context, R.color.cm_text_muted)
        val primaryColor = ContextCompat.getColor(context, R.color.cm_primary)
        val themeBubbles = com.shuaib.classmate.utils.ThemeColors.noticeBubbleColors(context)
        val incomingBubbleColor = themeBubbles.incomingFill
        val outgoingBubbleColor = themeBubbles.outgoingFill
        val highlightBg = if (isDark) Color.argb(120, 251, 191, 36) else Color.argb(145, 253, 224, 71)
        val highlightFg = if (isDark) Color.parseColor("#FEF08A") else Color.parseColor("#111827")

        fun highlightMatches(source: String, rawQuery: String): CharSequence {
            if (source.isEmpty() || rawQuery.isBlank()) return source
            val terms = rawQuery.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()
            if (terms.isEmpty()) return source
            val ssb = android.text.SpannableStringBuilder(source)
            val lower = source.lowercase()
            for (term in terms) {
                val needle = term.lowercase()
                var start = 0
                while (start < lower.length) {
                    val idx = lower.indexOf(needle, start)
                    if (idx < 0) break
                    val end = (idx + needle.length).coerceAtMost(ssb.length)
                    ssb.setSpan(
                        android.text.style.BackgroundColorSpan(highlightBg),
                        idx, end,
                        android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    ssb.setSpan(
                        android.text.style.ForegroundColorSpan(highlightFg),
                        idx, end,
                        android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    ssb.setSpan(
                        android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                        idx, end,
                        android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    start = end
                }
            }
            return ssb
        }
        val strokeColor = if (isDark) Color.argb(38, 255, 255, 255) else Color.argb(24, 15, 23, 42)

        val insets = ViewCompat.getRootWindowInsets(decorRoot)
        val statusTop = insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: dp(24)
        val navBottom = insets?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0

        val root = LinearLayout(context).apply {
            tag = OVERLAY_TAG
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            elevation = 28f * density
            isClickable = true
            isFocusable = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(0, statusTop + dp(6), 0, navBottom)
        }

        var backCallback: OnBackPressedCallback? = null
        var etQuery: EditText? = null

        fun dismiss() {
            etQuery?.let { ClassMateSearchUi.hideKeyboard(it) }
            backCallback?.remove()
            backCallback = null
            root.animate()
                .alpha(0f)
                .translationY(-14f * density)
                .setDuration(170L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { decorRoot.removeView(root) }
                .start()
        }

        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = dismiss()
        }
        activity.onBackPressedDispatcher.addCallback(activity, backCallback!!)

        // Header search bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(12), dp(10))
        }

        val btnBack = ImageButton(context).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(textPrimary, PorterDuff.Mode.SRC_IN)
            val out = android.util.TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
            setBackgroundResource(out.resourceId)
            contentDescription = "Close search"
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(4) }
            setOnClickListener { dismiss() }
        }
        header.addView(btnBack)

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            background = GradientDrawable().apply {
                setColor(surfaceColor)
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), strokeColor)
            }
        }

        val ivSearch = ImageView(context).apply {
            setImageResource(R.drawable.ic_search_modern)
            setColorFilter(primaryColor, PorterDuff.Mode.SRC_IN)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
        }
        pill.addView(ivSearch)

        val input = EditText(context).apply {
            hint = "Search notices, courses, codes…"
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 14.5f
            background = null
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            if (initialQuery.isNotBlank()) {
                setText(initialQuery)
                setSelection(initialQuery.length)
            }
        }
        etQuery = input
        pill.addView(input)

        val btnClear = ImageButton(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(textSecondary, PorterDuff.Mode.SRC_IN)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (isDark) Color.argb(36, 255, 255, 255) else Color.argb(20, 15, 23, 42))
            }
            contentDescription = "Clear"
            visibility = if (initialQuery.isNotBlank()) View.VISIBLE else View.GONE
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            setOnClickListener { input.setText("") }
        }
        pill.addView(btnClear)
        header.addView(pill)
        root.addView(header)

        // Subtle divider under header
        root.addView(View(context).apply {
            setBackgroundColor(strokeColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })

        // Scrollable unified results list
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val resultsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(28))
        }
        scroll.addView(resultsContainer)
        root.addView(scroll)

        fun sectionHeader(label: String, count: Int): TextView {
            return TextView(context).apply {
                text = "$label ($count)"
                textSize = 12f
                setTextColor(primaryColor)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                setPadding(dp(4), dp(12), dp(4), dp(6))
            }
        }

        fun renderResults(rawQuery: String) {
            resultsContainer.removeAllViews()
            val q = rawQuery.trim()
            btnClear.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE

            val matchedCourses = if (q.isBlank()) courses.take(6) else courses.filter {
                it.code.contains(q, ignoreCase = true) ||
                    it.title.contains(q, ignoreCase = true) ||
                    it.subtitle.contains(q, ignoreCase = true)
            }
            val matchedNotices = if (q.isBlank()) notices.take(8) else notices.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.body.contains(q, ignoreCase = true)
            }

            if (matchedCourses.isEmpty() && matchedNotices.isEmpty()) {
                resultsContainer.addView(TextView(context).apply {
                    text = if (q.isBlank()) "Type a course code, name, or keyword" else "No matching notices or courses for \"$q\""
                    textSize = 14f
                    setTextColor(textMuted)
                    gravity = Gravity.CENTER
                    setPadding(dp(24), dp(48), dp(24), dp(48))
                })
                return
            }

            // Native Courses / Files cards
            if (matchedCourses.isNotEmpty()) {
                resultsContainer.addView(sectionHeader("Courses & Materials", matchedCourses.size))
                matchedCourses.take(20).forEach { course ->
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12), dp(11), dp(12), dp(11))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                        background = GradientDrawable().apply {
                            setColor(surfaceColor)
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), strokeColor)
                        }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            dismiss()
                            onSelectCourse(course)
                        }
                    }
                    val badge = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(11) }
                        background = GradientDrawable().apply {
                            cornerRadius = dp(10).toFloat()
                            setColor(Color.argb(if (isDark) 42 else 24, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)))
                        }
                        addView(ImageView(context).apply {
                            setImageResource(if (course.isFile) R.drawable.ic_file_generic else R.drawable.ic_academic_cap_filled)
                            setColorFilter(primaryColor, PorterDuff.Mode.SRC_IN)
                            layoutParams = FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER)
                        })
                    }
                    val col = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        addView(TextView(context).apply {
                            text = highlightMatches(if (course.code.isNotBlank()) "${course.code} · ${course.title}" else course.title, q)
                            textSize = 14f
                            setTextColor(textPrimary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                        })
                        if (course.subtitle.isNotBlank()) {
                            addView(TextView(context).apply {
                                text = highlightMatches(course.subtitle, q)
                                textSize = 12f
                                setTextColor(textMuted)
                                maxLines = 1
                                ellipsize = TextUtils.TruncateAt.END
                            })
                        }
                    }
                    card.addView(badge)
                    card.addView(col)
                    resultsContainer.addView(card)
                }
            }

            // Native WhatsApp-style Notice bubbles
            if (matchedNotices.isNotEmpty()) {
                resultsContainer.addView(sectionHeader("Notices", matchedNotices.size))
                matchedNotices.take(25).forEach { notice ->
                    val wrap = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = if (notice.isOutgoing) Gravity.END else Gravity.START
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                    }
                    val bubble = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(13), dp(8), dp(13), dp(7))
                        background = NoticeBubbleDrawable(
                            isOutgoing = notice.isOutgoing,
                            showTail = true,
                            fillColor = if (notice.isOutgoing) outgoingBubbleColor else incomingBubbleColor,
                            strokeColor = if (notice.isOutgoing) Color.TRANSPARENT else strokeColor,
                            cornerRadiusPx = dp(12).toFloat(),
                            tailWidthPx = dp(7).toFloat(),
                            tailHeightPx = dp(10).toFloat(),
                            strokeWidthPx = if (notice.isOutgoing) 0f else (0.75f * density).coerceAtLeast(1f)
                        )
                        layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                            if (notice.isOutgoing) marginStart = dp(36) else marginEnd = dp(36)
                        }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            dismiss()
                            onSelectNotice(notice)
                        }
                    }
                    if (notice.title.isNotBlank()) {
                        bubble.addView(TextView(context).apply {
                            text = highlightMatches(notice.title, q)
                            textSize = 13f
                            setTextColor(textPrimary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                        })
                    }
                    val bodyPreview = notice.body.replace('\n', ' ').trim()
                    if (bodyPreview.isNotBlank()) {
                        bubble.addView(TextView(context).apply {
                            text = highlightMatches(bodyPreview, q)
                            textSize = 13.5f
                            setTextColor(textSecondary)
                            maxLines = 3
                            ellipsize = TextUtils.TruncateAt.END
                        })
                    }
                    if (notice.timeText.isNotBlank()) {
                        bubble.addView(TextView(context).apply {
                            text = notice.timeText
                            textSize = 10.5f
                            setTextColor(textMuted)
                            gravity = Gravity.END
                            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
                        })
                    }
                    wrap.addView(bubble)
                    resultsContainer.addView(wrap)
                }
            }
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderResults(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        renderResults(initialQuery)

        // Smooth shared enter transition
        root.alpha = 0f
        root.translationY = 14f * density
        decorRoot.addView(root)
        root.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction {
                input.requestFocus()
                ClassMateSearchUi.showKeyboard(input)
            }
            .start()
    }

    private const val OVERLAY_TAG = "classmate_unified_search_overlay"
}
