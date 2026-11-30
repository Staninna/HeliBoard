// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

/**
 * Fork: finds the one-time code in a copied message ("Your code is 482913"), so the clipboard chip
 * offers the code and not the whole message. A message only has a code when it says so: a word like
 * code, OTP or PIN has to be in it, which keeps prices, dates and phone numbers out.
 */
object OneTimeCode {
    private const val MAX_MESSAGE = 400
    private val KEYWORD = Regex(
        "(?<!post|bar|zip |area |country )code|\\botp\\b|\\bpin\\b|\\btan\\b|passcode|password|wachtwoord|verif|one-time|eenmalig|2fa|\\bauth",
        RegexOption.IGNORE_CASE,
    )
    /** 4 to 8 digits, or two groups of 3 or 4 split by a space or dash, with no digit or letter glued on. */
    private val CODE = Regex("(?<![\\w.,-])(?:[A-Z]-)?(\\d{3,4}[ -]\\d{3,4}|\\d{4,8})(?![\\w]|[.,]\\d)")

    /** The code in [message], digits only, or null when it has none. A message that is only a code is left as it is. */
    fun find(message: CharSequence): String? {
        if (message.length > MAX_MESSAGE) return null
        val keywords = KEYWORD.findAll(message).map { it.range.first }.toList()
        if (keywords.isEmpty()) return null
        val codes = CODE.findAll(message).toList()
        // the code closest to a keyword wins; "code: 482913, valid until 2030" picks 482913
        val best = codes.minByOrNull { code -> keywords.minOf { kotlin.math.abs(it - code.range.first) } } ?: return null
        val digits = best.groupValues[1].filter { it.isDigit() }
        return digits.takeIf { it != message.trim().toString() }
    }
}
