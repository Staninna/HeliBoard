// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.provider.UserDictionary
import android.text.InputType
import android.text.TextUtils
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.common.decapitalize
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestedWords
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.CapsModeUtils
import helium314.keyboard.latin.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fork: hold a word you typed in the bar and a plus shows up when no dictionary has it. A tap adds it for every
 * language, and from then on it is never corrected.
 */
object TeachWord {
    /**
     * Puts the plus on [wordView] when it is the word you typed, and the bin next to it when the keyboard learned
     * the word from your typing. The bar hides that word while you type, so holding another one shows it.
     * Returns false when [wordView] is not a word to add, then the bar does what it always did.
     */
    @SuppressLint("ClickableViewAccessibility") // like upstream's bin on the same view
    fun offer(wordView: TextView, words: SuggestedWords, listener: SuggestionStripView.Listener, remove: () -> Unit): Boolean {
        val service = listener as? LatinIME ?: return false
        val index = wordView.tag as? Int ?: return false
        if (index >= words.size) return false
        val info = words.getInfo(index)
        val typedWord = words.typedWordInfo?.word ?: return false
        val isTypedWord = info.word.equals(typedWord, true)
        val word = (if (isTypedWord) info.word else typedWord).let { it.dropLast(StringUtils.getTrailingSingleQuotesCount(it)) }
        if (!isWord(word) || Settings.getValues().mIncognitoModeEnabled
            || KnownWords.isKnown(word, service.forkInputLogic().forkDictionaryFacilitator())) return false
        if (!isTypedWord) {
            showNextTo(wordView, word, words) { add(service, word, words) }
            return false
        }

        val canForget = info.sourceDict.mDictType != Dictionary.TYPE_USER_TYPED
        val bin = if (canForget) KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_BIN, wordView.context) else null
        val plus = ContextCompat.getDrawable(wordView.context, R.drawable.ic_fork_add)?.mutate() ?: return false
        listOfNotNull(bin, plus).forEach { Settings.getValues().mColors.setColor(it, ColorType.REMOVE_SUGGESTION_ICON) }
        wordView.setCompoundDrawablesWithIntrinsicBounds(bin, null, plus, null)
        wordView.ellipsize = TextUtils.TruncateAt.END

        fun actionAt(x: Float): (() -> Unit)? = when {
            x > wordView.width - touchWidth(wordView, plus) -> { { add(service, word, words) } }
            bin != null && x < touchWidth(wordView, bin) -> remove
            else -> null
        }
        var pressed = false
        wordView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> pressed = actionAt(event.x) != null
                MotionEvent.ACTION_UP -> if (pressed) actionAt(event.x)?.let { action ->
                    wordView.cancelLongPress()
                    wordView.isPressed = false
                    action()
                    return@setOnTouchListener true
                }
            }
            false
        }
        return true
    }

    /** The typed word is the only thing to show, so the bar shows it instead of staying empty. */
    @JvmStatic
    fun standsAlone(words: SuggestedWords) = words.size == 1 && words.typedWordInfo?.word?.let { isWord(it) } == true

    /** Shows [word] with a plus in the place of a word next to [held], until the bar gets new words. */
    private fun showNextTo(held: TextView, word: String, words: SuggestedWords, add: () -> Unit) {
        val strip = held.parent as? ViewGroup ?: return
        val shown = strip.children.filterIsInstance<TextView>().filter { it.tag is Int }.toList()
        val plus = ContextCompat.getDrawable(held.context, R.drawable.ic_fork_add)?.mutate() ?: return
        Settings.getValues().mColors.setColor(plus, ColorType.REMOVE_SUGGESTION_ICON)
        val view = TextView(held.context, null, R.attr.suggestionWordStyle).apply {
            text = word
            contentDescription = context.getString(R.string.fork_word_add, word)
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(held.textColors)
            KeyboardTypeface.applyToTextView(this)
            Settings.getValues().mColors.setBackground(this, ColorType.STRIP_BACKGROUND)
            setCompoundDrawablesWithIntrinsicBounds(null, null, plus, null)
            setOnClickListener { add() }
        }
        // upstream's views stay as they are, the next words put them back in the bar
        val others = shown - held
        val neighbour = others.firstOrNull { words.getInfo(it.tag as Int).word.equals(word, true) } // there when a correction is coming
            ?: if (shown.firstOrNull() === held) others.lastOrNull() else others.firstOrNull()
        val position = neighbour?.let { strip.indexOfChild(it) } ?: 0
        val params = LinearLayout.LayoutParams((neighbour ?: held).layoutParams as LinearLayout.LayoutParams)
        neighbour?.let { strip.removeView(it) }
        strip.addView(view, position, params)
    }

    private fun touchWidth(view: TextView, icon: Drawable) = maxOf(icon.intrinsicWidth + view.paddingStart, view.width / 4)

    private fun add(service: LatinIME, typedWord: String, words: SuggestedWords) {
        val before = service.forkInputLogic().mConnection.getTextBeforeCursor(LOOK_BACK, 0)?.toString().orEmpty().removeSuffix(typedWord)
        val word = wordToAdd(typedWord, isSentenceStart(before))
        val feedback = AudioAndHapticFeedbackManager.getInstance()
        feedback.performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, KeyboardSwitcher.getInstance().mainKeyboardView, HapticEvent.KEY_PRESS)
        KnownWords.onAdded(word)
        // the word is right now, so a space leaves it alone
        service.setSuggestions(SuggestedWords(
            words.filterIndexed { i, info -> i == 0 || !info.word.equals(words.typedWordInfo?.word, true) },
            words.rawSuggestions, words.typedWordInfo, true, false, words.isObsoleteSuggestions, words.inputStyle, words.sequenceNumber
        ))
        CoroutineScope(Dispatchers.IO).launch {
            val added = save(service, word)
            withContext(Dispatchers.Main) {
                KeyboardSwitcher.getInstance().showToast(service.getString(if (added) R.string.fork_word_added else R.string.fork_word_not_added, word), true)
            }
        }
    }

    private fun save(context: Context, word: String): Boolean = try {
        UserDictionary.Words.addWord(context, word, FREQUENCY, null, null) // no locale, so every language has it
        true
    } catch (e: Exception) { // some phones have no dictionary for own words
        Log.w("TeachWord", "can't add a word", e)
        false
    }

    /** The capital of a sentence start is not part of the word. */
    fun wordToAdd(typedWord: String, isSentenceStart: Boolean): String {
        val rest = typedWord.drop(1)
        return if (isSentenceStart && (rest.none { it.isUpperCase() } || DutchCapitals.isCapitalized(typedWord)))
            typedWord.decapitalize(Settings.getValues()?.mLocale ?: java.util.Locale.ROOT) else typedWord
    }

    private fun isSentenceStart(textBefore: String) = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES.let {
        CapsModeUtils.getCapsMode(textBefore, it, Settings.getValues().mSpacingAndPunctuations, false) and it != 0
    }

    fun isWord(text: String) = text.length > 1 && text.any { it.isLetter() } && text.all { it.isLetterOrDigit() || it in "'\u2019-" || Character.getType(it) == Character.NON_SPACING_MARK.toInt() }

    private const val FREQUENCY = 250
    private const val LOOK_BACK = 200
}
