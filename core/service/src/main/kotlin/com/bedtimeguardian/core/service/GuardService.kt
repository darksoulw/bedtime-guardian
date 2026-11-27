package com.bedtimeguardian.core.service

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bedtimeguardian.core.block.detection.ForegroundEvent
import com.bedtimeguardian.core.block.detection.ForegroundPoller
import com.bedtimeguardian.core.block.detection.UsageStatsForegroundEventSource
import com.bedtimeguardian.core.block.di.GuardGraph
import com.bedtimeguardian.core.block.health.GuardStatus
import com.bedtimeguardian.core.block.health.HealthSnapshot
import com.bedtimeguardian.core.block.interception.InterceptDecider
import com.bedtimeguardian.core.block.interception.InterceptDecision
import com.bedtimeguardian.core.block.overlay.AccessibilityForegroundBus
import com.bedtimeguardian.core.block.overlay.LockOverlayController
import com.bedtimeguardian.core.block.overlay.OverlayParams
import com.bedtimeguardian.core.block.overlay.OverlayUnavailableException
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.data.repository.InterceptAction
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.InterceptDedupe
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.core.service.notifications.GuardNotifier
import com.bedtimeguardian.core.service.notifications.NotificationChannels
import com.bedtimeguardian.core.service.worker.HeartbeatScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

class GuardService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var notifier: GuardNotifier
    private var lowBattery = false

    private lateinit var poller: ForegroundPoller
    private lateinit var decider: InterceptDecider
    private lateinit var overlay: LockOverlayController
    private val dedupe = InterceptDedupe()

    private var lastStatus: GuardStatus? = null
    private var pollStalledRecorded = false
    private val pollMutex = Mutex()

    private var lastForegroundPackage: String? = null
    private var lastForegroundManaged = false
    private var lastRecoveryAt = 0L
    private var wasLocked = false
    private var lastForegroundAuditAt = 0L
    private var lastIdlePollAt = 0L

    /** 用户点“返回桌面”的时刻；早于该时刻的前台事件不再触发重挂，避免刚回桌面又被盖住。 */
    private val homeRequestWatermark = java.util.concurrent.atomic.AtomicLong(0L)
    private var appliedHomeWatermark = 0L
    private val transientPackages = setOf(
        "com.android.systemui",
        "com.android.permissioncontroller",
        "android",
    )

    private var vibrateEnabled = true

    /**
     * 仅 debug 包输出诊断日志，便于真机排查拦截链路；release 静默。
     * 必须 lazy：字段初始化发生在 Service.attach() 之前，那时 applicationInfo 还是 null。
     */
    private val debugBuild: Boolean by lazy {
        runCatching {
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }.getOrDefault(false)
    }

    /**
     * 真机诊断日志。MagicOS 关闭了 adb logcat 读取（main/system 缓冲区 0 B readable），
     * 因此 debug 包同时写入 files/guard_debug.log，可用 `run-as com.bedtimeguardian cat` 查看。
     */
    private fun log(message: String) {
        if (!debugBuild) return
        Log.i(LOG_TAG, message)
        runCatching {
            val file = java.io.File(filesDir, DEBUG_LOG_NAME)
            if (file.length() > DEBUG_LOG_MAX_BYTES) file.writeText("")
            val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.CHINA)
                .format(java.util.Date())
            file.appendText("$stamp $message\n")
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            lowBattery = !plugged && level * 100 / scale < 15
            GuardRuntimeState.setLowBattery(lowBattery)
            lastStatus?.let(::updateOngoingNotification)
        }
    }

    private var accessibilityListener: ((String) -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        log("service onCreate")
        NotificationChannels.ensure(this)
        notifier = GuardNotifier(this)
        startInForeground(notifier.ongoing("早睡守卫守护中", "正在检查锁定计划"))
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        HeartbeatScheduler.schedule(this)

        val runtime = GuardGraph.current
        poller = ForegroundPoller(
            source = UsageStatsForegroundEventSource(this),
            timeProvider = AppGraph.timeProvider,
            isScreenInteractive = {
                (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true
            },
        )
        decider = InterceptDecider(
            snapshotRepository = AppGraph.snapshotRepository,
            sessionRepository = AppGraph.sessionRepository,
            interceptRepository = AppGraph.interceptRepository,
            dedupe = dedupe,
            timeProvider = AppGraph.timeProvider,
        )
        overlay = LockOverlayController(
            context = this,
            onHomeRequested = {
                homeRequestWatermark.set(AppGraph.timeProvider.wallClockMillis())
            },
        )
        accessibilityListener = { _: String ->
            scope.launch { pollOnceIfLocked() }
            Unit
        }.also { AccessibilityForegroundBus.addListener(it) }

        scope.launch {
            runCatching {
                AppGraph.heartbeatRepository.record(
                    AppGraph.timeProvider.wallClockMillis(),
                    "service_start",
                )
            }
        }
        scope.launch { guardLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 由闹钟拉起时带上刚投递的类型：这类启动不做“补发过期提醒”，否则会与闹钟重排形成循环。
        val delivered = intent?.getStringExtra(EXTRA_DELIVERED_ALARM)
            ?.let { name -> runCatching { GuardAlarmType.valueOf(name) }.getOrNull() }
        log("service onStartCommand delivered=$delivered")
        startInForeground(notifier.ongoing("早睡守卫守护中", "正在同步计划状态"))
        scope.launch { refreshAndSchedule(allowRecovery = delivered == null) }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 用户从最近任务划掉应用时，部分 ROM 会直接杀进程并跳过 START_STICKY。
     * 这里补一个几秒后的闹钟把服务拉回来，避免“划掉即解除拦截”。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        log("onTaskRemoved plan=${lastStatus?.plan != null} state=${lastStatus?.effectiveState}")
        if (lastStatus?.plan != null) {
            runCatching { GuardScheduler(this, AppGraph.timeProvider).scheduleQuickRestart() }
            scope.launch {
                runCatching {
                    AppGraph.tamperRepository.record(
                        type = "task_removed",
                        detectedAt = AppGraph.timeProvider.wallClockMillis(),
                        detail = "recents swipe while guard active",
                    )
                }
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        log("service onDestroy")
        runCatching { unregisterReceiver(batteryReceiver) }
        accessibilityListener?.let(AccessibilityForegroundBus::removeListener)
        runCatching { overlay.hideNow() }
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun guardLoop() {
        var health: HealthSnapshot? = null
        var capabilities = CapabilityState()
        var lastCheckedAt = 0L
        var status: GuardStatus? = null
        var lastStatusAt = 0L
        var lastLoggedState: PlanState? = null

        while (scope.isActive) {
            try {
                val now = AppGraph.timeProvider.wallClockMillis()
                if (health == null || now - lastCheckedAt >= HEALTH_INTERVAL_MS) {
                    health = GuardGraph.current.healthMonitor.checkAndRecord()
                    capabilities = health.capabilities
                    vibrateEnabled = runCatching {
                        AppGraph.settingsRepository.settings.first().vibrate
                    }.getOrDefault(true)
                    lastCheckedAt = now
                }
                // 接近计划开始/结束时刻时缩短刷新周期，保证到点后 1 秒内进入锁定或解锁。
                val untilStart = status?.plan?.let { millisUntilWindowStart(it) }
                val untilEnd = status?.lockWindow?.end?.toEpochMilli()?.minus(now)
                val nearBoundary =
                    (untilStart != null && untilStart <= NEAR_START_MS) ||
                        (untilEnd != null && untilEnd <= NEAR_START_MS)
                val refreshInterval = if (nearBoundary) {
                    NEAR_START_REFRESH_MS
                } else {
                    STATUS_REFRESH_MS
                }
                if (status == null || now - lastStatusAt >= refreshInterval) {
                    status = GuardGraph.current.planCoordinator.refresh(capabilities)
                    lastStatus = status
                    if (status.effectiveState != lastLoggedState) {
                        lastLoggedState = status.effectiveState
                        log(
                            "state=${status.effectiveState} window=${status.lockWindow?.start}..${status.lockWindow?.end} " +
                                "planDay=${status.planDayKey} canCover=${capabilities.canCover}",
                        )
                    }
                    updateOngoingNotification(status)
                    GuardGraph.current.tamperSignal.value?.let { detectedAt ->
                        runCatching {
                            AppGraph.tamperRepository.record(
                                "clock_tamper",
                                detectedAt,
                                "wall clock deviated from monotonic clock",
                            )
                        }
                        GuardGraph.current.acknowledgeTamperSignal()
                    }
                    if (!status.isLocked) {
                        overlay.hide()
                        // 不重置 poller：保留最近一次真实前台事件，到点审计直接用缓存，
                        // 避免只能依赖“回溯 6 小时”的兜底查询（曾把已在使用的应用判成桌面）。
                        dedupe.reset()
                        pollStalledRecorded = false
                        lastForegroundManaged = false
                    }
                    lastStatusAt = now
                }

                val currentStatus = status ?: continue
                // 没有锁定中的守卫时不留常驻服务：用户可正常从最近任务划掉应用。
                if (currentStatus.plan == null || currentStatus.effectiveState == PlanState.ENDED_EDITABLE) {
                    log("stopSelf plan=${currentStatus.plan != null} state=${currentStatus.effectiveState}")
                    currentStatus.plan?.let {
                        runCatching { GuardScheduler(this, AppGraph.timeProvider).scheduleFor(it) }
                    }
                    runCatching { overlay.hide() }
                    stopSelf()
                    return
                }
                if (currentStatus.isLocked) {
                    val justLocked = !wasLocked
                    wasLocked = true
                    if (justLocked) {
                        log(
                            "enter LOCKED planDay=${currentStatus.planDayKey} " +
                                "overlayShowing=${overlay.isShowing} canCover=${capabilities.canCover} " +
                                "lastFg=$lastForegroundPackage",
                        )
                    }
                    val homeAt = homeRequestWatermark.get()
                    if (homeAt != appliedHomeWatermark) {
                        // 用户刚点了“返回桌面”：不要再按旧的受管应用状态重挂覆盖层。
                        appliedHomeWatermark = homeAt
                        lastForegroundManaged = false
                        lastForegroundPackage = null
                    }
                    // 用户可能已经在受管应用里：没有新的前台事件也要主动审计一次。
                    val shouldAudit = !overlay.isShowing && capabilities.canCover &&
                        (justLocked || now - lastForegroundAuditAt >= FOREGROUND_AUDIT_MS)
                    if (shouldAudit) lastForegroundAuditAt = now
                    maybeRecoverOverlay(currentStatus)
                    handleLocked(currentStatus, capabilities, audit = shouldAudit)
                    if (!pollStalledRecorded && poller.stalledForMillis() > POLL_STALL_MS) {
                        pollStalledRecorded = true
                        runCatching {
                            AppGraph.tamperRepository.record(
                                "poll_stalled",
                                now,
                                "no foreground events for ${poller.stalledForMillis() / 1000}s",
                            )
                        }
                    }
                    delay(poller.intervalMillis())
                } else {
                    wasLocked = false
                    // 未到点时也持续观察前台（节流），这样到点审计能直接用最近一次真实事件，
                    // 而不是依赖兜底查询。频率很低（≤1 次/2 秒），对功耗影响可忽略。
                    if (now - lastIdlePollAt >= IDLE_POLL_MS) {
                        lastIdlePollAt = now
                        runCatching { poller.poll() }
                    }
                    // 有计划但未到点时，睡到接近开始时刻再醒，避免最长 15 秒的入锁延迟。
                    val until = currentStatus.plan?.let { millisUntilWindowStart(it) }
                    val sleep = when {
                        until == null -> IDLE_TICK_MS
                        until <= NEAR_START_MS -> NEAR_START_REFRESH_MS
                        else -> minOf(IDLE_TICK_MS, until)
                    }
                    delay(sleep.coerceIn(NEAR_START_REFRESH_MS, IDLE_TICK_MS))
                }
            } catch (t: Throwable) {
                runCatching {
                    AppGraph.tamperRepository.record(
                        type = "service_error",
                        detectedAt = System.currentTimeMillis(),
                        detail = t.message ?: t::class.java.simpleName,
                    )
                }
                delay(5_000L)
            }
        }
    }

    private suspend fun pollOnceIfLocked() {
        val status = lastStatus ?: return
        if (status.isLocked) {
            handleLocked(status, status.capabilities)
        }
    }

    private suspend fun handleLocked(
        status: GuardStatus,
        capabilities: CapabilityState,
        audit: Boolean = false,
    ) = pollMutex.withLock {
        val planDay = status.planDayKey ?: return@withLock
        val extraManagedApps = status.plan?.managedApps.orEmpty()
        val homeAt = homeRequestWatermark.get()
        val events = poller.poll().toMutableList()
        if (audit) {
            // 补一条“当前前台”事件：锁定开始时用户已经停留在应用里，不会有新的切换事件。
            // 若本轮已经收到同一应用的事件，则不再重复补发，避免重复弹出与重复记录。
            // UsageStats 无数据时退到无障碍的最近窗口包名（若已开启）。
            val foreground = runCatching { poller.currentForeground() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: AccessibilityForegroundBus.lastPackage
            log(
                "audit fg=$foreground cached=${poller.cachedForeground()} " +
                    "screenOn=${isScreenInteractive()} polled=${events.map { it.packageName }}",
            )
            foreground?.takeIf { it.isNotEmpty() }?.let { packageName ->
                if (events.none { it.packageName == packageName }) {
                    events.add(ForegroundEvent(packageName, AppGraph.timeProvider.wallClockMillis()))
                }
            }
        }
        for (event in events) {
            // 用户已主动返回桌面：丢弃回桌面之前产生的前台事件，避免刚回桌面又被覆盖层盖住。
            if (event.timestampMillis <= homeAt) continue
            val decision = decider.decide(event, planDay, status.lockWindow, capabilities, extraManagedApps)
            log(
                "decide ${event.packageName} -> ${decision::class.java.simpleName}" +
                    if (decision is InterceptDecision.Degraded) " (${decision.reason})" else "",
            )
            when (decision) {
                is InterceptDecision.Show -> {
                    if (event.packageName !in transientPackages) {
                        lastForegroundPackage = event.packageName
                        lastForegroundManaged = true
                    }
                    showOverlay(status, planDay, decision)
                }
                is InterceptDecision.Degraded -> {
                    if (event.packageName !in transientPackages) {
                        lastForegroundPackage = event.packageName
                        lastForegroundManaged = true
                    }
                    handleDegraded(planDay, decision)
                }
                is InterceptDecision.Ignore -> {
                    if (event.packageName !in transientPackages) {
                        lastForegroundPackage = event.packageName
                        lastForegroundManaged = false
                    }
                    if (decision.hideOverlay && overlay.isShowing) overlay.hide()
                }
            }
        }
    }

    /**
     * 窗口模式切换（分屏/自由窗口）、系统弹窗等会让覆盖层被系统移除，而不会产生新的前台事件。
     * 锁定时若最近前台仍是受管应用但覆盖层已不在，主动重挂（不重复记录拦截事件）。
     */
    private suspend fun maybeRecoverOverlay(status: GuardStatus) {
        if (overlay.isShowing || !lastForegroundManaged) return
        val packageName = lastForegroundPackage ?: return
        if (!isScreenInteractive()) return
        val now = AppGraph.timeProvider.wallClockMillis()
        if (now - lastRecoveryAt < 2_000L) return
        lastRecoveryAt = now

        val planDay = status.planDayKey ?: return
        val snapshot = runCatching { AppGraph.snapshotRepository.load(planDay) }.getOrNull() ?: return
        val session = AppGraph.sessionRepository.latest(planDay) ?: return
        val label = snapshot.managedApps
            .firstOrNull { it.packageName == packageName }
            ?.label
            ?: status.plan?.managedApps?.firstOrNull { it.packageName == packageName }?.label
            ?: packageName
        val attemptCount = AppGraph.interceptRepository.countBlockedBySession(session.id)
        val unlockAt = status.lockWindow?.end?.toEpochMilli() ?: System.currentTimeMillis()

        runCatching {
            overlay.show(
                OverlayParams(
                    appLabel = label,
                    attemptCount = attemptCount,
                    unlockAtMillis = unlockAt,
                    showExitCountdown = false,
                    degradedText = status.lockBannerText,
                    vibrate = false,
                    lowBattery = lowBattery,
                ),
            )
        }
    }

    private fun isScreenInteractive(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive == true

    private suspend fun showOverlay(
        status: GuardStatus,
        planDay: String,
        decision: InterceptDecision.Show,
    ) {
        val session = AppGraph.sessionRepository.latest(planDay) ?: run {
            log("showOverlay skipped: session missing for planDay=$planDay")
            return
        }
        val appLabel = decision.snapshot.managedApps
            .firstOrNull { it.packageName == decision.event.packageName }
            ?.label
            ?: status.plan?.managedApps
                ?.firstOrNull { it.packageName == decision.event.packageName }
                ?.label
            ?: decision.event.packageName
        val vibrate = vibrateEnabled
        val attemptCount = AppGraph.interceptRepository.countBlockedBySession(session.id) + 1
        val unlockAt = status.lockWindow?.end?.toEpochMilli() ?: System.currentTimeMillis()

        val shownAt = AppGraph.timeProvider.wallClockMillis()
        var shown = false
        var failureReason: String? = null
        try {
            overlay.show(
                OverlayParams(
                    appLabel = appLabel,
                    attemptCount = attemptCount,
                    unlockAtMillis = unlockAt,
                    showExitCountdown = decision.showExitCountdown,
                    degradedText = status.lockBannerText,
                    vibrate = vibrate,
                    lowBattery = lowBattery,
                ),
            )
            shown = true
        } catch (t: OverlayUnavailableException) {
            failureReason = "悬浮窗不可用"
        } catch (t: Throwable) {
            failureReason = t.message ?: t::class.java.simpleName
        }
        log("showOverlay ${decision.event.packageName} shown=$shown failure=$failureReason overlayShowing=${overlay.isShowing}")

        // 无论覆盖是否成功都要写入拦截记录；覆盖失败走降级记录。
        AppGraph.interceptRepository.record(
            sessionId = session.id,
            packageName = decision.event.packageName,
            detectedAt = decision.event.timestampMillis,
            shownAt = if (shown) shownAt else null,
            latencyMs = if (shown) (shownAt - decision.event.timestampMillis).toInt().coerceAtLeast(0) else 0,
            action = if (shown) InterceptAction.BLOCKED else InterceptAction.DEGRADED_NOTIFICATION,
            degradedReason = failureReason,
        )
        if (!shown) {
            handleDegraded(planDay, InterceptDecision.Degraded(decision.event, failureReason ?: "覆盖失败"))
            return
        }
        if (status.isDegraded) {
            AppGraph.sessionRepository.markDegraded(planDay)
        }
    }

    private suspend fun handleDegraded(
        planDay: String,
        decision: InterceptDecision.Degraded,
    ) {
        val session = AppGraph.sessionRepository.latest(planDay) ?: return
        AppGraph.interceptRepository.record(
            sessionId = session.id,
            packageName = decision.event.packageName,
            detectedAt = decision.event.timestampMillis,
            shownAt = null,
            latencyMs = 0,
            action = InterceptAction.DEGRADED_NOTIFICATION,
            degradedReason = decision.reason,
        )
        AppGraph.sessionRepository.markDegraded(planDay)
        notifySafely(
            NOTIFICATION_DEGRADED,
            notifier.alert("拦截能力下降", "${decision.reason}，受管应用已被打开但无法遮挡"),
        )
    }

    private suspend fun refreshAndSchedule(allowRecovery: Boolean = true) {
        try {
            val health = GuardGraph.current.healthMonitor.checkAndRecord()
            val status = GuardGraph.current.planCoordinator.refresh(health.capabilities)
            lastStatus = status
            updateOngoingNotification(status)
            status.plan?.let { plan ->
                GuardScheduler(this, AppGraph.timeProvider).scheduleFor(plan, allowRecovery)
            }
            // 闹钟把进程唤醒时就地做一次锁定检查：MagicOS 会推迟协程定时器，
            // 不能只靠 guardLoop 的 delay 发现“到点了”。这与循环共用 pollMutex 与去重。
            if (status.isLocked) {
                val caps = health.capabilities
                val nowMs = AppGraph.timeProvider.wallClockMillis()
                val justLocked = !wasLocked
                wasLocked = true
                val audit = !overlay.isShowing && caps.canCover &&
                    (justLocked || nowMs - lastForegroundAuditAt >= FOREGROUND_AUDIT_MS)
                if (audit) lastForegroundAuditAt = nowMs
                if (audit) {
                    log("alarm-path lock check (justLocked=$justLocked)")
                    handleLocked(status, caps, audit = true)
                }
            }
        } catch (t: Throwable) {
            runCatching {
                AppGraph.tamperRepository.record(
                    "service_error",
                    AppGraph.timeProvider.wallClockMillis(),
                    t.message ?: t::class.java.simpleName,
                )
            }
        }
    }

    private fun updateOngoingNotification(status: GuardStatus) {
        val plan = status.plan
        val (title, body) = when {
            plan == null -> "早睡守卫守护中" to "等待创建锁定计划"
            status.effectiveState == PlanState.COOLING ->
                "冷静期" to "${clock(plan.startMinuteOfDay)} 生效 · 仍可撤销"
            status.effectiveState == PlanState.PENDING ->
                "守护中" to "${clock(plan.startMinuteOfDay)} 生效"
            status.isLocked && status.isDegraded ->
                "锁定中（降级）" to "缺少${status.missingCoreCapabilities.joinToString("、")}"
            status.isLocked -> {
                val unlock = status.lockWindow?.end
                    ?.atZone(AppGraph.timeProvider.zoneId())
                    ?.toLocalTime()
                "锁定中" to "已锁定 · ${unlock?.format(clockFormatter) ?: "--:--"} 解锁"
            }
            status.effectiveState == PlanState.ENDED_EDITABLE ->
                "已解锁" to "可以调整计划"
            else -> "早睡守卫守护中" to "等待计划生效"
        }
        val suffix = if (lowBattery) " · 电量低，可能中断" else ""
        notifySafely(ongoingNotificationId, notifier.ongoing(title, body + suffix))
    }

    private fun notifySafely(id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(this).notify(id, notification)
        } catch (e: SecurityException) {
            // 通知权限缺失时仍保持前台服务，不中断守护
        }
    }

    private fun startInForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                ongoingNotificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(ongoingNotificationId, notification)
        }
    }

    private fun clock(minuteOfDay: Int): String =
        String.format(Locale.CHINA, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

    /**
     * 距下一个锁定时段开始还有多少毫秒。
     * 已处于时段内时返回 0（而不是跳到明天的开始时刻），否则到点那一刻循环会误判为“还有 24 小时”
     * 而睡满空闲节拍，造成最长 15 秒的入锁延迟。
     */
    private fun millisUntilWindowStart(plan: Plan): Long? = runCatching {
        val now = AppGraph.timeProvider.now()
        val zone = AppGraph.timeProvider.zoneId()
        val inside = PlanTimeCalculator.windowContaining(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
        )
        if (inside != null) {
            0L
        } else {
            java.time.Duration.between(
                now,
                PlanTimeCalculator.nextWindowStart(
                    now = now,
                    startMinuteOfDay = plan.startMinuteOfDay,
                    endMinuteOfDay = plan.endMinuteOfDay,
                    zone = zone,
                ),
            ).toMillis()
        }
    }.getOrNull()

    companion object {
        const val ongoingNotificationId = 1_001
        private const val NOTIFICATION_DEGRADED = 3_001
        private const val HEALTH_INTERVAL_MS = 5 * 60_000L
        private const val STATUS_REFRESH_MS = 5_000L
        private const val NEAR_START_MS = 5_000L
        private const val NEAR_START_REFRESH_MS = 500L
        private const val IDLE_TICK_MS = 15_000L
        private const val IDLE_POLL_MS = 2_000L
        private const val FOREGROUND_AUDIT_MS = 2_000L
        private const val LOG_TAG = "BedtimeGuard"

        /** 闹钟接收器拉起服务时写入，用于跳过对同一次提醒的补发。 */
        const val EXTRA_DELIVERED_ALARM = "delivered_alarm_type"
        const val DEBUG_LOG_NAME = "guard_debug.log"
        private const val DEBUG_LOG_MAX_BYTES = 256 * 1024L
        private const val POLL_STALL_MS = 60_000L
        private val clockFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

        fun start(context: Context, deliveredType: GuardAlarmType? = null) {
            try {
                val intent = Intent(context, GuardService::class.java).apply {
                    if (deliveredType != null) {
                        putExtra(EXTRA_DELIVERED_ALARM, deliveredType.name)
                    }
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                // 后台启动受限时不抛出，由闹钟/下次前台恢复
            }
        }
    }
}

object GuardRuntimeState {
    private val _lowBattery = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isLowBattery: kotlinx.coroutines.flow.StateFlow<Boolean> = _lowBattery

    fun setLowBattery(value: Boolean) {
        _lowBattery.value = value
    }
}
