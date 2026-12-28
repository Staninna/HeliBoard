// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnDetach
import androidx.core.view.isVisible
import helium314.keyboard.fork.PanelKit.dp
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings

/**
 * Fork: typing a search with the keyboard itself, for GIFs and emoji. While it is open, a pill covers the suggestion
 * strip and the keys type into it instead of the app. One at a time.
 */
class SearchBar(
    context: Context,
    @param:StringRes private val hint: Int,
    initial: String,
    /** the button at the end of the pill, visible when there is text */
    @DrawableRes buttonIcon: Int,
    @StringRes buttonLabel: Int,
    private val onButton: (SearchBar) -> Unit,
    private val onEnter: (SearchBar) -> Unit,
    private val onBack: (SearchBar) -> Unit,
    private val onQuery: (String) -> Unit = {},
    /** with nothing typed, backspace deletes in the app */
    private val deleteInApp: Boolean = false,
) {
    private val typed = StringBuilder(initial)
    val query get() = typed.toString().trim()

    private val colors = Settings.getValues().mColors
    private val label = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.START // the end of what you type stays in view
    }
    private val caret = View(context).apply { setBackgroundColor(colors.get(ColorType.ACTION_KEY_BACKGROUND)) }
    private val button = button(context, buttonIcon, buttonLabel) { onButton(this) }
    private val pill = pill(context)
    private var blink: ValueAnimator? = null
    private var root: ViewGroup? = null

    /** Puts the pill over the suggestion strip, with [above] on top of it. Returns false when there is no strip to type into. */
    fun open(above: View? = null, aboveHeight: Int = 0): Boolean {
        end()
        val container = container() ?: return false
        val stripHeight = container.height
        val view = LinearLayout(container.context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.get(ColorType.MAIN_BACKGROUND))
            isClickable = true
            if (above != null) addView(above, LinearLayout.LayoutParams(MATCH_PARENT, aboveHeight))
            val margin = 4.dp(context)
            addView(pill, LinearLayout.LayoutParams(MATCH_PARENT, stripHeight - 2 * margin).apply { setMargins(margin, margin, margin, margin) })
        }
        // the strip itself grows, so the keyboard reports its new height to the app and takes the touches there
        val oldHeight = container.layoutParams.height
        container.layoutParams = container.layoutParams.apply { height = stripHeight + aboveHeight }
        container.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root = view
        current = this
        // with animations off it would end on an invisible caret
        if (ValueAnimator.areAnimatorsEnabled()) blink = ObjectAnimator.ofFloat(caret, View.ALPHA, 1f, 1f, 0f, 0f).apply {
            duration = 1_000
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        view.doOnDetach {
            blink?.cancel()
            if (current === this) current = null
            container.layoutParams = container.layoutParams.apply { height = oldHeight }
        }
        update()
        return true
    }

    fun clear() {
        typed.clear()
        update()
    }

    private fun onCode(code: Int): Boolean {
        when {
            code == KeyCode.DELETE -> {
                if (typed.isEmpty()) return !deleteInApp
                typed.setLength(typed.length - Character.charCount(typed.codePointBefore(typed.length)))
            }
            code == Constants.CODE_ENTER || code == KeyCode.SHIFT_ENTER -> { onEnter(this); return true }
            code >= Constants.CODE_SPACE && Character.isValidCodePoint(code) -> if (typed.length < MAX_LENGTH) typed.appendCodePoint(code)
            else -> {
                if (code in leaving) end()
                return false // shift, symbols and the like work as usual
            }
        }
        update()
        return true
    }

    private fun update() {
        val textColor = colors.get(ColorType.EMOJI_SEARCH_TEXT)
        val empty = typed.isEmpty()
        if (empty) {
            label.setText(hint)
            label.setTextColor(ColorUtils.blendARGB(colors.get(ColorType.EMOJI_SEARCH_BACKGROUND), textColor, 0.65f))
        } else {
            label.text = typed
            label.setTextColor(textColor)
        }
        button.isVisible = typed.isNotBlank()
        // the caret goes before the placeholder and after typed text, like in a text field
        if (pill.indexOfChild(caret) != pill.indexOfChild(label) + (if (empty) -1 else 1)) {
            pill.removeView(caret)
            pill.addView(caret, pill.indexOfChild(label) + if (empty) 0 else 1)
        }
        // text starts 8 dp after the back arrow either way; an empty field's caret sits just in front of it
        val gap = 8.dp(label.context)
        (caret.layoutParams as LinearLayout.LayoutParams).marginStart = if (empty) gap - caret.layoutParams.width else 1.dp(label.context)
        (label.layoutParams as LinearLayout.LayoutParams).marginStart = if (empty) 0 else gap
        pill.requestLayout()
        KeyboardSwitcher.getInstance().updateShiftState(0, null) // lower case: searches don't start sentences
        onQuery(query)
    }

    /** back arrow, the search text with a caret, and the button */
    private fun pill(context: Context) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = 999f; setColor(this@SearchBar.colors.get(ColorType.EMOJI_SEARCH_BACKGROUND)) }
        addView(button(context, R.drawable.ic_arrow_back, R.string.spoken_description_action_previous) { onBack(this@SearchBar) },
            LinearLayout.LayoutParams(40.dp(context), 40.dp(context)).apply { marginStart = 4.dp(context) })
        addView(label, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = 8.dp(context) })
        addView(caret, LinearLayout.LayoutParams(2.dp(context), 22.dp(context)).apply { marginStart = 1.dp(context) })
        addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
        addView(button, LinearLayout.LayoutParams(40.dp(context), 40.dp(context)).apply { marginEnd = 4.dp(context) })
    }

    private fun button(context: Context, @DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(colors.get(ColorType.EMOJI_SEARCH_TEXT))
        background = null
        contentDescription = context.getString(label)
        setOnClickListener { onClick() }
    }

    companion object {
        private const val MAX_LENGTH = 50
        /** keys that open something else, the search closes for them */
        private val leaving = setOf(
            KeyCode.EMOJI, KeyCode.CLIPBOARD, KeyCode.SETTINGS, KeyCode.VOICE_INPUT, KeyCode.IME_HIDE_UI, KeyCode.FORK_RESIZE,
            KeyCode.FORK_REWRITE, KeyCode.FORK_TRANSLATE, KeyCode.FORK_GIFS, KeyCode.FORK_SCAN_TEXT,
        )
        private var current: SearchBar? = null

        val isActive get() = current != null

        /** Ends the search, the strip is back as it was. */
        fun end() {
            val view = current?.root ?: return
            (view.parent as? ViewGroup)?.removeView(view)
            current = null
        }

        /** A key press while searching. Returns true when the search took it. */
        fun onCode(code: Int): Boolean = current?.onCode(code) == true

        /** Text from a key that types more than one character. Returns true when the search took it. */
        fun onText(value: String?): Boolean {
            val bar = current ?: return false
            if (value != null) bar.typed.append(value.take(MAX_LENGTH - bar.typed.length))
            bar.update()
            return true
        }

        private fun container() = (KeyboardSwitcher.getInstance().wrapperView?.parent as? View)
            ?.findViewById<FrameLayout>(R.id.strip_container)?.takeIf { it.isShown && it.height > 0 }
    }
}
