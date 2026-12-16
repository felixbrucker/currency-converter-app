package com.felixbrucker.currencyconverter.model

import androidx.compose.runtime.Immutable

@Immutable
data class CurrencyHistoricalSummary(
    val changePercent7d: Double? = null,
    val sparklinePoints: List<Double> = emptyList(),
)

@Immutable
data class HistoricalDataPoint(
    val rate: Double,
    val timestampMillis: Long,
)

@Immutable
data class HistoricalChartSheetState(
    val currency: Currency,
    val baseCurrencyCode: String,
    val currentRateText: String,
    val changePercent: Double?,
    val points: List<HistoricalDataPoint>,
    val high: Double,
    val low: Double,
    val avg: Double,
)
