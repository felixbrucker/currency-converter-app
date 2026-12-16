package com.felixbrucker.currencyconverter.data.repository

import android.content.Context
import android.util.Log
import android.app.backup.BackupManager
import com.felixbrucker.currencyconverter.data.CurrenciesCatalog
import com.felixbrucker.currencyconverter.data.local.AppDatabase
import com.felixbrucker.currencyconverter.data.local.AppSettingEntity
import com.felixbrucker.currencyconverter.data.local.ExchangeRateProviderEntity
import com.felixbrucker.currencyconverter.data.local.ExchangeRateEntity
import com.felixbrucker.currencyconverter.data.local.HistoricalRateEntity
import com.felixbrucker.currencyconverter.data.local.UserCurrencyEntity
import com.felixbrucker.currencyconverter.data.remote.ExchangeRateProvider
import com.felixbrucker.currencyconverter.data.remote.LatestRatesResponse
import com.felixbrucker.currencyconverter.data.remote.provider.CoinGecko
import com.felixbrucker.currencyconverter.data.remote.provider.CurrencyApiNet
import com.felixbrucker.currencyconverter.data.remote.provider.ExchangeRateApi
import com.felixbrucker.currencyconverter.data.remote.provider.Frankfurter
import com.felixbrucker.currencyconverter.data.remote.provider.OpenExchangeRates
import com.felixbrucker.currencyconverter.extensions.aggregate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.time.Clock.System.now
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class CurrencyRepository(
    database: AppDatabase,
    private val backupManager: BackupManager
) {
    private val dao = database.currencyDao()

    private val exchangeRateProviders = mapOf<String, ExchangeRateProvider>(
        ExchangeRateApi.NAME to ExchangeRateApi(),
        Frankfurter.NAME to Frankfurter(),
        CoinGecko.NAME to CoinGecko(),
        OpenExchangeRates.NAME to OpenExchangeRates(dao.getProviderFlow(OpenExchangeRates.NAME).filterNotNull()),
        CurrencyApiNet.NAME to CurrencyApiNet(dao.getProviderFlow(CurrencyApiNet.NAME).filterNotNull()),
    )

    companion object {
        private const val TAG = "CurrencyRepository"
        const val KEY_BG_SYNC_ENABLED = "setting_bg_sync_enabled"
        const val KEY_BG_SYNC_INTERVAL_HOURS = "setting_bg_sync_interval_hours"
        const val KEY_AUTO_REFRESH_MINUTES = "setting_auto_refresh_minutes"
        const val KEY_LAST_SYNC_TIME = "setting_last_sync_time"
        const val KEY_LAST_BACKUP_TIME = "setting_last_backup_time"
        const val KEY_ACTIVE_CURRENCY_CODE = "setting_active_currency_code"
        const val KEY_ACTIVE_INPUT_AMOUNT = "setting_active_input_amount"

        @Volatile
        private var INSTANCE: CurrencyRepository? = null

        fun getInstance(context: Context): CurrencyRepository {
            return INSTANCE ?: synchronized(this) {
                val db = AppDatabase.getInstance(context)
                val bm = BackupManager(context)
                val repo = CurrencyRepository(db, bm)
                INSTANCE = repo
                repo
            }
        }
    }

    val ratesFlow: Flow<Map<String, ExchangeRateEntity>> = dao.getAllRates().map { entities ->
        entities.associateBy { it.code }
    }

    val userCurrenciesFlow: Flow<List<UserCurrencyEntity>> = dao.getUserCurrencies()

    val providersFlow: Flow<List<Pair<ExchangeRateProviderEntity, ExchangeRateProvider>>> = dao.getAllProvidersFlow().map { providers ->
        providers.mapNotNull { provider ->
            val exchangeRateProvider = exchangeRateProviders[provider.name] ?: return@mapNotNull null
            Pair(provider, exchangeRateProvider)
        }
    }

    val lastUpdatedFlow: Flow<Long> = dao.getSettingFlow(KEY_LAST_SYNC_TIME).map { entity ->
        entity?.value?.toLongOrNull() ?: 0L
    }

    val lastBackupFlow: Flow<Long> = dao.getSettingFlow(KEY_LAST_BACKUP_TIME).map { entity ->
        entity?.value?.toLongOrNull() ?: 0L
    }

    suspend fun initializeIfEmpty() = withContext(Dispatchers.IO) {
        val existingUserCurrencies = dao.getUserCurrencies().firstOrNull()
        if (existingUserCurrencies.isNullOrEmpty()) {
            val initialUserCurrencies = CurrenciesCatalog.defaultSelectedCodes.mapIndexed { index, code ->
                UserCurrencyEntity(code = code, displayOrder = index, isSelected = true)
            }
            dao.insertUserCurrencies(initialUserCurrencies)
        }

        val providers = dao.getAllProvidersFlow().firstOrNull() ?: emptyList()
        val providerNames = providers.map { it.name }.toSet()
        val missingProviders = mutableListOf<ExchangeRateProviderEntity>()
        val defaultEntities = listOf(
            ExchangeRateApi.DEFAULT_ENTITY,
            Frankfurter.DEFAULT_ENTITY,
            CoinGecko.DEFAULT_ENTITY,
            OpenExchangeRates.DEFAULT_ENTITY,
            CurrencyApiNet.DEFAULT_ENTITY,
        )
        defaultEntities.forEach {
            if (!providerNames.contains(it.name)) {
                missingProviders.add(it)
            }
        }
        if (missingProviders.isNotEmpty()) {
            dao.insertProviders(missingProviders)
        }
        val legacyProviders = providerNames.filter { !exchangeRateProviders.containsKey(it) }
        dao.deleteProviders(legacyProviders)

        val bgEnabled = dao.getSetting(KEY_BG_SYNC_ENABLED)
        if (bgEnabled == null) {
            dao.setSetting(AppSettingEntity(KEY_BG_SYNC_ENABLED, "false"))
            dao.setSetting(AppSettingEntity(KEY_BG_SYNC_INTERVAL_HOURS, "12"))
            dao.setSetting(AppSettingEntity(KEY_AUTO_REFRESH_MINUTES, "5"))
            dao.setSetting(AppSettingEntity(KEY_ACTIVE_CURRENCY_CODE, "USD"))
            dao.setSetting(AppSettingEntity(KEY_ACTIVE_INPUT_AMOUNT, "1.00"))
        }
    }

    data class SyncResult(
        val updatedCurrenciesCount: Int,
        val providerErrors: Map<String, Throwable>
    )

    suspend fun refreshRates(): Result<SyncResult> = withContext(Dispatchers.IO) {
        val now = now()
        try {
            val eligibleProviders = dao.getEligibleProvidersForSync(now = now)
            if (eligibleProviders.isEmpty()) {
                return@withContext Result.success(SyncResult(0, emptyMap()))
            }
            val freshRateEntities = mutableMapOf<String, ExchangeRateEntity>()
            val errors = mutableMapOf<String, Throwable>()
            var anySuccess = false

            coroutineScope {
                val results = eligibleProviders.mapNotNull { providerEntity ->
                    val provider = exchangeRateProviders[providerEntity.name] ?: return@mapNotNull null

                    async {
                        val response: LatestRatesResponse
                        try {
                            response = provider.getLatestUsdRates()
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to fetch from ${provider.name}: ${e.message}")

                            return@async provider.name to Result.failure(e)
                        }
                        if (response.rates.isEmpty()) {
                            return@async provider.name to Result.failure(
                                Exception("No rates returned by ${provider.name}")
                            )
                        }
                        dao.updateProviderSyncTimes(
                            name = provider.name,
                            lastUpdatedAt = response.updatedAt,
                            nextUpdateAt = response.nextUpdateAt,
                        )
                        provider.name to Result.success(response)
                    }
                }.awaitAll()

                val existingRateEntities = (dao.getAllRates().firstOrNull() ?: emptyList()).associateBy { it.code }

                results.forEach { (name, result) ->
                    result.fold(
                        onSuccess = { response ->
                            anySuccess = true
                            response.rates.forEach { (code, rate) ->
                                val entity = ExchangeRateEntity(
                                    code = code.uppercase(),
                                    rateToUsd = rate,
                                    lastUpdatedAt = response.updatedAt
                                )
                                val existingRateEntity = existingRateEntities[entity.code]
                                if (existingRateEntity != null && existingRateEntity.lastUpdatedAt >= entity.lastUpdatedAt) {
                                    return@forEach
                                }
                                val existingFreshRateEntity = freshRateEntities[entity.code]
                                if (existingFreshRateEntity == null || existingFreshRateEntity.lastUpdatedAt < entity.lastUpdatedAt) {
                                    freshRateEntities[entity.code] = entity
                                }
                            }
                        },
                        onFailure = { error ->
                            errors[name] = error
                        }
                    )
                }
            }

            val updatedCount = if (anySuccess) {
                val entities = freshRateEntities.values.toList()
                dao.insertRates(entities)
                persistHistoricalRatesIfNeeded(entities)
                dao.setSetting(AppSettingEntity(KEY_LAST_SYNC_TIME, now.toEpochMilliseconds().toString()))
                entities.size
            } else {
                0
            }

            if (anySuccess || errors.isEmpty()) {
                Result.success(SyncResult(updatedCount, errors))
            } else {
                Result.failure(errors.aggregate())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error refreshing rates", e)
            Result.failure(e)
        }
    }

    suspend fun toggleProvider(name: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        dao.updateProviderStatus(name, enabled)
        backupManager.dataChanged()
    }

    suspend fun updateProviderApiKey(name: String, apiKey: String?) = withContext(Dispatchers.IO) {
        dao.updateProviderApiKey(name, apiKey)
        backupManager.dataChanged()
    }


    suspend fun toggleCurrencySelection(code: String, isSelected: Boolean) = withContext(Dispatchers.IO) {
        val current = dao.getUserCurrencies().firstOrNull() ?: emptyList()
        val existing = current.find { it.code.equals(code, ignoreCase = true) }
        if (existing != null) {
            dao.toggleCurrencySelection(code.uppercase(), isSelected)
        } else if (isSelected) {
            val nextOrder = (current.maxOfOrNull { it.displayOrder } ?: -1) + 1
            dao.insertUserCurrencies(
                listOf(UserCurrencyEntity(code = code.uppercase(), displayOrder = nextOrder, isSelected = true))
            )
        }
        backupManager.dataChanged()
    }

    suspend fun updateCurrenciesOrder(orderedCodes: List<String>) = withContext(Dispatchers.IO) {
        val current = dao.getUserCurrencies().firstOrNull() ?: emptyList()
        val currentMap = current.associateBy { it.code }
        val updated = orderedCodes.mapIndexed { index, code ->
            val isSelected = currentMap[code]?.isSelected ?: true
            UserCurrencyEntity(code = code, displayOrder = index, isSelected = isSelected)
        }
        // Include any unselected ones that were not in orderedCodes
        val remaining = current.filter { !orderedCodes.contains(it.code) }
        val allUpdated = updated + remaining.mapIndexed { idx, item ->
            item.copy(displayOrder = updated.size + idx)
        }
        dao.replaceUserCurrencies(allUpdated)
        backupManager.dataChanged()
    }

    suspend fun setSetting(key: String, value: String) = withContext(Dispatchers.IO) {
        dao.setSetting(AppSettingEntity(key, value))
        if (key != KEY_LAST_SYNC_TIME && key != KEY_LAST_BACKUP_TIME) {
            backupManager.dataChanged()
        }
    }

    suspend fun getSetting(key: String): String? = dao.getSetting(key)?.value

    fun getSparklineHistoricalRatesFlow(codes: List<String>): Flow<List<HistoricalRateEntity>> {
        if (codes.isEmpty()) return flowOf(emptyList())
        return dao.getHistoricalRatesSince(codes = codes, since = now() - 7.days)
    }

    fun getFullHistoricalRatesFlow(targetCode: String, baseCode: String): Flow<List<HistoricalRateEntity>> {
        val codes = listOf(targetCode, baseCode).distinct()
        return dao.getHistoricalRatesSince(codes = codes, since = now() - 30.days)
    }

    fun getSevenDayReferenceRatesFlow(
        codes: List<String>,
        referenceNow: Instant = now()
    ): Flow<Map<String, HistoricalRateEntity>> {
        if (codes.isEmpty()) return flowOf(emptyMap())
        return dao.getHistoricalRatesInWindow(
            codes = codes,
            windowStart = referenceNow - 10.days,
            windowEnd = referenceNow,
            targetTimestamp = referenceNow - 7.days
        ).map { rows -> rows.associateBy { it.code } }
    }

    suspend fun pruneHistoricalRates() = withContext(Dispatchers.IO) {
        dao.deleteHistoricalRatesBefore(now() - 33.days)
    }

    private suspend fun persistHistoricalRatesIfNeeded(freshRates: List<ExchangeRateEntity>) {
        if (freshRates.isEmpty()) return
        val latestByCode = dao.getLatestHistoricalRates().associateBy { it.code }
        val toInsert = selectHistoricalRatesToPersist(freshRates, latestByCode)
        if (toInsert.isNotEmpty()) {
            dao.insertHistoricalRates(toInsert)
        }
    }
}

internal fun selectHistoricalRatesToPersist(
    freshRates: List<ExchangeRateEntity>,
    latestHistoricalByCode: Map<String, HistoricalRateEntity>
): List<HistoricalRateEntity> {
    return freshRates.mapNotNull { rate ->
        val latest = latestHistoricalByCode[rate.code]
        val elapsed = latest?.let { rate.lastUpdatedAt - it.createdAt }
        val shouldPersist = when {
            latest == null -> true
            elapsed != null && elapsed >= 24.hours -> true
            elapsed != null && elapsed >= 1.hours && rate.rateToUsd != latest.rateToUsd -> true
            else -> false
        }
        if (shouldPersist) {
            HistoricalRateEntity(
                code = rate.code,
                rateToUsd = rate.rateToUsd,
                createdAt = rate.lastUpdatedAt
            )
        } else {
            null
        }
    }
}
