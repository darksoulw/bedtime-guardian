package com.bedtimeguardian.ui.addapps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bedtimeguardian.core.block.apps.InstalledApp
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.plan.AddManagedAppsResult
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.service.GuardService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppWindow(
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
)

data class AddManagedAppsUiState(
    val loading: Boolean = true,
    val locked: Boolean = false,
    val apps: List<InstalledApp> = emptyList(),
    /** 当前计划已受管的应用，锁定中不可取消。 */
    val managedPackages: Set<String> = emptySet(),
    val selectedPackages: Set<String> = emptySet(),
    /** 每个应用的自定义时段；不存在表示跟随计划时段。 */
    val windows: Map<String, AppWindow> = emptyMap(),
    /** 进入页面时的时段配置，用于判断是否有改动。 */
    val originalWindows: Map<String, AppWindow> = emptyMap(),
    val planStartMinute: Int? = null,
    val planEndMinute: Int? = null,
    val search: String = "",
    val saving: Boolean = false,
    val error: String? = null,
    val completed: Boolean = false,
) {
    val managedCount: Int get() = managedPackages.size
    val remainingSlots: Int get() = (Plan.MAX_MANAGED_APPS - managedCount).coerceAtLeast(0)

    fun canSelect(packageName: String): Boolean = packageName !in managedPackages

    val hasChanges: Boolean
        get() = selectedPackages.isNotEmpty() || windows != originalWindows
}

class AddManagedAppsViewModel : ViewModel() {

    private val runtime = GuardGraph.current
    private val _state = MutableStateFlow(AddManagedAppsUiState())
    val state: StateFlow<AddManagedAppsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { load() }
            _state.value = loaded
        }
    }

    private suspend fun load(): AddManagedAppsUiState {
        val installed = runCatching { runtime.installedApps.loadLaunchableApps() }
            .getOrDefault(emptyList())
        val health = runCatching { runtime.healthMonitor.checkAndRecord() }.getOrNull()
        val status = if (health != null) {
            runCatching { runtime.planCoordinator.refresh(health.capabilities) }.getOrNull()
        } else {
            null
        }
        val plan = status?.plan
        val locked = status?.isLocked == true
        val managed = plan?.managedApps?.map { it.packageName }?.toSet().orEmpty()
        val windows = plan?.managedApps
            ?.mapNotNull { app ->
                val start = app.startMinuteOfDay ?: return@mapNotNull null
                val end = app.endMinuteOfDay ?: return@mapNotNull null
                app.packageName to AppWindow(start, end)
            }
            ?.toMap()
            .orEmpty()
        return AddManagedAppsUiState(
            loading = false,
            locked = locked,
            apps = installed,
            managedPackages = managed,
            windows = windows,
            originalWindows = windows,
            planStartMinute = plan?.startMinuteOfDay,
            planEndMinute = plan?.endMinuteOfDay,
            error = when {
                plan == null -> "当前没有计划"
                !locked -> "当前不在锁定中，无法追加受管应用"
                else -> null
            },
        )
    }

    fun setSearch(value: String) {
        _state.update { it.copy(search = value) }
    }

    fun toggle(packageName: String) {
        val current = _state.value
        if (!current.canSelect(packageName)) return
        if (packageName in current.selectedPackages) {
            _state.update {
                it.copy(
                    selectedPackages = it.selectedPackages - packageName,
                    windows = it.windows - packageName,
                    error = null,
                )
            }
            return
        }
        if (current.selectedPackages.size >= current.remainingSlots) {
            _state.update { it.copy(error = "受管应用最多 ${Plan.MAX_MANAGED_APPS} 个，已没有空位") }
            return
        }
        _state.update {
            it.copy(selectedPackages = it.selectedPackages + packageName, error = null)
        }
    }

    fun setWindow(packageName: String, startMinuteOfDay: Int, endMinuteOfDay: Int) {
        if (startMinuteOfDay == endMinuteOfDay) {
            _state.update { it.copy(error = "开始与结束时间不能相同") }
            return
        }
        // 允许超出计划时段：追加成功后锁定时段会延长到最晚结束时间。
        _state.update {
            it.copy(
                windows = it.windows + (packageName to AppWindow(startMinuteOfDay, endMinuteOfDay)),
                error = null,
            )
        }
    }

    fun clearWindow(packageName: String) {
        _state.update { it.copy(windows = it.windows - packageName, error = null) }
        if (packageName in _state.value.managedPackages) persistWindow(packageName)
    }

    /** 已受管应用的时段修改立即生效，不必再点保存。 */
    private fun persistWindow(packageName: String) {
        viewModelScope.launch {
            val window = _state.value.windows[packageName]
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val health = runtime.healthMonitor.checkAndRecord()
                    runtime.planCoordinator.setAppWindowDuringLock(
                        packageName = packageName,
                        startMinuteOfDay = window?.startMinuteOfDay,
                        endMinuteOfDay = window?.endMinuteOfDay,
                        capabilities = health.capabilities,
                    )
                }.getOrElse { AddManagedAppsResult.Invalid(it.message ?: "保存失败，请重试") }
            }
            when (result) {
                is AddManagedAppsResult.Success -> _state.update {
                    it.copy(
                        originalWindows = if (window == null) {
                            it.originalWindows - packageName
                        } else {
                            it.originalWindows + (packageName to window)
                        },
                        error = null,
                    )
                }
                is AddManagedAppsResult.Invalid -> _state.update {
                    it.copy(error = result.message)
                }
            }
        }
    }

    fun save() {
        val current = _state.value
        if (current.saving || !current.hasChanges) return
        if (!current.locked) {
            _state.update { it.copy(error = "当前不在锁定中，无法追加受管应用") }
            return
        }
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val newApps = current.apps
                .filter { it.packageName in current.selectedPackages }
                .map {
                    val window = current.windows[it.packageName]
                    ManagedApp(
                        packageName = it.packageName,
                        label = it.label,
                        startMinuteOfDay = window?.startMinuteOfDay,
                        endMinuteOfDay = window?.endMinuteOfDay,
                    )
                }
            val changedManaged = current.managedPackages.filter {
                current.windows[it] != current.originalWindows[it]
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val health = runtime.healthMonitor.checkAndRecord()
                    changedManaged.forEach { packageName ->
                        val window = current.windows[packageName]
                        val update = runtime.planCoordinator.setAppWindowDuringLock(
                            packageName = packageName,
                            startMinuteOfDay = window?.startMinuteOfDay,
                            endMinuteOfDay = window?.endMinuteOfDay,
                            capabilities = health.capabilities,
                        )
                        if (update is AddManagedAppsResult.Invalid) {
                            return@runCatching update
                        }
                    }
                    if (newApps.isEmpty()) {
                        AddManagedAppsResult.Success(runtime.planCoordinator.refresh(health.capabilities).plan!!)
                    } else {
                        runtime.planCoordinator.addManagedAppsDuringLock(newApps, health.capabilities)
                    }
                }.getOrElse { AddManagedAppsResult.Invalid(it.message ?: "保存失败，请重试") }
            }
            when (result) {
                is AddManagedAppsResult.Success -> {
                    // 时段可能被延长：让守护服务立即按新时段重排闹钟并复核锁定状态。
                    GuardService.start(AppGraph.appContext)
                    _state.update {
                        it.copy(saving = false, completed = true, error = null)
                    }
                }
                is AddManagedAppsResult.Invalid -> _state.update {
                    it.copy(saving = false, error = result.message)
                }
            }
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer { AddManagedAppsViewModel() }
        }
    }
}
