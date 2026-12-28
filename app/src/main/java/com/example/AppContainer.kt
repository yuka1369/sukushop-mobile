package com.example

import android.content.Context
import androidx.room.Room
import com.example.data.local.AppDatabase
import com.example.data.media.ImageStorage
import com.example.data.ocr.OnDeviceOcrAnalyzer
import com.example.data.prefs.SettingsDataStore
import com.example.data.repository.SettingsRepository
import com.example.data.repository.WishRepository
import com.example.system.ReminderAlarmScheduler

/**
 * 手動 DI コンテナ（シンプルで読みやすい 1モジュール構成）。
 * DB・DataStore・画像保存・OCR・アラームをここ1か所で組み立てる。
 */
class AppContainer(context: Context) {
  private val appContext = context.applicationContext

  private val database: AppDatabase by lazy {
    Room.databaseBuilder(appContext, AppDatabase::class.java, "minamo.db")
      .addMigrations(*AppDatabase.MIGRATIONS)
      .build()
  }

  val imageStorage: ImageStorage by lazy { ImageStorage(appContext) }

  val ocrAnalyzer: OnDeviceOcrAnalyzer by lazy { OnDeviceOcrAnalyzer(appContext) }

  val alarmScheduler: ReminderAlarmScheduler by lazy { ReminderAlarmScheduler(appContext) }

  val wishRepository: WishRepository by lazy {
    WishRepository(database.wishDao(), imageStorage)
  }

  val settingsRepository: SettingsRepository by lazy {
    SettingsRepository(SettingsDataStore(appContext))
  }
}
