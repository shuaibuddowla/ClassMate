package com.shuaib.classmate.ui.search

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.shuaib.classmate.R
import com.shuaib.classmate.ui.ClassMateHaptics

/**
 * Shared behavioral polish for every XML / View-based search bar across ClassMate.
 *
 * Provides:
 * - Animated focus ring (`isActivated` synced with EditText focus) and subtle elevation lift
 * - Smooth leading icon tint & spring scale on focus
 * - Pop-in / pop-out animated clear chip
 * - Tactile haptics on clear & search submit
 * - Smooth expand / collapse animations for header search overlays
 * - Optional inline result count badge
 */
object ClassMateSearchUi {

    fun attach(
        container: View,
        input: EditText,
        icon: ImageView? = null,
        clearButton: View? = null,
        onQueryChanged: ((String) -> Unit)? = null,
        onSearchSubmit: ((String) -> Unit)? = null,
        onClearClicked: (() -> Unit)? = null
    ) {
        val context = container.context
        val idleIconColor = ContextCompat.getColor(context, R.color.cm_search_icon_idle)
        val activeIconColor = ContextCompat.getColor(context, R.color.cm_search_icon_active)
        val focusElevation = 4f * context.resources.displayMetrics.density

        // Configure pill background if not already using a stateful selector
        if (container.background == null) {
            container.setBackgroundResource(R.drawable.bg_cm_search_pill)
        }

        // Modern keyboard action
        input.imeOptions = (input.imeOptions and EditorInfo.IME_MASK_ACTION.inv()) or EditorInfo.IME_ACTION_SEARCH
        input.maxLines = 1
        input.isSingleLine = true

        // Apply initial state
        val initialHasFocus = input.hasFocus()
        container.isActivated = initialHasFocus
        icon?.imageTintList = ColorStateList.valueOf(if (initialHasFocus) activeIconColor else idleIconColor)
        updateClearVisibility(clearButton, !input.text.isNullOrEmpty(), animate = false)

        // Tap anywhere on the pill focuses the input
        container.setOnClickListener {
            input.requestFocus()
            showKeyboard(input)
        }

        // Focus ring, elevation lift & icon transition
        val existingFocus = input.onFocusChangeListener
        input.setOnFocusChangeListener { v, hasFocus ->
            existingFocus?.onFocusChange(v, hasFocus)
            container.isActivated = hasFocus

            container.animate()
                .translationZ(if (hasFocus) focusElevation else 0f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator())
                .start()

            if (icon != null) {
                animateIconTint(
                    icon = icon,
                    from = if (hasFocus) idleIconColor else activeIconColor,
                    to = if (hasFocus) activeIconColor else idleIconColor
                )
                icon.animate()
                    .scaleX(if (hasFocus) 1.08f else 1f)
                    .scaleY(if (hasFocus) 1.08f else 1f)
                    .setDuration(180L)
                    .setInterpolator(if (hasFocus) OvershootInterpolator(1.6f) else DecelerateInterpolator())
                    .start()
            }
        }

        // Clear chip behavior
        if (clearButton != null) {
            if (clearButton.background == null) {
                clearButton.setBackgroundResource(R.drawable.bg_cm_search_chip)
            }
            clearButton.setOnClickListener {
                ClassMateHaptics.selection(clearButton)
                input.setText("")
                input.requestFocus()
                showKeyboard(input)
                onClearClicked?.invoke()
            }
        }

        // Text watcher for smooth clear chip toggle + query callback
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString().orEmpty()
                updateClearVisibility(clearButton, query.isNotEmpty(), animate = true)
                onQueryChanged?.invoke(query)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        // Keyboard Search action
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                ClassMateHaptics.selection(input)
                hideKeyboard(input)
                onSearchSubmit?.invoke(input.text?.toString().orEmpty().trim())
                true
            } else {
                false
            }
        }
    }

    fun updateClearVisibility(clearButton: View?, visible: Boolean, animate: Boolean = true) {
        clearButton ?: return
        if (!animate) {
            clearButton.animate().cancel()
            clearButton.visibility = if (visible) View.VISIBLE else View.GONE
            clearButton.alpha = if (visible) 1f else 0f
            clearButton.scaleX = if (visible) 1f else 0.6f
            clearButton.scaleY = if (visible) 1f else 0.6f
            return
        }

        if (visible && clearButton.visibility != View.VISIBLE) {
            clearButton.animate().cancel()
            clearButton.visibility = View.VISIBLE
            clearButton.alpha = 0f
            clearButton.scaleX = 0.6f
            clearButton.scaleY = 0.6f
            clearButton.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(OvershootInterpolator(1.8f))
                .start()
        } else if (!visible && clearButton.visibility == View.VISIBLE) {
            clearButton.animate().cancel()
            clearButton.animate()
                .alpha(0f)
                .scaleX(0.6f)
                .scaleY(0.6f)
                .setDuration(130L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    clearButton.visibility = View.GONE
                }
                .start()
        }
    }

    fun updateResultCount(countView: TextView?, count: Int, query: String) {
        countView ?: return
        val shouldShow = query.isNotBlank()
        if (!shouldShow) {
            if (countView.visibility == View.VISIBLE) {
                countView.animate()
                    .alpha(0f)
                    .scaleX(0.8f)
                    .scaleY(0.8f)
                    .setDuration(120L)
                    .withEndAction { countView.visibility = View.GONE }
                    .start()
            }
            return
        }

        countView.text = if (count > 99) "99+" else count.toString()
        if (countView.visibility != View.VISIBLE) {
            countView.visibility = View.VISIBLE
            countView.alpha = 0f
            countView.scaleX = 0.8f
            countView.scaleY = 0.8f
            countView.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(160L)
                .setInterpolator(OvershootInterpolator(1.4f))
                .start()
        }
    }

    /**
     * Smoothly expands an overlay search header with fade + subtle scale/translation.
     */
    fun expandHeader(
        searchHeader: View,
        input: EditText? = null,
        hideView: View? = null,
        onShown: (() -> Unit)? = null
    ) {
        val density = searchHeader.resources.displayMetrics.density
        hideView?.animate()?.cancel()
        if (hideView != null && hideView.visibility == View.VISIBLE) {
            hideView.animate()
                .alpha(0f)
                .translationY(-6f * density)
                .setDuration(140L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    hideView.visibility = View.GONE
                    hideView.alpha = 1f
                    hideView.translationY = 0f
                }
                .start()
        }

        searchHeader.animate().cancel()
        searchHeader.visibility = View.VISIBLE
        searchHeader.alpha = 0f
        searchHeader.translationY = -8f * density
        searchHeader.scaleX = 0.96f
        searchHeader.scaleY = 0.96f
        searchHeader.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .withEndAction {
                if (input != null) {
                    input.requestFocus()
                    showKeyboard(input)
                }
                onShown?.invoke()
            }
            .start()
    }

    /**
     * Smoothly collapses an overlay search header and restores the normal header view.
     */
    fun collapseHeader(
        searchHeader: View,
        input: EditText? = null,
        showView: View? = null,
        onHidden: (() -> Unit)? = null
    ) {
        val density = searchHeader.resources.displayMetrics.density
        if (input != null) {
            hideKeyboard(input)
            input.clearFocus()
        }

        searchHeader.animate().cancel()
        searchHeader.animate()
            .alpha(0f)
            .translationY(-8f * density)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(160L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                searchHeader.visibility = View.GONE
                searchHeader.alpha = 1f
                searchHeader.translationY = 0f
                searchHeader.scaleX = 1f
                searchHeader.scaleY = 1f
                if (showView != null) {
                    showView.animate().cancel()
                    showView.visibility = View.VISIBLE
                    showView.alpha = 0f
                    showView.translationY = 4f * density
                    showView.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                onHidden?.invoke()
            }
            .start()
    }

    fun showKeyboard(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        view.postDelayed({
            if (view.isAttachedToWindow) {
                imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 40L)
    }

    fun hideKeyboard(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun animateIconTint(icon: ImageView, from: Int, to: Int) {
        val existing = icon.getTag(R.id.cm_search_tint_animator) as? ValueAnimator
        existing?.cancel()
        val animator = ValueAnimator.ofObject(ArgbEvaluator(), from, to).apply {
            duration = 180L
            addUpdateListener { anim ->
                val color = anim.animatedValue as Int
                icon.imageTintList = ColorStateList.valueOf(color)
            }
        }
        icon.setTag(R.id.cm_search_tint_animator, animator)
        animator.start()
    }
}
