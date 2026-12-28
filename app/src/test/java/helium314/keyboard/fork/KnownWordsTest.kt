// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import androidx.core.content.edit
import helium314.keyboard.ShadowBinaryDictionaryUtils
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.latin.CapsMode
import helium314.keyboard.latin.DictionaryFacilitator
import helium314.keyboard.latin.InputStyle
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.WordComposer
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestion
import helium314.keyboard.latin.suggestionResults
import helium314.keyboard.latin.suggestions.Suggest
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Goes through all of [Suggest.getSuggestedWords], so it covers every path that can replace a typed word. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class, ShadowBinaryDictionaryUtils::class])
class KnownWordsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val dutch = Locale.forLanguageTag("nl")
    private val english = Locale.ENGLISH

    private val dutchWords = setOf("i", "hoe","nee", "ijs", "ijsje", "gezellig", "schoorsteenveger", "Nederland")
    private val englishWords = setOf("ill", "I", "I'll", "how", "need", "the", "kerfuffle", "in", "on", "Dutch")
    private val lookedUp = mutableListOf<String>()

    @BeforeTest fun autocorrectOn() {
        latinIME.prefs().edit {
            clear()
            putBoolean(Settings.PREF_AUTO_CORRECTION, true)
            putFloat(Settings.PREF_AUTO_CORRECT_CONFIDENCE, 0.9f) // the most eager setting
            putBoolean(Settings.PREF_MORE_AUTO_CORRECTION, true)
        }
    }

    /** the word that a space would put in the text field */
    private fun afterSpace(typed: String, vararg suggestions: SuggestedWordInfo, main: Locale = english, current: Locale = main, caps: CapsMode = CapsMode.OFF): String {
        lookedUp.clear()
        val facilitator = Mockito.mock(DictionaryFacilitator::class.java) { call ->
            when (call.method.name) {
                "getMainLocale" -> main
                "getCurrentLocale" -> current
                "hasAtLeastOneInitializedMainDictionary" -> true
                "isValidSpellingWord" -> call.getArgument<String>(0).let { lookedUp += it; it in dutchWords || it in englishWords }
                "getSuggestionResults" -> suggestionResults(suggestions.toList())
                else -> null
            }
        }
        val suggest = Suggest(facilitator)
        suggest.setAutoCorrectionThreshold(Settings.getValues().mAutoCorrectionThreshold)
        val composer = WordComposer()
        StringUtils.toCodePointArray(typed).forEach {
            composer.applyProcessedEvent(composer.processEvent(
                Event.createEventForCodePointFromAlreadyTypedText(it, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE)))
        }
        composer.adviseCapitalizedModeBeforeFetchingSuggestions(caps)
        val params = KeyboardParams()
        params.GRID_HEIGHT = 1
        params.GRID_WIDTH = 1
        params.mId = KeyboardLayoutSet.getFakeKeyboardId(KeyboardElement.ALPHABET)
        val words = suggest.getSuggestedWords(composer, null, NgramContext.EMPTY_PREV_WORDS_INFO, Keyboard(params),
            Settings.getValues().mSettingsValuesForSuggestion, Settings.getValues().mAutoCorrectEnabled, InputStyle.TYPING, 0)
        // the other word stays in the bar, whether it replaces the typed one or not
        suggestions.firstOrNull { !it.word.equals(typed, true) }?.let { other ->
            assert(words.suggestedWordInfoList.any { it.word.trimEnd('\'').equals(other.word.trimEnd('\''), true) }) { "$other is not offered" }
        }
        return if (words.willAutoCorrect) words.getWord(1) else typed
    }

    @Test fun aDutchWordStaysWhileTypingEnglish() {
        assertEquals("hoe", afterSpace("hoe", suggestion("how", 1_900_000, english), suggestion("hoe", 1_500_000, dutch)))
        assertEquals("nee", afterSpace("nee", suggestion("need", Int.MAX_VALUE, english), suggestion("nee", 900_000, dutch)))
    }

    @Test fun anEnglishWordStaysWhileTypingDutch() {
        assertEquals("how", afterSpace("how", suggestion("hoe", 1_900_000, dutch), suggestion("how", 1_500_000, english), main = dutch))
        assertEquals("need", afterSpace("need", suggestion("nee", Int.MAX_VALUE, dutch), suggestion("need", 900_000, english), main = dutch))
    }

    @Test fun aKnownWordStaysInItsOwnLanguageToo() {
        assertEquals("on", afterSpace("on", suggestion("in", 1_900_000, english), suggestion("on", 1_000_000, english)))
        assertEquals("ill", afterSpace("ill", suggestion("I'll", Int.MAX_VALUE, english), suggestion("ill", 1_500_000, english)))
    }

    @Test fun aTypoIsStillCorrectedInBothLanguages() {
        assertEquals("the", afterSpace("teh", suggestion("the", 1_500_000, english)))
        assertEquals("gezellig", afterSpace("gezelig", suggestion("gezellig", 1_500_000, dutch)))
        assertEquals("the", afterSpace("teh", suggestion("the", 1_500_000, english), main = dutch, current = english))
    }

    @Test fun aLoneIStillGetsItsCapital() {
        assertEquals("I", afterSpace("i", suggestion("I", Int.MAX_VALUE, english)))
        assertEquals("I", afterSpace("i", suggestion("I", Int.MAX_VALUE, english), main = dutch, current = english))
        assertEquals("i", afterSpace("i", suggestion("in", Int.MAX_VALUE, english)))
    }

    @Test fun aRareWordStays() {
        assertEquals("kerfuffle", afterSpace("kerfuffle", suggestion("kerfuffles", 1_900_000, english), suggestion("kerfuffle", 12, english)))
        // so rare that the suggestions don't even have it
        assertEquals("schoorsteenveger", afterSpace("schoorsteenveger", suggestion("schoorsteenvegers", 1_900_000, dutch)))
    }

    @Test fun capitalsDontHideAKnownWord() {
        assertEquals("Hoe", afterSpace("Hoe", suggestion("how", 1_900_000, english), suggestion("hoe", 1_500_000, dutch)))
        assertEquals("HOE", afterSpace("HOE", suggestion("how", 1_900_000, english), suggestion("hoe", 1_500_000, dutch)))
        assertEquals("NEDERLAND", afterSpace("NEDERLAND", suggestion("Netherlands", 1_900_000, english)))
        assertEquals("Dutch", afterSpace("dutch", suggestion("Dutch", 1_500_000, english)))
    }

    @Test fun quotesAroundAKnownWordDontMatter() {
        assertEquals("hoe'", afterSpace("hoe'", suggestion("how", 1_900_000, english)))
    }

    @Test fun theDictionariesAreAskedOnlyBeforeACorrection() {
        afterSpace("hoe", suggestion("hoe", 1_900_000, dutch), main = dutch)
        assertEquals(emptyList(), lookedUp)
    }

    @Test fun aDutchWordWithIjGetsBothCapitals() {
        val ijs = suggestion("ijs", 1_500_000, dutch)
        assertEquals("IJs", afterSpace("Ijs", ijs, suggestion("is", 900_000, english), caps = CapsMode.AUTO))
        assertEquals("IJs", afterSpace("Ijs", ijs, main = dutch, caps = CapsMode.AUTO))
        assertEquals("IJs", afterSpace("IJs", ijs, caps = CapsMode.AUTO))
        assertEquals("ijs", afterSpace("ijs", ijs))
        // no Dutch word, so it stays as typed, also on a Dutch keyboard
        assertEquals("Ijeoma", afterSpace("Ijeoma", main = dutch, caps = CapsMode.AUTO))
    }
}
