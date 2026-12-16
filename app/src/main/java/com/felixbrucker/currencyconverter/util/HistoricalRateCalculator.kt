package com.felixbrucker.currencyconverter.util

import com.felixbrucker.currencyconverter.data.local.ExchangeRateEntity
import com.felixbrucker.currencyconverter.data.local.HistoricalRateEntity
import com.felixbrucker.currencyconverter.model.CurrencyHistoricalSummary
import com.felixbrucker.currencyconverter.model.HistoricalDataPoint
import kotlin.time.Duration.Companion.days

object HistoricalRateCalculator {

    fun calculatePercentChange(currentRate: Double?, referenceRate: Double?): Double? {
        if (currentRate == null || referenceRate == null || referenceRate <= 0.0 || currentRate <= 0.0) {
            return null
        }
        return ((currentRate - referenceRate) / referenceRate) * 100.0
    }

    fun buildSeriesForPair(
        targetCode: String,
        baseCode: String,
        historyByCode: Map<String, List<HistoricalRateEntity>>,
        liveRates: Map<String, ExchangeRateEntity>,
    ): List<HistoricalDataPoint> {
        val targetHistory = historyByCode[targetCode].orEmpty()
        val isSelf = targetCode == baseCode
        val points = if (isSelf) {
            targetHistory.map {
                HistoricalDataPoint(rate = it.rateToUsd, timestampMillis = it.createdAt.toEpochMilliseconds())
            }
        } else {
            val baseHistory = historyByCode[baseCode].orEmpty()
            alignCrossRateSeries(targetHistory, baseHistory)
        }.toMutableList()

        val liveTarget = liveRates[targetCode]
        val liveBase = liveRates[baseCode]
        val liveRateValue = when {
            isSelf -> liveTarget?.rateToUsd
            liveTarget != null && liveBase != null && liveBase.rateToUsd > 0.0 -> liveTarget.rateToUsd / liveBase.rateToUsd
            else -> null
        }
        val liveTimestamp = liveTarget?.lastUpdatedAt?.toEpochMilliseconds()
        if (liveRateValue != null && liveTimestamp != null) {
            val lastTimestamp = points.lastOrNull()?.timestampMillis ?: Long.MIN_VALUE
            if (liveTimestamp > lastTimestamp) {
                points.add(HistoricalDataPoint(rate = liveRateValue, timestampMillis = liveTimestamp))
            }
        }
        return points
    }

    fun buildSummaryMap(
        codes: List<String>,
        baseCode: String,
        historyByCode: Map<String, List<HistoricalRateEntity>>,
        liveRates: Map<String, ExchangeRateEntity>,
        sevenDayRefRates: Map<String, HistoricalRateEntity>,
        nowMillis: Long,
    ): Map<String, CurrencyHistoricalSummary> {
        val sevenDaysAgoMillis = nowMillis - 7.days.inWholeMilliseconds
        val liveBaseRate = liveRates[baseCode]?.rateToUsd
        val refBaseRate = sevenDayRefRates[baseCode]?.rateToUsd

        return buildMap(codes.size) {
            for (code in codes) {
                val isSelf = code == baseCode
                val liveTargetRate = liveRates[code]?.rateToUsd
                val refTargetRate = sevenDayRefRates[code]?.rateToUsd

                val currentRate = if (isSelf) {
                    liveTargetRate
                } else if (liveTargetRate != null && liveBaseRate != null && liveBaseRate > 0.0) {
                    liveTargetRate / liveBaseRate
                } else {
                    null
                }

                val refRate = if (isSelf) {
                    refTargetRate
                } else if (refTargetRate != null && refBaseRate != null && refBaseRate > 0.0) {
                    refTargetRate / refBaseRate
                } else {
                    null
                }

                val fullSeries = buildSeriesForPair(
                    targetCode = code,
                    baseCode = baseCode,
                    historyByCode = historyByCode,
                    liveRates = liveRates
                )
                val sparklinePoints = fullSeries
                    .filter { it.timestampMillis >= sevenDaysAgoMillis }
                    .map { it.rate }

                put(
                    code,
                    CurrencyHistoricalSummary(
                        changePercent7d = calculatePercentChange(currentRate, refRate),
                        sparklinePoints = sparklinePoints
                    )
                )
            }
        }
    }

    private fun alignCrossRateSeries(
        targetHistory: List<HistoricalRateEntity>,
        baseHistory: List<HistoricalRateEntity>,
    ): List<HistoricalDataPoint> {
        if (targetHistory.isEmpty() || baseHistory.isEmpty()) return emptyList()
        val result = ArrayList<HistoricalDataPoint>(targetHistory.size)
        var baseIdx = 0

        for (target in targetHistory) {
            while (baseIdx + 1 < baseHistory.size &&
                baseHistory[baseIdx + 1].createdAt <= target.createdAt
            ) {
                baseIdx++
            }
            val baseRate = baseHistory[baseIdx].rateToUsd
            if (baseRate > 0.0) {
                result.add(
                    HistoricalDataPoint(
                        rate = target.rateToUsd / baseRate,
                        timestampMillis = target.createdAt.toEpochMilliseconds()
                    )
                )
            }
        }
        return result
    }
}
