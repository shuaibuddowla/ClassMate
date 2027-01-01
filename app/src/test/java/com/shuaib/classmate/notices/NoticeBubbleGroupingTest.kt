package com.shuaib.classmate.notices

import com.shuaib.classmate.ui.design.ClassMateColorTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NoticeBubbleGroupingTest {

    private fun sampleModel(
        id: String,
        authorId: String,
        authorName: String = "Sender $authorId",
        publishedAt: String = "2026-12-31T10:00:00Z",
        isPinned: Boolean = false,
        title: String = "Title $id",
        body: String = "Body $id"
    ): NoticePresentationModel {
        return NoticePresentationModel(
            id = id,
            title = title,
            cleanBody = body,
            rawBody = body,
            rawPublishedAt = publishedAt,
            publishedAtText = "31 Dec, 04:00 PM",
            authorId = authorId,
            authorName = authorName,
            authorRole = "student",
            authorIsCr = true,
            authorAvatarUrl = "https://example.com/$authorId.png",
            isResource = false,
            isCancellation = false,
            isPoll = false,
            assessmentId = null,
            resourceId = null,
            classChangeId = null,
            isReadByMe = false,
            readCount = 3,
            readerAvatars = emptyList(),
            reactionCount = 0,
            isLikedByMe = false,
            commentsCount = 0,
            isPinned = isPinned,
            translationText = null,
            isTranslating = false,
            isExpanded = false,
            poll = null,
            attachments = emptyList(),
            rawJson = JSONObject().put("id", id).put("author_id", authorId).put("published_at", publishedAt)
        )
    }

    @Test
    fun outgoingMessagesNeverShowAvatarAndOnlyLastConsecutiveSameDayShowsTail() {
        val items = listOf(
            NoticeBubbleGrouping.Input(model = sampleModel("1", "me"), dayKey = "2026-12-31"),
            NoticeBubbleGrouping.Input(model = sampleModel("2", "me"), dayKey = "2026-12-31"),
            NoticeBubbleGrouping.Input(model = sampleModel("3", "other"), dayKey = "2026-12-31"),
            NoticeBubbleGrouping.Input(model = sampleModel("4", "me"), dayKey = "2026-12-31")
        )

        val rows = NoticeBubbleGrouping.buildNoticeCards(items, currentUserId = "me")

        // 1st outgoing (followed by another 'me' on same day): tail false, isFirstInGroup true
        assertFalse(rows[0].showTail)
        assertFalse(rows[0].showAvatar)
        assertFalse(rows[0].showAuthorHeader)
        assertTrue(rows[0].isFirstInGroup)

        // 2nd consecutive outgoing (last of this run): bottom-right tail true
        assertTrue(rows[1].showTail)
        assertFalse(rows[1].showAvatar)
        assertFalse(rows[1].showAuthorHeader)
        assertFalse(rows[1].isFirstInGroup)

        // 3rd is single incoming from 'other': both first & last -> tail true, avatar true, authorHeader true
        assertTrue(rows[2].showTail)
        assertTrue(rows[2].showAvatar)
        assertTrue(rows[2].showAuthorHeader)
        assertTrue(rows[2].isFirstInGroup)

        // 4th back to 'me' (last item): tail true, avatar false
        assertTrue(rows[3].showTail)
        assertFalse(rows[3].showAvatar)
        assertFalse(rows[3].showAuthorHeader)
        assertTrue(rows[3].isFirstInGroup)
    }

    @Test
    fun incomingSameSenderSameDayShowsHeaderOnFirstAndAvatarAndTailOnLastAndResetsNextDay() {
        val items = listOf(
            NoticeBubbleGrouping.Input(model = sampleModel("1", "cr_1"), dayKey = "2026-12-30"),
            NoticeBubbleGrouping.Input(model = sampleModel("2", "cr_1"), dayKey = "2026-12-30"),
            NoticeBubbleGrouping.Input(model = sampleModel("3", "cr_1"), dayKey = "2026-12-30"),
            NoticeBubbleGrouping.Input(model = sampleModel("4", "teacher_1"), dayKey = "2026-12-30"),
            NoticeBubbleGrouping.Input(model = sampleModel("5", "teacher_1"), dayKey = "2026-12-30"),
            NoticeBubbleGrouping.Input(model = sampleModel("6", "teacher_1"), dayKey = "2026-12-31")
        )

        val rows = NoticeBubbleGrouping.buildNoticeCards(items, currentUserId = "student_viewer")

        // cr_1 1st message of Dec 30 -> header at top, no bottom tail/avatar yet
        assertFalse(rows[0].showTail)
        assertFalse(rows[0].showAvatar)
        assertTrue(rows[0].showAuthorHeader)

        // cr_1 2nd (middle) -> no header, no tail, no avatar
        assertFalse(rows[1].showTail)
        assertFalse(rows[1].showAvatar)
        assertFalse(rows[1].showAuthorHeader)

        // cr_1 3rd (last of cr_1's group) -> bottom-left tail & resting avatar!
        assertTrue(rows[2].showTail)
        assertTrue(rows[2].showAvatar)
        assertFalse(rows[2].showAuthorHeader)

        // teacher_1 1st message on Dec 30 -> header at top
        assertFalse(rows[3].showTail)
        assertFalse(rows[3].showAvatar)
        assertTrue(rows[3].showAuthorHeader)

        // teacher_1 2nd (last on Dec 30) -> bottom-left tail & avatar
        assertTrue(rows[4].showTail)
        assertTrue(rows[4].showAvatar)
        assertFalse(rows[4].showAuthorHeader)

        // teacher_1 1st & only message on Dec 31 -> NEW DAY resets grouping! Both header + bottom tail/avatar
        assertTrue(rows[5].showTail)
        assertTrue(rows[5].showAvatar)
        assertTrue(rows[5].showAuthorHeader)
    }

    @Test
    fun paginationPrependRecalculatesReceiverHeaderTailAndAvatarWithoutMissingDetails() {
        val newerOnly = listOf(
            NoticeBubbleGrouping.Input(model = sampleModel("2", "cr_1"), dayKey = "2026-12-31")
        )
        val initialRows = NoticeBubbleGrouping.buildNoticeCards(newerOnly, currentUserId = "student_1")
        assertTrue(initialRows[0].showAuthorHeader)
        assertTrue(initialRows[0].showAvatar)
        assertTrue(initialRows[0].showTail)

        // Older page arrives with an earlier message from the same sender on the same day
        val afterPagination = listOf(
            NoticeBubbleGrouping.Input(model = sampleModel("1", "cr_1"), dayKey = "2026-12-31"),
            NoticeBubbleGrouping.Input(model = sampleModel("2", "cr_1"), dayKey = "2026-12-31")
        )
        val updatedRows = NoticeBubbleGrouping.buildNoticeCards(afterPagination, currentUserId = "student_1")

        // Older first message takes the top author header; latest message keeps bottom tail & avatar
        assertTrue(updatedRows[0].showAuthorHeader)
        assertFalse(updatedRows[0].showAvatar)
        assertFalse(updatedRows[0].showTail)
        assertFalse(updatedRows[1].showAuthorHeader)
        assertTrue(updatedRows[1].showAvatar)
        assertTrue(updatedRows[1].showTail)
    }

    @Test
    fun stickyDatePolicyHidesAtBottomBeforeScrollAndShowsWhileScrollingUp() {
        // Resting at newest bottom, user has not scrolled -> hidden
        assertFalse(
            NoticeStickyDatePolicy.shouldShowFloatingPill(
                hasUserScrolledAwayFromBottom = false,
                isAtNewestBottom = true,
                isActivelyScrollingOrSettling = false,
                isWithinPostScrollHoldWindow = false,
                hasInlineHeaderInTopZone = false
            )
        )

        // User scrolls upward away from newest bottom -> shown!
        assertTrue(
            NoticeStickyDatePolicy.shouldShowFloatingPill(
                hasUserScrolledAwayFromBottom = true,
                isAtNewestBottom = false,
                isActivelyScrollingOrSettling = true,
                isWithinPostScrollHoldWindow = true,
                hasInlineHeaderInTopZone = false
            )
        )

        // Inline date header is already right at the sticky top slot -> don't double-render over it
        assertFalse(
            NoticeStickyDatePolicy.shouldShowFloatingPill(
                hasUserScrolledAwayFromBottom = true,
                isAtNewestBottom = false,
                isActivelyScrollingOrSettling = true,
                isWithinPostScrollHoldWindow = true,
                hasInlineHeaderInTopZone = true
            )
        )

        // Scroll settled and hold window expired -> fades away cleanly like WhatsApp
        assertFalse(
            NoticeStickyDatePolicy.shouldShowFloatingPill(
                hasUserScrolledAwayFromBottom = true,
                isAtNewestBottom = false,
                isActivelyScrollingOrSettling = false,
                isWithinPostScrollHoldWindow = false,
                hasInlineHeaderInTopZone = false
            )
        )
    }

    @Test
    fun whatsAppDateLabelsUseCleanTitleCase() {
        val today = LocalDate.of(2026, 12, 31)
        assertEquals("Today", NoticeStickyDatePolicy.formatSectionTitle(today, today))
        assertEquals("Yesterday", NoticeStickyDatePolicy.formatSectionTitle(today.minusDays(1), today))
        assertEquals("Tuesday", NoticeStickyDatePolicy.formatSectionTitle(today.minusDays(2), today))
        assertEquals("10 December", NoticeStickyDatePolicy.formatSectionTitle(LocalDate.of(2026, 12, 10), today))
        assertEquals("14 Nov 2025", NoticeStickyDatePolicy.formatSectionTitle(LocalDate.of(2025, 11, 14), today))
    }

    @Test
    fun noticePinningExtractsNewestPinnedFirstAndCyclesCleanlyInBottomNewestFeed() {
        val cards = listOf(
            NoticeFeedRow.DateHeader("Yesterday", isFirst = true),
            NoticeFeedRow.NoticeCard(sampleModel("n1", "cr", isPinned = true, body = "Oldest pinned")),
            NoticeFeedRow.DateHeader("Today", isFirst = false),
            NoticeFeedRow.NoticeCard(sampleModel("n2", "cr", isPinned = false, body = "Normal")),
            NoticeFeedRow.NoticeCard(sampleModel("n3", "cr", isPinned = true, body = "Newest pinned"))
        )

        val pinned = NoticePinningResolver.extractPinnedLatestFirst(cards)
        assertEquals(listOf("n3", "n1"), pinned.map { it.id })

        // First tap targets newest pinned (index 0 -> n3), next tap cycles to n1 (index 1), then wraps to 0
        assertEquals(0, NoticePinningResolver.clampIndex(0, pinned.size))
        assertEquals(1, NoticePinningResolver.nextCycleIndex(0, pinned.size))
        assertEquals(0, NoticePinningResolver.nextCycleIndex(1, pinned.size))
    }

    @Test
    fun themeSelectionPaletteAdaptsShortcutPillAndOverlayToEverySelectedTheme() {
        val lightPillColors = mutableSetOf<Int>()
        for (theme in ClassMateColorTheme.values()) {
            val lightStyle = NoticeThemeSelectionPalette.resolve(theme, isDark = false)
            val darkStyle = NoticeThemeSelectionPalette.resolve(theme, isDark = true)

            lightPillColors.add(lightStyle.pillBg)
            // Selection overlay must always have visible alpha (20%..40%)
            val lightOverlayAlpha = (lightStyle.selectionRowOverlay ushr 24) and 0xFF
            val darkOverlayAlpha = (darkStyle.selectionRowOverlay ushr 24) and 0xFF
            assertTrue("Light overlay alpha too faint for $theme: $lightOverlayAlpha", lightOverlayAlpha in 48..110)
            assertTrue("Dark overlay alpha too faint for $theme: $darkOverlayAlpha", darkOverlayAlpha in 55..120)

            // Shortcut pill must be solid opaque and have high contrast with iconOnPill
            assertEquals(0xFF, (lightStyle.pillBg ushr 24) and 0xFF)
            assertEquals(0xFF, (darkStyle.pillBg ushr 24) and 0xFF)
            assertNotEquals(lightStyle.pillBg, lightStyle.iconOnPill)
            assertNotEquals(darkStyle.pillBg, darkStyle.iconOnPill)
        }
        // Each of the 6 themes produces a distinct signature shortcut pill color
        assertEquals(ClassMateColorTheme.values().size, lightPillColors.size)
    }

    @Test
    fun pollFormatterResolvesQuestionDeduplicatesBodyAndEnforcesSystematicCardWidth() {
        val poll = PollPresentationModel(
            id = "p1",
            noticeId = "n1",
            question = "When should we hold CT-2?",
            isMultipleChoice = false,
            isAnonymous = false,
            isClosed = false,
            totalVoters = 12,
            totalVotes = 12,
            canViewVotes = true,
            mySelectedOptionIds = setOf("o1"),
            options = listOf(
                PollOptionPresentationModel("o1", "Sunday 10 AM", 9, 75f, true),
                PollOptionPresentationModel("o2", "Monday 2 PM", 3, 25f, false)
            )
        )
        val modelDup = sampleModel(
            id = "n1",
            authorId = "cr",
            title = "Poll: When should we hold CT-2?",
            body = "When should we hold CT-2?"
        ).copy(isPoll = true, poll = poll)

        assertEquals("When should we hold CT-2?", NoticePollFormatter.resolveQuestion(modelDup))
        // Body duplicates the poll question -> hide redundant tvPreview
        assertEquals("", NoticePollFormatter.resolveOptionalDescription(modelDup))

        val modelWithExtraNote = modelDup.copy(cleanBody = "Bring calculator & ID card.")
        assertEquals("Bring calculator & ID card.", NoticePollFormatter.resolveOptionalDescription(modelWithExtraNote))

        // Systematic width never collapses to 96dp even for short questions
        val widthPx = NoticePollFormatter.computeRichCardWidthPx(maxBubbleWidthPx = 780, density = 2.75f)
        assertTrue("Poll width must stay wide & readable: $widthPx", widthPx >= (246 * 2.75f).toInt())
    }
}
