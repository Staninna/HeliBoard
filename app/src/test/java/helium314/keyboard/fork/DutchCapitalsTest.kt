// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.CapsMode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowFacilitator2
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.common.decapitalize
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.ScriptUtils
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** no views, and shift follows the text */
@Implements(KeyboardSwitcher::class)
class ShadowAutoCapsSwitcher {
    @Implementation fun getMainKeyboardView(): MainKeyboardView = Mockito.mock(MainKeyboardView::class.java)
    @Implementation fun setKeyboard(keyboardId: Int, toggleState: KeyboardSwitcher.KeyboardSwitchState) = Unit
    @Implementation fun setOneHandedModeEnabled(enabled: Boolean, force: Boolean) = Unit
    @Implementation fun getCurrentKeyboardScript() = ScriptUtils.SCRIPT_LATIN
    @Implementation fun getKeyboardCapsMode() = CapsMode.AUTO
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowAutoCapsSwitcher::class,
    ShadowFacilitator2::class,
    ShadowNoNativeDictionaries::class,
])
class DutchCapitalsTest {
    private val dutch = Locale.forLanguageTag("nl")
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    private fun startTyping(text: String, languages: String) {
        ShadowInputMethodService.reset()
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        latinIME.prefs().edit {
            clear()
            putString(Settings.PREF_ADDITIONAL_SUBTYPES, languages)
            putString(Settings.PREF_ENABLED_SUBTYPES, languages)
        }
        SubtypeSettings.reloadEnabledSubtypes(latinIME)
        latinIME.switchToSubtype(languages.toSettingsSubtype().toAdditionalSubtype())
        ShadowInputMethodService.text = text
        ShadowInputMethodService.selectionStart = text.length
        ShadowInputMethodService.selectionEnd = text.length
        val info = EditorInfo().apply {
            inputType = ShadowInputMethodService.currentInputType
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        latinIME.onStartInput(info, false)
        latinIME.onStartInputView(info, false)
    }

    /** types with the capitals the keyboard would show */
    private fun type(text: String) = text.forEach {
        val caps = latinIME.currentAutoCapsState and InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource((if (caps) it.uppercaseChar() else it).code))
    }

    private fun typed(before: String, text: String, languages: String = DUTCH): String {
        startTyping(before, languages)
        type(text)
        return ShadowInputMethodService.text
    }

    @Test fun theIjIsOneLetterInDutch() {
        assertEquals("IJs", StringUtils.capitalizeFirstCodePoint("ijs", dutch))
        assertEquals("IJsselmeer", StringUtils.capitalizeFirstAndDowncaseRest("IJSSELMEER", dutch))
        assertEquals("IJ", StringUtils.capitalizeFirstCodePoint("ij", dutch))
        assertEquals("Ijs", StringUtils.capitalizeFirstCodePoint("ijs", Locale.ENGLISH))
        assertEquals("Avond", StringUtils.capitalizeFirstCodePoint("avond", dutch))
    }

    @Test fun theDictionaryLearnsTheSmallForm() {
        assertEquals("ijs", "IJs".decapitalize(dutch))
        assertEquals("ijs", "IJs".decapitalize(Locale.ENGLISH)) // the bar can still be on English for the first word
        assertEquals("avond", "Avond".decapitalize(dutch))
        assertEquals("iJS", "IJS".decapitalize(dutch)) // caps lock, not a capital
        assertEquals(StringUtils.CAPITALIZE_FIRST, StringUtils.getCapitalizationType("IJs"))
        assertEquals(StringUtils.CAPITALIZE_ALL, StringUtils.getCapitalizationType("IJS"))
    }

    @Test fun theNextWordGetsTheCapital() {
        assertEquals("'s Avonds", typed("", "'s avonds"))
        assertEquals("Klaar. 's Avonds", typed("Klaar. ", "'s avonds"))
        assertEquals("'t Was", typed("", "'t was"))
        assertEquals("Hij komt 's avonds", typed("", "hij komt 's avonds"))
    }

    @Test fun onlyWhereDutchIsTyped() {
        assertEquals("'S avonds", typed("", "'s avonds", "en-US§KeyboardLayoutSet=MAIN:qwerty"))
        assertEquals("'s Avonds", typed("", "'s avonds", "en-US§KeyboardLayoutSet=MAIN:qwerty,SecondaryLocales=nl"))
        assertEquals("'Sure thing", typed("", "'sure thing")) // a quote, not a shortened word
        assertEquals("'A man", typed("", "'a man"))
    }

    @Test fun backspaceBringsTheTypedLetterBack() {
        startTyping("", DUTCH)
        type("'s ")
        latinIME.onEvent(Event.createSoftwareKeypressEvent(Event.NOT_A_CODE_POINT, KeyCode.DELETE, 0,
            Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))
        assertEquals("'S", ShadowInputMethodService.text.trimEnd())
    }

    private companion object {
        const val DUTCH = "nl§KeyboardLayoutSet=MAIN:qwerty"
    }
}
