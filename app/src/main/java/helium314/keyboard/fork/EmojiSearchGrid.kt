// SPDX-License-Identifier: GPL-3.0-only
// The emoji package, because DynamicGridKeyboard and its measurements are only visible there.
@file:Suppress("PackageDirectoryMismatch")

package helium314.keyboard.keyboard.emoji

import android.content.Context
import android.content.res.Configuration
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.keyboard_parser.EMOJI_HINT_LABEL
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.getCode
import helium314.keyboard.keyboard.internal.keyboard_parser.getEmojiDefaultVersion
import helium314.keyboard.keyboard.internal.keyboard_parser.getEmojiKeyDimensions
import helium314.keyboard.keyboard.internal.keyboard_parser.getEmojiPopupSpec
import helium314.keyboard.keyboard.internal.keyboard_parser.loadEmojiDefaultVersionsAndPopupSpecs
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.prefs

/**
 * Fork: the rows of emoji above the search bar, two of them or one in landscape. The same grid as in
 * [EmojiSearchActivity], with the skin tones and the description on a long press.
 */
class EmojiSearchGrid(context: Context, onEmoji: (String) -> Unit, description: (String) -> String?) {
    private val keyboard: DynamicGridKeyboard
    private val params: KeyboardParams
    private val keySize: Pair<Float, Float>
    val view = EmojiPageKeyboardView(context, null)
    val height: Int

    init {
        val width = ResourceUtils.getKeyboardWidth(context, Settings.getValues())
        val layoutSet = KeyboardLayoutSet.Builder(context, null, null).setSubtype(RichInputMethodSubtype.emojiSubtype)
            .setKeyboardGeometry(width, EmojiLayoutParams(context.resources).emojiKeyboardHeight).build()
        val rows = if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 1 else 2
        keyboard = DynamicGridKeyboard.ofRowCount(context.prefs(), layoutSet.getKeyboard(KeyboardElement.EMOJI_RECENTS), rows, false, width)
        params = KeyboardBuilder(context, KeyboardParams()).apply { load(keyboard.mId) }.mParams
        keySize = getEmojiKeyDimensions(params, context)
        loadEmojiDefaultVersionsAndPopupSpecs(context)
        view.setKeyboard(keyboard)
        view.background = null
        height = keyboard.occupiedHeight
        view.setEmojiViewCallback(object : EmojiViewCallback {
            override fun onPressKey(key: Key) =
                AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)
            override fun onReleaseKey(key: Key) = onEmoji(emojiOf(key))
            override fun getDescription(emoji: String) = description(emoji)
            override fun onRemoveRecentsKey(key: Key) {}
        })
    }

    /** Replaces the emoji, as many as fit. Returns the first one as it stands there, with the user's skin tone. */
    fun show(emoji: List<String>): String? {
        view.releaseCurrentKey(false)
        view.cancelLongPress()
        view.onCancelPopupKeysPanel()
        keyboard.removeAllKeys()
        val shown = emoji.map { getEmojiDefaultVersion(it) }.distinct().take(MAX_KEYS)
        shown.forEach {
            val popupSpec = getEmojiPopupSpec(it)
            val keyParams = Key.KeyParams(it, it.getCode(), if (popupSpec != null) EMOJI_HINT_LABEL else null, popupSpec,
                Key.LABEL_FLAGS_FONT_NORMAL, params)
            keyParams.mAbsoluteWidth = keySize.first
            keyParams.mAbsoluteHeight = keySize.second
            keyboard.addKeyLast(keyParams.createKey())
        }
        view.invalidateAllKeys()
        return shown.firstOrNull()
    }

    private fun emojiOf(key: Key) = if (key.code == KeyCode.MULTIPLE_CODE_POINTS) key.outputText.orEmpty() else Character.toString(key.code)

    companion object {
        /** more than two rows hold, also on a tablet; the grid drops what doesn't fit */
        const val MAX_KEYS = 60
    }
}
