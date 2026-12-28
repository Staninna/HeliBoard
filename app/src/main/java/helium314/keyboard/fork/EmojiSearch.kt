// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.doOnDetach
import androidx.core.view.isVisible
import helium314.keyboard.fork.PanelKit.dp
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.emoji.EmojiSearchActivity
import helium314.keyboard.keyboard.emoji.EmojiSearchGrid
import helium314.keyboard.keyboard.emoji.RecentEmojis
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.getEmojiNeutralVersion
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SingleDictionaryFacilitator
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fork: emoji search inside the keyboard. The keys type into a [SearchBar], the results sit above it, and a tap puts
 * the emoji in the app while the search stays open for the next one. Upstream's search is an activity: it covers the
 * app, and closes after one emoji.
 */
class EmojiSearch private constructor(private val service: LatinIME, context: Context) {
    private val scope: CoroutineScope = MainScope()
    private var dictionaries: SingleDictionaryFacilitator? = null
    private var searching: Job? = null
    private var first: String? = null
    private val grid = EmojiSearchGrid(context, ::insert, ::description)
    private val nothing = TextView(context).apply {
        setText(R.string.fork_emoji_search_nothing)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(Settings.getValues().mColors.get(ColorType.EMOJI_SEARCH_TEXT))
        isVisible = false
    }
    private val results = FrameLayout(context).apply {
        setPadding(0, 4.dp(context), 0, 0)
        addView(grid.view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(nothing, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }
    private val bar = SearchBar(
        context, R.string.fork_emoji_search, "", R.drawable.ic_close, R.string.fork_emoji_search_clear,
        onButton = { it.clear() },
        onEnter = { first?.let(::insert) },
        onBack = { back() },
        onQuery = ::search,
        deleteInApp = true,
    )

    private fun open(): Boolean {
        if (!bar.open(results, grid.height + results.paddingTop)) return false
        // reads files and may unpack them, and typing doesn't wait for it
        scope.launch(Dispatchers.IO) {
            val loaded = EmojiSearchActivity.createEmojiDictFacilitatorForCurrentSettings(service)
            withContext(NonCancellable + Dispatchers.Main) {
                if (results.isAttachedToWindow) dictionaries = loaded else loaded?.closeDictionaries()
            }
        }
        results.doOnDetach {
            scope.cancel()
            dictionaries?.closeDictionaries()
            dictionaries = null
        }
        return true
    }

    /** The latest query wins. The matching runs in the background, so a key press never waits for it. */
    private fun search(query: String) {
        searching?.cancel()
        if (query.isEmpty()) {
            show(RecentEmojis.get(), false)
            return
        }
        searching = scope.launch {
            // the first search after the app started can be faster than the index
            val index = withTimeoutOrNull(INDEX_WAIT_MS) {
                while (EmojiFuzzy.index == null) delay(30)
                EmojiFuzzy.index
            }
            val found = withContext(Dispatchers.Default) { index?.search(query, EmojiSearchGrid.MAX_KEYS).orEmpty() }
            show(found, true)
        }
    }

    private fun show(emoji: List<String>, searched: Boolean) {
        first = grid.show(emoji).takeIf { searched }
        nothing.isVisible = searched && emoji.isEmpty()
    }

    /** Straight to the app, past the search the keys type into. */
    private fun insert(emoji: String) {
        if (emoji.isEmpty()) return
        service.onTextInput(emoji)
        if (!Settings.getValues().mIncognitoModeEnabled) RecentEmojis.add(emoji)
    }

    private fun description(emoji: String): String? {
        if (!Settings.getValues().mShowEmojiDescriptions) return null
        val word = dictionaries?.getWordProperty(getEmojiNeutralVersion(emoji)) ?: return null
        return if (word.mHasShortcuts) word.mShortcutTargets[0]?.mWord else null
    }

    private fun back() {
        SearchBar.end()
        service.mKeyboardActionListener.onCodeInput(KeyCode.EMOJI, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    companion object {
        private const val INDEX_WAIT_MS = 5_000L
        private var useActivity = false

        /**
         * Opens the search over the letter keys. Returns false when upstream's activity has to do it, which is when the
         * keyboard has no suggestion strip to type into.
         */
        @JvmStatic
        fun start(service: LatinIME): Boolean {
            val switcher = KeyboardSwitcher.getInstance()
            val keyboard = switcher.mainKeyboardView
            if (useActivity || keyboard == null || service.isEmojiSearch) return false
            // after the key press that got us here, and after the letters are back in place of the emoji
            keyboard.post {
                switcher.resetKeyboardStateToAlphabet()
                keyboard.post {
                    val context = switcher.wrapperView?.context
                    if (context != null && EmojiSearch(service, context).open()) return@post
                    useActivity = true
                    service.launchEmojiSearch()
                    useActivity = false
                }
            }
            return true
        }
    }
}
