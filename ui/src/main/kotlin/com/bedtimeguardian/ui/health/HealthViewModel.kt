package com.bedtimeguardian.ui.health

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.health.CapabilityChecker
import com.bedtimeguardian.core.block.health.CapabilityId
import com.bedtimeguardian.core.block.health.CapabilityItem
import com.bedtimeguardian.core.block.health.HealthMonitor
import com.bedtimeguardian.core.model.CapabilityValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HealthUiState(
    val items: List<CapabilityItem> = emptyList(),
    val missingCoreLabels: List<String> = emptyList(),
    val checkedAt: Long? = null,
    val loading: Boolean = false,
    /** 用户手动“重新检查”后的结果提示；消费后清空。 */
    val message: String? = null,
)

class HealthViewModel(
    private val monitor: HealthMonitor,
    private val checker: CapabilityChecker,
) : ViewModel() {

    private val _state = MutableStateFlow(HealthUiState())
    val state: StateFlow<HealthUiState> = _state.asStateFlow()

    init {
        refresh(showMessage = false)
    }

    fun refresh(showMessage: Boolean = false) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            val snapshot = monitor.checkAndRecord()
            val message = if (!showMessage) {
                null
            } else if (snapshot.missingCoreLabels.isEmpty()) {
                "检查完成：必需能力全部正常"
            } else {
                "检查完成：缺少 ${snapshot.missingCoreLabels.joinToString("、")}"
            }
            _state.value = HealthUiState(
                items = snapshot.items,
                missingCoreLabels = snapshot.missingCoreLabels,
                checkedAt = snapshot.checkedAt,
                loading = false,
                message = message,
            )
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun settingsIntentFor(id: CapabilityId): Intent? =
        _state.value.items.firstOrNull { it.id == id }?.settingsIntent
            ?: checker.check(id).settingsIntent

    fun statusOf(id: CapabilityId): CapabilityValue =
        _state.value.items.firstOrNull { it.id == id }?.value ?: CapabilityValue.UNKNOWN

    companion object {
        fun factory(monitor: HealthMonitor, checker: CapabilityChecker): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { HealthViewModel(monitor, checker) }
            }
    }
}
