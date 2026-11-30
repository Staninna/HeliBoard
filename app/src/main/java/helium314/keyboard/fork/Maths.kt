// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.pow

/**
 * Fork: works out the sum the user just typed, like `12*7=`. Knows + - * / x × ÷ ^ %, brackets, and
 * decimals with a point or a comma. A comma in the sum means a comma in the answer.
 */
object Maths {
    private const val MAX_LENGTH = 60
    private val SIGNIFICANT = MathContext(10)
    private val ALLOWED = Regex("[0-9.,+\\-*/x×÷^%() ]+")

    /** The answer to the sum that [before], the text left of the cursor, ends in, or null when it ends in no sum. */
    fun answer(before: CharSequence?): String? {
        if (before == null || before.length < 2 || before.last() != '=') return null
        val head = before.subSequence(0, before.length - 1)
        // the sum is the run of maths characters before the =; one glued to a word ("max3=") is no sum
        var start = head.length
        while (start > 0 && ALLOWED.matches(head[start - 1].toString())) start--
        while (start < head.length && head[start] == ' ') start++
        if (start > 0 && head[start - 1].isLetter()) return null
        val sum = head.substring(start).trim().takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH } ?: return null
        val comma = sum.contains(',')
        val value = runCatching { Parser(sum.replace(',', '.')).parse() }.getOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        val text = BigDecimal(value).round(SIGNIFICANT).stripTrailingZeros().toPlainString()
        return if (comma) text.replace('.', ',') else text
    }

    /** Recursive descent over the sum; throws on anything that isn't one. Only answers a sum with an operator between two numbers. */
    private class Parser(private val text: String) {
        private var at = 0
        private var operators = 0

        fun parse(): Double {
            val value = sum()
            skipSpaces()
            require(at == text.length && operators > 0)
            return value
        }

        private fun sum(): Double {
            var value = product()
            while (true) {
                when (next()) {
                    '+' -> { at++; operators++; value += product() }
                    '-' -> { at++; operators++; value -= product() }
                    else -> return value
                }
            }
        }

        private fun product(): Double {
            var value = power()
            while (true) {
                when (next()) {
                    '*', 'x', '×' -> { at++; operators++; value *= power() }
                    '/', '÷' -> {
                        at++; operators++
                        val divisor = power()
                        require(divisor != 0.0)
                        value /= divisor
                    }
                    else -> return value
                }
            }
        }

        private fun power(): Double {
            val base = unary()
            if (next() != '^') return base
            at++; operators++
            return base.pow(power()) // right to left: 2^3^2 is 2^9
        }

        private fun unary(): Double = when (next()) {
            '-' -> { at++; -unary() }
            '+' -> { at++; unary() }
            else -> percent()
        }

        private fun percent(): Double {
            var value = atom()
            while (next() == '%') { at++; operators++; value /= 100 }
            return value
        }

        private fun atom(): Double {
            if (next() == '(') {
                at++
                val value = sum()
                require(next() == ')')
                at++
                return value
            }
            val start = at
            while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
            return text.substring(start, at).toDouble() // throws on an empty or a broken number
        }

        private fun next(): Char? {
            skipSpaces()
            return text.getOrNull(at)
        }

        private fun skipSpaces() {
            while (at < text.length && text[at] == ' ') at++
        }
    }
}
