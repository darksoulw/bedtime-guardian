package com.bedtimeguardian.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AppSettings(
    val onboardingDone: Boolean = false,
    val vibrate: Boolean = true,
    val accessibilityEnhancement: Boolean = false,
    val lastKnownBootCount: Int = -1,
    val theme: String = "dark",
    val widgetEnabled: Boolean = false,
    val lastAppForegroundAt: Long = 0L,
    val onboardingStep: Int = 0,
    val onboardingWizard: Boolean = false,
    /** 用户已确认在系统里开启自启动/关联启动/后台活动（无法通过 API 检测，只能由用户确认）。 */
    val backgroundSurvivalConfirmed: Boolean = false,
)

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            onboardingDone = prefs[KEY_ONBOARDING_DONE] ?: false,
            vibrate = prefs[KEY_VIBRATE] ?: true,
            accessibilityEnhancement = prefs[KEY_A11Y_ENHANCE] ?: false,
            lastKnownBootCount = prefs[KEY_LAST_BOOT_COUNT] ?: -1,
            theme = prefs[KEY_THEME] ?: "dark",
            widgetEnabled = prefs[KEY_WIDGET_ENABLED] ?: false,
            lastAppForegroundAt = prefs[KEY_LAST_FOREGROUND_AT] ?: 0L,
            onboardingStep = prefs[KEY_ONBOARDING_STEP] ?: 0,
            onboardingWizard = prefs[KEY_ONBOARDING_WIZARD] ?: false,
            backgroundSurvivalConfirmed = prefs[KEY_BACKGROUND_SURVIVAL] ?: false,
        )
    }

    suspend fun setOnboardingDone(done: Boolean) =
        dataStore.edit { it[KEY_ONBOARDING_DONE] = done }

    suspend fun setVibrate(enabled: Boolean) =
        dataStore.edit { it[KEY_VIBRATE] = enabled }

    suspend fun setAccessibilityEnhancement(enabled: Boolean) =
        dataStore.edit { it[KEY_A11Y_ENHANCE] = enabled }

    suspend fun setLastKnownBootCount(count: Int) =
        dataStore.edit { it[KEY_LAST_BOOT_COUNT] = count }

    suspend fun setTheme(theme: String) =
        dataStore.edit { it[KEY_THEME] = theme }

    suspend fun setWidgetEnabled(enabled: Boolean) =
        dataStore.edit { it[KEY_WIDGET_ENABLED] = enabled }

    suspend fun setLastAppForegroundAt(millis: Long) =
        dataStore.edit { it[KEY_LAST_FOREGROUND_AT] = millis }

    suspend fun setOnboardingProgress(step: Int, wizard: Boolean) =
        dataStore.edit {
            it[KEY_ONBOARDING_STEP] = step
            it[KEY_ONBOARDING_WIZARD] = wizard
        }

    suspend fun setBackgroundSurvivalConfirmed(confirmed: Boolean) =
        dataStore.edit { it[KEY_BACKGROUND_SURVIVAL] = confirmed }

    suspend fun resetOnboardingProgress() =
        dataStore.edit {
            it[KEY_ONBOARDING_STEP] = 0
            it[KEY_ONBOARDING_WIZARD] = false
        }

    private companion object {
        val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val KEY_VIBRATE = booleanPreferencesKey("vibrate")
        val KEY_A11Y_ENHANCE = booleanPreferencesKey("a11y_enhance_enabled")
        val KEY_LAST_BOOT_COUNT = intPreferencesKey("last_known_boot_count")
        val KEY_THEME = stringPreferencesKey("theme")
        val KEY_WIDGET_ENABLED = booleanPreferencesKey("widget_enabled")
        val KEY_LAST_FOREGROUND_AT = longPreferencesKey("last_app_foreground_at")
        val KEY_ONBOARDING_STEP = intPreferencesKey("onboarding_step")
        val KEY_ONBOARDING_WIZARD = booleanPreferencesKey("onboarding_wizard")
        val KEY_BACKGROUND_SURVIVAL = booleanPreferencesKey("background_survival_confirmed")
    }
}

fun appSettingsDataStore(context: Context): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("app_settings") },
    )
