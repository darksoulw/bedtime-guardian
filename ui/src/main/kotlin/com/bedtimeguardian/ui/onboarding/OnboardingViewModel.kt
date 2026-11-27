package com.bedtimeguardian.ui.onboarding

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.health.CapabilityId
import com.bedtimeguardian.core.block.health.CapabilityItem
import com.bedtimeguardian.core.data.di.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingUiState(
    val page: Int = 0,
    val wizard: Boolean = false,
    val items: List<CapabilityItem> = emptyList(),
    val completed: Boolean = false,
    val backgroundSurvivalDone: Boolean = false,
)

class OnboardingViewModel : ViewModel() {

    private val checker = GuardGraph.current.capabilityChecker
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    init {
        refreshPermissions()
        viewModelScope.launch {
            val saved = AppGraph.settingsRepository.settings.first()
            _state.update {
                it.copy(
                    page = saved.onboardingStep.coerceIn(0, VALUE_PAGE_COUNT - 1),
                    wizard = saved.onboardingWizard,
                    backgroundSurvivalDone = saved.backgroundSurvivalConfirmed,
                )
            }
        }
    }

    fun next() {
        val current = _state.value
        if (current.wizard) return
        if (current.page < VALUE_PAGE_COUNT - 1) {
            val page = current.page + 1
            _state.update { it.copy(page = page) }
            persist(page, wizard = false)
        } else {
            _state.update { it.copy(wizard = true) }
            persist(current.page, wizard = true)
            refreshPermissions()
        }
    }

    fun skipValues() {
        _state.update { it.copy(wizard = true) }
        persist(_state.value.page, wizard = true)
        refreshPermissions()
    }

    fun refreshPermissions() {
        _state.update { it.copy(items = checker.checkAll()) }
    }

    fun settingsIntentFor(id: CapabilityId): Intent? =
        _state.value.items.firstOrNull { it.id == id }?.settingsIntent
            ?: checker.check(id).settingsIntent

    /** 打开本应用的系统详情页，用户可继续进入「耗电详情 → 启动管理」。 */
    fun appDetailsIntent(): Intent? = runCatching {
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${AppGraph.appContext.packageName}"),
        )
    }.getOrNull()

    fun confirmBackgroundSurvival() {
        viewModelScope.launch {
            AppGraph.settingsRepository.setBackgroundSurvivalConfirmed(true)
            _state.update { it.copy(backgroundSurvivalDone = true) }
        }
    }

    fun complete() {
        viewModelScope.launch {
            AppGraph.settingsRepository.setOnboardingDone(true)
            AppGraph.settingsRepository.resetOnboardingProgress()
            _state.update { it.copy(completed = true) }
        }
    }

    private fun persist(step: Int, wizard: Boolean) {
        viewModelScope.launch {
            AppGraph.settingsRepository.setOnboardingProgress(step, wizard)
        }
    }

    companion object {
        const val VALUE_PAGE_COUNT = 3

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { OnboardingViewModel() }
        }
    }
}
