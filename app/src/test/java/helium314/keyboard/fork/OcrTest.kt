// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.ocr.Ocr
import kotlin.test.Test
import kotlin.test.assertEquals

class OcrTest {
    private fun word(text: String, line: Int) = Ocr.Word(text, line, 0, 0, 0, 0)
    private val page = listOf(word("Opening", 0), word("hours", 0), word("Mon", 1), word("9:00", 1), word("17:00", 1))

    @Test fun joinsWordsOnALineWithSpaces() {
        assertEquals("Opening hours", Ocr.text(page, 0, 1))
    }

    @Test fun breaksTheLineBetweenLines() {
        assertEquals("hours\nMon 9:00", Ocr.text(page, 1, 3))
    }

    @Test fun aBackwardsDragGivesTheSameText() {
        assertEquals(Ocr.text(page, 1, 4), Ocr.text(page, 4, 1))
    }

    @Test fun oneWord() {
        assertEquals("9:00", Ocr.text(page, 3, 3))
    }

    @Test fun nothingReadIsEmpty() {
        assertEquals("", Ocr.text(emptyList(), 0, 0))
    }
}
