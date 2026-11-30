// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.clipboard.CleanLinks
import kotlin.test.Test
import kotlin.test.assertEquals

class CleanLinksTest {
    @Test fun dropsTrackingParameters() {
        assertEquals("https://example.com/a?id=7", CleanLinks.clean("https://example.com/a?utm_source=x&id=7&fbclid=abc"))
        assertEquals("https://example.com/a", CleanLinks.clean("https://example.com/a?utm_source=x&utm_medium=y"))
    }

    @Test fun dropsSiteParametersOnlyOnThatSite() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=42", CleanLinks.clean("https://youtu.be/dQw4w9WgXcQ?si=Ab12&t=42"))
        assertEquals("https://open.spotify.com/track/1", CleanLinks.clean("https://open.spotify.com/track/1?si=abc"))
        assertEquals("https://example.com/?si=1", CleanLinks.clean("https://example.com/?si=1"))
    }

    @Test fun keepsTheFragmentAndTheSentence() {
        assertEquals("See https://example.com/a#top.", CleanLinks.clean("See https://example.com/a?gclid=1#top."))
        assertEquals("(https://x.com/a/status/1).", CleanLinks.clean("(https://x.com/a/status/1?s=20)."))
    }

    @Test fun leavesOtherTextAlone() {
        assertEquals("no link here", CleanLinks.clean("no link here"))
        assertEquals("https://example.com/a?b=1&c=2", CleanLinks.clean("https://example.com/a?b=1&c=2"))
    }
}
