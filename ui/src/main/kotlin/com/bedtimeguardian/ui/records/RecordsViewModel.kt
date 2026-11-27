package com.bedtimeguardian.ui.records

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.records.SessionSummary
import com.bedtimeguardian.core.block.records.SessionSummaryCalculator
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.data.repository.InterceptAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 单次冲关：时间精确到秒，用于记录卡展开后的明细列表。 */
data class RecordEvent(
    val atMillis: Long,
    val label: String,
    val attempt: Int,
)

data class RecordItem(
    /** 会话主键，同一天可能存在多条会话（重建计划/测试），不能再用 planDay 作为列表 key。 */
    val key: String,
    val summary: SessionSummary,
    val topAppLabels: List<String>,
    val startedAtMillis: Long,
    val endedAtMillis: Long?,
    val events: List<RecordEvent> = emptyList(),
)

data class RecordsUiState(
    val loading: Boolean = true,
    val items: List<RecordItem> = emptyList(),
)

class RecordsViewModel : ViewModel() {

    private val _state = MutableStateFlow(RecordsUiState())
    val state: StateFlow<RecordsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val labels = runCatching {
                    GuardGraph.current.installedApps.loadLaunchableApps()
                        .associate { it.packageName to it.label }
                }.getOrDefault(emptyMap())

                val summaries = AppGraph.sessionRepository.getAll()
                    .sortedByDescending { it.id }
                    .map { session ->
                    val events = AppGraph.interceptRepository.listBySession(session.id)
                    val tampers = AppGraph.tamperRepository.listBetween(
                        session.plannedStart,
                        session.plannedEnd + 60_000L,
                    )
                    val guardGap = tampers
                        .filter { it.type == "guard_interrupted" }
                        .mapNotNull { detail ->
                            Regex("gap=(\\d+)min").find(detail.detail)?.groupValues?.get(1)?.toIntOrNull()
                        }
                        .maxOrNull() ?: 0
                    val summary = SessionSummaryCalculator.compute(
                        planDay = session.planDay,
                        plannedStart = session.plannedStart,
                        plannedEnd = session.plannedEnd,
                        actualStart = session.actualStart,
                        actualEnd = session.actualEnd,
                        degraded = session.degraded,
                        interruptMinutes = session.interruptMinutes,
                        events = events,
                        tamperTypes = tampers.map { it.type },
                        guardInterruptMinutes = guardGap,
                    )
                    // 冲关明细：按时间排序的成功拦截事件，序号即第 N 次冲关。
                    val blockedEvents = events
                        .filter { it.action == InterceptAction.BLOCKED.code }
                        .sortedBy { it.detectedAt }
                        .mapIndexed { index, event ->
                            RecordEvent(
                                atMillis = event.detectedAt,
                                label = labels[event.packageName] ?: event.packageName,
                                attempt = index + 1,
                            )
                        }
                    RecordItem(
                        key = "session-${session.id}",
                        summary = summary,
                        topAppLabels = summary.topApps.map { labels[it.packageName] ?: it.packageName },
                        startedAtMillis = session.actualStart ?: session.plannedStart,
                        endedAtMillis = session.actualEnd,
                        events = blockedEvents,
                    )
                }
                summaries
            }
            _state.value = RecordsUiState(loading = false, items = items)
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { RecordsViewModel() }
        }
    }
}
