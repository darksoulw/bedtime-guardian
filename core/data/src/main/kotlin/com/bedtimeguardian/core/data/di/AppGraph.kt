package com.bedtimeguardian.core.data.di

import android.content.Context
import android.os.SystemClock
import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.repository.HealthRepository
import com.bedtimeguardian.core.data.repository.HeartbeatRepository
import com.bedtimeguardian.core.data.repository.InterceptRepository
import com.bedtimeguardian.core.data.repository.PlanRepository
import com.bedtimeguardian.core.data.repository.ReminderRepository
import com.bedtimeguardian.core.data.repository.SessionRepository
import com.bedtimeguardian.core.data.repository.TamperRepository
import com.bedtimeguardian.core.data.settings.SettingsRepository
import com.bedtimeguardian.core.data.settings.appSettingsDataStore
import com.bedtimeguardian.core.data.snapshot.KeystoreSnapshotSigner
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.time.SystemTimeProvider
import com.bedtimeguardian.core.time.TimeProvider
import java.time.ZoneId

/**
 * 应用级手工依赖容器。由 Application 在 onCreate 中初始化；
 * 服务与 UI 均从这里取得单例，避免依赖注入框架带来的构建成本。
 */
object AppGraph {
    private lateinit var applicationContext: Context

    fun init(context: Context) {
        applicationContext = context.applicationContext
    }

    val appContext: Context
        get() = applicationContext

    val timeProvider: TimeProvider by lazy {
        SystemTimeProvider(
            wallClock = System::currentTimeMillis,
            monotonic = { SystemClock.elapsedRealtime() },
            bootCountProvider = {
                runCatching {
                    android.provider.Settings.Global.getInt(
                        applicationContext.contentResolver,
                        android.provider.Settings.Global.BOOT_COUNT,
                    )
                }.getOrDefault(0)
            },
            zone = { ZoneId.systemDefault() },
        )
    }

    val database: AppDatabase by lazy { AppDatabase.build(applicationContext) }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appSettingsDataStore(applicationContext))
    }

    val planRepository: PlanRepository by lazy { PlanRepository(database) }

    val sessionRepository: SessionRepository by lazy { SessionRepository(database) }

    val interceptRepository: InterceptRepository by lazy { InterceptRepository(database) }

    val reminderRepository: ReminderRepository by lazy { ReminderRepository(database) }

    val healthRepository: HealthRepository by lazy { HealthRepository(database) }

    val tamperRepository: TamperRepository by lazy { TamperRepository(database) }

    val heartbeatRepository: HeartbeatRepository by lazy { HeartbeatRepository(database) }

    val snapshotRepository: SnapshotRepository by lazy {
        SnapshotRepository(database.snapshotDao(), KeystoreSnapshotSigner())
    }
}
