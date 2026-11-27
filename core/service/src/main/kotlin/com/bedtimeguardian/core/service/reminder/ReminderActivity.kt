package com.bedtimeguardian.core.service.reminder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import com.bedtimeguardian.core.data.di.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.max

/**
 * 全屏就寝提醒页。使用原生 View 而非 Compose，避免把 UI 模块依赖带进服务模块。
 */
class ReminderActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var countdown: TextView

    private var reminderId: Long = 0L
    private var notificationId: Int = 0
    private var unlockAt: Long = 0L

    private val ticker = object : Runnable {
        override fun run() {
            val remaining = max(0L, unlockAt - System.currentTimeMillis())
            val totalSeconds = remaining / 1000
            countdown.text = String.format(
                Locale.CHINA,
                "%02d:%02d:%02d 后解锁",
                totalSeconds / 3600,
                (totalSeconds % 3600) / 60,
                totalSeconds % 60,
            )
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.setBackgroundDrawable(ColorDrawable(BACKGROUND))

        reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, 0L)
        notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        unlockAt = intent.getLongExtra(EXTRA_UNLOCK_AT, System.currentTimeMillis())

        setContentView(buildContent())
        handler.post(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        scope.cancel()
        super.onDestroy()
    }

    private fun buildContent(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BACKGROUND)
            setPadding(72, 72, 72, 72)
        }

        root.addView(
            TextView(this).apply {
                text = "锁定即将开始"
                textSize = 30f
                setTextColor(TEXT)
                gravity = Gravity.CENTER
            },
        )

        countdown = TextView(this).apply {
            textSize = 44f
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            setPadding(0, 48, 0, 16)
        }
        root.addView(countdown)

        root.addView(
            TextView(this).apply {
                text = "承诺执行中，受管应用已锁定。\n你可以返回桌面，但不能使用被锁的应用。"
                textSize = 15f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.3f)
            },
        )

        root.addView(
            actionView("我去睡了", filled = true) { acknowledgeAndFinish() },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 64 },
        )

        root.addView(
            actionView("知道了", filled = false) { dismissAndFinish() },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = 16 },
        )

        return root
    }

    private fun actionView(label: String, filled: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(48, 28, 48, 28)
            if (filled) {
                setTextColor(BACKGROUND)
                setBackgroundColor(ACCENT)
            } else {
                setTextColor(MUTED)
            }
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun acknowledgeAndFinish() {
        scope.launch {
            if (reminderId > 0) {
                AppGraph.reminderRepository.markAck(
                    reminderId,
                    AppGraph.timeProvider.wallClockMillis(),
                )
            }
            cancelNotification()
            runOnUiThread { finish() }
        }
    }

    private fun dismissAndFinish() {
        cancelNotification()
        finish()
    }

    private fun cancelNotification() {
        if (notificationId != 0) {
            runCatching { NotificationManagerCompat.from(this).cancel(notificationId) }
        }
    }

    companion object {
        private const val EXTRA_REMINDER_ID = "reminder_id"
        private const val EXTRA_NOTIFICATION_ID = "notification_id"
        private const val EXTRA_UNLOCK_AT = "unlock_at"

        private val BACKGROUND = 0xFF0B0E14.toInt()
        private val TEXT = 0xFFE6E8EC.toInt()
        private val MUTED = 0xFFA8AFBD.toInt()
        private val ACCENT = 0xFF7C9CC4.toInt()

        fun intent(
            context: Context,
            reminderId: Long,
            notificationId: Int,
            unlockAt: Long,
        ): Intent = Intent(context, ReminderActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            putExtra(EXTRA_UNLOCK_AT, unlockAt)
        }
    }
}
