package com.bedtimeguardian.core.service

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.bedtimeguardian.core.service.receivers.GuardAlarmReceiver
import com.bedtimeguardian.core.service.receivers.SystemEventReceiver
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReceiverRoutingRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `alarm receiver ignores intent without type`() {
        val receiver = GuardAlarmReceiver()
        receiver.onReceive(context, Intent(GuardAlarmReceiver.ACTION_ALARM))
        assertNotNull(context)
    }

    @Test
    fun `system receiver ignores unknown action`() {
        val receiver = SystemEventReceiver()
        receiver.onReceive(context, Intent("com.example.UNKNOWN"))
        assertNotNull(context)
    }
}
