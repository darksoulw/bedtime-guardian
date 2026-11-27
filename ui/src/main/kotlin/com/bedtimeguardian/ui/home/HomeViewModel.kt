package com.bedtimeguardian.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.health.GuardStatus
import com.bedtimeguardian.core.block.health.HealthSnapshot
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.service.GuardService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val plan: Plan? = null,
    val status: GuardStatus? = null,
    val health: HealthSnapshot? = null,
    val nowMillis: Long = 0L,
    val coolingRemainingMillis: Long? = null,
    val interceptCount: Int = 0,
    val clockTampered: Boolean = false,
    val error: String? = null,
)

class HomeViewModel : ViewModel() {

    private val runtime = GuardGraph.current
    private val planRepository = AppGraph.planRepository
    private val sessionRepository = AppGraph.sessionRepository
    private val interceptRepository = AppGraph.interceptRepository

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var lastHealth: HealthSnapshot? = null
    private var serviceStarted = false

    init {
        viewModelScope.launch {
            while (isActive) {
                refreshInternal()
                delay(1_000L)
            }
        }
    }

    fun refresh() {
        viewModelScope.launch { refreshInternal() }
    }

    fun revokeCooling() {
        viewModelScope.launch {
            runtime.planCoordinator.revokeCooling()
            refreshInternal()
        }
    }

    fun confirmCooling() {
        viewModelScope.launch {
            val caps = currentHealth().capabilities
            runtime.planCoordinator.confirmCoolingEarly(caps)
            refreshInternal()
        }
    }

    fun deletePlan() {
        viewModelScope.launch {
            val caps = currentHealth().capabilities
            runtime.planCoordinator.deletePlan(caps)
            refreshInternal()
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private suspend fun currentHealth(): HealthSnapshot {
        val now = runtime.timeProvider.wallClockMillis()
        val cached = lastHealth
        return if (cached == null || now - cached.checkedAt >= HEALTH_REFRESH_MS) {
            runtime.healthMonitor.checkAndRecord().also { lastHealth = it }
        } else {
            cached
        }
    }

    private suspend fun refreshInternal() {
        try {
            val now = runtime.timeProvider.wallClockMillis()
            val health = currentHealth()
            val status = runtime.planCoordinator.refresh(health.capabilities)

            val shouldRunGuard = status.plan?.isActiveOrPending == true
            if (shouldRunGuard && !serviceStarted) {
                serviceStarted = true
                GuardService.start(AppGraph.appContext)
            }

            val count = run {
                val currentDay = status.planDayKey
                val session = if (currentDay != null) {
                    sessionRepository.latest(currentDay)
                } else {
                    sessionRepository.getAll().firstOrNull()
                }
                session?.let { interceptRepository.countBlockedBySession(it.id) } ?: 0
            }

            _state.value = HomeUiState(
                loading = false,
                plan = status.plan ?: planRepository.getPlan(),
                status = status,
                health = health,
                nowMillis = now,
                coolingRemainingMillis = status.plan?.coolingEndAtMillis
                    ?.minus(now)
                    ?.takeIf { it > 0 },
                interceptCount = count,
                clockTampered = runtime.isClockTampered,
            )
        } catch (t: Throwable) {
            _state.update {
                it.copy(loading = false, error = t.message ?: "读取状态失败")
            }
        }
    }

    companion object {
        private const val HEALTH_REFRESH_MS = 60_000L

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel() }
        }
    }
}
