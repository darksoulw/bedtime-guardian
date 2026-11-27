package com.bedtimeguardian.core.service.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.bedtimeguardian.core.service.R

object NotificationChannels {
    const val BEDTIME = "bedtime"
    const val GUARD = "guard"
    const val ALERT = "alert"

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannel(
            NotificationChannel(BEDTIME, "睡眠提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "预告与就寝提醒"
                enableVibration(true)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(GUARD, "守护状态", NotificationManager.IMPORTANCE_LOW).apply {
                description = "锁定时段内的常驻守护通知"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT, "拦截与中断提示", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "能力缺失、降级与守护中断"
            },
        )
    }
}

class GuardNotifier(private val context: Context) {

    fun ongoing(title: String, text: String): Notification =
        base(NotificationChannels.GUARD)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    fun bedtime(title: String, text: String): Notification =
        base(NotificationChannels.BEDTIME)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .build()

    fun bedtimeRich(
        title: String,
        text: String,
        ackIntent: PendingIntent,
        dismissIntent: PendingIntent,
        fullScreenIntent: PendingIntent?,
    ): Notification {
        val builder = base(NotificationChannels.BEDTIME)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addAction(0, "我去睡了", ackIntent)
            .addAction(0, "知道了", dismissIntent)
        if (fullScreenIntent != null) {
            builder.setFullScreenIntent(fullScreenIntent, true)
        }
        return builder.build()
    }

    fun followUp(
        title: String,
        text: String,
        ackIntent: PendingIntent,
        dismissIntent: PendingIntent,
    ): Notification =
        base(NotificationChannels.BEDTIME)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addAction(0, "我去睡了", ackIntent)
            .addAction(0, "知道了", dismissIntent)
            .build()

    fun alert(title: String, text: String): Notification =
        base(NotificationChannels.ALERT)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

    private fun base(channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0B0E14.toInt())
            .setContentIntent(launchPendingIntent())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    private fun launchPendingIntent(): PendingIntent {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent()
        return PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
