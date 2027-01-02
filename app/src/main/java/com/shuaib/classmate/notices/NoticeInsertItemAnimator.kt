package com.shuaib.classmate.notices

import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.RecyclerView

/**
 * Silky-smooth Telegram-style item animator for the Notices feed.
 *
 * - Newly inserted notices slide gently upward and fade in (`220ms`, `DecelerateInterpolator`).
 * - Change animations are disabled (`supportsChangeAnimations = false`) so existing bubbles,
 *   reactions, seen counters, and read ticks update with ZERO flicker or double-draw.
 */
class NoticeInsertItemAnimator : DefaultItemAnimator() {

    private val easeOut = DecelerateInterpolator(1.6f)

    init {
        supportsChangeAnimations = false
        addDuration = 220L
        removeDuration = 160L
        moveDuration = 200L
    }

    override fun animateAdd(holder: RecyclerView.ViewHolder): Boolean {
        val v = holder.itemView
        val shiftPx = 26f * v.resources.displayMetrics.density
        v.animate().cancel()
        v.alpha = 0f
        v.translationY = shiftPx
        v.scaleX = 0.985f
        v.scaleY = 0.985f
        v.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(addDuration)
            .setInterpolator(easeOut)
            .withEndAction {
                dispatchAddFinished(holder)
            }
            .start()
        return false
    }

    override fun endAnimation(item: RecyclerView.ViewHolder) {
        val v = item.itemView
        v.animate().cancel()
        v.alpha = 1f
        v.translationY = 0f
        v.scaleX = 1f
        v.scaleY = 1f
        super.endAnimation(item)
    }
}
