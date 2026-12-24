package app.nivert.launcher

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** Kalkulator Search: + − × ÷, nawiasy i „sprytne” procenty (100+23% = 123). Czysty Kotlin, bez Androida. */
object MathEvaluator {
    private val allowedChars = setOf(
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
        '.', ',', '+', '-', '*', '/', '×', '÷', '−', '(', ')', '%', ' '
    )
    private val operatorChars = setOf('+', '-', '*', '/', '×', '÷', '−', '%')

    fun looksLikeMathExpression(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.length < 2) return false
        var hasDigit = false
        var hasOperator = false
        for (ch in trimmed) {
            if (ch !in allowedChars) return false
            if (ch.isDigit()) hasDigit = true
            if (ch in operatorChars) hasOperator = true
        }
        return hasDigit && hasOperator
    }

    fun evaluate(rawInput: String): String? {
        val normalized = rawInput
            .trim()
            .replace(',', '.')
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(" ", "")

        if (normalized.isEmpty()) return null
        return try {
            val parser = Parser(normalized)
            val result = parser.parseExpression()
            if (parser.pos != normalized.length) return null
            if (result.isNaN() || result.isInfinite()) return null
            formatResult(result)
        } catch (_: Exception) {
            null
        }
    }

    private fun formatResult(value: Double): String {
        val cleaned = if (abs(value) < 1e-12) 0.0 else value
        return try {
            val bd = BigDecimal.valueOf(cleaned)
                .setScale(6, RoundingMode.HALF_UP)
                .stripTrailingZeros()
            bd.toPlainString()
        } catch (_: Exception) {
            cleaned.toString()
        }
    }

    private class Parser(private val s: String) {
        var pos = 0

        fun parseExpression(): Double {
            var left = parseTerm()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val termStart = pos
                val right = parseTerm()
                // Smart percentage in + / - : e.g. 100+23% = 123, 200-15% = 170
                val isPercentTerm = pos > termStart && s[pos - 1] == '%'
                val adjustedRight = if (isPercentTerm) left * right else right
                left = if (op == '+') left + adjustedRight else left - adjustedRight
            }
            return left
        }

        private fun parseTerm(): Double {
            var left = parseFactor()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]
                val right = parseFactor()
                if (op == '/') {
                    if (abs(right) < 1e-15) throw ArithmeticException("Division by zero")
                    left /= right
                } else {
                    left *= right
                }
            }
            return left
        }

        private fun parseFactor(): Double {
            if (pos >= s.length) throw IllegalArgumentException("Unexpected end")

            if (s[pos] == '+') {
                pos++
                return parseFactor()
            }
            if (s[pos] == '-') {
                pos++
                return -parseFactor()
            }

            var value: Double = if (s[pos] == '(') {
                pos++
                val inner = parseExpression()
                if (pos >= s.length || s[pos] != ')') {
                    throw IllegalArgumentException("Missing closing paren")
                }
                pos++
                inner
            } else {
                parseNumber()
            }

            while (pos < s.length && s[pos] == '%') {
                pos++
                value /= 100.0
            }
            return value
        }

        private fun parseNumber(): Double {
            val start = pos
            var dotCount = 0
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) {
                if (s[pos] == '.') dotCount++
                pos++
            }
            if (pos == start || dotCount > 1) {
                throw IllegalArgumentException("Invalid number")
            }
            val token = s.substring(start, pos)
            if (token == ".") throw IllegalArgumentException("Lone dot")
            return token.toDouble()
        }
    }
}
