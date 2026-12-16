package com.felixbrucker.currencyconverter.util

import com.felixbrucker.currencyconverter.model.Currency
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

object CurrencyFormatter {

    private val symbols = DecimalFormatSymbols(Locale.US).apply {
        decimalSeparator = '.'
        groupingSeparator = ','
    }

    // Thread-local cache of DecimalFormat instances to avoid heavy allocations during rapid UI updates
    private val threadLocalFormatters = ThreadLocal.withInitial { mutableMapOf<String, DecimalFormat>() }

    val MATH_OPERATORS = setOf('+', '-', '*', '/', '(', ')', '×', '÷')
    val SUFFIX_CHARS = setOf('k', 'K', 'm', 'M', 'b', 'B', 't', 'T')

    // Pre-allocated pattern strings for crypto precision formatting
    private val cryptoPatterns = Array(11) { p ->
        "0." + "0".repeat(p.coerceAtLeast(1))
    }

    private fun getDecimalFormat(pattern: String): DecimalFormat {
        val map = threadLocalFormatters.get() ?: mutableMapOf<String, DecimalFormat>().also { threadLocalFormatters.set(it) }
        return map.getOrPut(pattern) {
            DecimalFormat(pattern, symbols)
        }
    }

    fun formatAmount(amount: Double, currency: Currency): String {
        if (amount.isNaN() || amount.isInfinite()) return "0"
        val standardFormatted = formatStandard(amount, currency)
        val estimatedWidth = estimateTextWidthInDigits(standardFormatted)
        if (estimatedWidth > 7.0) {
            val absAmount = abs(amount)
            if (absAmount >= 1000.0) {
                val (divisor, suffix) = when {
                    absAmount >= 1_000_000_000_000.0 -> 1_000_000_000_000.0 to "t"
                    absAmount >= 1_000_000_000.0 -> 1_000_000_000.0 to "b"
                    absAmount >= 1_000_000.0 -> 1_000_000.0 to "m"
                    else -> 1_000.0 to "k"
                }
                val scaled = amount / divisor
                return getDecimalFormat("#,##0.####").format(scaled) + suffix
            }
        }
        return standardFormatted
    }

    private fun estimateTextWidthInDigits(text: String): Double {
        var width = 0.0
        for (ch in text) {
            width += when (ch) {
                '1' -> 0.50
                '7' -> 0.75
                '2', '3', '5', '6', '9' -> 0.85
                '4', '8' -> 0.90
                '0' -> 0.95
                '.', ',' -> 0.30
                '-' -> 0.50
                else -> 0.60
            }
        }
        return width
    }

    private fun formatStandard(amount: Double, currency: Currency): String {
        return when {
            currency.isCrypto -> {
                val precision = currency.decimalPlaces
                when {
                    amount >= 1000 -> getDecimalFormat("#,##0.00").format(amount)
                    amount >= 1 -> getDecimalFormat("#,##0.0000").format(amount)
                    amount >= 0.0001 -> {
                        val p = precision.coerceIn(2, 8)
                        getDecimalFormat(cryptoPatterns[p]).format(amount)
                    }
                    amount > 0 -> {
                        val p = precision.coerceIn(2, 10)
                        getDecimalFormat(cryptoPatterns[p]).format(amount)
                    }
                    else -> "0.00"
                }
            }
            currency.decimalPlaces == 0 -> {
                getDecimalFormat("#,##0").format(amount)
            }
            currency.decimalPlaces == 3 -> {
                getDecimalFormat("#,##0.000").format(amount)
            }
            else -> {
                getDecimalFormat("#,##0.00").format(amount)
            }
        }
    }

    fun parseAmount(input: String): Double? {
        val clean = input.trim().replace(",", "")
        if (clean.isEmpty()) return null

        val lastChar = clean.last()
        val multiplier = when (lastChar) {
            'k', 'K' -> 1_000.0
            'm', 'M' -> 1_000_000.0
            'b', 'B' -> 1_000_000_000.0
            't', 'T' -> 1_000_000_000_000.0
            else -> 1.0
        }

        val numberPart = if (multiplier != 1.0) {
            clean.dropLast(1).trim()
        } else {
            clean
        }

        val baseValue = numberPart.toDoubleOrNull() ?: return null
        return baseValue * multiplier
    }

    fun formatRate(rate: Double, targetCurrency: Currency): String {
        if (rate.isNaN() || rate.isInfinite() || rate == 0.0) return "0.00"
        return when {
            rate >= 1000 -> getDecimalFormat("#,##0.00").format(rate)
            rate >= 1 -> getDecimalFormat("0.0000").format(rate)
            rate >= 0.0001 -> getDecimalFormat("0.000000").format(rate)
            else -> getDecimalFormat("0.00000000").format(rate)
        }
    }

    fun cleanInput(input: String): String {
        // Keep digits, math operators, suffix chars, and at most one decimal point (unless in math expression)
        val cleaned = StringBuilder(input.length)
        var hasDot = false
        val isMath = input.any { it in MATH_OPERATORS }

        for (char in input) {
            if (char.isDigit()) {
                cleaned.append(char)
            } else if (char == '.' || char == ',') {
                if (isMath) {
                    cleaned.append('.') // In math, we might have multiple dots (e.g. 1.5 + 2.5)
                } else if (!hasDot) {
                    cleaned.append('.')
                    hasDot = true
                }
            } else if (char in MATH_OPERATORS || char in SUFFIX_CHARS) {
                cleaned.append(char)
            }
        }
        return cleaned.toString()
    }

}
