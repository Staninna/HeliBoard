// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import helium314.keyboard.fork.clipboard.OneTimeCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OneTimeCodeTest {
    @Test fun findsTheCodeInAMessage() {
        assertEquals("482913", OneTimeCode.find("Your Bank code is 482913. Don't share it."))
        assertEquals("482913", OneTimeCode.find("G-482913 is your Google verification code."))
        assertEquals("482913", OneTimeCode.find("Je verificatiecode: 482 913"))
        assertEquals("4829", OneTimeCode.find("Your PIN: 4829"))
        assertEquals("48291377", OneTimeCode.find("OTP 48291377 for login"))
    }

    @Test fun picksTheNumberNextToTheKeyword() {
        assertEquals("482913", OneTimeCode.find("Order 1234567: your code is 482913, valid until 2030"))
    }

    @Test fun findsNothingWithoutAKeyword() {
        assertNull(OneTimeCode.find("Meet me at 1530 near gate 12"))
        assertNull(OneTimeCode.find("That costs 1299 euro"))
    }

    @Test fun ignoresPostcodesPricesAndBareCodes() {
        assertNull(OneTimeCode.find("Postcode 1234 AB"))
        assertNull(OneTimeCode.find("Discount code costs 12.50"))
        assertNull(OneTimeCode.find("482913"))
    }
}
