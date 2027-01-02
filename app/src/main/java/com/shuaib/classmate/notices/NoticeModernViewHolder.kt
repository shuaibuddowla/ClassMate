package com.shuaib.classmate.notices

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.google.android.material.card.MaterialCardView
import com.google.android.material.imageview.ShapeableImageView
import com.shuaib.classmate.R
import com.shuaib.classmate.adapters.NoticeImageCarouselAdapter
import kotlinx.coroutines.launch

interface NoticeCardCallbacks {
    fun onCardClick(model: NoticePresentationModel)
    fun onOptionsClick(model: NoticePresentationModel, anchor: View)
    fun onOpenAssessment(assessmentId: String)
    fun onOpenFile(attachment: NoticeAttachmentItem)
    fun onOpenFileWithProgress(attachment: NoticeAttachmentItem, onDone: () -> Unit) {
        onOpenFile(attachment)
        onDone()
    }
    fun onOpenProtectedResource(resourceId: String)
    fun onOpenProtectedResourceWithMeta(
        resourceId: String,
        fallbackTitle: String,
        fallbackFileType: String?,
        onDone: () -> Unit
    ) {
        onOpenProtectedResource(resourceId)
        onDone()
    }
    fun onOpenImages(imageUrls: List<String>, initialIndex: Int)
    fun onTranslateClick(model: NoticePresentationModel)
    fun onLikeClick(model: NoticePresentationModel)
    fun onReactClick(model: NoticePresentationModel, emoji: String) {
        onLikeClick(model)
    }
    fun onCommentClick(model: NoticePresentationModel)
    fun onShareClick(model: NoticePresentationModel)
    fun onReadReceiptsClick(model: NoticePresentationModel)
    fun onPollVoteClick(noticeId: String, pollId: String, optionId: String)
    fun onPollViewVotesClick(noticeId: String, pollId: String)
    fun onEditClick(model: NoticePresentationModel) {}
    fun onPinClick(model: NoticePresentationModel) {}
    fun onDeleteClick(model: NoticePresentationModel) {}
    fun onReminderClick(model: NoticePresentationModel, anchor: View) {}
    fun onCancelUploadClick(model: NoticePresentationModel) {}
    fun onRetryUploadClick(model: NoticePresentationModel) {}
}

class NoticeModernViewHolder(
    itemView: View,
    private val callbacks: NoticeCardCallbacks
) : RecyclerView.ViewHolder(itemView) {

    private var currentModel: NoticePresentationModel? = null
    private var carouselCallback: ViewPager2.OnPageChangeCallback? = null
    private var currentIsOutgoing: Boolean = false
    private var currentUserIdCached: String = ""
    private var currentIsFirstInGroup: Boolean = true
    private var currentMaxBubbleTextWidth: Int = 0
    private var currentRichCardWidth: Int = 0
    private var keepSelectionAfterDismiss: Boolean = false
    private val clearShareSelectionRunnable = Runnable {
        keepSelectionAfterDismiss = false
        setRowSelected(false)
    }

    // WhatsApp-style Bubble Views
    private val waSelectionOverlay: View = itemView.findViewById(R.id.waSelectionOverlay)
    private val waBubbleRow: LinearLayout = itemView.findViewById(R.id.waBubbleRow)
    private val waSenderAvatarContainer: FrameLayout = itemView.findViewById(R.id.waSenderAvatarContainer)
    private val ivWaSenderAvatar: de.hdodenhof.circleimageview.CircleImageView = itemView.findViewById(R.id.ivWaSenderAvatar)
    private val tvWaSenderInitial: TextView = itemView.findViewById(R.id.tvWaSenderInitial)
    private val waAuthorHeaderRow: LinearLayout = itemView.findViewById(R.id.waAuthorHeaderRow)
    private val tvWaAuthorName: TextView = itemView.findViewById(R.id.tvWaAuthorName)
    private val tvWaAuthorRole: TextView = itemView.findViewById(R.id.tvWaAuthorRole)
    private val ivTailIncoming: ImageView = itemView.findViewById(R.id.ivTailIncoming)
    private val ivTailOutgoing: ImageView = itemView.findViewById(R.id.ivTailOutgoing)
    private val titleContainer: View = itemView.findViewById(R.id.titleContainer)
    private val waSeenCluster: LinearLayout = itemView.findViewById(R.id.waSeenCluster)
    private val tvWaSeenCount: TextView = itemView.findViewById(R.id.tvWaSeenCount)
    private val ivWaTicks: ImageView = itemView.findViewById(R.id.ivWaTicks)
    private val tvWaTicks: TextView = itemView.findViewById(R.id.tvWaTicks)
    private val waReactionPill: LinearLayout = itemView.findViewById(R.id.waReactionPill)
    private val tvWaReactionEmoji: TextView = itemView.findViewById(R.id.tvWaReactionEmoji)
    private val tvWaReactionCount: TextView = itemView.findViewById(R.id.tvWaReactionCount)
    private var activeOverlayHandle: NoticeReactionActionOverlay.Handle? = null
    private var cachedBubbleDrawable: NoticeBubbleDrawable? = null
    private var lastTapRawX: Float = 0f
    private var lastTapRawY: Float = 0f

    // View References Cached Once - Zero findViewById on bind!
    val cardRoot: MaterialCardView = itemView.findViewById(R.id.cardRoot)
    val noticeCardSurface: View = itemView.findViewById(R.id.noticeCardSurface)
    val noticeAccent: View = itemView.findViewById(R.id.noticeAccent)
    val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
    val ivNoticeIllustration: ImageView = itemView.findViewById(R.id.ivNoticeIllustration)
    val btnOptions: ImageView = itemView.findViewById(R.id.btnOptions)
    val tvPreview: TextView = itemView.findViewById(R.id.tvPreview)

    // Poll Container
    val pollContainer: LinearLayout = itemView.findViewById(R.id.pollContainer)
    val tvPollChip: TextView = itemView.findViewById(R.id.tvPollChip)
    val tvPollSubtext: TextView = itemView.findViewById(R.id.tvPollSubtext)
    val pollOptionsList: LinearLayout = itemView.findViewById(R.id.pollOptionsList)
    val tvPollTotalVotes: TextView = itemView.findViewById(R.id.tvPollTotalVotes)
    val tvPollViewVotes: TextView = itemView.findViewById(R.id.tvPollViewVotes)

    // Image Previews
    val imagePreviewContainer: FrameLayout = itemView.findViewById(R.id.imagePreviewContainer)
    val ivPreview: ShapeableImageView = itemView.findViewById(R.id.ivPreview)
    val imageCarouselPager: ViewPager2 = itemView.findViewById(R.id.imageCarouselPager)
    val waPhotoAlbumGrid: LinearLayout? = itemView.findViewById(R.id.waPhotoAlbumGrid)
    val tvCarouselIndicator: TextView = itemView.findViewById(R.id.tvCarouselIndicator)
    val tvTapToView: TextView = itemView.findViewById(R.id.tvTapToView)

    // Assessment Attachment (Tests-tab Hero Card)
    val assessmentAttachmentContainer: MaterialCardView = itemView.findViewById(R.id.assessmentAttachmentContainer)
    val assessmentStatusPill: LinearLayout? = itemView.findViewById(R.id.assessmentStatusPill)
    val assessmentStatusDot: View? = itemView.findViewById(R.id.assessmentStatusDot)
    val assessmentCountdownPill: LinearLayout? = itemView.findViewById(R.id.assessmentCountdownPill)
    val assessmentRoomRow: LinearLayout? = itemView.findViewById(R.id.assessmentRoomRow)
    val tvAssessmentRoom: TextView? = itemView.findViewById(R.id.tvAssessmentRoom)
    val tvAssessmentCta: TextView? = itemView.findViewById(R.id.tvAssessmentCta)
    val ivAssessmentDateIcon: ImageView? = itemView.findViewById(R.id.ivAssessmentDateIcon)
    val assessmentDateBox: LinearLayout? = itemView.findViewById(R.id.assessmentDateBox)
    val tvAssessmentMonth: TextView? = itemView.findViewById(R.id.tvAssessmentMonth)
    val tvAssessmentDay: TextView? = itemView.findViewById(R.id.tvAssessmentDay)
    val tvAssessmentBadge: TextView = itemView.findViewById(R.id.tvAssessmentBadge)
    val tvAssessmentCourse: TextView? = itemView.findViewById(R.id.tvAssessmentCourse)
    val tvAssessmentName: TextView = itemView.findViewById(R.id.tvAssessmentName)
    val tvAssessmentSubtext: TextView = itemView.findViewById(R.id.tvAssessmentSubtext)
    val btnOpenAssessment: ImageView = itemView.findViewById(R.id.btnOpenAssessment)

    // File Attachment
    val fileAttachmentContainer: MaterialCardView = itemView.findViewById(R.id.fileAttachmentContainer)
    val ivPdfPreviewThumb: ImageView? = itemView.findViewById(R.id.ivPdfPreviewThumb)
    val pdfPreviewDivider: View? = itemView.findViewById(R.id.pdfPreviewDivider)
    val extraFilesContainer: LinearLayout? = itemView.findViewById(R.id.extraFilesContainer)
    val tvFileExtension: TextView = itemView.findViewById(R.id.tvFileExtension)
    val tvFileName: TextView = itemView.findViewById(R.id.tvFileName)
    val tvFileSize: TextView = itemView.findViewById(R.id.tvFileSize)
    val btnOpenFile: ImageView = itemView.findViewById(R.id.btnOpenFile)
    val pbFileDownload: android.widget.ProgressBar = itemView.findViewById(R.id.pbFileDownload)
    val radialFileProgress: RadialProgressRingView? = itemView.findViewById(R.id.radialFileProgress)

    // Metadata
    val tvMeta: TextView = itemView.findViewById(R.id.tvMeta)
    val btnTranslate: TextView = itemView.findViewById(R.id.btnTranslate)
    val tvPinnedBadge: TextView = itemView.findViewById(R.id.tvPinnedBadge)

    // Actions & Social
    val btnLike: LinearLayout = itemView.findViewById(R.id.btnLike)
    val ivLikeIcon: ImageView = itemView.findViewById(R.id.ivLikeIcon)
    val tvLikeCount: TextView = itemView.findViewById(R.id.tvLikeCount)
    val btnComment: LinearLayout = itemView.findViewById(R.id.btnComment)
    val tvCommentCount: TextView = itemView.findViewById(R.id.tvCommentCount)
    val btnShare: FrameLayout = itemView.findViewById(R.id.btnShare)
    val btnReadReceipts: LinearLayout = itemView.findViewById(R.id.btnReadReceipts)
    val seenAvatars: FrameLayout = itemView.findViewById(R.id.seenAvatars)
    val tvReadCount: TextView = itemView.findViewById(R.id.tvReadCount)

    companion object {
        private val SENDER_NAME_COLORS_LIGHT = intArrayOf(
            Color.parseColor("#008069"), // WhatsApp Deep Teal
            Color.parseColor("#1D4ED8"), // Royal Blue
            Color.parseColor("#7C3AED"), // Violet
            Color.parseColor("#C026D3"), // Fuchsia
            Color.parseColor("#B45309"), // Warm Amber
            Color.parseColor("#0F766E"), // Pine Teal
            Color.parseColor("#BE123C"), // Crimson
            Color.parseColor("#0369A1")  // Ocean Blue
        )

        private val SENDER_NAME_COLORS_DARK = intArrayOf(
            Color.parseColor("#53BDEB"), // Sky Blue
            Color.parseColor("#34D399"), // Mint Emerald
            Color.parseColor("#C084FC"), // Soft Purple
            Color.parseColor("#F472B6"), // Coral Pink
            Color.parseColor("#FBBF24"), // Warm Gold
            Color.parseColor("#2DD4BF"), // Aqua Teal
            Color.parseColor("#FB923C"), // Mandarin
            Color.parseColor("#60A5FA")  // Bright Indigo
        )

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

        // Shared bounded IO pool avoids spawning raw OS threads during fast RecyclerView flings
        private val IO_EXECUTOR = java.util.concurrent.Executors.newFixedThreadPool(2)

        // Pre-compiled regexes (zero per-bind allocation)
        private val RX_TOPIC = Regex("\\*Topic:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_COURSE = Regex("\\*Course:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_SCHEDULE = Regex("\\*Schedule:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_DATE = Regex("\\*Date:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_TIME = Regex("\\*Time:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_ROOM = Regex("\\*Room:\\*\\s*(.+)", RegexOption.IGNORE_CASE)
        private val RX_DAY_MON = Regex("\\b(\\d{1,2})\\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\b", RegexOption.IGNORE_CASE)
        private val RX_TIME_TOKEN = Regex("\\b(\\d{1,2}:\\d{2}\\s*(?:AM|PM))\\b", RegexOption.IGNORE_CASE)
    }

    private var isAdminUserFlag: Boolean = false
    private var isCrOrTeacherFlag: Boolean = false
    private var pendingRowDoubleTap: Boolean = false

    private fun setRowSelected(selected: Boolean, style: NoticeThemeSelectionPalette.Style? = null) {
        itemView.removeCallbacks(clearShareSelectionRunnable)
        val density = itemView.resources.displayMetrics.density
        val dp = { n: Float -> (n * density).toInt() }
        if (selected && style != null) {
            // Clean full-width WhatsApp/Telegram row highlight overlay ONLY (zero awkward bubble border!)
            itemView.foreground = android.graphics.drawable.ColorDrawable(style.selectionRowOverlay)
            waSelectionOverlay.setBackgroundColor(Color.TRANSPARENT)
            waSelectionOverlay.visibility = View.INVISIBLE
            cardRoot.strokeWidth = 0
        } else {
            itemView.foreground = null
            waSelectionOverlay.visibility = View.INVISIBLE
            val m = currentModel
            if (m?.isHighlighted == true) {
                cardRoot.strokeColor = ContextCompat.getColor(itemView.context, R.color.cm_primary)
                cardRoot.strokeWidth = dp(2f)
            } else {
                cardRoot.strokeWidth = 0
            }
        }
    }

    private fun activateBubbleSelection(isLongPress: Boolean = false, rawX: Float = lastTapRawX, rawY: Float = lastTapRawY) {
        val model = currentModel ?: return
        runCatching {
            noticeCardSurface.performHapticFeedback(
                if (isLongPress) android.view.HapticFeedbackConstants.LONG_PRESS
                else android.view.HapticFeedbackConstants.CLOCK_TICK
            )
        }
        showWhatsAppFloatingPopup(model, currentIsOutgoing, currentUserIdCached, rawX, rawY)
    }

    private val rowGestureDetector = GestureDetector(
        itemView.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                // Exact WhatsApp behavior: single tap on a message bubble/row does nothing
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                lastTapRawX = e.rawX
                lastTapRawY = e.rawY
                pendingRowDoubleTap = true
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                pendingRowDoubleTap = false
                lastTapRawX = e.rawX
                lastTapRawY = e.rawY
                activateBubbleSelection(isLongPress = true, rawX = e.rawX, rawY = e.rawY)
            }
        }
    )

    init {
        val touchHandler = View.OnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                pendingRowDoubleTap = false
                lastTapRawX = event.rawX
                lastTapRawY = event.rawY
            }
            rowGestureDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && pendingRowDoubleTap) {
                pendingRowDoubleTap = false
                val rx = lastTapRawX
                val ry = lastTapRawY
                v.post { activateBubbleSelection(isLongPress = false, rawX = rx, rawY = ry) }
            } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                pendingRowDoubleTap = false
            }
            true
        }
        itemView.setOnTouchListener(touchHandler)
        waBubbleRow.setOnTouchListener(touchHandler)
        noticeCardSurface.setOnTouchListener(touchHandler)
        // Ensure long-press and double-tap work directly over text areas inside rich bubbles too
        tvPreview.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                pendingRowDoubleTap = false
                lastTapRawX = event.rawX
                lastTapRawY = event.rawY
            }
            rowGestureDetector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && pendingRowDoubleTap) {
                pendingRowDoubleTap = false
                val rx = lastTapRawX
                val ry = lastTapRawY
                v.post { activateBubbleSelection(isLongPress = false, rawX = rx, rawY = ry) }
                return@setOnTouchListener true
            }
            // Let LinkMovementMethod handle single-tap link clicks without blocking long-press/double-tap
            false
        }
    }

    fun bind(
        model: NoticePresentationModel,
        currentUserId: String = "",
        isAdminUser: Boolean = false,
        isCrOrTeacher: Boolean = false,
        showTail: Boolean = true,
        showAvatar: Boolean = false,
        showAuthorHeader: Boolean = false,
        isFirstInGroup: Boolean = true
    ) {
        isAdminUserFlag = isAdminUser
        isCrOrTeacherFlag = isCrOrTeacher
        currentModel = model
        currentUserIdCached = currentUserId
        currentIsFirstInGroup = isFirstInGroup

        val context = itemView.context
        val density = itemView.resources.displayMetrics.density
        val dp = { n: Int -> (n * density).toInt() }
        val dpF = { n: Float -> (n * density).toInt() }
        val isOutgoing = currentUserId.isNotBlank() && model.authorId == currentUserId
        currentIsOutgoing = isOutgoing

        // 1. WhatsApp Bubble Side, Compact Sender Avatar (wider bubbles!), Curved Tail & Width
        val screenWidth = itemView.resources.displayMetrics.widthPixels
        val maxBubbleTextWidth = if (isOutgoing) {
            (screenWidth - dp(62)).coerceAtMost((screenWidth * 0.85f).toInt()).coerceAtLeast(dp(212))
        } else {
            (screenWidth - dp(84)).coerceAtMost((screenWidth * 0.81f).toInt()).coerceAtLeast(dp(202))
        }
        currentMaxBubbleTextWidth = maxBubbleTextWidth
        currentRichCardWidth = NoticePollFormatter.computeRichCardWidthPx(maxBubbleTextWidth, density)
        tvPreview.maxWidth = maxBubbleTextWidth
        keepSelectionAfterDismiss = false
        activeOverlayHandle?.dismiss(keepSelectionBriefly = false)
        activeOverlayHandle = null
        setRowSelected(false)

        val topRowPad = if (isFirstInGroup) dp(6) else dpF(1.5f)
        val baseBottomPad = if (model.likeCount > 0) dp(14) else dp(2)
        val sidePad = dp(6)
        if (waBubbleRow.paddingLeft != sidePad ||
            waBubbleRow.paddingTop != topRowPad ||
            waBubbleRow.paddingRight != sidePad ||
            waBubbleRow.paddingBottom != baseBottomPad
        ) {
            waBubbleRow.setPadding(sidePad, topRowPad, sidePad, baseBottomPad)
        }

        val tailW = dp(8)
        val tailH = dp(12)
        val bubblePalette = com.shuaib.classmate.utils.ThemeColors.noticeBubbleColors(context)
        val bubbleFill = if (isOutgoing) bubblePalette.outgoingFill else bubblePalette.incomingFill
        val bubbleStroke = if (isOutgoing) bubblePalette.outgoingStroke else bubblePalette.incomingStroke
        val rowLp = waBubbleRow.layoutParams as FrameLayout.LayoutParams
        // Single-path NoticeBubbleDrawable replaces detached tail ImageViews for zero seams & zero overlap
        if (ivTailIncoming.visibility != View.GONE) ivTailIncoming.visibility = View.GONE
        if (ivTailOutgoing.visibility != View.GONE) ivTailOutgoing.visibility = View.GONE

        val targetGravity = if (isOutgoing) android.view.Gravity.END else android.view.Gravity.START
        val targetMarginStart = if (isOutgoing) dp(24) else 0
        val targetMarginEnd = if (isOutgoing) 0 else dp(16)
        val targetStrokeW = if (isOutgoing) 0f else dpF(0.75f).toFloat().coerceAtLeast(1f)
        val targetPadLeft = if (isOutgoing) dp(10) else dp(10) + tailW
        val targetPadRight = if (isOutgoing) dp(10) + tailW else dp(10)
        val targetPadTop = dp(6)
        val targetPadBottom = dp(5)

        if (noticeCardSurface.paddingLeft != targetPadLeft ||
            noticeCardSurface.paddingTop != targetPadTop ||
            noticeCardSurface.paddingRight != targetPadRight ||
            noticeCardSurface.paddingBottom != targetPadBottom
        ) {
            noticeCardSurface.setPadding(targetPadLeft, targetPadTop, targetPadRight, targetPadBottom)
        }

        val existingBubble = cachedBubbleDrawable
        if (existingBubble == null) {
            val created = NoticeBubbleDrawable(
                isOutgoing = isOutgoing,
                showTail = showTail,
                fillColor = bubbleFill,
                strokeColor = bubbleStroke,
                cornerRadiusPx = dpF(12f).toFloat(),
                tailWidthPx = tailW.toFloat(),
                tailHeightPx = tailH.toFloat(),
                strokeWidthPx = targetStrokeW
            )
            cachedBubbleDrawable = created
            noticeCardSurface.background = created
        } else {
            existingBubble.update(
                isOutgoing = isOutgoing,
                showTail = showTail,
                fillColor = bubbleFill,
                strokeColor = bubbleStroke,
                cornerRadiusPx = dpF(12f).toFloat(),
                tailWidthPx = tailW.toFloat(),
                tailHeightPx = tailH.toFloat(),
                strokeWidthPx = targetStrokeW
            )
            if (noticeCardSurface.background !== existingBubble) {
                noticeCardSurface.background = existingBubble
            }
        }

        if (isOutgoing) {
            if (waSenderAvatarContainer.visibility != View.GONE) waSenderAvatarContainer.visibility = View.GONE
            if (waAuthorHeaderRow.visibility != View.GONE) waAuthorHeaderRow.visibility = View.GONE
        } else {
            // Receiver avatar gutter reserved (INVISIBLE); live Telegram-style sticky/floating
            // sender avatar is drawn smoothly across each sender group by NoticeStickyAvatarDecoration.
            if (waSenderAvatarContainer.visibility != View.INVISIBLE) waSenderAvatarContainer.visibility = View.INVISIBLE
            // Colored first-notice-of-day header removed for clean uniform chat bubbles
            if (waAuthorHeaderRow.visibility != View.GONE) waAuthorHeaderRow.visibility = View.GONE
        }
        if (rowLp.gravity != targetGravity ||
            rowLp.marginStart != targetMarginStart ||
            rowLp.marginEnd != targetMarginEnd
        ) {
            rowLp.gravity = targetGravity
            rowLp.marginStart = targetMarginStart
            rowLp.marginEnd = targetMarginEnd
            waBubbleRow.layoutParams = rowLp
        }

        // Position floating reaction pill on the open bottom corner
        val pillLp = waReactionPill.layoutParams as FrameLayout.LayoutParams
        pillLp.gravity = if (isOutgoing) {
            android.view.Gravity.BOTTOM or android.view.Gravity.START
        } else {
            android.view.Gravity.BOTTOM or android.view.Gravity.END
        }
        pillLp.marginStart = if (isOutgoing) dp(8) else 0
        pillLp.marginEnd = if (isOutgoing) 0 else dp(8)
        waReactionPill.layoutParams = pillLp

        // Highlight stroke when opened from push notification / share link
        if (model.isHighlighted) {
            val primaryColor = ContextCompat.getColor(context, R.color.cm_primary)
            cardRoot.strokeColor = primaryColor
            cardRoot.strokeWidth = dp(2)
            cardRoot.animate().cancel()
            cardRoot.scaleX = 0.97f
            cardRoot.scaleY = 0.97f
            cardRoot.animate().scaleX(1.0f).scaleY(1.0f).setDuration(220).start()
        } else {
            cardRoot.animate().cancel()
            cardRoot.scaleX = 1.0f
            cardRoot.scaleY = 1.0f
            cardRoot.strokeWidth = 0
        }

        // 2. No Title on normal notices (WhatsApp bubble style); systematic Poll Question header for Polls
        if (model.isPoll || model.poll != null) {
            titleContainer.visibility = View.VISIBLE
            tvTitle.visibility = View.VISIBLE
            tvTitle.text = NoticePollFormatter.resolveQuestion(model)
            tvTitle.maxWidth = currentRichCardWidth
            tvTitle.minWidth = currentRichCardWidth
            tvTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f)
            tvTitle.maxLines = 10
            tvTitle.ellipsize = TextUtils.TruncateAt.END
        } else {
            titleContainer.visibility = View.GONE
            tvTitle.visibility = View.GONE
            tvTitle.minWidth = 0
        }

        // 3. Interactive inner controls (single tap works on seen count & reaction pill;
        //    bubble selection & shortcuts open ONLY on double-tap or tap-and-hold)
        waSeenCluster.setOnClickListener {
            callbacks.onReadReceiptsClick(currentModel ?: model)
        }
        waReactionPill.setOnClickListener {
            activateBubbleSelection(isLongPress = false)
        }

        // Poll (systematic full-width WhatsApp Poll card inside bubble)
        if (model.poll != null) {
            applyPoll(model.poll)
        } else if (model.isPoll) {
            pollContainer.visibility = View.VISIBLE
            pollContainer.layoutParams = pollContainer.layoutParams.apply { width = currentRichCardWidth }
            tvPollChip.text = "POLL"
            tvPollSubtext.text = "Syncing options…"
            pollOptionsList.removeAllViews()
            tvPollTotalVotes.text = "Pull down to sync poll options"
            tvPollViewVotes.visibility = View.GONE
        } else {
            pollContainer.visibility = View.GONE
        }

        // Images Preview / Carousel (WhatsApp-style adaptive aspect ratio without cropping/zooming)
        val images = model.imageAttachments
        if (images.isNotEmpty()) {
            imagePreviewContainer.visibility = View.VISIBLE
            val imageUrls = images.map { it.url }
            val containerLp = imagePreviewContainer.layoutParams
            containerLp.width = currentRichCardWidth
            if (imageUrls.size > 1 && waPhotoAlbumGrid != null) {
                // Telegram / WhatsApp Grouped Photo Album Mosaic inside a single notice bubble
                val albumHeight = when (imageUrls.size) {
                    2 -> dp(172)
                    3 -> dp(206)
                    else -> dp(216)
                }
                containerLp.height = albumHeight
                imagePreviewContainer.layoutParams = containerLp

                ivPreview.visibility = View.GONE
                imageCarouselPager.visibility = View.GONE
                tvCarouselIndicator.visibility = View.GONE
                tvTapToView.visibility = View.GONE
                waPhotoAlbumGrid.visibility = View.VISIBLE
                imagePreviewContainer.clipToOutline = true
                imagePreviewContainer.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, 11f * density)
                    }
                }
                bindPhotoAlbumMosaic(waPhotoAlbumGrid, imageUrls, currentRichCardWidth, albumHeight)
            } else {
                waPhotoAlbumGrid?.visibility = View.GONE
                imagePreviewContainer.clipToOutline = false
                containerLp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                imagePreviewContainer.layoutParams = containerLp

                imageCarouselPager.visibility = View.GONE
                tvCarouselIndicator.visibility = View.GONE
                ivPreview.visibility = View.VISIBLE
                tvTapToView.visibility = View.VISIBLE
                ivPreview.adjustViewBounds = true
                ivPreview.maxHeight = dp(340)
                ivPreview.scaleType = ImageView.ScaleType.FIT_CENTER

                Glide.with(itemView)
                    .load(imageUrls.first())
                    .placeholder(R.drawable.bg_notice_modern_card)
                    .error(R.drawable.bg_notice_modern_card)
                    .override(currentRichCardWidth, dp(340))
                    .fitCenter()
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .into(ivPreview)

                ivPreview.setOnClickListener {
                    com.shuaib.classmate.ui.design.TelegramPhotoViewerDialog.show(
                        context = itemView.context,
                        imageUrl = imageUrls.first(),
                        title = model.title
                    )
                }
            }
        } else {
            imagePreviewContainer.visibility = View.GONE
        }

        // Exact Tests-tab Hero Card rendered inside the Notice Bubble
        val hasEmbeddedAssessmentCard = !model.assessmentId.isNullOrBlank()
        if (hasEmbeddedAssessmentCard) {
            assessmentAttachmentContainer.visibility = View.VISIBLE
            assessmentAttachmentContainer.layoutParams = assessmentAttachmentContainer.layoutParams.apply {
                width = currentRichCardWidth
            }
            val isDark = com.shuaib.classmate.utils.ThemeColors.isDark(context)
            val allTests = runCatching {
                com.shuaib.classmate.repositories.AssessmentRepository.getInstance(context)
                    .assessmentsFlow.value
            }.getOrDefault(emptyList())
            val matchedTest = allTests.firstOrNull { it.id.equals(model.assessmentId, ignoreCase = true) }
            val nextUpId = allTests.firstOrNull { !it.isPast() }?.id

            val typeObj = matchedTest?.assessmentType
            val accentColor = if (typeObj != null) typeObj.colorHex.toInt() else Color.parseColor("#6366F1")
            val pillBg = if (isDark) Color.argb(58, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                         else Color.argb(30, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            val pillStroke = Color.argb(if (isDark) 90 else 65, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

            assessmentAttachmentContainer.setCardBackgroundColor(
                if (isDark) Color.parseColor("#131B2E") else Color.parseColor("#F5F5FF")
            )
            assessmentAttachmentContainer.strokeColor = if (isDark) Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                                                        else Color.argb(85, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

            // Status pill (NEXT UP / UPCOMING / PAST)
            val isPast = matchedTest?.isPast() == true
            val isNextUp = !isPast && nextUpId != null && nextUpId == matchedTest?.id
            tvAssessmentMonth?.text = when {
                isPast -> "COMPLETED"
                isNextUp -> "NEXT UP"
                else -> "UPCOMING"
            }
            val statusColor = if (isPast) Color.parseColor("#64748B") else accentColor
            tvAssessmentMonth?.setTextColor(statusColor)
            assessmentStatusPill?.background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(Color.argb(if (isDark) 52 else 28, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)))
            }
            assessmentStatusDot?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(statusColor)
            }

            // Type badge pill (right)
            tvAssessmentBadge.text = (typeObj?.shortName ?: "CT").uppercase(java.util.Locale.ENGLISH)
            tvAssessmentBadge.setTextColor(accentColor)
            tvAssessmentBadge.background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(pillBg)
                setStroke((0.8f * density).toInt().coerceAtLeast(1), pillStroke)
            }

            // Parse instant fallback fields from server template (`*Topic:*`, `*Course:*`, `*Schedule:* 30 Jan, 11:00 AM • Room 339`)
            val raw = model.rawBody
            val scheduleLine = RX_SCHEDULE.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val scheduleParts = scheduleLine.split("•", "|").map { it.trim() }.filter { it.isNotBlank() }

            val courseCode = matchedTest?.courseCode.orEmpty()
            val courseTitle = matchedTest?.courseTitle.orEmpty()
                .ifBlank { RX_COURSE.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            val fullCourseLine = listOfNotNull(
                courseCode.takeIf { it.isNotBlank() },
                courseTitle.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (fullCourseLine.isNotBlank()) {
                tvAssessmentCourse?.text = fullCourseLine
                tvAssessmentCourse?.setTextColor(if (isDark) Color.parseColor("#A5B4FC") else Color.parseColor("#4338CA"))
                tvAssessmentCourse?.visibility = View.VISIBLE
            } else {
                tvAssessmentCourse?.visibility = View.GONE
            }

            val topicTitle = matchedTest?.title.orEmpty()
                .ifBlank { RX_TOPIC.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
                .ifBlank { model.title.trim() }
                .ifBlank { "Upcoming Test" }
            tvAssessmentName.text = topicTitle

            // Date & Time (instant from live test OR parsed from *Schedule:* line)
            val dateStr = matchedTest?.deadlineDate.orEmpty()
                .ifBlank { RX_DATE.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            val parsedDate = runCatching { java.time.LocalDate.parse(dateStr.trim()) }.getOrNull()
                ?: run {
                    val m = RX_DAY_MON.find(scheduleLine)
                    if (m != null) {
                        runCatching {
                            val d = m.groupValues[1].toInt()
                            val mon = m.groupValues[2].lowercase(java.util.Locale.ENGLISH)
                                .replaceFirstChar { it.uppercaseChar() }
                            val yr = java.time.LocalDate.now().year
                            val candidate = java.time.LocalDate.parse(
                                "$d $mon $yr",
                                java.time.format.DateTimeFormatter.ofPattern("d MMM uuuu", java.util.Locale.ENGLISH)
                            )
                            if (candidate.isBefore(java.time.LocalDate.now().minusMonths(6))) candidate.plusYears(1) else candidate
                        }.getOrNull()
                    } else null
                }
            val timeStr = matchedTest?.deadlineTime.orEmpty()
                .ifBlank { RX_TIME.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
                .ifBlank { RX_TIME_TOKEN.find(scheduleLine)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            val prettyDate = parsedDate?.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
                ?: RX_DAY_MON.find(scheduleLine)?.value
                ?: dateStr
            val dateTimeLine = listOfNotNull(
                prettyDate.takeIf { it.isNotBlank() },
                timeStr.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            tvAssessmentSubtext.text = dateTimeLine.ifBlank { scheduleParts.firstOrNull().orEmpty().ifBlank { "Date TBA" } }
            ivAssessmentDateIcon?.setColorFilter(accentColor, PorterDuff.Mode.SRC_IN)

            // Room row (from live test OR second segment of *Schedule:* line)
            val roomStr = matchedTest?.room.orEmpty()
                .ifBlank { RX_ROOM.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
                .ifBlank { scheduleParts.getOrNull(1).orEmpty() }
            if (roomStr.isNotBlank()) {
                tvAssessmentRoom?.text = if (roomStr.startsWith("Room", true) || roomStr.equals("Online", true)) roomStr else "Room $roomStr"
                assessmentRoomRow?.visibility = View.VISIBLE
            } else {
                assessmentRoomRow?.visibility = View.GONE
            }

            // Countdown pill (matches "In 28d 4h")
            val countdownText = if (isPast) {
                "Finished"
            } else if (parsedDate != null) {
                val nowDt = java.time.LocalDateTime.now()
                val targetTime = runCatching {
                    val t = timeStr.trim().uppercase(java.util.Locale.ENGLISH)
                    val isPm = t.contains("PM"); val isAm = t.contains("AM")
                    val parts = t.replace("AM", "").replace("PM", "").trim().split(":")
                    var h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 23
                    val m = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 59
                    if (isPm && h < 12) h += 12
                    if (isAm && h == 12) h = 0
                    java.time.LocalTime.of(h.coerceIn(0, 23), m.coerceIn(0, 59))
                }.getOrDefault(java.time.LocalTime.of(23, 59))
                val targetDt = java.time.LocalDateTime.of(parsedDate, targetTime)
                val dur = java.time.Duration.between(nowDt, targetDt)
                val totalMin = dur.toMinutes()
                when {
                    totalMin <= 0 -> "Due now"
                    totalMin < 60 -> "In ${totalMin}m"
                    totalMin < 24 * 60 -> "In ${totalMin / 60}h"
                    else -> {
                        val days = totalMin / (24 * 60)
                        val hrs = (totalMin % (24 * 60)) / 60
                        if (hrs > 0) "In ${days}d ${hrs}h" else "In ${days}d"
                    }
                }
            } else {
                "Upcoming"
            }
            tvAssessmentDay?.text = countdownText
            assessmentCountdownPill?.background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(Color.TRANSPARENT)
                setStroke((0.9f * density).toInt().coerceAtLeast(1), if (isDark) Color.argb(60, 255, 255, 255) else Color.argb(38, 15, 23, 42))
            }

            // View Syllabus → CTA pill
            tvAssessmentCta?.setTextColor(if (isDark) Color.parseColor("#C7D2FE") else Color.parseColor("#4F46E5"))
            tvAssessmentCta?.background = GradientDrawable().apply {
                cornerRadius = 999f
                setColor(pillBg)
                setStroke((0.8f * density).toInt().coerceAtLeast(1), pillStroke)
            }

            val openAssessment = View.OnClickListener {
                callbacks.onOpenAssessment(model.assessmentId)
            }
            assessmentAttachmentContainer.setOnClickListener(openAssessment)
            tvAssessmentCta?.setOnClickListener(openAssessment)
            btnOpenAssessment.setOnClickListener(openAssessment)
        } else {
            assessmentAttachmentContainer.visibility = View.GONE
        }

        // Rich PDF / ZIP / Study-Material Attachment Card (clean title, formatted size, single-tap open)
        val files = model.fileAttachments
        if (model.resourceId != null) {
            fileAttachmentContainer.visibility = View.VISIBLE
            fileAttachmentContainer.layoutParams = fileAttachmentContainer.layoutParams.apply {
                width = currentRichCardWidth
            }
            val cleanDocTitle = sanitizeAttachmentTitle(model.title.removePrefix("Resource:").trim(), "Study Material")
            tvFileName.text = cleanDocTitle
            val linkUrl = model.resourceLinkUrl
            val isLink = model.resourceFileType.equals("link", ignoreCase = true) || !linkUrl.isNullOrBlank()
            val ext = if (isLink) {
                val isGoogleDrive = linkUrl?.contains("drive.google.com", ignoreCase = true) == true ||
                    linkUrl?.contains("docs.google.com", ignoreCase = true) == true
                if (isGoogleDrive) "DRIVE" else "LINK"
            } else {
                model.resourceFileType?.uppercase()?.takeIf { it.length in 2..5 }
                    ?: cleanDocTitle.substringAfterLast('.', "").uppercase().takeIf { it.length in 2..5 }
                    ?: "FILE"
            }
            applyFileBadgeStyle(ext)
            val suggestedResName = if (isLink) cleanDocTitle else {
                if (cleanDocTitle.contains('.')) cleanDocTitle else "$cleanDocTitle.${ext.lowercase()}"
            }
            val updateResourceState: (Boolean, PdfPreviewInfo?) -> Unit = { downloaded, preview ->
                if (!isLink) {
                    btnOpenFile.setImageResource(
                        if (downloaded) R.drawable.ic_open_external else R.drawable.ic_download_outline
                    )
                    val pagesLabel = preview?.pageCount?.takeIf { it > 0 }?.let { if (it == 1) "1 page" else "$it pages" }
                    tvFileSize.text = when {
                        downloaded && pagesLabel != null -> "$pagesLabel · $ext · Open"
                        downloaded -> "$ext Document · Open"
                        else -> "$ext Document · Tap to download"
                    }
                    if (downloaded && preview != null && ext == "PDF") {
                        showPdfPreviewThumb(preview)
                    } else {
                        hidePdfPreviewThumb()
                    }
                } else {
                    btnOpenFile.setImageResource(R.drawable.ic_open_external)
                    tvFileSize.text = if (ext == "DRIVE") "Google Drive · Tap to open" else "External resource · Tap to open"
                    hidePdfPreviewThumb()
                }
            }
            val isResPdf = !isLink && ext == "PDF"
            val resCacheKey = model.resourceId
            val resInitialDownloaded = !isLink && NoticeFileDownloader.isDownloadedFast(
                context,
                suggestedResName,
                logicalKey = model.resourceId
            )
            val resMemPreview = if (isResPdf && resInitialDownloaded) PdfPreviewRenderer.getCachedMemory(resCacheKey) else null
            updateResourceState(resInitialDownloaded, resMemPreview)
            if (!isLink) {
                val resBindTag = "res:${model.resourceId}"
                fileAttachmentContainer.tag = resBindTag
                val appCtx = context.applicationContext
                if (isResPdf && resInitialDownloaded && resMemPreview == null) {
                    renderPdfPreviewAsync(appCtx, resBindTag, resCacheKey, suggestedResName, "application/pdf") { info ->
                        updateResourceState(true, info)
                    }
                } else if (!resInitialDownloaded) {
                    IO_EXECUTOR.execute {
                        val exists = NoticeFileDownloader.isDownloadedOnStorage(
                            appCtx,
                            suggestedResName,
                            logicalKey = model.resourceId
                        )
                        if (exists) {
                            itemView.post {
                                if (fileAttachmentContainer.tag == resBindTag) {
                                    updateResourceState(true, null)
                                    if (isResPdf) {
                                        renderPdfPreviewAsync(appCtx, resBindTag, resCacheKey, suggestedResName, "application/pdf") { info ->
                                            updateResourceState(true, info)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val setDownloading: (Boolean) -> Unit = { loading ->
                btnOpenFile.visibility = if (loading) View.INVISIBLE else View.VISIBLE
                pbFileDownload.visibility = if (loading) View.VISIBLE else View.GONE
                fileAttachmentContainer.isEnabled = !loading
                btnOpenFile.isEnabled = !loading
            }
            setDownloading(false)

            val openAction = View.OnClickListener {
                setDownloading(true)
                callbacks.onOpenProtectedResourceWithMeta(
                    resourceId = model.resourceId,
                    fallbackTitle = cleanDocTitle,
                    fallbackFileType = ext
                ) {
                    itemView.post {
                        setDownloading(false)
                        if (!isLink && NoticeFileDownloader.isDownloadedFast(context, suggestedResName, logicalKey = model.resourceId)) {
                            val cached = if (isResPdf) PdfPreviewRenderer.getCachedMemory(resCacheKey) else null
                            updateResourceState(true, cached)
                            if (isResPdf && cached == null) {
                                val resBindTag = "res:${model.resourceId}"
                                fileAttachmentContainer.tag = resBindTag
                                renderPdfPreviewAsync(context.applicationContext, resBindTag, resCacheKey, suggestedResName, "application/pdf") { info ->
                                    updateResourceState(true, info)
                                }
                            }
                        }
                    }
                }
            }
            fileAttachmentContainer.setOnClickListener(openAction)
            btnOpenFile.setOnClickListener(openAction)
            extraFilesContainer?.removeAllViews()
            extraFilesContainer?.visibility = View.GONE
        } else if (files.isNotEmpty()) {
            val file = files.first()
            fileAttachmentContainer.visibility = View.VISIBLE
            fileAttachmentContainer.layoutParams = fileAttachmentContainer.layoutParams.apply {
                width = currentRichCardWidth
            }
            val cleanName = sanitizeAttachmentTitle(file.fileName, "Attachment")
            val ext = cleanName.substringAfterLast('.', "").uppercase().takeIf { it.length in 2..5 }
                ?: file.fileType.substringAfterLast('/', "").uppercase().takeIf { it.length in 2..5 }
                ?: "FILE"
            tvFileName.text = cleanName
            applyFileBadgeStyle(ext)
            val sizeLabel = formatFileSize(file.sizeBytes)
            val isPdf = ext == "PDF" || file.fileType.equals("application/pdf", ignoreCase = true)
            val fileCacheKey = file.url.ifBlank { cleanName }
            val bindTag = fileCacheKey
            fileAttachmentContainer.tag = bindTag

            val updatePrimaryState: (Boolean, PdfPreviewInfo?) -> Unit = { downloaded, preview ->
                btnOpenFile.setImageResource(
                    if (downloaded) R.drawable.ic_open_external else R.drawable.ic_download_outline
                )
                val pagesLabel = preview?.pageCount?.takeIf { it > 0 }?.let { if (it == 1) "1 page" else "$it pages" }
                tvFileSize.text = if (downloaded) {
                    val parts = buildList {
                        if (pagesLabel != null) add(pagesLabel)
                        if (sizeLabel != "Tap to open file") add(sizeLabel)
                        add(ext)
                        add("Open")
                    }
                    parts.joinToString(" · ")
                } else {
                    if (sizeLabel == "Tap to open file") "$ext · Tap to download" else "$ext · $sizeLabel"
                }
                if (downloaded && preview != null && isPdf) {
                    showPdfPreviewThumb(preview)
                } else {
                    hidePdfPreviewThumb()
                }
            }
            val initialDownloaded = NoticeFileDownloader.isDownloadedFast(context, cleanName, file.fileType)
            val initialPreview = if (isPdf && initialDownloaded) PdfPreviewRenderer.getCachedMemory(fileCacheKey) else null
            updatePrimaryState(initialDownloaded, initialPreview)
            if (isPdf && initialDownloaded && initialPreview == null) {
                renderPdfPreviewAsync(context.applicationContext, bindTag, fileCacheKey, cleanName, file.fileType) { info ->
                    updatePrimaryState(true, info)
                }
            } else if (!initialDownloaded) {
                IO_EXECUTOR.execute {
                    val exists = NoticeFileDownloader.isDownloadedOnStorage(context.applicationContext, cleanName, file.fileType)
                    if (exists) {
                        itemView.post {
                            if (fileAttachmentContainer.tag == bindTag) {
                                updatePrimaryState(true, null)
                                if (isPdf) {
                                    renderPdfPreviewAsync(context.applicationContext, bindTag, fileCacheKey, cleanName, file.fileType) { info ->
                                        updatePrimaryState(true, info)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val setDownloading: (Boolean) -> Unit = { loading ->
                btnOpenFile.visibility = if (loading) View.INVISIBLE else View.VISIBLE
                pbFileDownload.visibility = if (loading) View.VISIBLE else View.GONE
                fileAttachmentContainer.isEnabled = !loading
                btnOpenFile.isEnabled = !loading
            }
            setDownloading(false)

            val openAction = View.OnClickListener {
                setDownloading(true)
                callbacks.onOpenFileWithProgress(file) {
                    itemView.post {
                        setDownloading(false)
                        if (NoticeFileDownloader.isDownloadedFast(context, cleanName, file.fileType)) {
                            val cached = if (isPdf) PdfPreviewRenderer.getCachedMemory(fileCacheKey) else null
                            updatePrimaryState(true, cached)
                            if (isPdf && cached == null) {
                                fileAttachmentContainer.tag = bindTag
                                renderPdfPreviewAsync(context.applicationContext, bindTag, fileCacheKey, cleanName, file.fileType) { info ->
                                    updatePrimaryState(true, info)
                                }
                            }
                        }
                    }
                }
            }
            fileAttachmentContainer.setOnClickListener(openAction)
            btnOpenFile.setOnClickListener(openAction)

            // Render any additional attached files compactly stacked inside the same bubble
            val extraFiles = files.drop(1)
            extraFilesContainer?.let { container ->
                container.removeAllViews()
                if (extraFiles.isNotEmpty()) {
                    container.visibility = View.VISIBLE
                    container.layoutParams = container.layoutParams.apply {
                        width = currentRichCardWidth
                    }
                    val density = itemView.resources.displayMetrics.density
                    extraFiles.forEach { extra ->
                        val card = MaterialCardView(itemView.context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = (4 * density).toInt() }
                            radius = 12f * density
                            cardElevation = 0f
                            strokeWidth = (0.75f * density).toInt().coerceAtLeast(1)
                            setCardBackgroundColor(ContextCompat.getColor(itemView.context, R.color.cm_notice_attachment))
                            strokeColor = ContextCompat.getColor(itemView.context, R.color.cm_notice_premium_stroke)
                            isClickable = true
                            isFocusable = true
                        }
                        val row = LinearLayout(itemView.context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                            val p = (7 * density).toInt()
                            setPadding(p, p, p, p)
                        }
                        val extraName = sanitizeAttachmentTitle(extra.fileName, "Attachment")
                        val extraExt = extraName.substringAfterLast('.', "").uppercase().takeIf { it.length in 2..5 }
                            ?: extra.fileType.substringAfterLast('/', "").uppercase().takeIf { it.length in 2..5 }
                            ?: "FILE"
                        val badge = TextView(itemView.context).apply {
                            layoutParams = LinearLayout.LayoutParams((32 * density).toInt(), (32 * density).toInt())
                            gravity = android.view.Gravity.CENTER
                            textSize = 9f
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                        }
                        val textCol = LinearLayout(itemView.context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = (8 * density).toInt()
                            }
                        }
                        val nameTv = TextView(itemView.context).apply {
                            text = extraName
                            textSize = 12.5f
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                            val ta = itemView.context.obtainStyledAttributes(intArrayOf(R.attr.cmTextPrimary))
                            setTextColor(ta.getColor(0, android.graphics.Color.BLACK))
                            ta.recycle()
                        }
                        val extraSizeLabel = formatFileSize(extra.sizeBytes)
                        val sizeTv = TextView(itemView.context).apply {
                            text = if (extraSizeLabel == "Tap to open file") "$extraExt · Tap to open" else "$extraExt · $extraSizeLabel"
                            textSize = 10.5f
                            val ta = itemView.context.obtainStyledAttributes(intArrayOf(R.attr.cmTextMuted))
                            setTextColor(ta.getColor(0, android.graphics.Color.GRAY))
                            ta.recycle()
                        }
                        textCol.addView(nameTv)
                        textCol.addView(sizeTv)

                        val iconFrame = FrameLayout(itemView.context).apply {
                            layoutParams = LinearLayout.LayoutParams((30 * density).toInt(), (30 * density).toInt())
                        }
                        val dlIcon = ImageView(itemView.context).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            val p = (5 * density).toInt()
                            setPadding(p, p, p, p)
                            setImageResource(R.drawable.ic_download_outline)
                            setColorFilter(ContextCompat.getColor(itemView.context, R.color.cm_notice_premium_resource))
                        }
                        val updateExtraState: (Boolean) -> Unit = { downloaded ->
                            dlIcon.setImageResource(
                                if (downloaded) R.drawable.ic_open_external else R.drawable.ic_download_outline
                            )
                            sizeTv.text = if (downloaded) {
                                if (extraSizeLabel == "Tap to open file") "$extraExt · Open" else "$extraExt · $extraSizeLabel · Open"
                            } else {
                                if (extraSizeLabel == "Tap to open file") "$extraExt · Tap to download" else "$extraExt · $extraSizeLabel"
                            }
                        }
                        val extraInitialDownloaded = NoticeFileDownloader.isDownloadedFast(
                            itemView.context,
                            extraName,
                            extra.fileType
                        )
                        updateExtraState(extraInitialDownloaded)
                        if (!extraInitialDownloaded) {
                            val extraTag = extra.url.ifBlank { extraName }
                            card.tag = extraTag
                            val appCtx = itemView.context.applicationContext
                            IO_EXECUTOR.execute {
                                val exists = NoticeFileDownloader.isDownloadedOnStorage(appCtx, extraName, extra.fileType)
                                if (exists) {
                                    itemView.post {
                                        if (card.tag == extraTag) {
                                            updateExtraState(true)
                                        }
                                    }
                                }
                            }
                        }
                        val spinner = android.widget.ProgressBar(itemView.context, null, android.R.attr.progressBarStyleSmall).apply {
                            layoutParams = FrameLayout.LayoutParams((20 * density).toInt(), (20 * density).toInt()).apply {
                                gravity = android.view.Gravity.CENTER
                            }
                            isIndeterminate = true
                            indeterminateTintList = android.content.res.ColorStateList.valueOf(
                                ContextCompat.getColor(itemView.context, R.color.cm_notice_premium_resource)
                            )
                            visibility = View.GONE
                        }
                        styleFileBadgeViews(badge, dlIcon, spinner, extraExt)
                        iconFrame.addView(dlIcon)
                        iconFrame.addView(spinner)

                        row.addView(badge)
                        row.addView(textCol)
                        row.addView(iconFrame)
                        card.addView(row)

                        val setExtraLoading: (Boolean) -> Unit = { loading ->
                            dlIcon.visibility = if (loading) View.INVISIBLE else View.VISIBLE
                            spinner.visibility = if (loading) View.VISIBLE else View.GONE
                            card.isEnabled = !loading
                        }
                        val extraOpen = View.OnClickListener {
                            setExtraLoading(true)
                            callbacks.onOpenFileWithProgress(extra) {
                                itemView.post {
                                    setExtraLoading(false)
                                    if (NoticeFileDownloader.isDownloadedFast(itemView.context, extraName, extra.fileType)) {
                                        updateExtraState(true)
                                    }
                                }
                            }
                        }
                        card.setOnClickListener(extraOpen)
                        dlIcon.setOnClickListener(extraOpen)
                        container.addView(card)
                    }
                } else {
                    container.visibility = View.GONE
                }
            }
        } else {
            hidePdfPreviewThumb()
            fileAttachmentContainer.visibility = View.GONE
            extraFilesContainer?.removeAllViews()
            extraFilesContainer?.visibility = View.GONE
        }

        // Metadata (WhatsApp short time + clickable Eye Icon & Seen Count + Outgoing Check Ticks OR live upload % / Retry)
        if (model.isUploadFailed) {
            noticeCardSurface.alpha = 0.94f
            val errColor = android.graphics.Color.parseColor("#DC2626")
            tvMeta.text = "Failed · Tap to retry"
            tvMeta.setTextColor(errColor)
            tvPinnedBadge.visibility = View.GONE
            ivWaTicks.visibility = View.GONE
            waSeenCluster.visibility = View.GONE
            noticeCardSurface.setOnClickListener { callbacks.onRetryUploadClick(model) }
            if (fileAttachmentContainer.visibility == View.VISIBLE) {
                tvFileSize.text = "Failed · Tap to retry"
                tvFileSize.setTextColor(errColor)
                pbFileDownload.visibility = View.GONE
                btnOpenFile.visibility = View.INVISIBLE
                radialFileProgress?.let { ring ->
                    ring.visibility = View.VISIBLE
                    ring.isClickable = true
                    ring.isFocusable = true
                    ring.bringToFront()
                    ring.progress = 0
                    ring.showCancelCross = true
                    ring.setOnClickListener { callbacks.onCancelUploadClick(model) }
                }
                fileAttachmentContainer.isClickable = true
                fileAttachmentContainer.isEnabled = true
                fileAttachmentContainer.setOnClickListener { callbacks.onRetryUploadClick(model) }
                btnOpenFile.setOnClickListener { callbacks.onCancelUploadClick(model) }
            }
        } else if (model.isUploading) {
            val normalMetaColor = ContextCompat.getColor(context, R.color.wa_time_text)
            tvMeta.setTextColor(normalMetaColor)
            tvFileSize.setTextColor(normalMetaColor)
            noticeCardSurface.setOnClickListener(null)
            noticeCardSurface.isClickable = false
            noticeCardSurface.alpha = 0.88f
            tvMeta.text = model.uploadStatusLabel?.takeIf { it.isNotBlank() }
                ?: if (model.uploadProgressPct in 1..99) "Uploading ${model.uploadProgressPct}%" else "Sending…"
            tvPinnedBadge.visibility = View.GONE
            ivWaTicks.visibility = View.GONE
            waSeenCluster.visibility = View.GONE
            if (fileAttachmentContainer.visibility == View.VISIBLE) {
                tvFileSize.text = model.uploadStatusLabel?.takeIf { it.isNotBlank() } ?: "Uploading…"
                btnOpenFile.visibility = View.INVISIBLE
                pbFileDownload.visibility = View.GONE
                radialFileProgress?.let { ring ->
                    ring.visibility = View.VISIBLE
                    ring.isClickable = true
                    ring.isFocusable = true
                    ring.bringToFront()
                    ring.progress = model.uploadProgressPct
                    ring.showCancelCross = true
                    ring.setOnClickListener { callbacks.onCancelUploadClick(model) }
                } ?: run {
                    pbFileDownload.visibility = View.VISIBLE
                }
                fileAttachmentContainer.isClickable = true
                fileAttachmentContainer.isEnabled = true
                fileAttachmentContainer.setOnClickListener { callbacks.onCancelUploadClick(model) }
                btnOpenFile.setOnClickListener { callbacks.onCancelUploadClick(model) }
            }
        } else {
            val normalMetaColor = ContextCompat.getColor(context, R.color.wa_time_text)
            tvMeta.setTextColor(normalMetaColor)
            tvFileSize.setTextColor(normalMetaColor)
            noticeCardSurface.setOnClickListener(null)
            noticeCardSurface.isClickable = false
            radialFileProgress?.visibility = View.GONE
            radialFileProgress?.setOnClickListener(null)
            noticeCardSurface.alpha = 1.0f
            tvMeta.text = formatWhatsAppTime(model.rawPublishedAt, model.publishedAtText)
            tvPinnedBadge.visibility = if (model.isPinned) View.VISIBLE else View.GONE
            tvWaTicks.visibility = View.GONE
            if (isOutgoing) {
                ivWaTicks.visibility = View.VISIBLE
                val tickColor = ContextCompat.getColor(
                    context,
                    if (model.readCount > 0) R.color.wa_double_check_blue else R.color.wa_time_text
                )
                ivWaTicks.setColorFilter(tickColor, PorterDuff.Mode.SRC_IN)
            } else {
                ivWaTicks.visibility = View.GONE
            }
            if (model.readCount > 0) {
                waSeenCluster.visibility = View.VISIBLE
                tvWaSeenCount.text = NoticePresentationMapper.compactCount(model.readCount.toLong())
            } else {
                waSeenCluster.visibility = View.GONE
            }
        }

        applyTranslation(
            isTranslating = model.isTranslating,
            isTranslated = model.isTranslated,
            translatedTitle = model.title,
            translatedBody = model.cleanBody
        )
        btnTranslate.setOnClickListener {
            val m = currentModel ?: model
            if (m.isTranslating) return@setOnClickListener
            callbacks.onTranslateClick(m)
        }

        // Social Reactions (floating pill ONLY when reactionCount > 0; comments hidden)
        applyLike(
            isLiked = model.isLiked,
            count = model.likeCount,
            animate = false,
            myReaction = model.myReaction,
            summary = model.reactionSummary
        )
        tvCommentCount.visibility = View.GONE
        applyRead(model.isRead, model.readCount, model.seenAvatars)

        btnLike.setOnClickListener {
            callbacks.onLikeClick(model)
        }
        btnComment.setOnClickListener(null)
        btnShare.setOnClickListener {
            callbacks.onShareClick(model)
        }
        btnReadReceipts.setOnClickListener {
            callbacks.onReadReceiptsClick(model)
        }
    }

    fun bindPayloads(payloads: List<Any>, model: NoticePresentationModel) {
        currentModel = model
        for (payload in payloads) {
            when (payload) {
                is NoticePayload.Like -> applyLike(
                    isLiked = payload.isLiked,
                    count = payload.count,
                    myReaction = payload.myReaction,
                    summary = payload.reactionSummary
                )
                is NoticePayload.Read -> applyRead(payload.isRead, payload.count, payload.seenAvatars)
                is NoticePayload.Poll -> applyPoll(payload.poll)
                is NoticePayload.Translation -> {
                    applyTranslation(
                        payload.isTranslating,
                        payload.isTranslated,
                        payload.translatedTitle,
                        payload.translatedBody
                    )
                }
                is NoticePayload.Expand -> applyExpand(payload.isExpanded)
                is NoticePayload.Engagement -> applyEngagement(
                    payload.likeCount,
                    payload.isLiked,
                    payload.commentCount
                )
            }
        }
    }

    fun applyLike(
        isLiked: Boolean,
        count: Int,
        animate: Boolean = true,
        myReaction: String? = null,
        summary: List<NoticeReactionSummary> = emptyList()
    ) {
        val context = itemView.context
        ivLikeIcon.animate().cancel()
        if (isLiked) {
            ivLikeIcon.setImageResource(R.drawable.ic_heart_filled)
            ivLikeIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.cm_notice_like))
            if (animate) {
                ivLikeIcon.scaleX = 0.2f
                ivLikeIcon.scaleY = 0.2f
                ivLikeIcon.alpha = 0.8f
                ivLikeIcon.animate().scaleX(1.35f).scaleY(1.35f).alpha(1f).setDuration(160)
                    .setInterpolator(android.view.animation.OvershootInterpolator(3.5f))
                    .withEndAction {
                        ivLikeIcon.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120)
                            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                    }.start()
                runCatching { ivLikeIcon.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
            } else {
                ivLikeIcon.scaleX = 1.0f
                ivLikeIcon.scaleY = 1.0f
                ivLikeIcon.alpha = 1.0f
            }
        } else {
            ivLikeIcon.setImageResource(R.drawable.ic_heart_outline)
            ivLikeIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.cm_text_muted))
            if (animate) {
                ivLikeIcon.scaleX = 0.8f
                ivLikeIcon.scaleY = 0.8f
                ivLikeIcon.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
            } else {
                ivLikeIcon.scaleX = 1.0f
                ivLikeIcon.scaleY = 1.0f
                ivLikeIcon.alpha = 1.0f
            }
        }

        if (count > 0) {
            tvLikeCount.text = NoticePresentationMapper.compactCount(count.toLong())
            tvLikeCount.setTextColor(ContextCompat.getColor(context, if (isLiked) R.color.cm_notice_like else R.color.cm_text_secondary))
            tvLikeCount.visibility = View.VISIBLE

            // Update floating WhatsApp/Messenger-style emoji reaction pill
            waReactionPill.visibility = View.VISIBLE
            val topEmojis = if (summary.isNotEmpty()) {
                summary.map { it.emoji }.distinct().take(3)
            } else {
                listOf(myReaction?.takeIf { it.isNotBlank() } ?: "❤️")
            }
            tvWaReactionEmoji.text = topEmojis.joinToString("")
            if (count > 1) {
                tvWaReactionCount.text = NoticePresentationMapper.compactCount(count.toLong())
                tvWaReactionCount.visibility = View.VISIBLE
            } else {
                tvWaReactionCount.visibility = View.GONE
            }
            val density = itemView.resources.displayMetrics.density
            waBubbleRow.setPadding(
                waBubbleRow.paddingLeft,
                waBubbleRow.paddingTop,
                waBubbleRow.paddingRight,
                (14f * density).toInt()
            )
            if (animate) {
                waReactionPill.scaleX = 0.55f
                waReactionPill.scaleY = 0.55f
                waReactionPill.animate().scaleX(1f).scaleY(1f).setDuration(220L)
                    .setInterpolator(com.shuaib.classmate.ui.design.TelegramMotionTokens.viewOvershoot).start()
            }
        } else {
            tvLikeCount.visibility = View.GONE
            waReactionPill.visibility = View.GONE
            val density = itemView.resources.displayMetrics.density
            waBubbleRow.setPadding(
                waBubbleRow.paddingLeft,
                waBubbleRow.paddingTop,
                waBubbleRow.paddingRight,
                (2f * density).toInt()
            )
        }
    }

    fun applyEngagement(likeCount: Int, isLiked: Boolean, commentCount: Int, animateLike: Boolean = true) {
        applyLike(isLiked, likeCount, animate = animateLike)
        // Comments intentionally hidden on WhatsApp-style notice bubbles
        tvCommentCount.visibility = View.GONE
    }

    fun applyRead(isRead: Boolean, count: Int, seenAvatarsList: List<String>) {
        if (count > 0) {
            waSeenCluster.visibility = View.VISIBLE
            tvWaSeenCount.text = NoticePresentationMapper.compactCount(count.toLong())
        } else {
            waSeenCluster.visibility = View.GONE
        }
        if (currentIsOutgoing) {
            val tickColor = ContextCompat.getColor(
                itemView.context,
                if (count > 0) R.color.wa_double_check_blue else R.color.wa_time_text
            )
            ivWaTicks.setColorFilter(tickColor, PorterDuff.Mode.SRC_IN)
        }
        if (count <= 0 && seenAvatarsList.isEmpty()) {
            seenAvatars.tag = null
            seenAvatars.removeAllViews()
            seenAvatars.visibility = View.GONE
            tvReadCount.visibility = View.GONE
            return
        }

        seenAvatars.visibility = View.VISIBLE
        val fingerprint = "$count-${seenAvatarsList.joinToString(",")}"
        if (seenAvatars.tag != fingerprint) {
            seenAvatars.tag = fingerprint
            seenAvatars.removeAllViews()

            val density = itemView.resources.displayMetrics.density
            val dp = { n: Int -> (n * density).toInt() }
            val avatarOverlap = dp(14)
            val avatarSize = dp(22)

            // Strictly show at most 3 avatar photos
            val maxPhotos = 3
            val photosToShow = seenAvatarsList.take(minOf(maxPhotos, count))
            val numPhotos = photosToShow.size

            photosToShow.forEachIndexed { index, avatarUrl ->
                val image = de.hdodenhof.circleimageview.CircleImageView(itemView.context).apply {
                    borderWidth = dp(1)
                    borderColor = ContextCompat.getColor(itemView.context, R.color.cm_surface)
                    setImageResource(R.drawable.ic_default_avatar)
                }
                seenAvatars.addView(
                    image,
                    FrameLayout.LayoutParams(avatarSize, avatarSize).apply {
                        marginStart = index * avatarOverlap
                    }
                )

                if (avatarUrl.startsWith("https://")) {
                    Glide.with(itemView)
                        .load(avatarUrl)
                        .override(avatarSize, avatarSize)
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .placeholder(R.drawable.ic_default_avatar)
                        .error(R.drawable.ic_default_avatar)
                        .into(image)
                }
            }

            // 4th slot: White circular avatar counter badge shown when count > 3 and there are more readers
            val remainingCount = (count - numPhotos).coerceAtLeast(0)
            val showBadge = count > 3 && remainingCount > 0
            if (showBadge) {
                val counterBadge = TextView(itemView.context).apply {
                    textSize = if (remainingCount > 99) 7.5f else 9f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = android.view.Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(0xFF0F172A.toInt())
                    val shape = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(0xFFFFFFFF.toInt())
                        setStroke(dp(1), 0x33000000.toInt())
                    }
                    background = shape
                    elevation = 2 * density
                    text = if (remainingCount > 999) "${remainingCount / 1000}k+" else "+$remainingCount"
                }
                seenAvatars.addView(
                    counterBadge,
                    FrameLayout.LayoutParams(avatarSize, avatarSize).apply {
                        marginStart = numPhotos * avatarOverlap
                    }
                )
            }

            // Lock exact width on seenAvatars to permanently stick in the bottom right corner without overflowing
            val totalBubbles = numPhotos + (if (showBadge) 1 else 0)
            val exactWidth = if (totalBubbles > 0) ((totalBubbles - 1) * avatarOverlap) + avatarSize else 0
            val lp = seenAvatars.layoutParams
            if (lp != null && lp.width != exactWidth) {
                lp.width = exactWidth
                seenAvatars.layoutParams = lp
            }
        }
    }

    private fun bindBodyText(model: NoticePresentationModel, rawCandidate: CharSequence?, isExpanded: Boolean) {
        val isPollNotice = model.isPoll || model.poll != null
        val hasRichContentAboveOrBelow = isPollNotice ||
            model.imageAttachments.isNotEmpty() ||
            model.fileAttachments.isNotEmpty() ||
            model.resourceId != null ||
            !model.assessmentId.isNullOrBlank()
        val displayBody = when {
            !model.assessmentId.isNullOrBlank() && !model.isTranslated -> ""
            isPollNotice && !model.isTranslated -> NoticePollFormatter.resolveOptionalDescription(model)
            else -> rawCandidate?.toString()?.trim().orEmpty().ifBlank {
                if (!hasRichContentAboveOrBelow) model.title.trim() else ""
            }
        }
        if (displayBody.isBlank()) {
            tvPreview.visibility = View.GONE
            tvPreview.text = ""
            return
        }
        tvPreview.visibility = View.VISIBLE
        com.shuaib.classmate.activities.ClassMateNoticeText.bind(
            view = tvPreview,
            body = displayBody,
            query = "",
            isExpanded = isExpanded,
            onToggleExpand = { callbacks.onCardClick(model) },
            onActivateSelection = null,
            maxTextWidthPx = currentMaxBubbleTextWidth,
            onActivateSelectionAt = { rawX, rawY ->
                lastTapRawX = rawX
                lastTapRawY = rawY
                activateBubbleSelection(isLongPress = false, rawX = rawX, rawY = rawY)
            }
        )
    }

    private fun bindReceiverSenderAvatar(model: NoticePresentationModel) {
        val avatarUrl = model.authorAvatarUrl?.trim().orEmpty()
        if (avatarUrl.startsWith("https://")) {
            tvWaSenderInitial.visibility = View.GONE
            ivWaSenderAvatar.visibility = View.VISIBLE
            Glide.with(itemView)
                .load(avatarUrl)
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .placeholder(R.drawable.ic_default_avatar)
                .error(R.drawable.ic_default_avatar)
                .into(ivWaSenderAvatar)
        } else {
            Glide.with(itemView).clear(ivWaSenderAvatar)
            ivWaSenderAvatar.visibility = View.GONE
            tvWaSenderInitial.visibility = View.VISIBLE
            val cleanName = model.authorName.trim()
            val parts = cleanName.split("\\s+".toRegex()).filter { it.isNotBlank() }
            val initials = when {
                parts.isEmpty() -> "C"
                parts.size == 1 -> parts[0].take(1).uppercase(java.util.Locale.ENGLISH)
                else -> (parts[0].take(1) + parts[1].take(1)).uppercase(java.util.Locale.ENGLISH)
            }
            val colorKey = model.authorId.ifBlank { cleanName.ifBlank { model.id } }
            val bgColor = AVATAR_BG_PALETTE[kotlin.math.abs(colorKey.hashCode()) % AVATAR_BG_PALETTE.size]
            tvWaSenderInitial.text = initials
            tvWaSenderInitial.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(bgColor)
            }
        }
    }

    fun applyExpand(isExpanded: Boolean) {
        val model = currentModel
        if (model != null) {
            val bodyText = if (model.isTranslated) model.translationText?.toString().orEmpty() else model.cleanBody.toString()
            bindBodyText(model, bodyText, isExpanded)
        } else {
            if (isExpanded) {
                tvPreview.maxLines = Int.MAX_VALUE
                tvPreview.ellipsize = null
            } else {
                tvPreview.maxLines = 7
                tvPreview.ellipsize = TextUtils.TruncateAt.END
            }
        }
    }

    fun applyTranslation(
        isTranslating: Boolean,
        isTranslated: Boolean,
        translatedTitle: String?,
        translatedBody: CharSequence?
    ) {
        val model = currentModel
        if (isTranslating) {
            btnTranslate.text = "Translating…"
            btnTranslate.isEnabled = false
            btnTranslate.alpha = 0.6f
        } else if (isTranslated) {
            btnTranslate.text = "Original"
            btnTranslate.isEnabled = true
            btnTranslate.alpha = 1.0f
            if (!translatedTitle.isNullOrBlank()) {
                tvTitle.text = if (model?.isPoll == true || model?.poll != null) {
                    NoticePollFormatter.resolveQuestion(model)
                } else {
                    translatedTitle
                }
            }
            if (translatedBody != null) {
                if (model != null) {
                    bindBodyText(model, translatedBody, model.isExpanded)
                } else {
                    tvPreview.text = translatedBody
                }
            }
        } else {
            btnTranslate.text = "Translate"
            btnTranslate.isEnabled = true
            btnTranslate.alpha = 1.0f
            if (!translatedTitle.isNullOrBlank()) {
                tvTitle.text = if (model?.isPoll == true || model?.poll != null) {
                    NoticePollFormatter.resolveQuestion(model)
                } else {
                    translatedTitle
                }
            }
            if (translatedBody != null) {
                if (model != null) {
                    bindBodyText(model, translatedBody, model.isExpanded)
                } else {
                    tvPreview.text = translatedBody
                }
            }
        }
    }

    fun applyPoll(poll: PollPresentationModel) {
        val context = itemView.context
        val density = itemView.resources.displayMetrics.density
        val dp = { n: Float -> (n * density).toInt() }
        val isDark = com.shuaib.classmate.utils.ThemeColors.isDark(context)
        val themeStyle = NoticeThemeSelectionPalette.resolve(
            com.shuaib.classmate.ui.design.ClassMateColorThemeManager.currentTheme,
            isDark
        )
        // High-contrast accent on BOTH incoming slate/white and outgoing green bubbles
        val pollAccent = if (isDark && currentIsOutgoing) {
            0xFF5EEAD4.toInt() // Luminous aqua-mint for crisp readability on dark green #005C4B
        } else {
            themeStyle.pollAccent
        }

        val cardWidth = currentRichCardWidth.takeIf { it > 0 }
            ?: NoticePollFormatter.computeRichCardWidthPx((260 * density).toInt(), density)
        pollContainer.visibility = View.VISIBLE
        pollContainer.layoutParams = pollContainer.layoutParams.apply {
            width = cardWidth
        }

        // Ensure poll question header is always visible & synchronized
        if (poll.question.isNotBlank()) {
            titleContainer.visibility = View.VISIBLE
            tvTitle.visibility = View.VISIBLE
            tvTitle.text = poll.question.trim()
            tvTitle.maxWidth = cardWidth
            tvTitle.minWidth = cardWidth
        }

        tvPollChip.text = when {
            poll.isClosed -> "CLOSED"
            poll.isAnonymous -> "ANONYMOUS"
            else -> "POLL"
        }
        tvPollChip.setTextColor(pollAccent)
        tvPollChip.background = GradientDrawable().apply {
            cornerRadius = dp(6f).toFloat()
            setColor(((0x24) shl 24) or (pollAccent and 0x00FFFFFF))
            setStroke(dp(0.8f).coerceAtLeast(1), ((0x44) shl 24) or (pollAccent and 0x00FFFFFF))
        }

        tvPollSubtext.text = when {
            poll.isClosed -> "Final results"
            poll.isMultiple -> "Select one or more"
            else -> "Select one"
        }
        tvPollTotalVotes.text = "${poll.totalVoters} ${if (poll.totalVoters == 1) "student" else "students"} voted · ${poll.totalVotes} ${if (poll.totalVotes == 1) "vote" else "votes"}"

        if (poll.canViewVotes && !poll.isAnonymous) {
            tvPollViewVotes.visibility = View.VISIBLE
            tvPollViewVotes.text = "View votes ›"
            tvPollViewVotes.setTextColor(pollAccent)
            tvPollViewVotes.setOnClickListener {
                callbacks.onPollViewVotesClick(poll.noticeId, poll.id)
            }
        } else {
            tvPollViewVotes.visibility = View.GONE
        }

        val inflater = LayoutInflater.from(context)
        val targetCount = poll.options.size

        while (pollOptionsList.childCount > targetCount) {
            pollOptionsList.removeViewAt(pollOptionsList.childCount - 1)
        }
        while (pollOptionsList.childCount < targetCount) {
            val optView = inflater.inflate(R.layout.item_poll_option_m3, pollOptionsList, false)
            pollOptionsList.addView(optView)
        }

        val unselectedCardBg = when {
            isDark && currentIsOutgoing -> Color.argb(46, 0, 0, 0)
            isDark -> Color.argb(28, 255, 255, 255)
            currentIsOutgoing -> Color.argb(195, 255, 255, 255)
            else -> Color.parseColor("#F1F5F9")
        }
        val selectedCardBg = when {
            isDark && currentIsOutgoing -> Color.argb(64, 0, 0, 0)
            isDark -> ((0x26) shl 24) or (pollAccent and 0x00FFFFFF)
            currentIsOutgoing -> Color.argb(235, 255, 255, 255)
            else -> ((0x16) shl 24) or (pollAccent and 0x00FFFFFF)
        }
        val unselectedStroke = if (isDark) Color.argb(52, 255, 255, 255) else Color.argb(34, 15, 23, 42)
        val trackBgColor = if (isDark) Color.argb(46, 255, 255, 255) else Color.argb(28, 15, 23, 42)
        val unselectedBarFill = if (isDark) Color.argb(145, 203, 213, 225) else Color.argb(140, 100, 116, 139)
        val primaryTextColor = ContextCompat.getColor(context, R.color.cm_text_primary)
        val mutedTextColor = ContextCompat.getColor(context, R.color.cm_text_muted)

        // Exact synchronous track width: cardWidth - card horizontal padding (22dp) - start offset (28dp) - stroke (2dp)
        val barFullWidth = (cardWidth - dp(52f)).coerceAtLeast(dp(110f))
        val barCorner = dp(4f).toFloat()

        poll.options.forEachIndexed { idx, opt ->
            val optView = pollOptionsList.getChildAt(idx)
            val cardOption = optView.findViewById<MaterialCardView>(R.id.cardPollOption)
            val trackContainer = optView.findViewById<View>(R.id.pollBarTrackContainer)
            val barFill = optView.findViewById<View>(R.id.viewProgressTrack)
            val indicator = optView.findViewById<ImageView>(R.id.ivPollIndicator)
            val tvOptText = optView.findViewById<TextView>(R.id.tvOptionText)
            val tvPct = optView.findViewById<TextView>(R.id.tvOptionPercentage)
            val tvVotes = optView.findViewById<TextView>(R.id.tvOptionVotes)

            tvOptText.text = opt.text
            tvPct.text = opt.percentageFormatted
            tvVotes.visibility = View.GONE

            if (poll.isMultiple) {
                indicator.setImageResource(
                    if (opt.isMyVote) R.drawable.ic_poll_square_selected else R.drawable.ic_poll_square_unselected
                )
            } else {
                indicator.setImageResource(
                    if (opt.isMyVote) R.drawable.ic_poll_circle_selected else R.drawable.ic_poll_circle_unselected
                )
            }
            indicator.imageTintList = ColorStateList.valueOf(
                if (opt.isMyVote) pollAccent else mutedTextColor
            )

            trackContainer?.background = GradientDrawable().apply {
                cornerRadius = barCorner
                setColor(trackBgColor)
            }

            if (opt.isMyVote) {
                cardOption.setCardBackgroundColor(selectedCardBg)
                cardOption.strokeColor = pollAccent
                cardOption.strokeWidth = dp(1.5f).coerceAtLeast(2)
                tvOptText.setTextColor(primaryTextColor)
                tvPct.setTextColor(pollAccent)
                barFill.background = GradientDrawable().apply {
                    cornerRadius = barCorner
                    setColor(pollAccent)
                }
            } else {
                cardOption.setCardBackgroundColor(unselectedCardBg)
                cardOption.strokeColor = unselectedStroke
                cardOption.strokeWidth = dp(1f).coerceAtLeast(1)
                tvOptText.setTextColor(primaryTextColor)
                tvPct.setTextColor(primaryTextColor)
                barFill.background = GradientDrawable().apply {
                    cornerRadius = barCorner
                    setColor(unselectedBarFill)
                }
            }

            val pct = opt.percentage.coerceIn(0f, 100f)
            val targetFillWidth = if (pct <= 0f) 0 else ((barFullWidth * (pct / 100f)).toInt()).coerceAtLeast(dp(6f))
            val fillLp = barFill.layoutParams
            if (fillLp.width != targetFillWidth) {
                fillLp.width = targetFillWidth
                barFill.layoutParams = fillLp
            }

            cardOption.alpha = if (poll.isClosed) 0.82f else 1.0f
            cardOption.setOnClickListener {
                callbacks.onPollVoteClick(poll.noticeId, poll.id, opt.id)
            }
            cardOption.setOnLongClickListener {
                activateBubbleSelection(isLongPress = true)
                true
            }
        }
    }

    private fun formatWhatsAppTime(rawIso: String, fallback: String): String {
        if (rawIso.isBlank()) return fallback
        return try {
            val instant = java.time.OffsetDateTime.parse(rawIso).toInstant()
            val zone = java.time.ZoneId.of("Asia/Dhaka")
            val fmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
            instant.atZone(zone).format(fmt).lowercase(java.util.Locale.ENGLISH)
        } catch (_: Exception) {
            fallback.substringAfter(", ", fallback).lowercase(java.util.Locale.ENGLISH)
        }
    }

    private fun showWhatsAppFloatingPopup(
        model: NoticePresentationModel,
        isOutgoing: Boolean,
        currentUserId: String,
        tapRawX: Float = lastTapRawX,
        tapRawY: Float = lastTapRawY
    ) {
        val context = itemView.context
        keepSelectionAfterDismiss = false
        activeOverlayHandle?.dismiss(keepSelectionBriefly = false)
        activeOverlayHandle = null

        noticeCardSurface.animate().cancel()
        noticeCardSurface.scaleX = 0.985f
        noticeCardSurface.scaleY = 0.985f
        noticeCardSurface.animate().scaleX(1f).scaleY(1f).setDuration(180L)
            .setInterpolator(com.shuaib.classmate.ui.design.TelegramMotionTokens.viewEaseOutQuint).start()

        activeOverlayHandle = NoticeReactionActionOverlay.show(
            context = context,
            model = model,
            isOutgoing = isOutgoing,
            isAdmin = isAdminUserFlag,
            tapRawX = tapRawX,
            tapRawY = tapRawY,
            anchorView = itemView,
            callbacks = callbacks,
            onSelectionChanged = { selected, style ->
                setRowSelected(selected, style)
            },
            onDismissed = { keepSelectionBriefly ->
                activeOverlayHandle = null
                if (keepSelectionBriefly) {
                    keepSelectionAfterDismiss = true
                    itemView.postDelayed(clearShareSelectionRunnable, 650L)
                } else {
                    keepSelectionAfterDismiss = false
                    setRowSelected(false)
                }
            }
        )
    }

    private fun sanitizeAttachmentTitle(raw: String, fallback: String): String {
        val cleaned = raw.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBefore('?')
            .trim()
        return if (cleaned.isBlank() || cleaned.startsWith("http", ignoreCase = true)) fallback else cleaned
    }

    private fun bindPhotoAlbumMosaic(
        gridRoot: LinearLayout,
        imageUrls: List<String>,
        totalW: Int,
        totalH: Int
    ) {
        val fingerprint = "${totalW}x${totalH}:${imageUrls.joinToString("|")}"
        if (gridRoot.tag == fingerprint && gridRoot.childCount > 0) return
        gridRoot.tag = fingerprint
        gridRoot.removeAllViews()

        val ctx = itemView.context
        val density = ctx.resources.displayMetrics.density
        val gap = (2.5f * density).toInt().coerceAtLeast(2)

        fun buildTile(index: Int, overlayMoreCount: Int = 0): FrameLayout {
            val frame = FrameLayout(ctx)
            val iv = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            Glide.with(itemView)
                .load(imageUrls[index])
                .placeholder(R.drawable.bg_notice_modern_card)
                .error(R.drawable.bg_notice_modern_card)
                .centerCrop()
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .into(iv)
            frame.addView(iv)

            if (overlayMoreCount > 0) {
                val scrim = TextView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(Color.argb(138, 15, 23, 42))
                    gravity = android.view.Gravity.CENTER
                    text = "+$overlayMoreCount"
                    textSize = 20f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                }
                frame.addView(scrim)
            }
            frame.isClickable = true
            frame.isFocusable = true
            frame.setOnClickListener {
                callbacks.onOpenImages(imageUrls, index)
            }
            frame.setOnLongClickListener {
                activateBubbleSelection(isLongPress = true)
                true
            }
            return frame
        }

        when (imageUrls.size) {
            2 -> {
                gridRoot.orientation = LinearLayout.HORIZONTAL
                gridRoot.addView(
                    buildTile(0),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginEnd = gap
                    }
                )
                gridRoot.addView(
                    buildTile(1),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                )
            }
            3 -> {
                gridRoot.orientation = LinearLayout.HORIZONTAL
                gridRoot.addView(
                    buildTile(0),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply {
                        marginEnd = gap
                    }
                )
                val rightCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                }
                rightCol.addView(
                    buildTile(1),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                        bottomMargin = gap
                    }
                )
                rightCol.addView(
                    buildTile(2),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                )
                gridRoot.addView(
                    rightCol,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                )
            }
            else -> {
                gridRoot.orientation = LinearLayout.VERTICAL
                val topRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                topRow.addView(
                    buildTile(0),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginEnd = gap
                    }
                )
                topRow.addView(
                    buildTile(1),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                )
                val bottomRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                bottomRow.addView(
                    buildTile(2),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginEnd = gap
                    }
                )
                val remaining = (imageUrls.size - 4).coerceAtLeast(0)
                bottomRow.addView(
                    buildTile(3, overlayMoreCount = remaining),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                )
                gridRoot.addView(
                    topRow,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                        bottomMargin = gap
                    }
                )
                gridRoot.addView(
                    bottomRow,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                )
            }
        }
    }

    private fun applyFileBadgeStyle(ext: String) {
        styleFileBadgeViews(tvFileExtension, btnOpenFile, pbFileDownload, ext)
    }

    private fun styleFileBadgeViews(
        badgeView: TextView,
        iconView: ImageView,
        progressView: android.widget.ProgressBar,
        ext: String
    ) {
        val upper = ext.uppercase(java.util.Locale.ENGLISH)
        val badgeColor = when (upper) {
            "PDF" -> Color.parseColor("#DC2626")
            "ZIP", "RAR", "7Z", "TAR" -> Color.parseColor("#D97706")
            "PPT", "PPTX", "ODP" -> Color.parseColor("#EA580C")
            "DOC", "DOCX", "ODT", "RTF", "TXT" -> Color.parseColor("#2563EB")
            "XLS", "XLSX", "ODS", "CSV" -> Color.parseColor("#059669")
            "DRIVE", "LINK" -> Color.parseColor("#00A884")
            else -> Color.parseColor("#7C3AED")
        }
        val bgColor = Color.argb(36, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor))
        val density = itemView.resources.displayMetrics.density
        badgeView.text = upper.take(5)
        badgeView.setTextColor(badgeColor)
        badgeView.background = GradientDrawable().apply {
            cornerRadius = 8f * density
            setColor(bgColor)
            setStroke((0.8f * density).toInt().coerceAtLeast(1), Color.argb(72, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)))
        }
        iconView.setColorFilter(badgeColor, PorterDuff.Mode.SRC_IN)
        progressView.indeterminateTintList = ColorStateList.valueOf(badgeColor)
    }

    private fun showPdfPreviewThumb(preview: PdfPreviewInfo) {
        val iv = ivPdfPreviewThumb ?: return
        val divider = pdfPreviewDivider
        iv.visibility = View.VISIBLE
        divider?.visibility = View.VISIBLE
        iv.scaleType = ImageView.ScaleType.MATRIX
        iv.setImageBitmap(preview.thumbnail)
        val applyMatrix = {
            val viewW = iv.width.takeIf { it > 0 } ?: currentRichCardWidth
            val bmpW = preview.thumbnail.width.coerceAtLeast(1)
            val scale = viewW.toFloat() / bmpW.toFloat()
            val matrix = android.graphics.Matrix().apply {
                setScale(scale, scale)
            }
            iv.imageMatrix = matrix
            iv.invalidate()
        }
        if (iv.width > 0) {
            applyMatrix()
        } else {
            iv.post { if (iv.visibility == View.VISIBLE) applyMatrix() }
        }
    }

    private fun hidePdfPreviewThumb() {
        ivPdfPreviewThumb?.setImageDrawable(null)
        ivPdfPreviewThumb?.visibility = View.GONE
        pdfPreviewDivider?.visibility = View.GONE
    }

    private fun renderPdfPreviewAsync(
        appContext: android.content.Context,
        expectedTag: String,
        logicalKey: String,
        suggestedFileName: String,
        declaredMime: String?,
        onReady: (PdfPreviewInfo) -> Unit
    ) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            val info = PdfPreviewRenderer.loadOrRender(
                context = appContext,
                logicalKey = logicalKey,
                suggestedFileName = suggestedFileName,
                declaredMime = declaredMime
            ) ?: return@launch
            itemView.post {
                if (fileAttachmentContainer.tag == expectedTag) {
                    onReady(info)
                }
            }
        }
    }

    private fun formatFileSize(sizeBytes: Long): String {
        return if (sizeBytes > 0) {
            if (sizeBytes >= 1024 * 1024) {
                String.format(java.util.Locale.ENGLISH, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
            } else {
                "${sizeBytes / 1024} KB"
            }
        } else {
            "Tap to open file"
        }
    }
}
