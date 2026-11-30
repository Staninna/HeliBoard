// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MathsTest {
    @Test fun answersASum() {
        assertEquals("84", Maths.answer("12*7="))
        assertEquals("84", Maths.answer("that is 12 x 7 ="))
        assertEquals("2.5", Maths.answer("5/2="))
        assertEquals("14", Maths.answer("2+3*4="))
        assertEquals("20", Maths.answer("(2+3)*4="))
        assertEquals("512", Maths.answer("2^3^2="))
        assertEquals("30", Maths.answer("200*15%="))
        assertEquals("-3", Maths.answer("2-5="))
        assertEquals("6", Maths.answer("12÷2="))
    }

    @Test fun keepsTheCommaOfTheSum() {
        assertEquals("3,75", Maths.answer("1,5*2,5="))
    }

    @Test fun roundsAwayFloatingPointNoise() {
        assertEquals("0.3", Maths.answer("0.1+0.2="))
        assertEquals("0.3333333333", Maths.answer("1/3="))
    }

    @Test fun ignoresTextThatIsNoSum() {
        assertNull(Maths.answer("12*7"))
        assertNull(Maths.answer("2026="))
        assertNull(Maths.answer("a="))
        assertNull(Maths.answer("max3="))
        assertNull(Maths.answer("x="))
        assertNull(Maths.answer("5/0="))
        assertNull(Maths.answer("(2+3="))
        assertNull(Maths.answer("2++="))
        assertNull(Maths.answer("="))
        assertNull(Maths.answer(null))
    }
}
