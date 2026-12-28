// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.latin.CapsMode
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsValues
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import java.util.Locale

/**
 * Two rules for Dutch capitals. A word that starts with ij gets both letters as a capital, "IJs". And a sentence that
 * starts with a shortened word such as 's keeps that small, the next word gets the capital, "'s Avonds".
 */
object DutchCapitals {
    private const val DUTCH = "nl"
    private const val APOSTROPHES = "'\u2019"
    /** 's avonds, 't huis, 'k weet, 'n man, 'm, 'r */
    private const val SHORTENED = "stknmr"

    /** how many chars of [word] turn into a capital at the start of a sentence */
    @JvmStatic
    fun firstLetterLength(word: String, locale: Locale): Int =
        if (locale.language == DUTCH && word.startsWith("ij", ignoreCase = true)) 2 else word.offsetByCodePoints(0, 1)

    /** "IJs" and "IJsj", not "IJ" and "IJS" */
    @JvmStatic
    fun isCapitalized(word: String) = word.length > 2 && word.startsWith("IJ") && word.drop(2).none { it.isUpperCase() }

    fun decapitalize(word: String): String? = if (isCapitalized(word)) "ij" + word.substring(2) else null

    /**
     * What a typed word looks like with its capital, [capitalized] is upstream's answer in the language of the keyboard.
     * "Ijs" turns into "IJs" when the Dutch dictionary has the word. A name such as Ijeoma stays as it is.
     */
    fun typedWord(typed: String, capitalized: String, capsMode: CapsMode, isResumed: Boolean, suggestions: Collection<SuggestedWordInfo>): String {
        if (capsMode != CapsMode.MANUAL || typed.length < 2 || !typed.startsWith("ij", ignoreCase = true) || typed[1] == 'J') return capitalized
        val isDutch = !isResumed && suggestions.any {
            it.sourceDict.mLocale?.language == DUTCH && it.sourceDict.mDictType == Dictionary.TYPE_MAIN && it.word.equals(typed, ignoreCase = true)
        }
        return (if (isDutch) "IJ" else "Ij") + typed.substring(2)
    }

    /**
     * The small letter for a word that is only the S of 's, when the keyboard made it a capital itself and a space follows.
     * Null for everything else.
     */
    @JvmStatic
    fun smallShortenedWord(codePoint: Int, composer: WordComposer, connection: RichInputConnection, settingsValues: SettingsValues): String? {
        if (codePoint != Constants.CODE_SPACE || !composer.isSingleLetter || !composer.wasAutoCapitalized()
            || composer.isAllUpperCase || !isTypingDutch(settingsValues)) return null
        val letter = composer.typedWord.lowercase()
        val before = connection.getTextBeforeCursor(3, 0) ?: return null
        return letter.takeIf { endsWithShortenedWord(before.toString().lowercase()) }
    }

    /**
     * The text that decides about a capital. After "'s " that is the text before the apostrophe, so the word after it
     * gets the capital of the sentence. Null when the text does not end with such a word.
     */
    @JvmStatic
    fun textBeforeShortenedWord(text: CharSequence, hasSpaceBefore: Boolean): String? {
        val end = if (hasSpaceBefore) text.length else text.length - 1
        // asked on every key, so this looks at three characters at most
        if (end < 2 || !hasSpaceBefore && text[end] != ' ' || !endsWithShortenedWord(text, end) || !isTypingDutch(Settings.getValues())) return null
        return text.substring(0, end - 2)
    }

    private fun endsWithShortenedWord(text: CharSequence, end: Int = text.length): Boolean {
        val start = end - 2
        return start >= 0 && text[start + 1] in SHORTENED && text[start] in APOSTROPHES && (start == 0 || text[start - 1].isWhitespace())
    }

    private fun isTypingDutch(settingsValues: SettingsValues?) = settingsValues != null
        && (settingsValues.mLocale.language == DUTCH || settingsValues.mSecondaryLocales.any { it.language == DUTCH })
}
