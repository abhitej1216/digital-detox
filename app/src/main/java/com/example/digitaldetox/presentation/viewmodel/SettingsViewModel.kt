package com.example.digitaldetox.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.digitaldetox.data.repository.SettingsRepository
import com.example.digitaldetox.util.BatteryOptimizationHelper
import com.example.digitaldetox.util.DeviceCompatHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        loadSettings()
    }

    fun checkBatteryOptimizationStatus() {
        val isIgnored = BatteryOptimizationHelper.isBatteryOptimizationIgnored(context)
        val canDrawOverlays = DeviceCompatHelper.canDrawOverlays(context)
        val isXiaomi = DeviceCompatHelper.isXiaomiDevice()
        val isMiuiPopupAllowed = DeviceCompatHelper.isMiuiBackgroundPopupAllowed(context)
        _uiState.update {
            it.copy(
                isBatteryOptimizationIgnored = isIgnored,
                canDrawOverlays = canDrawOverlays,
                isXiaomiDevice = isXiaomi,
                isMiuiPopupAllowed = isMiuiPopupAllowed
            )
        }
    }

    private fun loadSettings() {
        viewModelScope.launch {
            val oneSecEnabled = repository.getBoolean("one_sec_enabled", true)
            val microSessionMinutes = repository.getInt("micro_session_minutes", 5)
            val cooldownMinutes = repository.getInt("cooldown_minutes", 30)
            val dailyOpenLimit = repository.getInt("daily_open_limit", 5)

            val nightMode = repository.getBoolean("night_mode", false)
            val protectPaymentApps = repository.getBoolean("protect_payment_apps", true)
            val studyTarget = repository.getInt("study_target", 120)
            val workTarget = repository.getInt("work_target", 240)
            val blockingMethod = repository.getString("blocking_method", "Strict")
            val strictUnblockProtection = repository.getBoolean("strict_unblock_protection", true)
            val isBatteryOptimizationIgnored = BatteryOptimizationHelper.isBatteryOptimizationIgnored(context)
            val canDrawOverlays = DeviceCompatHelper.canDrawOverlays(context)
            val isXiaomi = DeviceCompatHelper.isXiaomiDevice()
            val isMiuiPopupAllowed = DeviceCompatHelper.isMiuiBackgroundPopupAllowed(context)

            _uiState.update {
                it.copy(
                    oneSecEnabled = oneSecEnabled,
                    microSessionMinutes = microSessionMinutes,
                    cooldownMinutes = cooldownMinutes,
                    dailyOpenLimit = dailyOpenLimit,
                    nightMode = nightMode,
                    protectPaymentApps = protectPaymentApps,
                    studyTarget = studyTarget.toString(),
                    workTarget = workTarget.toString(),
                    blockingMethod = blockingMethod,
                    strictUnblockProtection = strictUnblockProtection,
                    isBatteryOptimizationIgnored = isBatteryOptimizationIgnored,
                    canDrawOverlays = canDrawOverlays,
                    isXiaomiDevice = isXiaomi,
                    isMiuiPopupAllowed = isMiuiPopupAllowed,
                    isLoading = false
                )
            }
        }
    }

    fun onOneSecEnabledChanged(enabled: Boolean) {
        if (!enabled && _uiState.value.strictUnblockProtection) {
            _uiState.update { it.copy(pendingProtectionChange = PendingProtectionChange.DISABLE_ONE_SEC) }
            return
        }
        _uiState.update { it.copy(oneSecEnabled = enabled) }
        viewModelScope.launch { repository.saveBoolean("one_sec_enabled", enabled) }
    }

    fun onMicroSessionMinutesChanged(minutes: Int) {
        _uiState.update { it.copy(microSessionMinutes = minutes) }
        viewModelScope.launch { repository.saveInt("micro_session_minutes", minutes) }
    }

    fun onCooldownMinutesChanged(minutes: Int) {
        _uiState.update { it.copy(cooldownMinutes = minutes) }
        viewModelScope.launch { repository.saveInt("cooldown_minutes", minutes) }
    }

    fun onDailyOpenLimitChanged(limit: Int) {
        _uiState.update { it.copy(dailyOpenLimit = limit) }
        viewModelScope.launch { repository.saveInt("daily_open_limit", limit) }
    }

    fun onNightModeChanged(enabled: Boolean) {
        if (!enabled && _uiState.value.strictUnblockProtection) {
            _uiState.update { it.copy(pendingProtectionChange = PendingProtectionChange.DISABLE_NIGHT_MODE) }
            return
        }
        _uiState.update { it.copy(nightMode = enabled) }
        viewModelScope.launch { repository.saveBoolean("night_mode", enabled) }
    }

    fun onProtectPaymentAppsChanged(enabled: Boolean) {
        _uiState.update { it.copy(protectPaymentApps = enabled) }
        viewModelScope.launch { repository.saveBoolean("protect_payment_apps", enabled) }
    }

    fun onStrictUnblockProtectionChanged(enabled: Boolean) {
        if (!enabled && _uiState.value.strictUnblockProtection) {
            _uiState.update { it.copy(pendingProtectionChange = PendingProtectionChange.DISABLE_STRICT_BARRIER) }
            return
        }
        _uiState.update { it.copy(strictUnblockProtection = enabled) }
        viewModelScope.launch { repository.saveBoolean("strict_unblock_protection", enabled) }
    }

    fun confirmPendingProtectionChange() {
        val pending = _uiState.value.pendingProtectionChange ?: return
        _uiState.update { it.copy(pendingProtectionChange = null) }
        when (pending) {
            PendingProtectionChange.DISABLE_STRICT_BARRIER -> {
                _uiState.update { it.copy(strictUnblockProtection = false) }
                viewModelScope.launch { repository.saveBoolean("strict_unblock_protection", false) }
            }
            PendingProtectionChange.DISABLE_ONE_SEC -> {
                _uiState.update { it.copy(oneSecEnabled = false) }
                viewModelScope.launch { repository.saveBoolean("one_sec_enabled", false) }
            }
            PendingProtectionChange.DISABLE_NIGHT_MODE -> {
                _uiState.update { it.copy(nightMode = false) }
                viewModelScope.launch { repository.saveBoolean("night_mode", false) }
            }
        }
    }

    fun dismissPendingProtectionChange() {
        _uiState.update { it.copy(pendingProtectionChange = null) }
    }

    fun onStudyTargetChanged(target: String) {
        _uiState.update { it.copy(studyTarget = target) }
        target.toIntOrNull()?.let {
            viewModelScope.launch { repository.saveInt("study_target", it) }
        }
    }

    fun onWorkTargetChanged(target: String) {
        _uiState.update { it.copy(workTarget = target) }
        target.toIntOrNull()?.let {
            viewModelScope.launch { repository.saveInt("work_target", it) }
        }
    }

    fun onBlockingMethodChanged(method: String) {
        _uiState.update { it.copy(blockingMethod = method) }
        viewModelScope.launch { repository.saveString("blocking_method", method) }
    }
}

enum class PendingProtectionChange(val label: String) {
    DISABLE_STRICT_BARRIER("Strict Unblock Barrier"),
    DISABLE_ONE_SEC("One Sec Breath Intercept"),
    DISABLE_NIGHT_MODE("Nighttime Detox")
}

data class SettingsUiState(
    val oneSecEnabled: Boolean = true,
    val microSessionMinutes: Int = 5,
    val cooldownMinutes: Int = 30,
    val dailyOpenLimit: Int = 5,
    val nightMode: Boolean = false,
    val protectPaymentApps: Boolean = true,
    val studyTarget: String = "120",
    val workTarget: String = "240",
    val blockingMethod: String = "Strict",
    val strictUnblockProtection: Boolean = true,
    val isBatteryOptimizationIgnored: Boolean = true,
    val canDrawOverlays: Boolean = true,
    val isXiaomiDevice: Boolean = false,
    val isMiuiPopupAllowed: Boolean = true,
    val pendingProtectionChange: PendingProtectionChange? = null,
    val isLoading: Boolean = true
)
