package com.felixbrucker.currencyconverter.ui

import android.app.Application
import androidx.compose.material3.SnackbarDuration
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.felixbrucker.currencyconverter.data.CurrenciesCatalog
import com.felixbrucker.currencyconverter.data.local.ExchangeRateProviderEntity
import com.felixbrucker.currencyconverter.data.local.ExchangeRateEntity
import com.felixbrucker.currencyconverter.data.local.UserCurrencyEntity
import com.felixbrucker.currencyconverter.data.remote.ExchangeRateProvider
import com.felixbrucker.currencyconverter.data.repository.CurrencyRepository
import com.felixbrucker.currencyconverter.data.worker.ExchangeRateSyncWorker
import com.felixbrucker.currencyconverter.extensions.aggregate
import com.felixbrucker.currencyconverter.model.ConversionRowState
import com.felixbrucker.currencyconverter.model.Currency
import com.felixbrucker.currencyconverter.model.CurrencyHistoricalSummary
import com.felixbrucker.currencyconverter.model.HistoricalChartSheetState
import com.felixbrucker.currencyconverter.util.CurrencyFormatter
import com.felixbrucker.currencyconverter.util.ConnectivityObserver
import com.felixbrucker.currencyconverter.util.HistoricalRateCalculator
import com.felixbrucker.currencyconverter.util.NetworkConnectivityObserver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.text.lowercase
import kotlin.text.uppercase
import kotlin.time.Clock.System.now
import androidx.compose.runtime.Immutable
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

@Immutable
data class ConversionUiState(
    val rows: List<ConversionRowState> = emptyList(),
    val activeCurrencyCode: String = "USD",
    val activeInputText: String = "",
    val isHintActive: Boolean = true,
    val lastUpdatedTimestamp: Long = 0L,
    val lastBackupTimestamp: Long = 0L,
    val isRefreshing: Boolean = false,
    val maxCountdownSeconds: Int = 300,
    val isOnline: Boolean = true,
    val bgSyncEnabled: Boolean = true,
    val bgSyncIntervalHours: Long = 12L,
    val autoRefreshMinutes: Int = 5,
    val providers: List<Pair<ExchangeRateProviderEntity, ExchangeRateProvider>> = emptyList()
)

class ConversionViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CurrencyRepository.getInstance(application)

    sealed class UiEvent {
        data class ShowSnackbar(val message: String, val duration: SnackbarDuration = SnackbarDuration.Short) : UiEvent()
    }

    private val _uiEvent = MutableSharedFlow<UiEvent>()
    val uiEvent: SharedFlow<UiEvent> = _uiEvent.asSharedFlow()

    private val _activeCurrencyCode = MutableStateFlow("USD")
    private val _activeHintAmount = MutableStateFlow("1.00")
    private val _activeInputText = MutableStateFlow("")
    private val _isHintActive = MutableStateFlow(true)

    private val _isRefreshing = MutableStateFlow(false)
    private val _isOnline = MutableStateFlow(true)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _bgSyncEnabled = MutableStateFlow(false)
    private val _bgSyncIntervalHours = MutableStateFlow(12L)
    private val _autoRefreshMinutes = MutableStateFlow(5)

    private val _countdownSeconds = MutableStateFlow(300)
    private val _maxCountdownSeconds = MutableStateFlow(300)

    private val _selectedChartCurrencyCode = MutableStateFlow<String?>(null)

    private var countdownJob: Job? = null
    private val connectivityObserver = NetworkConnectivityObserver(application)

    init {
        viewModelScope.launch {
            repository.initializeIfEmpty()
            loadSettings()
            if (_isOnline.value) {
                val synced = refreshRatesInternal(showLoadingIndicator = true)
                if (synced) {
                    repository.pruneHistoricalRates()
                }
            }
            startCountdownTimer()
        }
        observeConnectivity()
    }

    private fun observeConnectivity() {
        viewModelScope.launch {
            connectivityObserver.observe().collect { status ->
                val isOnline = status == ConnectivityObserver.Status.Available
                val wasOffline = !_isOnline.value
                _isOnline.value = isOnline

                if (isOnline && wasOffline) {
                    refreshRates(showLoadingIndicator = false)
                }
            }
        }
    }

    private suspend fun loadSettings() {
        val bgEn = repository.getSetting(CurrencyRepository.KEY_BG_SYNC_ENABLED)?.toBooleanStrictOrNull() ?: false
        val bgHours = repository.getSetting(CurrencyRepository.KEY_BG_SYNC_INTERVAL_HOURS)?.toLongOrNull() ?: 12L
        val autoMins = repository.getSetting(CurrencyRepository.KEY_AUTO_REFRESH_MINUTES)?.toIntOrNull() ?: 5

        val activeCode = repository.getSetting(CurrencyRepository.KEY_ACTIVE_CURRENCY_CODE) ?: "USD"
        val activeAmount = repository.getSetting(CurrencyRepository.KEY_ACTIVE_INPUT_AMOUNT) ?: "1.00"

        _bgSyncEnabled.value = bgEn
        _bgSyncIntervalHours.value = bgHours
        _autoRefreshMinutes.value = autoMins

        _activeCurrencyCode.value = activeCode
        _activeHintAmount.value = activeAmount
    }

    private fun startCountdownTimer() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (true) {
                val totalSeconds = (_autoRefreshMinutes.value * 60).coerceAtLeast(5)
                _maxCountdownSeconds.value = totalSeconds
                _countdownSeconds.value = totalSeconds

                while (_countdownSeconds.value > 0) {
                    delay(1.seconds)
                    if (_isOnline.value) {
                        _countdownSeconds.value -= 1
                    }
                }

                if (_isOnline.value) {
                    refreshRates(showLoadingIndicator = false)
                } else {
                    // Wait for online to refresh
                    while (!_isOnline.value) delay(1.seconds)
                    refreshRates(showLoadingIndicator = false)
                }
            }
        }
    }

    val allCurrenciesWithSelection: StateFlow<List<Pair<Currency, Boolean>>> = combine(
        _searchQuery,
        repository.userCurrenciesFlow,
    ) { params: Array<Any?> ->
        var idx = 0
        val search = params[idx++] as String
        @Suppress("UNCHECKED_CAST")
        val userCurrencies = params[idx++] as List<UserCurrencyEntity>

        val selectedCodeSet = HashSet<String>(userCurrencies.size)
        for (uc in userCurrencies) {
            if (uc.isSelected) {
                selectedCodeSet.add(uc.code)
            }
        }

        if (search.isBlank()) {
            val selected = ArrayList<Pair<Currency, Boolean>>()
            val unselected = ArrayList<Pair<Currency, Boolean>>()
            for (c in CurrenciesCatalog.allCurrencies) {
                val isSelected = selectedCodeSet.contains(c.code)
                if (isSelected) {
                    selected.add(c to true)
                } else {
                    unselected.add(c to false)
                }
            }
            selected.addAll(unselected)
            selected
        } else {
            val q = search.trim().lowercase()
            val filtered = ArrayList<Pair<Currency, Boolean>>()
            for (c in CurrenciesCatalog.allCurrencies) {
                if (c.lowerCode.contains(q) || c.lowerName.contains(q) || c.lowerTypeKey.contains(q)) {
                    filtered.add(c to selectedCodeSet.contains(c.code))
                }
            }
            filtered
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = listOf()
    )

    val countdownSeconds: StateFlow<Int> = _countdownSeconds.asStateFlow()

    val uiState: StateFlow<ConversionUiState> = combine(
        repository.userCurrenciesFlow,
        repository.ratesFlow,
        repository.lastUpdatedFlow,
        repository.lastBackupFlow,
        _isRefreshing,
        _isOnline,
        _bgSyncEnabled,
        _bgSyncIntervalHours,
        _autoRefreshMinutes,
        _activeCurrencyCode,
        _activeHintAmount,
        _activeInputText,
        _isHintActive,
        _maxCountdownSeconds,
        repository.providersFlow
    ) { params: Array<Any?> ->
        var idx = 0
        @Suppress("UNCHECKED_CAST")
        val userCurrencies = params[idx++] as List<UserCurrencyEntity>
        @Suppress("UNCHECKED_CAST")
        val rates = params[idx++] as Map<String, ExchangeRateEntity>
        val lastUpdated = params[idx++] as Long
        val lastBackup = params[idx++] as Long
        val isRef = params[idx++] as Boolean
        val isOnline = params[idx++] as Boolean
        val bgSyncEn = params[idx++] as Boolean
        val bgSyncHrs = params[idx++] as Long
        val autoMins = params[idx++] as Int
        val activeCode = params[idx++] as String
        val activeHint = params[idx++] as String
        val activeInput = params[idx++] as String
        val isHint = params[idx++] as Boolean
        val maxCountdown = params[idx++] as Int
        @Suppress("UNCHECKED_CAST")
        val providers = params[idx++] as List<Pair<ExchangeRateProviderEntity, ExchangeRateProvider>>

        val selectedUserCurrencies = userCurrencies
            .filter { it.isSelected }
            .sortedBy { it.displayOrder }

        val activeCurrency = CurrenciesCatalog.find(activeCode)
        val activeRateEntity = rates[activeCode]
        val activeRateToUsd = activeRateEntity?.rateToUsd
        val validActiveRateToUsd = if (activeRateToUsd != null && activeRateToUsd > 0) activeRateToUsd else null
        val baseCurrencyCode = activeCurrency?.code ?: activeCode

        val effectiveAmount: Double = if (isHint || activeInput.isBlank()) {
            CurrencyFormatter.parseAmount(activeHint) ?: 1.0
        } else {
            // Try to parse the input, but if it contains math, use the last valid amount for real-time conversion
            if (activeInput.any { it in CurrencyFormatter.MATH_OPERATORS }) {
                CurrencyFormatter.parseAmount(activeHint) ?: 1.0
            } else {
                CurrencyFormatter.parseAmount(activeInput) ?: 0.0
            }
        }

        val now = now()
        val staleThreshold = 24.hours

        val rows = selectedUserCurrencies.mapNotNull { userCurrency ->
            val code = userCurrency.code
            val currency = if (code == activeCode && activeCurrency != null) activeCurrency else CurrenciesCatalog.find(code) ?: return@mapNotNull null
            val isFocused = currency.code == activeCode
            val rateEntity = rates[currency.code]
            val currencyRateToUsd = rateEntity?.rateToUsd
            val isStale = rateEntity != null && (now.minus(rateEntity.lastUpdatedAt) > staleThreshold)
            val isRateUnavailable = rateEntity == null

            val unitExchangeRate = if (validActiveRateToUsd != null && currencyRateToUsd != null) {
                currencyRateToUsd / validActiveRateToUsd
            } else {
                null
            }

            val convertedAmount = if (unitExchangeRate != null) {
                effectiveAmount * unitExchangeRate
            } else {
                null
            }

            val formattedAmount = if (isFocused) {
                activeInput.ifBlank { CurrencyFormatter.formatAmount(effectiveAmount, currency) }
            } else {
                if (convertedAmount != null) {
                    CurrencyFormatter.formatAmount(convertedAmount, currency)
                } else {
                    "N/A"
                }
            }

            val baseRateText = if (unitExchangeRate != null) {
                val rateFormatted = CurrencyFormatter.formatRate(unitExchangeRate, currency)
                "1 $baseCurrencyCode = $rateFormatted ${currency.code}"
            } else {
                "Rate unavailable"
            }

            ConversionRowState(
                currency = currency,
                isFocused = isFocused,
                enteredText = if (isFocused) activeInput else "",
                displayedAmountText = formattedAmount,
                hintAmountText = formattedAmount,
                isHintActive = isFocused && isHint,
                baseExchangeRateText = baseRateText,
                displayOrder = userCurrency.displayOrder,
                isStale = isStale,
                isRateUnavailable = isRateUnavailable
            )
        }

        ConversionUiState(
            rows = rows,
            activeCurrencyCode = activeCode,
            activeInputText = activeInput,
            isHintActive = isHint,
            lastUpdatedTimestamp = lastUpdated,
            lastBackupTimestamp = lastBackup,
            isRefreshing = isRef,
            maxCountdownSeconds = maxCountdown,
            isOnline = isOnline,
            bgSyncEnabled = bgSyncEn,
            bgSyncIntervalHours = bgSyncHrs,
            autoRefreshMinutes = autoMins,
            providers = providers,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ConversionUiState()
    )

    private val selectedCurrencyCodesFlow: StateFlow<List<String>> = repository.userCurrenciesFlow
        .map { currencies ->
            currencies.filter { it.isSelected }.map { it.code }.distinct().sorted()
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sevenDayRefRatesFlow = selectedCurrencyCodesFlow.flatMapLatest { codes ->
        repository.getSevenDayReferenceRatesFlow(codes)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sparklineRatesFlow = selectedCurrencyCodesFlow.flatMapLatest { codes ->
        repository.getSparklineHistoricalRatesFlow(codes)
    }

    val historicalSummaries: StateFlow<Map<String, CurrencyHistoricalSummary>> = combine(
        selectedCurrencyCodesFlow,
        sparklineRatesFlow,
        repository.ratesFlow,
        sevenDayRefRatesFlow,
        _activeCurrencyCode,
    ) { selectedCodes, sparklineRates, liveRates, sevenDayRefs, activeCode ->
        val historyByCode = sparklineRates.groupBy { it.code }
        HistoricalRateCalculator.buildSummaryMap(
            codes = selectedCodes,
            baseCode = activeCode,
            historyByCode = historyByCode,
            liveRates = liveRates,
            sevenDayRefRates = sevenDayRefs,
            nowMillis = now().toEpochMilliseconds()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyMap()
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val chartSheetState: StateFlow<HistoricalChartSheetState?> = combine(
        _selectedChartCurrencyCode,
        _activeCurrencyCode,
    ) { selectedCode, activeCode ->
        selectedCode?.let { it to activeCode }
    }
        .distinctUntilChanged()
        .flatMapLatest { pair ->
            if (pair == null) {
                flowOf(null)
            } else {
                val (code, activeCode) = pair
                combine(
                    repository.getFullHistoricalRatesFlow(targetCode = code, baseCode = activeCode),
                    repository.ratesFlow,
                    historicalSummaries,
                ) { fullRates, liveRates, summaries ->
                    val currency = CurrenciesCatalog.find(code) ?: return@combine null
                    val historyByCode = fullRates.groupBy { it.code }
                    val points = HistoricalRateCalculator.buildSeriesForPair(
                        targetCode = code,
                        baseCode = activeCode,
                        historyByCode = historyByCode,
                        liveRates = liveRates
                    )
                    val liveTarget = liveRates[code]?.rateToUsd
                    val liveBase = liveRates[activeCode]?.rateToUsd
                    val currentRate = if (code == activeCode) {
                        liveTarget
                    } else if (liveTarget != null && liveBase != null && liveBase > 0.0) {
                        liveTarget / liveBase
                    } else {
                        null
                    }
                    val currentRateText = if (currentRate != null) {
                        val baseLabel = if (code == activeCode) "USD" else activeCode
                        val displayRate = if (code == activeCode && liveTarget != null) liveTarget else currentRate
                        "1 $baseLabel = ${CurrencyFormatter.formatRate(displayRate, currency)} ${currency.code}"
                    } else {
                        "Rate unavailable"
                    }
                    val summary = summaries[code]
                    val high = points.maxOfOrNull { it.rate } ?: 0.0
                    val low = points.minOfOrNull { it.rate } ?: 0.0
                    val avg = if (points.isNotEmpty()) points.map { it.rate }.average() else 0.0

                    HistoricalChartSheetState(
                        currency = currency,
                        baseCurrencyCode = activeCode,
                        currentRateText = currentRateText,
                        changePercent = summary?.changePercent7d,
                        points = points,
                        high = high,
                        low = low,
                        avg = avg
                    )
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    fun onOpenChartSheet(code: String) {
        if (code == "USD" && _activeCurrencyCode.value == "USD") {
            return
        }
        _selectedChartCurrencyCode.value = code
    }

    fun onDismissChartSheet() {
        _selectedChartCurrencyCode.value = null
    }

    fun onRowFocused(code: String) {
        val currentState = uiState.value
        val targetRow = currentState.rows.find { it.currency.code.equals(code, ignoreCase = true) }
        val currentAmountText = targetRow?.displayedAmountText ?: "1.00"

        val parsed = CurrencyFormatter.parseAmount(currentAmountText) ?: 1.0
        val cleanAmount = if (parsed <= 0.0) 1.0 else parsed
        val activeCurrency = CurrenciesCatalog.find(code) ?: return
        val formatted = CurrencyFormatter.formatAmount(cleanAmount, activeCurrency)

        val newHint = formatted.replace(",", "")
        _activeCurrencyCode.value = code
        _activeHintAmount.value = newHint
        _activeInputText.value = ""
        _isHintActive.value = true

        viewModelScope.launch {
            repository.setSetting(CurrencyRepository.KEY_ACTIVE_CURRENCY_CODE, code)
            repository.setSetting(CurrencyRepository.KEY_ACTIVE_INPUT_AMOUNT, newHint)
        }
    }

    fun onAppendInput(text: String) {
        val current = _activeInputText.value
        onAmountInputChanged(current + text)
    }

    fun onAmountInputChanged(input: String) {
        val isStartingWithMath = input.length == 1 && input[0] in CurrencyFormatter.MATH_OPERATORS

        val finalInput = if (isStartingWithMath && _activeInputText.value.isEmpty()) {
            _activeHintAmount.value.replace(",", "") + input
        } else {
            input
        }

        val cleaned = CurrencyFormatter.cleanInput(finalInput)
        _activeInputText.value = cleaned
        _isHintActive.value = cleaned.isBlank()

        viewModelScope.launch {
            if (cleaned.isNotBlank()) {
                val isMath = cleaned.any { it in CurrencyFormatter.MATH_OPERATORS }
                if (!isMath) {
                    val parsed = CurrencyFormatter.parseAmount(cleaned)
                    if (parsed != null) {
                        _activeHintAmount.value = cleaned
                    }
                    repository.setSetting(CurrencyRepository.KEY_ACTIVE_INPUT_AMOUNT, cleaned)
                }
            }
        }
    }

    fun onFinishInput() {
        val currentInput = _activeInputText.value.trim()

        if (currentInput.isNotBlank()) {
            val parsed = if (currentInput.any { it in CurrencyFormatter.MATH_OPERATORS }) {
                com.felixbrucker.currencyconverter.util.MathEvaluator.evaluate(currentInput)
            } else {
                CurrencyFormatter.parseAmount(currentInput)
            }

            if (parsed != null && parsed.isFinite() && parsed > 0.0) {
                CurrenciesCatalog
                    .find(_activeCurrencyCode.value)
                    ?.let { activeCurrency ->
                        val formatted = CurrencyFormatter.formatAmount(parsed, activeCurrency)
                        val newHint = formatted.replace(",", "")
                        _activeHintAmount.value = newHint
                        viewModelScope.launch {
                            repository.setSetting(CurrencyRepository.KEY_ACTIVE_INPUT_AMOUNT, newHint)
                        }
                    }
            }
        }
        _activeInputText.value = ""
        _isHintActive.value = true
    }

    fun onToggleCurrency(code: String, isSelected: Boolean) {
        viewModelScope.launch {
            repository.toggleCurrencySelection(code, isSelected)
        }
    }

    fun onReorderCurrencies(newOrderedCodes: List<String>) {
        viewModelScope.launch {
            repository.updateCurrenciesOrder(newOrderedCodes)
        }
    }

    fun onReorder(fromIndex: Int, toIndex: Int) {
        val currentRows = uiState.value.rows
        if (fromIndex !in currentRows.indices || toIndex !in currentRows.indices) return
        val updated = currentRows.map { it.currency.code }.toMutableList()
        val item = updated.removeAt(fromIndex)
        updated.add(toIndex, item)
        onReorderCurrencies(updated)
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onToggleProvider(name: String, isEnabled: Boolean) {
        viewModelScope.launch {
            repository.toggleProvider(name, isEnabled)
        }
    }

    fun onUpdateProviderApiKey(name: String, apiKey: String?) {
        viewModelScope.launch {
            repository.updateProviderApiKey(name, apiKey)
        }
    }

    fun refreshRates(showLoadingIndicator: Boolean = true) {
        if (!_isOnline.value) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowSnackbar("Cannot refresh: Device is offline"))
            }
            return
        }
        viewModelScope.launch {
            refreshRatesInternal(showLoadingIndicator = showLoadingIndicator)
        }
    }

    private suspend fun refreshRatesInternal(showLoadingIndicator: Boolean): Boolean {
        if (showLoadingIndicator) {
            _isRefreshing.value = true
        }
        val result = repository.refreshRates()
        if (showLoadingIndicator) {
            _isRefreshing.value = false
        }
        val isSuccess = result.isSuccess
        if (isSuccess) {
            val syncResult = result.getOrThrow()
            if (syncResult.providerErrors.isNotEmpty()) {
                val error = syncResult.providerErrors.aggregate()
                _uiEvent.emit(UiEvent.ShowSnackbar("Partial sync: ${error.message}", duration = SnackbarDuration.Long))
            }
        } else {
            val error = result.exceptionOrNull()?.message ?: "Unknown error"
            _uiEvent.emit(UiEvent.ShowSnackbar("Sync failed: $error", duration = SnackbarDuration.Long))
        }
        _countdownSeconds.value = _maxCountdownSeconds.value
        return isSuccess
    }

    fun setBgSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            _bgSyncEnabled.value = enabled
            repository.setSetting(CurrencyRepository.KEY_BG_SYNC_ENABLED, enabled.toString())
            ExchangeRateSyncWorker.schedule(getApplication(), _bgSyncIntervalHours.value, enabled)
        }
    }

    fun setBgSyncIntervalHours(hours: Long) {
        viewModelScope.launch {
            _bgSyncIntervalHours.value = hours
            repository.setSetting(CurrencyRepository.KEY_BG_SYNC_INTERVAL_HOURS, hours.toString())
            ExchangeRateSyncWorker.schedule(getApplication(), hours, _bgSyncEnabled.value)
        }
    }

    fun setAutoRefreshMinutes(minutes: Int) {
        viewModelScope.launch {
            _autoRefreshMinutes.value = minutes
            repository.setSetting(CurrencyRepository.KEY_AUTO_REFRESH_MINUTES, minutes.toString())
            startCountdownTimer()
        }
    }
}
