package com.bedtimeguardian.app

import android.app.Application
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.service.GuardScheduler
import com.bedtimeguardian.core.service.GuardService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BedtimeGuardianApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        GuardGraph.init(BuildConfig.COOLING_PERIOD_MS)

        appScope.launch {
            val plan = AppGraph.planRepository.getPlan()
            // 覆盖安装/被系统回收后进程重建：先把下一晚的闹钟补回来，再按需拉起服务。
            plan?.let { GuardScheduler(this@BedtimeGuardianApp, AppGraph.timeProvider).scheduleFor(it) }
            if (plan?.isActiveOrPending == true) {
                GuardService.start(this@BedtimeGuardianApp)
            }
        }
    }
}
