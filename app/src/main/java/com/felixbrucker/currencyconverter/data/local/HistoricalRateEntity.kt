package com.felixbrucker.currencyconverter.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlin.time.Instant

@Entity(
    tableName = "historical_rates",
    indices = [Index(value = ["code", "createdAt"])]
)
data class HistoricalRateEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val code: String,
    val rateToUsd: Double,
    val createdAt: Instant,
)
