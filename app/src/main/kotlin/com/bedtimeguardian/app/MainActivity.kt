package com.bedtimeguardian.app

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.data.settings.AppSettings
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.RepeatMode
import com.bedtimeguardian.core.service.AppVisibility
import com.bedtimeguardian.core.service.GuardAlarmType
import com.bedtimeguardian.core.service.GuardService
import com.bedtimeguardian.core.service.ReminderDispatcher
import com.bedtimeguardian.ui.AppRoot
import com.bedtimeguardian.ui.theme.BedtimeGuardianTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by AppGraph.settingsRepository.settings.collectAsState(initial = AppSettings())
            val darkTheme = settings.theme != "light"
            SideEffect {
                // 让状态栏/导航栏区域跟随应用主题，避免白天模式下顶部仍是深色条。
                window.setBackgroundDrawable(
                    ColorDrawable(if (darkTheme) 0xFF0B0E14.toInt() else 0xFFF4F5F7.toInt()),
                )
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            BedtimeGuardianTheme(darkTheme = darkTheme) {
                AppRoot()
            }
        }
        handleDebugIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDebugIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        AppVisibility.isForeground = true
        lifecycleScope.launch(Dispatchers.IO) {
            AppGraph.settingsRepository.setLastAppForegroundAt(System.currentTimeMillis())
        }
    }

    override fun onStop() {
        AppVisibility.isForeground = false
        super.onStop()
    }

    /** 仅 debug 构建：用于真机手工触发提醒 / 清除计划，release 不生效。 */
    private fun handleDebugIntent(intent: Intent?) {
        if (!BuildConfig.DEBUG) return
        if (intent?.getBooleanExtra(EXTRA_DEBUG_CLEAR_PLAN, false) == true) {
            // 调试用：锁定中直接删除计划并停止守护服务，便于反复联调。
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { AppGraph.planRepository.deletePlan() }
                stopService(Intent(this@MainActivity, GuardService::class.java))
            }
            return
        }
        if (intent?.getBooleanExtra(EXTRA_DEBUG_CREATE_PLAN, false) == true) {
            createDebugPlan(intent)
            return
        }
        val typeName = intent?.getStringExtra(EXTRA_DEBUG_REMINDER) ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val type = runCatching { GuardAlarmType.valueOf(typeName) }.getOrNull() ?: return@launch
            val plan = AppGraph.planRepository.getPlan() ?: return@launch
            runCatching { ReminderDispatcher(this@MainActivity).dispatch(type, plan) }
                .onFailure { Log.e("GuardAlarm", "debug dispatch failed for $type", it) }
        }
    }

    /**
     * 仅 debug 构建：一条 adb 命令创建“N 秒后生效、持续 M 分钟”的计划，
     * 便于反复验证“用户已经在受管应用里，到点是否会被锁定”等真机场景。
     */
    private fun createDebugPlan(intent: Intent) {
        val startInSec = intent.getIntExtra(EXTRA_DEBUG_START_IN_SEC, 90).coerceIn(10, 3_600)
        val durationMin = intent.getIntExtra(EXTRA_DEBUG_DURATION_MIN, 5).coerceIn(1, 600)
        val appsSpec = intent.getStringExtra(EXTRA_DEBUG_APPS) ?: "tv.danmaku.bili:哔哩哔哩"
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                AppGraph.planRepository.deletePlan()
                stopService(Intent(this@MainActivity, GuardService::class.java))
                val zone = AppGraph.timeProvider.zoneId()
                val startAt = ZonedDateTime.now(zone).plusSeconds(startInSec.toLong())
                val startMinute = startAt.hour * 60 + startAt.minute
                var endMinute = (startMinute + durationMin) % 1_440
                if (endMinute == startMinute) endMinute = (startMinute + 1) % 1_440
                val apps = appsSpec.split(',').mapNotNull { entry ->
                    val packageName = entry.substringBefore(':').trim()
                    if (packageName.isEmpty()) {
                        null
                    } else {
                        ManagedApp(
                            packageName = packageName,
                            label = entry.substringAfter(':', "").trim().ifEmpty { packageName },
                        )
                    }
                }
                val repeatMode = if (intent.getBooleanExtra(EXTRA_DEBUG_REPEAT_ONCE, false)) {
                    RepeatMode.ONCE
                } else {
                    RepeatMode.DAILY
                }
                val result = GuardGraph.current.planCoordinator.createPlan(
                    startMinuteOfDay = startMinute,
                    endMinuteOfDay = endMinute,
                    remindLeadMinutes = 0,
                    graceMinutes = 0,
                    apps = apps,
                    repeatMode = repeatMode,
                )
                Log.i("GuardDebug", "debug plan $startMinute..$endMinute apps=$appsSpec result=$result")
                GuardService.start(this@MainActivity)
            }.onFailure { Log.e("GuardDebug", "debug plan failed", it) }
        }
    }

    private companion object {
        const val EXTRA_DEBUG_REMINDER = "debug_dispatch_reminder"
        const val EXTRA_DEBUG_CLEAR_PLAN = "debug_clear_plan"
        const val EXTRA_DEBUG_CREATE_PLAN = "debug_create_plan"
        const val EXTRA_DEBUG_START_IN_SEC = "debug_start_in_sec"
        const val EXTRA_DEBUG_DURATION_MIN = "debug_duration_min"
        const val EXTRA_DEBUG_APPS = "debug_apps"
        const val EXTRA_DEBUG_REPEAT_ONCE = "debug_repeat_once"
    }
}
