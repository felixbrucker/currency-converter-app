package com.felixbrucker.currencyconverter.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

@Dao
interface CurrencyDao {

    @Query("SELECT * FROM exchange_rates")
    fun getAllRates(): Flow<List<ExchangeRateEntity>>

    @Query("SELECT * FROM exchange_rates WHERE code = :code")
    suspend fun getRateByCode(code: String): ExchangeRateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRates(rates: List<ExchangeRateEntity>)

    @Query("SELECT * FROM user_currencies ORDER BY displayOrder ASC")
    fun getUserCurrencies(): Flow<List<UserCurrencyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUserCurrencies(currencies: List<UserCurrencyEntity>)

    @Query("UPDATE user_currencies SET isSelected = :isSelected WHERE code = :code")
    suspend fun toggleCurrencySelection(code: String, isSelected: Boolean)

    @Query("DELETE FROM user_currencies WHERE code = :code")
    suspend fun deleteUserCurrency(code: String)

    @Transaction
    suspend fun replaceUserCurrencies(currencies: List<UserCurrencyEntity>) {
        clearUserCurrencies()
        insertUserCurrencies(currencies)
    }

    @Query("DELETE FROM user_currencies")
    suspend fun clearUserCurrencies()

    @Query("SELECT * FROM app_settings WHERE `key` = :key")
    fun getSettingFlow(key: String): Flow<AppSettingEntity?>

    @Query("SELECT * FROM app_settings WHERE `key` = :key")
    suspend fun getSetting(key: String): AppSettingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setSetting(setting: AppSettingEntity)

    @Query("SELECT * FROM exchange_rate_providers")
    fun getAllProvidersFlow(): Flow<List<ExchangeRateProviderEntity>>

    @Query("SELECT * FROM exchange_rate_providers WHERE name = :name")
    fun getProviderFlow(name: String): Flow<ExchangeRateProviderEntity?>

    @Query("SELECT * FROM exchange_rate_providers WHERE isEnabled = 1")
    suspend fun getEnabledProviders(): List<ExchangeRateProviderEntity>

    @Query("SELECT * FROM exchange_rate_providers WHERE isEnabled = 1 AND (nextUpdateAt IS NULL OR nextUpdateAt < :now)")
    suspend fun getEligibleProvidersForSync(now: Instant): List<ExchangeRateProviderEntity>

    @Query("UPDATE exchange_rate_providers SET lastUpdatedAt = :lastUpdatedAt, nextUpdateAt = :nextUpdateAt WHERE name = :name")
    suspend fun updateProviderSyncTimes(name: String, lastUpdatedAt: Instant, nextUpdateAt: Instant)

    @Query("UPDATE exchange_rate_providers SET isEnabled = :isEnabled WHERE name = :name")
    suspend fun updateProviderStatus(name: String, isEnabled: Boolean)

    @Query("UPDATE exchange_rate_providers SET apiKey = :apiKey WHERE name = :name")
    suspend fun updateProviderApiKey(name: String, apiKey: String?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProviders(providers: List<ExchangeRateProviderEntity>)

    @Query("DELETE FROM exchange_rate_providers WHERE name IN (:names)")
    suspend fun deleteProviders(names: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistoricalRates(rates: List<HistoricalRateEntity>)

    @Query(
        """
        SELECT h1.* FROM historical_rates h1
        WHERE NOT EXISTS (
            SELECT 1 FROM historical_rates h2
            WHERE h2.code = h1.code
              AND (h2.createdAt > h1.createdAt OR (h2.createdAt = h1.createdAt AND h2.id > h1.id))
        )
        """
    )
    suspend fun getLatestHistoricalRates(): List<HistoricalRateEntity>

    @Query(
        """
        SELECT h1.* FROM historical_rates h1
        WHERE h1.code IN (:codes)
          AND h1.createdAt BETWEEN :windowStart AND :windowEnd
          AND NOT EXISTS (
              SELECT 1 FROM historical_rates h2
              WHERE h2.code = h1.code
                AND h2.createdAt BETWEEN :windowStart AND :windowEnd
                AND (
                    ABS(h2.createdAt - :targetTimestamp) < ABS(h1.createdAt - :targetTimestamp)
                    OR (ABS(h2.createdAt - :targetTimestamp) = ABS(h1.createdAt - :targetTimestamp) AND h2.id < h1.id)
                )
          )
        """
    )
    fun getHistoricalRatesInWindow(
        codes: List<String>,
        windowStart: Instant,
        windowEnd: Instant,
        targetTimestamp: Instant
    ): Flow<List<HistoricalRateEntity>>

    @Query("SELECT * FROM historical_rates WHERE code IN (:codes) AND createdAt >= :since ORDER BY createdAt ASC")
    fun getHistoricalRatesSince(codes: List<String>, since: Instant): Flow<List<HistoricalRateEntity>>

    @Query("DELETE FROM historical_rates WHERE createdAt < :cutoff")
    suspend fun deleteHistoricalRatesBefore(cutoff: Instant)
}
