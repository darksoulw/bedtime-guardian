package com.bedtimeguardian.core.service.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.service.GuardScheduler
import com.bedtimeguardian.core.service.GuardService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GuardAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM) return
        val type = AlarmTypeParser.parse(intent.getStringExtra(EXTRA_ALARM_TYPE))
        // 把刚投递的类型告诉服务：它重排闹钟时不能再补发这次提醒，否则会自激发。
        GuardService.start(context, deliveredType = type)

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val plan = AppGraph.planRepository.getPlan()
                Log.d("GuardAlarm", "receive type=$type planState=${plan?.state}")
                if (type != null && plan != null) {
                    try {
                        com.bedtimeguardian.core.service.ReminderDispatcher(context).dispatch(type, plan)
                    } catch (t: Throwable) {
                        Log.e("GuardAlarm", "dispatch failed for $type", t)
                    }
                }
                if (plan != null && plan.state in ACTIVE_STATES) {
                    // 本次投递刚处理完，禁止补发同一批已过期提醒。
                    GuardScheduler(context, AppGraph.timeProvider)
                        .scheduleFor(plan, allowRecovery = false)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ALARM = "com.bedtimeguardian.action.GUARD_ALARM"
        const val EXTRA_ALARM_TYPE = "alarm_type"
        private val ACTIVE_STATES = setOf(
            PlanState.COOLING,
            PlanState.PENDING,
            PlanState.LOCKED,
            PlanState.DEGRADED,
        )
    }
}

class SystemEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (!SystemEventRouter.shouldHandle(action)) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SystemEventRouter.tamperTypeFor(action)?.let { tamperType ->
                    AppGraph.tamperRepository.record(
                        type = tamperType,
                        detectedAt = AppGraph.timeProvider.wallClockMillis(),
                        detail = action,
                    )
                }

                val plan = AppGraph.planRepository.getPlan()
                // 即使计划已结束，也要重排下一晚的闹钟（重启/覆盖安装后尤其重要）。
                if (plan != null && plan.state != PlanState.NONE) {
                    GuardScheduler(context, AppGraph.timeProvider).scheduleFor(plan)
                }
                val shouldRun = plan != null && plan.state in ACTIVE_STATES
                if (shouldRun) {
                    GuardService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val ACTIVE_STATES = setOf(
            PlanState.COOLING,
            PlanState.PENDING,
            PlanState.LOCKED,
            PlanState.DEGRADED,
        )
    }
}
