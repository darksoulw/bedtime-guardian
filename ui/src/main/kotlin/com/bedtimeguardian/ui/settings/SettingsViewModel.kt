package com.bedtimeguardian.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.data.settings.AppSettings
import com.bedtimeguardian.core.model.PlanState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val loading: Boolean = true,
    val settings: AppSettings? = null,
    val hasActivePlan: Boolean = false,
    val message: String? = null,
)

class SettingsViewModel : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            AppGraph.settingsRepository.settings.collect { settings ->
                _state.update { it.copy(settings = settings, loading = false) }
            }
        }
        refreshPlanState()
    }

    fun refreshPlanState() {
        viewModelScope.launch {
            val plan = AppGraph.planRepository.getPlan()
            val active = plan?.state in ACTIVE_STATES
            _state.update { it.copy(hasActivePlan = active) }
        }
    }

    fun setVibrate(enabled: Boolean) {
        viewModelScope.launch { AppGraph.settingsRepository.setVibrate(enabled) }
    }

    fun setNightMode(enabled: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setTheme(if (enabled) "dark" else "light")
        }
    }

    fun clearRecords() {
        viewModelScope.launch {
            val plan = AppGraph.planRepository.getPlan()
            if (plan?.state in ACTIVE_STATES) {
                _state.update { it.copy(message = "承诺执行中不可清除记录") }
                return@launch
            }
            AppGraph.sessionRepository.deleteAll()
            AppGraph.interceptRepository.deleteAll()
            AppGraph.reminderRepository.deleteAll()
            AppGraph.healthRepository.deleteAll()
            AppGraph.tamperRepository.deleteAll()
            AppGraph.heartbeatRepository.deleteAll()
            _state.update { it.copy(message = "已清除本地记录") }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    companion object {
        private val ACTIVE_STATES = setOf(
            PlanState.COOLING,
            PlanState.PENDING,
            PlanState.LOCKED,
            PlanState.DEGRADED,
        )

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel() }
        }
    }
}
