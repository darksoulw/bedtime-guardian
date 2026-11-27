package com.bedtimeguardian.app

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = BedtimeGuardianApp::class)
class MainActivityTest {

    @Test
    fun activityLaunchesAndHostsComposeContent() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(controller.get())
        assertNotNull(ApplicationProvider.getApplicationContext<BedtimeGuardianApp>())
    }
}
