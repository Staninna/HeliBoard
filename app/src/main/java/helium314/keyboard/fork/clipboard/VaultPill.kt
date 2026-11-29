// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.fork.ForkColors
import helium314.keyboard.fork.PanelKit
import helium314.keyboard.fork.PanelKit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * Fork: the button that floats at the bottom of the clipboard panel while older clips are locked,
 * "Unlock 12 older clips". Once they are shown it turns into a quieter "Lock older clips". The list
 * scrolls under it with room to spare, so the last clip never hides behind it.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class VaultPill private constructor(context: Context, private val list: RecyclerView) : TextView(context) {
    private var shown: ClipVault.PillState? = null
    private var hiding = false

    init {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(16.dp(context), 0, 20.dp(context), 0)
        elevation = 3f.dp
        isVisible = false
        // the count changes while it is visible (a clip swiped away, an unlock): read it out
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setOnClickListener { onTap() }
        setOnTouchListener(::pressFeedback)
    }

    fun update(revealed: Boolean = false) {
        val info = ClipVault.pillInfo(context)
        updatePlaceholder(info)
        if (revealed) list.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (info.state == ClipVault.PillState.HIDDEN) {
            hide()
            return
        }
        style(info.state)
        text = when (info.state) {
            ClipVault.PillState.LOCKED -> resources.getQuantityString(R.plurals.fork_clip_vault_unlock, info.count, info.count)
            ClipVault.PillState.NEEDS_SCREEN_LOCK -> resources.getQuantityString(R.plurals.fork_clip_vault_needs_lock, info.count, info.count)
            else -> context.getString(R.string.fork_clip_vault_lock)
        }
        contentDescription = text
        show()
    }

    private fun onTap() {
        when (shown) {
            ClipVault.PillState.LOCKED, ClipVault.PillState.NEEDS_SCREEN_LOCK -> ClipVault.requestUnlock(context)
            ClipVault.PillState.UNLOCKED -> ClipVault.lock()
            else -> {}
        }
    }

    /** Filled in the accent color to unlock, tonal once unlocked or when the unlock needs setting up first. */
    private fun style(state: ClipVault.PillState) {
        if (state == shown) return
        val colors = Settings.getValues().mColors
        val filled = state == ClipVault.PillState.LOCKED
        val background = colors.get(if (filled) ColorType.ACTION_KEY_BACKGROUND else ColorType.FUNCTIONAL_KEY_BACKGROUND)
        val foreground = ForkColors.readableOn(background, colors.get(ColorType.KEY_TEXT), colors.get(ColorType.MAIN_BACKGROUND))
        setTextColor(foreground)
        val shape = GradientDrawable().apply { cornerRadius = 999f; setColor(background) }
        this.background = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(foreground, 0x30)), shape, null)
        PanelKit.setIcon(this, if (filled) R.drawable.ic_fork_fingerprint else R.drawable.ic_fork_lock, foreground, 18)
        if (shown != null && isVisible && !hiding) { // a new state on screen: a short cross-fade instead of a jump
            alpha = 0.4f
            animate().alpha(1f).setDuration(150).start()
        }
        shown = state
    }

    private fun show() {
        list.clipToPadding = false
        list.updatePadding(bottom = (PILL_DP + 2 * MARGIN_DP).dp(context))
        if (isVisible && !hiding) return
        animate().cancel() // a hide still running would make it gone at its end
        hiding = false
        isVisible = true
        alpha = 0f
        translationY = 16f.dp
        animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(EMPHASIZED_DECELERATE).start()
    }

    private fun hide() {
        list.updatePadding(bottom = 0)
        if (!isVisible || hiding) return
        hiding = true
        animate().alpha(0f).translationY(16f.dp).setDuration(160).setInterpolator(EMPHASIZED_ACCELERATE)
            .withEndAction { isVisible = false; hiding = false; shown = null }.start()
    }

    private fun updatePlaceholder(info: ClipVault.PillInfo) {
        val placeholder = (list.parent as? ViewGroup)?.findViewById<TextView>(R.id.clipboard_empty_view) ?: return
        placeholder.setText(if (info.nothingRecent) R.string.fork_clipboard_nothing_recent else R.string.fork_clipboard_empty)
    }

    /** Sinks a little under the finger, like the M3 buttons in the system. */
    private fun pressFeedback(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        }
        return false
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }

    private val Float.dp get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this, resources.displayMetrics)

    companion object {
        private const val PILL_DP = 44
        private const val MARGIN_DP = 12
        private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
        private val EMPHASIZED_ACCELERATE = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)

        /** The pill over [list], made the first time the panel opens and kept with the panel after that. */
        fun on(list: RecyclerView): VaultPill? {
            val frame = list.parent as? FrameLayout ?: return null
            (0 until frame.childCount).map(frame::getChildAt).filterIsInstance<VaultPill>().firstOrNull()?.let { return it }
            val pill = VaultPill(list.context, list)
            frame.addView(pill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, PILL_DP.dp(list.context),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = MARGIN_DP.dp(list.context)
                marginStart = 16.dp(list.context)
                marginEnd = 16.dp(list.context)
            })
            return pill
        }
    }
}
