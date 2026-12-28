// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.InputStyle
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.suggestions.SuggestedWords
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class TeachWordTest {
    @Test fun theCapitalOfASentenceIsNotPartOfTheWord() {
        assertEquals("frikandelbroodje", TeachWord.wordToAdd("Frikandelbroodje", true))
        assertEquals("ijsbeertje", TeachWord.wordToAdd("IJsbeertje", true))
        assertEquals("Nijntje", TeachWord.wordToAdd("Nijntje", false))
        assertEquals("KDE", TeachWord.wordToAdd("KDE", true))
        assertEquals("YouTube", TeachWord.wordToAdd("YouTube", true))
    }

    @Test fun onlyWordsGetThePlus() {
        assertTrue(listOf("jawohl", "foto's", "e-bike", "4chan", "zee\u0308n").all { TeachWord.isWord(it) })
        assertTrue(listOf("a", "42", "a.b", "me@home", "/tmp", "", ":)").none { TeachWord.isWord(it) })
    }

    @Test fun theBarShowsTheTypedWordOnlyWhenThereIsNoOther() {
        fun info(word: String) = SuggestedWordInfo(word, "", 1, SuggestedWordInfo.KIND_TYPED, Dictionary.DICTIONARY_USER_TYPED,
            SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
        fun bar(typed: String?, vararg words: String) =
            SuggestedWords(words.map(::info), null, typed?.let(::info), false, false, false, InputStyle.TYPING, 0)
        assertTrue(TeachWord.standsAlone(bar("xqzrt", "xqzrt")))
        assertFalse(TeachWord.standsAlone(bar("stanlo", "stanlo", "stable")))
        assertFalse(TeachWord.standsAlone(bar("42", "42")))
        assertFalse(TeachWord.standsAlone(bar(null, "next")))
        assertFalse(TeachWord.standsAlone(bar(null)))
    }

    @Test fun anAddedWordCountsBeforeTheDictionaryHasIt() {
        var loaded = false
        val facilitator = Mockito.mock(DictionaryFacilitator::class.java) { call ->
            when (call.method.name) {
                "getMainLocale" -> Locale.ENGLISH
                "isValidSpellingWord" -> loaded && call.getArgument<String>(0) == "stroopwafeltje"
                else -> null
            }
        }
        assertFalse(KnownWords.isKnown("stroopwafeltje", facilitator))
        KnownWords.onAdded("stroopwafeltje")
        assertTrue(KnownWords.isKnown("stroopwafeltje", facilitator))
        assertTrue(KnownWords.isKnown("Stroopwafeltje", facilitator))
        loaded = true
        assertTrue(KnownWords.isKnown("stroopwafeltje", facilitator))
        loaded = false // removed again in the settings
        assertFalse(KnownWords.isKnown("stroopwafeltje", facilitator))
    }
}
