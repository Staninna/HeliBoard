// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.ocr.Ocr
import kotlin.test.Test
import kotlin.test.assertEquals

class OcrTest {
    @Test fun tidyTrimsLinesAndEnds() {
        assertEquals("Opening hours\nMon 9:00", Ocr.tidy("\n  Opening hours  \n Mon 9:00 \n\n"))
    }

    @Test fun tidyKeepsOneBlankLineBetweenParagraphs() {
        assertEquals("one\n\ntwo", Ocr.tidy("one\n \n\n  \ntwo"))
    }

    @Test fun tidyKeepsLineBreaksInsideAParagraph() {
        assertEquals("Main Street 1\n1234 AB Utrecht", Ocr.tidy("Main Street 1\n1234 AB Utrecht\n"))
    }

    @Test fun tidyOfNothingIsEmpty() {
        assertEquals("", Ocr.tidy(" \n \n"))
    }
}
