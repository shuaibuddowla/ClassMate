package com.shuaib.classmate.notices

import com.shuaib.classmate.ui.design.ClassMateColorTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Pure, deterministic WhatsApp-style grouping, date-pill visibility, and pinning rules
 * for the chronological (oldest-top -> newest-bottom) Notices chat feed.
 */
object NoticeBubbleGrouping {

    data class Input(
        val model: NoticePresentationModel,
        val dayKey: String,
        val dateHeaderTitle: String? = null
    )

    fun senderKey(model: NoticePresentationModel): String {
        val rawId = model.authorId.trim()
        if (rawId.isNotBlank() && !rawId.equals("null", ignoreCase = true)) {
            return "id:$rawId"
        }
        val rawName = model.authorName.trim()
        if (rawName.isNotBlank()) {
            return "name:${rawName.lowercase(Locale.ENGLISH)}"
        }
        return "unique:${model.id}"
    }

    /**
     * Computes Telegram/WhatsApp hybrid sender/receiver bubble grouping across a chronological list:
     * - Outgoing (sender == currentUserId): never shows profile picture or sender name header;
     *   shows bottom-right tail ONLY on the LAST message of a consecutive same-day run by you.
     * - Incoming (receiver): shows sender header at the TOP of the first message (`isFirstInGroup`),
     *   and shows bottom-left tail + resting sender avatar on the LAST message (`isLastInGroup`)
     *   so the tail points directly at the floating/resting sender avatar.
     */
    fun buildNoticeCards(
        inputs: List<Input>,
        currentUserId: String
    ): List<NoticeFeedRow.NoticeCard> {
        if (inputs.isEmpty()) return emptyList()
        val cleanCurrentUser = currentUserId.trim()
        var lastDayKey: String? = null
        var lastSenderKey: String? = null

        return inputs.mapIndexed { index, input ->
            val currentSender = senderKey(input.model)
            val isFirstInGroup = (input.dayKey != lastDayKey) || (currentSender != lastSenderKey)
            lastDayKey = input.dayKey
            lastSenderKey = currentSender

            val next = inputs.getOrNull(index + 1)
            val isLastInGroup = next == null ||
                next.dayKey != input.dayKey ||
                senderKey(next.model) != currentSender

            val isOutgoing = cleanCurrentUser.isNotBlank() && input.model.authorId.trim() == cleanCurrentUser
            if (isOutgoing) {
                NoticeFeedRow.NoticeCard(
                    model = input.model,
                    showTail = isLastInGroup,
                    showAvatar = false,
                    showAuthorHeader = false,
                    isFirstInGroup = isFirstInGroup
                )
            } else {
                NoticeFeedRow.NoticeCard(
                    model = input.model,
                    showTail = isLastInGroup,
                    showAvatar = isLastInGroup,
                    showAuthorHeader = isFirstInGroup,
                    isFirstInGroup = isFirstInGroup
                )
            }
        }
    }

    fun buildFeedRows(
        inputs: List<Input>,
        currentUserId: String,
        includeDateHeaders: Boolean,
        showPagingTop: Boolean,
        pagingLoading: Boolean,
        pagingError: Boolean
    ): List<NoticeFeedRow> {
        val groupedCards = buildNoticeCards(inputs, currentUserId)
        return buildList {
            if (showPagingTop) {
                add(NoticeFeedRow.PagingFooter(isLoading = pagingLoading, hasError = pagingError))
            }
            var lastSectionTitle: String? = null
            inputs.forEachIndexed { index, input ->
                val sectionTitle = input.dateHeaderTitle
                if (includeDateHeaders && !sectionTitle.isNullOrBlank() && sectionTitle != lastSectionTitle) {
                    val isFirstSection = (lastSectionTitle == null)
                    lastSectionTitle = sectionTitle
                    add(NoticeFeedRow.DateHeader(title = sectionTitle, isFirst = isFirstSection))
                }
                add(groupedCards[index])
            }
        }
    }
}

object NoticeStickyDatePolicy {

    private val dayOfWeekFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
    private val sameYearFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
    private val olderYearFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    fun formatSectionTitle(
        date: LocalDate?,
        today: LocalDate = LocalDate.now()
    ): String {
        if (date == null) return "Older Notices"
        val daysBetween = ChronoUnit.DAYS.between(date, today)
        return when {
            daysBetween == 0L -> "Today"
            daysBetween == 1L -> "Yesterday"
            daysBetween in 2..6 -> date.format(dayOfWeekFormatter)
            date.year == today.year -> date.format(sameYearFormatter)
            else -> date.format(olderYearFormatter)
        }
    }

    /**
     * WhatsApp floating date pill visibility policy:
     * - Never shown on initial load when resting at the newest notices at the bottom.
     * - Shown while actively scrolling/settling away from the newest bottom (and briefly during the post-scroll hold window).
     * - Hidden when an inline DateHeader is already occupying the top sticky zone so two pills never overlap.
     */
    fun shouldShowFloatingPill(
        hasUserScrolledAwayFromBottom: Boolean,
        isAtNewestBottom: Boolean,
        isActivelyScrollingOrSettling: Boolean,
        isWithinPostScrollHoldWindow: Boolean,
        hasInlineHeaderInTopZone: Boolean
    ): Boolean {
        if (!hasUserScrolledAwayFromBottom) return false
        if (hasInlineHeaderInTopZone) return false
        if (isAtNewestBottom && !isActivelyScrollingOrSettling) return false
        return isActivelyScrollingOrSettling || isWithinPostScrollHoldWindow
    }
}

object NoticePinningResolver {

    /**
     * Extracts pinned notices from the chronological feed ordered newest-first,
     * so the bottom-newest WhatsApp feed surfaces the most recent pinned notice first
     * without breaking chronological message order, date headers, or sender tails.
     */
    fun extractPinnedLatestFirst(rows: List<NoticeFeedRow>): List<NoticePresentationModel> {
        return rows.asSequence()
            .filterIsInstance<NoticeFeedRow.NoticeCard>()
            .map { it.model }
            .filter { it.isPinned }
            .toList()
            .asReversed()
    }

    fun clampIndex(index: Int, count: Int): Int {
        if (count <= 0) return 0
        return index.mod(count)
    }

    fun nextCycleIndex(currentIndex: Int, count: Int): Int {
        if (count <= 0) return 0
        return (clampIndex(currentIndex, count) + 1) % count
    }
}

/**
 * Pure ARGB theme resolver for the WhatsApp-style Notice selection overlay,
 * theme-colored floating quick-shortcuts pill, systematic poll accents, and foggy header base.
 */
object NoticeThemeSelectionPalette {

    data class Style(
        val pillBg: Int,
        val pillStroke: Int,
        val iconOnPill: Int,
        val activeIconBg: Int,
        val dividerOnPill: Int,
        val likeHeartOnPill: Int,
        val dangerOnPill: Int,
        val selectionRowOverlay: Int,
        val selectionBubbleStroke: Int,
        val pollAccent: Int,
        val headerFogBase: Int
    )

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int {
        return ((a and 0xFF) shl 24) or
            ((r and 0xFF) shl 16) or
            ((g and 0xFF) shl 8) or
            (b and 0xFF)
    }

    private fun withAlpha(rgb: Int, alpha: Int): Int {
        return ((alpha and 0xFF) shl 24) or (rgb and 0x00FFFFFF)
    }

    fun resolve(theme: ClassMateColorTheme, isDark: Boolean): Style {
        return when (theme) {
            ClassMateColorTheme.CLASSIC -> {
                val pill = if (isDark) 0xFF1D4ED8.toInt() else 0xFF1D4ED8.toInt()
                val stroke = if (isDark) 0xFF60A5FA.toInt() else 0xFF1E40AF.toInt()
                val accent = if (isDark) 0xFF60A5FA.toInt() else 0xFF1D4ED8.toInt()
                Style(
                    pillBg = pill,
                    pillStroke = withAlpha(stroke, if (isDark) 0x80 else 0x55),
                    iconOnPill = 0xFFFFFFFF.toInt(),
                    activeIconBg = argb(0x36, 255, 255, 255),
                    dividerOnPill = argb(0x42, 255, 255, 255),
                    likeHeartOnPill = 0xFFFF6B8A.toInt(),
                    dangerOnPill = 0xFFFFB4C0.toInt(),
                    selectionRowOverlay = withAlpha(accent, if (isDark) 0x48 else 0x3A),
                    selectionBubbleStroke = withAlpha(accent, if (isDark) 0xCC else 0x99),
                    pollAccent = if (isDark) 0xFF60A5FA.toInt() else 0xFF1D4ED8.toInt(),
                    headerFogBase = if (isDark) 0xFF0B131A.toInt() else 0xFFF1ECE4.toInt()
                )
            }
            ClassMateColorTheme.MONOCHROME -> {
                if (isDark) {
                    val pill = 0xFFF4F4F5.toInt()
                    Style(
                        pillBg = pill,
                        pillStroke = argb(0x66, 255, 255, 255),
                        iconOnPill = 0xFF09090B.toInt(),
                        activeIconBg = argb(0x24, 9, 9, 11),
                        dividerOnPill = argb(0x33, 9, 9, 11),
                        likeHeartOnPill = 0xFFE11D48.toInt(),
                        dangerOnPill = 0xFFDC2626.toInt(),
                        selectionRowOverlay = argb(0x42, 244, 244, 245),
                        selectionBubbleStroke = argb(0xAA, 244, 244, 245),
                        pollAccent = 0xFFF4F4F5.toInt(),
                        headerFogBase = 0xFF09090B.toInt()
                    )
                } else {
                    val pill = 0xFF141416.toInt()
                    Style(
                        pillBg = pill,
                        pillStroke = argb(0x44, 255, 255, 255),
                        iconOnPill = 0xFFFFFFFF.toInt(),
                        activeIconBg = argb(0x33, 255, 255, 255),
                        dividerOnPill = argb(0x40, 255, 255, 255),
                        likeHeartOnPill = 0xFFFF6B8A.toInt(),
                        dangerOnPill = 0xFFFF9EAB.toInt(),
                        selectionRowOverlay = argb(0x34, 20, 20, 22),
                        selectionBubbleStroke = argb(0x88, 20, 20, 22),
                        pollAccent = 0xFF18181B.toInt(),
                        headerFogBase = 0xFFEEEEEC.toInt()
                    )
                }
            }
            ClassMateColorTheme.TELEGRAM -> {
                val pill = if (isDark) 0xFF167AC6.toInt() else 0xFF168ACD.toInt()
                val accent = if (isDark) 0xFF52B8F2.toInt() else 0xFF2AABEE.toInt()
                Style(
                    pillBg = pill,
                    pillStroke = withAlpha(accent, if (isDark) 0x85 else 0x55),
                    iconOnPill = 0xFFFFFFFF.toInt(),
                    activeIconBg = argb(0x36, 255, 255, 255),
                    dividerOnPill = argb(0x42, 255, 255, 255),
                    likeHeartOnPill = 0xFFFF6B8A.toInt(),
                    dangerOnPill = 0xFFFFB4C0.toInt(),
                    selectionRowOverlay = withAlpha(accent, if (isDark) 0x4A else 0x3C),
                    selectionBubbleStroke = withAlpha(accent, if (isDark) 0xCC else 0x99),
                    pollAccent = if (isDark) 0xFF52B8F2.toInt() else 0xFF168ACD.toInt(),
                    headerFogBase = if (isDark) 0xFF0E1621.toInt() else 0xFFEBF1F5.toInt()
                )
            }
            ClassMateColorTheme.EMERALD -> {
                val pill = if (isDark) 0xFF047857.toInt() else 0xFF059669.toInt()
                val accent = if (isDark) 0xFF34D399.toInt() else 0xFF059669.toInt()
                Style(
                    pillBg = pill,
                    pillStroke = withAlpha(accent, if (isDark) 0x85 else 0x55),
                    iconOnPill = 0xFFFFFFFF.toInt(),
                    activeIconBg = argb(0x36, 255, 255, 255),
                    dividerOnPill = argb(0x42, 255, 255, 255),
                    likeHeartOnPill = 0xFFFF758F.toInt(),
                    dangerOnPill = 0xFFFFB4C0.toInt(),
                    selectionRowOverlay = withAlpha(accent, if (isDark) 0x48 else 0x3A),
                    selectionBubbleStroke = withAlpha(accent, if (isDark) 0xCC else 0x99),
                    pollAccent = if (isDark) 0xFF34D399.toInt() else 0xFF047857.toInt(),
                    headerFogBase = if (isDark) 0xFF091411.toInt() else 0xFFECF4EE.toInt()
                )
            }
            ClassMateColorTheme.MIDNIGHT -> {
                val pill = if (isDark) 0xFF5B21B6.toInt() else 0xFF6D28D9.toInt()
                val accent = if (isDark) 0xFFA78BFA.toInt() else 0xFF6D28D9.toInt()
                Style(
                    pillBg = pill,
                    pillStroke = withAlpha(accent, if (isDark) 0x85 else 0x55),
                    iconOnPill = 0xFFFFFFFF.toInt(),
                    activeIconBg = argb(0x36, 255, 255, 255),
                    dividerOnPill = argb(0x42, 255, 255, 255),
                    likeHeartOnPill = 0xFFFF758F.toInt(),
                    dangerOnPill = 0xFFFFB4C0.toInt(),
                    selectionRowOverlay = withAlpha(accent, if (isDark) 0x4A else 0x38),
                    selectionBubbleStroke = withAlpha(accent, if (isDark) 0xCC else 0x99),
                    pollAccent = if (isDark) 0xFFC4B5FD.toInt() else 0xFF6D28D9.toInt(),
                    headerFogBase = if (isDark) 0xFF0D0B18.toInt() else 0xFFF0EDE8.toInt()
                )
            }
            ClassMateColorTheme.AMBER -> {
                val pill = if (isDark) 0xFFB45309.toInt() else 0xFFC25E00.toInt()
                val accent = if (isDark) 0xFFFBBF24.toInt() else 0xFFD97706.toInt()
                Style(
                    pillBg = pill,
                    pillStroke = withAlpha(accent, if (isDark) 0x85 else 0x55),
                    iconOnPill = 0xFFFFFFFF.toInt(),
                    activeIconBg = argb(0x36, 255, 255, 255),
                    dividerOnPill = argb(0x42, 255, 255, 255),
                    likeHeartOnPill = 0xFFFFDFE5.toInt(),
                    dangerOnPill = 0xFFFFD1D9.toInt(),
                    selectionRowOverlay = withAlpha(accent, if (isDark) 0x46 else 0x3A),
                    selectionBubbleStroke = withAlpha(accent, if (isDark) 0xCC else 0x99),
                    pollAccent = if (isDark) 0xFFFBBF24.toInt() else 0xFFB45309.toInt(),
                    headerFogBase = if (isDark) 0xFF140F0A.toInt() else 0xFFF7F0E4.toInt()
                )
            }
        }
    }
}

/**
 * Normalizes Poll questions, optional descriptions, and systematic bubble widths
 * so Polls always render crisp, wide, and deduplicated inside WhatsApp chat bubbles.
 */
object NoticePollFormatter {

    fun resolveQuestion(model: NoticePresentationModel): String {
        val fromPoll = model.poll?.question?.trim().orEmpty()
        if (fromPoll.isNotBlank()) return fromPoll
        val cleanedTitle = model.title.trim()
            .removePrefix("Poll:")
            .removePrefix("POLL:")
            .removePrefix("📊")
            .trim()
        if (cleanedTitle.isNotBlank()) return cleanedTitle
        return model.cleanBody.toString().trim().ifBlank { "Class Poll" }
    }

    fun resolveOptionalDescription(model: NoticePresentationModel): String {
        val body = model.cleanBody.toString().trim()
        if (body.isBlank()) return ""
        val question = resolveQuestion(model)
        val normalizedBody = body.removePrefix("Poll:").removePrefix("📊").trim()
        if (normalizedBody.equals(question, ignoreCase = true)) return ""
        if (body.equals(model.title.trim(), ignoreCase = true)) return ""
        return body
    }

    fun computeRichCardWidthPx(maxBubbleWidthPx: Int, density: Float): Int {
        val minW = (246f * density).toInt()
        val maxW = (308f * density).toInt()
        val innerAvailable = (maxBubbleWidthPx - (20f * density).toInt()).coerceAtLeast(minW)
        return innerAvailable.coerceIn(minW, maxW)
    }
}
