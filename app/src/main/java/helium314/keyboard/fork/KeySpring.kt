// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.Interpolator
import helium314.keyboard.fork.PanelKit.dp
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.internal.KeyPreviewView
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import java.util.Queue
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Fork: the letter above a key pops up with a small bounce and shrinks back into its key.
 *
 * It only changes the scale and alpha of views that are already on screen, so typing never waits for it: the letter
 * is readable in its first frame, and the next key press ends whatever still moves.
 */
class KeySpring(private val freeViews: Queue<KeyPreviewView>) {
    private val shrinking = ArrayList<KeyPreviewView>()

    /** The letter is on screen from here on, at almost its full size. */
    fun pop(view: KeyPreviewView) {
        finishShrinking()
        if (!isOn(view.context)) return
        view.scaleX = POP_FROM
        view.scaleY = POP_FROM
        view.animate().scaleX(1f).scaleY(1f).setInterpolator(BOUNCY).setDuration(BOUNCY.duration).setListener(null)
    }

    /** Takes over a preview that is no longer needed. Returns false when it has to disappear at once, as without this class. */
    fun shrink(view: KeyPreviewView): Boolean {
        if (!isOn(view.context)) {
            reset(view)
            return false
        }
        shrinking.add(view)
        view.animate().scaleX(SHRINK_TO).scaleY(SHRINK_TO).alpha(0f).setInterpolator(CALM).setDuration(CALM.duration)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = free(view)
            })
        return true
    }

    /** A popup or a cancelled touch takes the place of the letter, so it goes without a movement. */
    fun reset(view: KeyPreviewView) {
        view.animate().setListener(null).cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    private fun finishShrinking() {
        while (shrinking.isNotEmpty()) free(shrinking.last())
    }

    private fun free(view: KeyPreviewView) {
        if (!shrinking.remove(view)) return
        reset(view)
        view.visibility = View.INVISIBLE
        freeViews.add(view)
    }

    companion object {
        private const val POP_FROM = 0.82f
        private const val SHRINK_TO = 0.5f
        /** Material 3 Expressive's fast springs, for movement and for alpha */
        private val BOUNCY = Spring(damping = 0.6, stiffness = 800.0)
        private val CALM = Spring(damping = 1.0, stiffness = 3800.0)
        internal val SLOW_FADE = Spring(damping = 1.0, stiffness = 300.0)
        internal val SLOW_BOUNCY = Spring(damping = 0.6, stiffness = 380.0)

        /** The switch in the preferences, and Android's own switch for animations. */
        @JvmStatic
        fun isOn(context: Context) = ValueAnimator.areAnimatorsEnabled()
            && context.prefs().getBoolean(ForkSettings.PREF_KEY_SPRING, ForkSettings.DEFAULT_KEY_SPRING)
    }
}

/** A damped spring from 0 to 1 as an interpolator, it lasts until it is within one percent of its end. */
class Spring(private val damping: Double, stiffness: Double) : Interpolator {
    private val frequency = sqrt(stiffness)
    private val seconds = if (damping < 1) ln(100.0) / (damping * frequency) else 6.64 / frequency
    val duration get() = (seconds * 1000).toLong()

    override fun getInterpolation(fraction: Float): Float {
        if (fraction >= 1f) return 1f
        val t = fraction * seconds
        if (damping >= 1) return (1 - exp(-frequency * t) * (1 + frequency * t)).toFloat()
        val damped = frequency * sqrt(1 - damping * damping)
        return (1 - exp(-damping * frequency * t) * (cos(damped * t) + damping * frequency / damped * sin(damped * t))).toFloat()
    }
}

/**
 * Fork: space, enter and shift have no letter to show. They get a soft glow in the wallpaper color that springs away
 * when you let go. It is one small view above the keyboard, so the keyboard itself is not drawn again for it.
 */
class KeyGlow(private val layer: ViewGroup) {
    private val view by lazy { GlowView(layer.context).also { layer.addView(it, 0, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }
    private var fade: Animator? = null
    private var pending: Runnable? = null

    /** a new key press ends the glow of the last one */
    fun cancel() {
        pending?.let { layer.removeCallbacks(it) }
        pending = null
        fade?.cancel()
    }

    /** Runs before the key does its work, so the glow starts in the next frame. [origin] is where the keyboard is in the window. */
    fun onReleased(key: Key, origin: IntArray) {
        if (!glows(key) || !KeySpring.isOn(layer.context)) return
        cancel()
        val left = (key.drawX + origin[0]).toFloat()
        val top = (key.y + origin[1]).toFloat()
        val bounds = RectF(left, top, left + key.drawWidth, top + key.height)
        pending = Runnable { start(bounds) }.also { layer.postOnAnimation(it) }
    }

    private fun start(key: RectF) {
        pending = null
        val glow = view
        glow.show(key, Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND))
        val growth = GROWTH_DP.dp(layer.context)
        glow.animate().setInterpolator(KeySpring.SLOW_BOUNCY).setDuration(KeySpring.SLOW_BOUNCY.duration)
            .scaleX(1 + growth / key.width()).scaleY(1 + growth / key.height())
        fade = ObjectAnimator.ofFloat(glow, View.ALPHA, START_ALPHA, 0f).apply {
            interpolator = KeySpring.SLOW_FADE
            duration = KeySpring.SLOW_FADE.duration
            addListener(object : AnimatorListenerAdapter() { // also called when it is cancelled
                override fun onAnimationEnd(animation: Animator) {
                    glow.animate().cancel()
                    glow.visibility = View.INVISIBLE
                    fade = null
                }
            })
            start()
        }
    }

    private fun glows(key: Key) = key.isShift || key.code == Constants.CODE_SPACE || key.code == Constants.CODE_ENTER || key.code == KeyCode.SHIFT_ENTER

    /** As large as the window, so moving from key to key needs no layout. It draws one shape. */
    private class GlowView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            maskFilter = BlurMaskFilter(BLUR_DP.dp(context).toFloat(), BlurMaskFilter.Blur.NORMAL)
        }
        private val shape = RectF()

        fun show(key: RectF, color: Int) {
            shape.set(key)
            paint.color = color
            pivotX = key.centerX()
            pivotY = key.centerY()
            scaleX = 1f
            scaleY = 1f
            alpha = START_ALPHA
            visibility = VISIBLE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) = canvas.drawRoundRect(shape, shape.height() / 2, shape.height() / 2, paint)

        override fun hasOverlappingRendering() = false
    }

    private companion object {
        const val BLUR_DP = 7
        const val GROWTH_DP = 14
        const val START_ALPHA = 0.55f
    }
}
