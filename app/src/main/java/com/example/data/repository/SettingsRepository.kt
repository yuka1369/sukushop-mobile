package com.example.data.repository

import com.example.data.prefs.SettingsDataStore
import com.example.domain.model.AppSettings
import com.example.domain.model.LifestyleProfile
import kotlinx.coroutines.flow.Flow

class SettingsRepository(private val dataStore: SettingsDataStore) {
  val settings: Flow<AppSettings> = dataStore.settings

  suspend fun setRemindersEnabled(enabled: Boolean) = dataStore.setRemindersEnabled(enabled)

  suspend fun setHidePrices(hide: Boolean) = dataStore.setHidePrices(hide)

  suspend fun setScreenLockPrivacy(enabled: Boolean) = dataStore.setScreenLockPrivacy(enabled)

  suspend fun markJudgeGuideSeen() = dataStore.markJudgeGuideSeen()

  suspend fun markHelpSeen() = dataStore.markHelpSeen()

  suspend fun clearAll() = dataStore.clearAll()

  suspend fun saveLifestyle(profile: LifestyleProfile) = dataStore.saveLifestyle(profile)
}
