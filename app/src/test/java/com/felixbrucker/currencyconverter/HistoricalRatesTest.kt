package com.felixbrucker.currencyconverter

import com.felixbrucker.currencyconverter.data.local.ExchangeRateEntity
import com.felixbrucker.currencyconverter.data.local.HistoricalRateEntity
import com.felixbrucker.currencyconverter.data.repository.selectHistoricalRatesToPersist
import com.felixbrucker.currencyconverter.util.HistoricalRateCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class HistoricalRatesTest {

    private val baseTime = Instant.fromEpochMilliseconds(1_700_000_000_000L)

    @Test
    fun `selectHistoricalRatesToPersist respects 1h change and 24h unchanged rules`() {
        val latest = mapOf(
            "EUR" to HistoricalRateEntity(id = 1, code = "EUR", rateToUsd = 0.90, createdAt = baseTime),
            "BRL" to HistoricalRateEntity(id = 2, code = "BRL", rateToUsd = 5.00, createdAt = baseTime),
            "JPY" to HistoricalRateEntity(id = 3, code = "JPY", rateToUsd = 150.0, createdAt = baseTime),
            "GBP" to HistoricalRateEntity(id = 4, code = "GBP", rateToUsd = 0.80, createdAt = baseTime),
        )

        val fresh = listOf(
            // New currency -> persist
            ExchangeRateEntity(code = "ARS", rateToUsd = 1000.0, lastUpdatedAt = baseTime + 5.minutes),
            // Changed but < 1h -> skip
            ExchangeRateEntity(code = "EUR", rateToUsd = 0.91, lastUpdatedAt = baseTime + 45.minutes),
            // Changed and >= 1h -> persist
            ExchangeRateEntity(code = "BRL", rateToUsd = 5.10, lastUpdatedAt = baseTime + 1.hours),
            // Unchanged and < 24h -> skip
            ExchangeRateEntity(code = "JPY", rateToUsd = 150.0, lastUpdatedAt = baseTime + 12.hours),
            // Unchanged and >= 24h -> persist
            ExchangeRateEntity(code = "GBP", rateToUsd = 0.80, lastUpdatedAt = baseTime + 24.hours),
        )

        val toInsert = selectHistoricalRatesToPersist(fresh, latest)
        val insertedCodes = toInsert.map { it.code }.toSet()

        assertEquals(setOf("ARS", "BRL", "GBP"), insertedCodes)
    }

    @Test
    fun `buildSummaryMap calculates cross-rates and vs USD for active currency`() {
        val tMinus7d = baseTime - 7.days

        val liveRates = mapOf(
            "BRL" to ExchangeRateEntity(code = "BRL", rateToUsd = 6.0, lastUpdatedAt = baseTime),
            "ARS" to ExchangeRateEntity(code = "ARS", rateToUsd = 1500.0, lastUpdatedAt = baseTime),
        )

        val sevenDayRefs = mapOf(
            "BRL" to HistoricalRateEntity(code = "BRL", rateToUsd = 5.0, createdAt = tMinus7d),
            "ARS" to HistoricalRateEntity(code = "ARS", rateToUsd = 1000.0, createdAt = tMinus7d),
        )

        val summaries = HistoricalRateCalculator.buildSummaryMap(
            codes = listOf("BRL", "ARS"),
            baseCode = "BRL",
            liveRates = liveRates,
            sevenDayRefRates = sevenDayRefs,
        )

        val brl = summaries.getValue("BRL")
        // BRL went 5.0 -> 6.0 (+20%)
        assertEquals(20.0, brl.changePercent7d!!, 0.001)

        val ars = summaries.getValue("ARS")
        // Cross rate ARS/BRL: 7d ago = 1000/5 = 200, live = 1500/6 = 250 (+25%)
        assertEquals(25.0, ars.changePercent7d!!, 0.001)
    }

    @Test
    fun `calculatePercentChange returns null for invalid inputs`() {
        assertNull(HistoricalRateCalculator.calculatePercentChange(null, 1.0))
        assertNull(HistoricalRateCalculator.calculatePercentChange(1.0, null))
        assertNull(HistoricalRateCalculator.calculatePercentChange(1.0, 0.0))
        assertNull(HistoricalRateCalculator.calculatePercentChange(0.0, 1.0))
    }
}
