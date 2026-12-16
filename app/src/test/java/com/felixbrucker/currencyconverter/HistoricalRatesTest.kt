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
        val tMinus10d = baseTime - 10.days
        val tMinus7d = baseTime - 7.days
        val tMinus2d = baseTime - 2.days

        val historyByCode = mapOf(
            "BRL" to listOf(
                HistoricalRateEntity(code = "BRL", rateToUsd = 5.0, createdAt = tMinus10d),
                HistoricalRateEntity(code = "BRL", rateToUsd = 5.0, createdAt = tMinus7d),
                HistoricalRateEntity(code = "BRL", rateToUsd = 5.5, createdAt = tMinus2d),
            ),
            "ARS" to listOf(
                HistoricalRateEntity(code = "ARS", rateToUsd = 1000.0, createdAt = tMinus10d),
                HistoricalRateEntity(code = "ARS", rateToUsd = 1000.0, createdAt = tMinus7d),
                HistoricalRateEntity(code = "ARS", rateToUsd = 1210.0, createdAt = tMinus2d),
            )
        )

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
            historyByCode = historyByCode,
            liveRates = liveRates,
            sevenDayRefRates = sevenDayRefs,
            nowMillis = baseTime.toEpochMilliseconds()
        )

        val brl = summaries.getValue("BRL")
        // BRL went 5.0 -> 6.0 (+20%)
        assertEquals(20.0, brl.changePercent7d!!, 0.001)
        // Sparkline excludes tMinus10d, includes tMinus7d, tMinus2d, and live baseTime
        assertEquals(listOf(5.0, 5.5, 6.0), brl.sparklinePoints)

        val ars = summaries.getValue("ARS")
        // Cross rate ARS/BRL: 7d ago = 1000/5 = 200, live = 1500/6 = 250 (+25%)
        assertEquals(25.0, ars.changePercent7d!!, 0.001)
        // Cross sparkline: 1000/5=200, 1210/5.5=220, 1500/6=250
        assertEquals(listOf(200.0, 220.0, 250.0), ars.sparklinePoints)
    }

    @Test
    fun `calculatePercentChange returns null for invalid inputs`() {
        assertNull(HistoricalRateCalculator.calculatePercentChange(null, 1.0))
        assertNull(HistoricalRateCalculator.calculatePercentChange(1.0, null))
        assertNull(HistoricalRateCalculator.calculatePercentChange(1.0, 0.0))
        assertNull(HistoricalRateCalculator.calculatePercentChange(0.0, 1.0))
    }
}
