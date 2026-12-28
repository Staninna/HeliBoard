// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.common.decapitalize
import java.util.Collections
import java.util.Locale

/**
 * A word that one of the typing languages knows is never replaced, the other word is only offered in the bar.
 * Upstream compares scores instead, so a correct Dutch word could turn into an English one and the other way round.
 */
object KnownWords {
    /**
     * [correction] is what upstream decided: may the word be corrected, and will it be. The dictionaries are asked
     * only when a correction is about to happen, so other words cost nothing. They are asked directly, because
     * a rare word can be missing from the suggestions.
     * [replacement] is the word it would become. A lone "i" may become "I", the Dutch dictionary has it only as a letter.
     */
    fun keep(typedWord: String, facilitator: DictionaryFacilitator, correction: Pair<Boolean, Boolean>, replacement: String?): Pair<Boolean, Boolean> =
        if (correction.second && !(typedWord == "i" && replacement == "I") && isKnown(typedWord, facilitator)) false to false else correction

    /** Words added from the bar. The dictionary with your own words reloads in the background, these count right away. */
    private val justAdded = Collections.synchronizedSet(mutableSetOf<String>())

    fun onAdded(word: String) { justAdded.add(word) }

    fun isKnown(typedWord: String, facilitator: DictionaryFacilitator): Boolean {
        val word = typedWord.dropLast(StringUtils.getTrailingSingleQuotesCount(typedWord))
        return forms(word, facilitator.mainLocale).any {
            val inDictionary = facilitator.isValidSpellingWord(it)
            if (inDictionary) justAdded.remove(it) // the dictionary has caught up, and decides from here
            inDictionary || it in justAdded
        }
    }

    /** the word as typed, and what it is without the capitals of a sentence start or caps lock */
    private fun forms(word: String, locale: Locale): Set<String> {
        if (word.isEmpty()) return emptySet()
        val forms = linkedSetOf(word, word.decapitalize(locale))
        if (word.length > 1 && word.none { it.isLowerCase() }) {
            val lower = word.lowercase(locale)
            forms.add(lower)
            forms.add(StringUtils.capitalizeFirstCodePoint(lower, locale))
        }
        return forms
    }
}
