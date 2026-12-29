package com.pocketmind.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Works out arithmetic exactly, so the model never has to do sums itself. */
object Calculator {
    fun evaluate(expression: String): String {
        val cleaned = expression
            .replace('×', '*').replace('÷', '/').replace('−', '-').replace("**", "^")
            .replace(Regex("(?<=%)\\s*of\\s+(?=[\\d(])", RegexOption.IGNORE_CASE), "*")
            .replace(Regex("(?<=\\d),(?=\\d{3}(\\D|$))"), "")
            .trim().trimEnd('=').trim()
        require(cleaned.isNotEmpty()) { "nothing to calculate" }
        require(cleaned.length <= 300) { "the sum is too long" }
        val value = Parser(cleaned).parse()
        val rounded = if (value.scale() > 10) value.setScale(10, RoundingMode.HALF_UP) else value
        // Rounding must not turn a tiny result into a plain zero.
        val shown = if (rounded.signum() == 0 && value.signum() != 0) value.round(MathContext(10)) else rounded
        val stripped = shown.stripTrailingZeros()
        return if (stripped.precision() - stripped.scale() > 30 || stripped.scale() > 30) stripped.toString()
        else stripped.toPlainString()
    }

    private class Parser(private val s: String) {
        private var i = 0
        private val mc = MathContext.DECIMAL128

        fun parse(): BigDecimal {
            val v = sum()
            skip()
            require(i == s.length) { "I don't understand '${s.substring(i)}'" }
            return v
        }

        private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun take(c: Char): Boolean { skip(); if (i < s.length && s[i] == c) { i++; return true }; return false }

        private fun sum(): BigDecimal {
            var v = product()
            while (true) v = when {
                take('+') -> v.add(product(), mc)
                take('-') -> v.subtract(product(), mc)
                else -> return v
            }
        }

        private fun product(): BigDecimal {
            var v = signed()
            while (true) v = when {
                take('*') -> v.multiply(signed(), mc)
                take('/') -> signed().let { d ->
                    require(d.signum() != 0) { "can't divide by zero" }
                    v.divide(d, mc)
                }
                else -> return v
            }
        }

        private fun signed(): BigDecimal = when {
            take('-') -> signed().negate()
            take('+') -> signed()
            else -> power()
        }

        private fun power(): BigDecimal {
            val base = postfix()
            if (!take('^')) return base
            val exp = signed()
            if (exp.stripTrailingZeros().scale() <= 0) {
                require(exp.abs() <= BigDecimal(999)) { "the power is too big" }
                require(!(base.signum() == 0 && exp.signum() < 0)) { "can't divide by zero" }
                return base.pow(exp.intValueExact(), mc)
            }
            val r = Math.pow(base.toDouble(), exp.toDouble())
            require(r.isFinite()) { "that power has no real answer" }
            return BigDecimal(r, MathContext(15))
        }

        private fun postfix(): BigDecimal {
            var v = atom()
            while (take('%')) v = v.divide(BigDecimal(100), mc)
            return v
        }

        private fun atom(): BigDecimal {
            if (take('(')) return sum().also { require(take(')')) { "a bracket is not closed" } }
            skip()
            if (s.startsWith("sqrt", i, ignoreCase = true)) {
                i += 4
                require(take('(')) { "write sqrt(number)" }
                val v = sum()
                require(take(')')) { "a bracket is not closed" }
                require(v.signum() >= 0) { "can't take the root of a negative number" }
                return v.sqrt(mc)
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > start) { if (i < s.length) "I don't understand '${s.substring(i)}'" else "the sum is not finished" }
            return s.substring(start, i).toBigDecimalOrNull() ?: throw IllegalArgumentException("'${s.substring(start, i)}' is not a number")
        }
    }
}
