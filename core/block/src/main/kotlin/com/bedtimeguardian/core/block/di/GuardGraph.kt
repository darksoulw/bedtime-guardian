package com.bedtimeguardian.core.block.di

import com.bedtimeguardian.core.block.apps.InstalledAppsSource
import com.bedtimeguardian.core.block.apps.PackageManagerInstalledAppsSource
import com.bedtimeguardian.core.block.health.AndroidCapabilityChecker
import com.bedtimeguardian.core.block.health.CapabilityChecker
import com.bedtimeguardian.core.block.health.GuardStatusResolver
import com.bedtimeguardian.core.block.health.HealthMonitor
import com.bedtimeguardian.core.block.plan.PlanCoordinator
import com.bedtimeguardian.core.block.tamper.TamperAwareTimeProvider
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.model.PlanStateMachine

/**
 * 拦截与计划相关的运行时依赖。由 Application 在 AppGraph 初始化后调用 init。
 */
class GuardRuntime(
    val coolingPeriodMillis: Long,
) {
    private val context = AppGraph.appContext
    private val tamperAwareTime = TamperAwareTimeProvider(AppGraph.timeProvider)
    val timeProvider = tamperAwareTime
    val tamperSignal = tamperAwareTime.tamperSignal

    val isClockTampered: Boolean
        get() = tamperAwareTime.isTampered()

    fun acknowledgeTamperSignal() = tamperAwareTime.acknowledgeSignal()

    val stateMachine = PlanStateMachine(timeProvider)
    val capabilityChecker: CapabilityChecker = AndroidCapabilityChecker(context)
    val healthMonitor = HealthMonitor(
        checker = capabilityChecker,
        healthRepository = AppGraph.healthRepository,
        tamperRepository = AppGraph.tamperRepository,
        timeProvider = timeProvider,
    )
    val statusResolver = GuardStatusResolver(stateMachine, timeProvider)
    val planCoordinator = PlanCoordinator(
        planRepository = AppGraph.planRepository,
        snapshotRepository = AppGraph.snapshotRepository,
        sessionRepository = AppGraph.sessionRepository,
        tamperRepository = AppGraph.tamperRepository,
        stateMachine = stateMachine,
        timeProvider = timeProvider,
        coolingPeriodMillis = coolingPeriodMillis,
    )
    val installedApps: InstalledAppsSource = PackageManagerInstalledAppsSource(context)
}

object GuardGraph {
    private var runtime: GuardRuntime? = null

    val current: GuardRuntime
        get() = requireNotNull(runtime) { "GuardGraph.init must be called in Application.onCreate" }

    fun init(coolingPeriodMillis: Long) {
        if (runtime == null) {
            runtime = GuardRuntime(coolingPeriodMillis)
        }
    }
}
