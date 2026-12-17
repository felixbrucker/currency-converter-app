package com.felixbrucker.currencyconverter.util

import com.felixbrucker.currencyconverter.model.Currency
import com.felixbrucker.currencyconverter.model.CurrencyType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CurrencyFormatterTest {

    private val usd = Currency("USD", "US Dollar", "$", CurrencyType.Fiat("🇺🇸", "United States"), 2)
    private val jpy = Currency("JPY", "Japanese Yen", "¥", CurrencyType.Fiat("🇯🇵", "Japan"), 0)

    @Test
    fun formatAmount_visualWidthEstimation_formatsBasedOnProportionalGlyphWidths() {
        // Standard USD formatted strings within ~8.0 regular digit width remain unchanged
        assertEquals("1,000.00", CurrencyFormatter.formatAmount(1000.0, usd))
        assertEquals("12,345.67", CurrencyFormatter.formatAmount(12345.67, usd))
        assertEquals("88,888.88", CurrencyFormatter.formatAmount(88888.88, usd))
        assertEquals("123,456.78", CurrencyFormatter.formatAmount(123456.78, usd))

        // Slim digits (like '1' @ 0.50 and '7' @ 0.75) take less visual width, allowing more digits to fit uncompacted
        assertEquals("111,111.11", CurrencyFormatter.formatAmount(111111.11, usd))
        assertEquals("777,777.77", CurrencyFormatter.formatAmount(777777.77, usd))

        // Numbers exceeding visual width threshold (8.0) switch to compact formatting with up to 4 decimal places
        assertEquals("800k", CurrencyFormatter.formatAmount(800000.0, usd))
        assertEquals("1.2346m", CurrencyFormatter.formatAmount(1234567.89, usd))
        assertEquals("1m", CurrencyFormatter.formatAmount(1000000.0, usd))
        assertEquals("1.5m", CurrencyFormatter.formatAmount(1500000.0, usd))

        // JPY (0 decimal places)
        assertEquals("1,234,567", CurrencyFormatter.formatAmount(1234567.0, jpy))
        assertEquals("12,345,678", CurrencyFormatter.formatAmount(12345678.0, jpy))
        assertEquals("123,456,789", CurrencyFormatter.formatAmount(123456789.0, jpy))
        assertEquals("888.8889m", CurrencyFormatter.formatAmount(888888888.0, jpy))
    }

    @Test
    fun formatAmount_smallNumbers_formattedNormally() {
        assertEquals("999.99", CurrencyFormatter.formatAmount(999.99, usd))
        assertEquals("50.00", CurrencyFormatter.formatAmount(50.0, usd))
        assertEquals("0.00", CurrencyFormatter.formatAmount(0.0, usd))
        assertEquals("500", CurrencyFormatter.formatAmount(500.0, jpy))
    }

    @Test
    fun parseAmount_supportsSuffixes() {
        assertEquals(1000.0, CurrencyFormatter.parseAmount("1k")!!, 0.001)
        assertEquals(1500.0, CurrencyFormatter.parseAmount("1.5k")!!, 0.001)
        assertEquals(1500.0, CurrencyFormatter.parseAmount("1.5K")!!, 0.001)
        assertEquals(1500000.0, CurrencyFormatter.parseAmount("1.5m")!!, 0.001)
        assertEquals(1500000.0, CurrencyFormatter.parseAmount("1.5M")!!, 0.001)
        assertEquals(1500000000.0, CurrencyFormatter.parseAmount("1.5b")!!, 0.001)
        assertEquals(1500000000000.0, CurrencyFormatter.parseAmount("1.5t")!!, 0.001)
        assertEquals(1234.56, CurrencyFormatter.parseAmount("1,234.56")!!, 0.001)
        assertNull(CurrencyFormatter.parseAmount(""))
        assertNull(CurrencyFormatter.parseAmount("abc"))
    }

    @Test
    fun mathEvaluator_supportsSuffixes() {
        assertEquals(2000.0, MathEvaluator.evaluate("1k + 1k")!!, 0.001)
        assertEquals(3000000.0, MathEvaluator.evaluate("1.5m * 2")!!, 0.001)
    }
}
