// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import helium314.keyboard.fork.ai.ForkAi
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.databinding.ClipboardSuggestionBinding
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.ToolbarKey

/**
 * Fork: after a sum and an =, like `12*7=`, the suggestion bar offers the answer as a chip, in the
 * clipboard chip's look. A tap types it; the close button hides it for that sum. Never in password or
 * incognito fields.
 */
object MathsChip {
    private const val LOOK_BACK = 64
    /** The text before the cursor when the user closed the chip, so the same sum isn't offered again. */
    private var dismissed: String? = null

    /** Shows the answer to the sum before the cursor in [strip]. Returns false when the text ends in no sum. */
    @JvmStatic
    fun showInstead(service: LatinIME, strip: SuggestionStripView?, before: CharSequence?, info: EditorInfo?): Boolean {
        if (strip == null || info == null || ForkAi.isPrivate(info)) return false
        val text = before?.takeLast(LOOK_BACK)?.toString() ?: return false
        if (text == dismissed) return false
        val answer = Maths.answer(text) ?: return false

        val binding = ClipboardSuggestionBinding.inflate(LayoutInflater.from(service), strip, false)
        binding.clipboardSuggestionText.apply {
            this.text = answer
            setOnClickListener { service.onTextInput(answer) }
        }
        binding.clipboardSuggestionClose.apply {
            setImageDrawable(KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.CLOSE_HISTORY.name.lowercase()))
            scaleX = 0.8f
            scaleY = 0.8f
            setOnClickListener {
                dismissed = text
                service.setNeutralSuggestionStrip()
            }
        }
        val colors = Settings.getValues().mColors
        binding.clipboardSuggestionText.setTextColor(colors.get(ColorType.KEY_TEXT))
        colors.setColor(binding.clipboardSuggestionClose, ColorType.REMOVE_SUGGESTION_ICON)
        colors.setBackground(binding.root, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)
        strip.setExternalSuggestionView(binding.root, false)
        strip.setToolbarVisibility(false) // the chip lives in the suggestion row, which the toolbar covers
        return true
    }
}
