package com.bedtimeguardian.ui.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.apps.InstalledApp
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.plan.CreatePlanResult
import com.bedtimeguardian.core.block.plan.PlanEditPolicy
import com.bedtimeguardian.core.block.plan.SavePlanResult
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.RepeatMode
import com.bedtimeguardian.core.service.GuardScheduler
import com.bedtimeguardian.core.service.GuardService
import com.bedtimeguardian.core.time.PlanTimeCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CreatePlanUiState(
    val step: Int = 0,
    val startMinuteOfDay: Int = 23 * 60 + 30,
    val endMinuteOfDay: Int = 7 * 60,
    val remindLeadMinutes: Int = 30,
    val graceMinutes: Int = 0,
    val apps: List<InstalledApp> = emptyList(),
    val search: String = "",
    val selectedPackages: Set<String> = emptySet(),
    val agreed: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val completed: Boolean = false,
    val editing: Boolean = false,
    val consequenceCountdown: Int = 3,
    val tightenOnly: Boolean = false,
    val loading: Boolean = true,
    val repeatMode: RepeatMode = RepeatMode.DAILY,
    /** 单次计划的目标日期提示，例如“11月28日”。 */
    val singleDateHint: String? = null,
)

class CreatePlanViewModel(private val editing: Boolean) : ViewModel() {

    private val runtime = GuardGraph.current
    private val _state = MutableStateFlow(CreatePlanUiState(editing = editing))
    val state: StateFlow<CreatePlanUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val installed = withContext(Dispatchers.IO) {
                runtime.installedApps.loadLaunchableApps()
            }
            val plan = if (editing) AppGraph.planRepository.getPlan() else null
            val merged = mergeWithPlanApps(installed, plan)
            _state.update { current ->
                current.copy(
                    apps = merged,
                    loading = false,
                    startMinuteOfDay = plan?.startMinuteOfDay ?: current.startMinuteOfDay,
                    endMinuteOfDay = plan?.endMinuteOfDay ?: current.endMinuteOfDay,
                    remindLeadMinutes = plan?.remindLeadMinutes ?: current.remindLeadMinutes,
                    graceMinutes = plan?.graceMinutes ?: current.graceMinutes,
                    selectedPackages = plan?.managedApps?.map { it.packageName }?.toSet()
                        ?: current.selectedPackages,
                    repeatMode = plan?.repeatMode ?: current.repeatMode,
                )
            }
            refreshSingleDateHint()
        }
    }

    fun setRepeatMode(mode: RepeatMode) {
        _state.update { it.copy(repeatMode = mode, error = null) }
        refreshSingleDateHint()
    }

    /** 单次计划的目标日期：开始时刻未到算今天，否则算明天（与闹钟的“下一次响铃”一致）。 */
    private fun refreshSingleDateHint() {
        val current = _state.value
        if (current.repeatMode != RepeatMode.ONCE) {
            _state.update { it.copy(singleDateHint = null) }
            return
        }
        val hint = runCatching {
            val now = AppGraph.timeProvider.now()
            val zone = AppGraph.timeProvider.zoneId()
            val today = now.atZone(zone).toLocalDate()
            val window = PlanTimeCalculator.windowForDate(
                date = today,
                startMinuteOfDay = current.startMinuteOfDay,
                endMinuteOfDay = current.endMinuteOfDay,
                zone = zone,
            )
            val date = if (window.start.isAfter(now)) today else today.plusDays(1)
            date.format(java.time.format.DateTimeFormatter.ofPattern("M月d日"))
        }.getOrNull()
        _state.update { it.copy(singleDateHint = hint) }
    }

    private fun mergeWithPlanApps(
        installed: List<InstalledApp>,
        plan: Plan?,
    ): List<InstalledApp> {
        if (plan == null) return installed
        val installedPackages = installed.map { it.packageName }.toSet()
        val missing = plan.managedApps
            .filter { it.packageName !in installedPackages }
            .map { InstalledApp(it.packageName, "${it.label}（未安装）") }
        return (installed + missing).sortedBy { it.label }
    }

    fun next() {
        val current = _state.value
        when (current.step) {
            0 -> {
                if (!PlanTimeCalculator.isValidLockWindow(current.startMinuteOfDay, current.endMinuteOfDay)) {
                    setError("开始与结束时间不能相同（最短 1 分钟）")
                    return
                }
            }
            1 -> {
                if (current.selectedPackages.size !in 1..10) {
                    setError("请选择 1–10 个受管应用")
                    return
                }
            }
            2 -> Unit
            3 -> {
                if (current.consequenceCountdown > 0) {
                    setError("请阅读完后果说明")
                    return
                }
            }
            else -> return
        }
        val nextStep = current.step + 1
        _state.update { it.copy(step = nextStep, error = null) }
        if (nextStep == 3) startConsequenceTimer()
    }

    fun back() {
        if (_state.value.step > 0) {
            _state.update { it.copy(step = it.step - 1, error = null) }
        }
    }

    fun setStartMinute(minuteOfDay: Int) {
        _state.update { it.copy(startMinuteOfDay = normalize(minuteOfDay), error = null) }
        refreshSingleDateHint()
    }

    fun setEndMinute(minuteOfDay: Int) {
        _state.update { it.copy(endMinuteOfDay = normalize(minuteOfDay), error = null) }
        refreshSingleDateHint()
    }

    fun applyTemplate(start: Int, end: Int) {
        _state.update {
            it.copy(startMinuteOfDay = start, endMinuteOfDay = end, error = null)
        }
        refreshSingleDateHint()
    }

    /** 快捷设置：2 分钟后生效、持续 [durationMinutes] 分钟，无提前提醒、无宽限。 */
    fun applyQuickPlan(durationMinutes: Int) {
        val now = AppGraph.timeProvider.now().atZone(AppGraph.timeProvider.zoneId())
        val start = (now.hour * 60 + now.minute + 2) % 1440
        val end = (start + durationMinutes) % 1440
        _state.update {
            it.copy(
                startMinuteOfDay = start,
                endMinuteOfDay = end,
                remindLeadMinutes = 0,
                graceMinutes = 0,
                error = null,
            )
        }
        refreshSingleDateHint()
    }

    fun setSearch(query: String) = _state.update { it.copy(search = query) }

    fun togglePackage(packageName: String) {
        val current = _state.value
        val selected = current.selectedPackages
        if (packageName in selected) {
            _state.update { it.copy(selectedPackages = selected - packageName, error = null) }
        } else {
            if (selected.size >= Plan.MAX_MANAGED_APPS) {
                setError("最多选择 10 个应用")
                return
            }
            _state.update { it.copy(selectedPackages = selected + packageName, error = null) }
        }
    }

    fun setRemindLead(minutes: Int) = _state.update { it.copy(remindLeadMinutes = minutes) }

    fun setGrace(minutes: Int) = _state.update { it.copy(graceMinutes = minutes) }

    fun setAgreed(agreed: Boolean) = _state.update { it.copy(agreed = agreed, error = null) }

    fun save() {
        val current = _state.value
        if (current.saving) return
        if (!current.agreed) {
            setError("请先勾选知情声明")
            return
        }
        val apps = current.apps
            .filter { it.packageName in current.selectedPackages }
            .map { ManagedApp(it.packageName, it.label) }

        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                if (runtime.isClockTampered) {
                    _state.update {
                        it.copy(saving = false, error = "系统时间异常，请先恢复自动时间")
                    }
                    return@launch
                }
                val health = runtime.healthMonitor.checkAndRecord()
                if (editing) {
                    val result = runtime.planCoordinator.saveEditedPlan(
                        draft = PlanEditPolicy.Draft(
                            startMinuteOfDay = current.startMinuteOfDay,
                            endMinuteOfDay = current.endMinuteOfDay,
                            remindLeadMinutes = current.remindLeadMinutes,
                            graceMinutes = current.graceMinutes,
                            managedApps = apps,
                            repeatMode = current.repeatMode,
                        ),
                        capabilities = health.capabilities,
                    )
                    when (result) {
                        is SavePlanResult.Success -> {
                            GuardScheduler(AppGraph.appContext, AppGraph.timeProvider)
                                .scheduleFor(result.plan)
                            GuardService.start(AppGraph.appContext)
                            _state.update {
                                it.copy(saving = false, completed = true, tightenOnly = result.tightenOnly)
                            }
                        }
                        is SavePlanResult.Invalid -> _state.update {
                            it.copy(saving = false, error = result.message)
                        }
                    }
                } else {
                    val result = runtime.planCoordinator.createPlan(
                        startMinuteOfDay = current.startMinuteOfDay,
                        endMinuteOfDay = current.endMinuteOfDay,
                        remindLeadMinutes = current.remindLeadMinutes,
                        graceMinutes = current.graceMinutes,
                        apps = apps,
                        repeatMode = current.repeatMode,
                    )
                    when (result) {
                        is CreatePlanResult.Success -> {
                            GuardScheduler(AppGraph.appContext, AppGraph.timeProvider)
                                .scheduleFor(result.plan)
                            GuardService.start(AppGraph.appContext)
                            _state.update {
                                it.copy(saving = false, completed = true)
                            }
                        }
                        is CreatePlanResult.Invalid -> _state.update {
                            it.copy(saving = false, error = result.message)
                        }
                        CreatePlanResult.ExistingPlan -> _state.update {
                            it.copy(saving = false, error = "当前已有计划，请先结束或删除")
                        }
                    }
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(saving = false, error = t.message ?: "保存失败")
                }
            }
        }
    }

    fun selectedApps(): List<InstalledApp> =
        _state.value.apps.filter { it.packageName in _state.value.selectedPackages }

    private fun startConsequenceTimer() {
        _state.update { it.copy(consequenceCountdown = 3) }
        viewModelScope.launch {
            for (remaining in 3 downTo 1) {
                _state.update { it.copy(consequenceCountdown = remaining) }
                delay(1_000L)
            }
            _state.update { it.copy(consequenceCountdown = 0) }
        }
    }

    private fun setError(message: String) = _state.update { it.copy(error = message) }

    private fun normalize(minuteOfDay: Int): Int {
        return ((minuteOfDay % 1440) + 1440) % 1440
    }

    companion object {
        fun factory(editing: Boolean): ViewModelProvider.Factory = viewModelFactory {
            initializer { CreatePlanViewModel(editing) }
        }
    }
}
