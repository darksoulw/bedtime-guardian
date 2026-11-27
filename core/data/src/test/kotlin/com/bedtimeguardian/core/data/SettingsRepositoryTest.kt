package com.bedtimeguardian.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.bedtimeguardian.core.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        file = File(tempFolder.newFolder(), "settings.preferences_pb")
        repo = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }),
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `defaults are returned when nothing stored`() = runBlocking {
        val settings = repo.settings.first()
        assertFalse(settings.onboardingDone)
        assertTrue(settings.vibrate)
        assertFalse(settings.accessibilityEnhancement)
        assertEquals(-1, settings.lastKnownBootCount)
        assertEquals("dark", settings.theme)
        assertEquals(0L, settings.lastAppForegroundAt)
    }

    @Test
    fun `values persist`() = runBlocking {
        repo.setOnboardingDone(true)
        repo.setVibrate(false)
        repo.setAccessibilityEnhancement(true)
        repo.setLastKnownBootCount(7)
        repo.setTheme("system")
        repo.setLastAppForegroundAt(123_456L)

        val settings = repo.settings.first()
        assertTrue(settings.onboardingDone)
        assertFalse(settings.vibrate)
        assertTrue(settings.accessibilityEnhancement)
        assertEquals(7, settings.lastKnownBootCount)
        assertEquals("system", settings.theme)
        assertEquals(123_456L, settings.lastAppForegroundAt)
    }
}
