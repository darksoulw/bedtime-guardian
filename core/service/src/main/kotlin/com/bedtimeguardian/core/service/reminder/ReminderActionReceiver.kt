package com.bedtimeguardian.core.service.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.bedtimeguardian.core.data.di.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(EXTRA_REMINDER_ID, 0L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)

        when (intent.action) {
            ACTION_ACK, ACTION_DISMISS -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        if (intent.action == ACTION_ACK && reminderId > 0) {
                            AppGraph.reminderRepository.markAck(
                                reminderId,
                                AppGraph.timeProvider.wallClockMillis(),
                            )
                        }
                        if (notificationId != 0) {
                            runCatching {
                                NotificationManagerCompat.from(context).cancel(notificationId)
                            }
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_ACK = "com.bedtimeguardian.action.REMINDER_ACK"
        const val ACTION_DISMISS = "com.bedtimeguardian.action.REMINDER_DISMISS"
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}
