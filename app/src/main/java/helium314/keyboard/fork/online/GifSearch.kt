// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.online

import android.content.Context
import helium314.keyboard.fork.ForkPanels
import helium314.keyboard.fork.SearchBar
import helium314.keyboard.latin.R

/**
 * Fork: typing a GIF search with the keyboard itself, in a [SearchBar]. Enter or the search button shows
 * the results; the back arrow goes back to the GIFs.
 */
object GifSearch {
    /** Opens the search bar over the suggestion strip, starting with [initial]. */
    fun start(context: Context, initial: String) {
        ForkPanels.close()
        val bar = SearchBar(context, R.string.fork_gif_search_hint, initial, R.drawable.sym_keyboard_search_rounded, R.string.fork_gif_search_hint,
            onButton = { show(it.query) }, onEnter = { show(it.query) }, onBack = { show(initial) })
        if (!bar.open()) ForkPanels.showGifs(initial) // no strip to type into: stay with the GIFs
    }

    private fun show(query: String) {
        SearchBar.end()
        ForkPanels.showGifs(query)
    }
}
