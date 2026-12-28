package com.example.app

import android.content.Context
import androidx.room.Room
import com.example.backend.OnDeviceOcrAnalyzer
import com.example.backend.ReminderAlarmScheduler
import com.example.db.AppDatabase
import com.example.db.ImageStorage
import com.example.db.SettingsDataStore
import com.example.db.SettingsRepository
import com.example.db.WishRepository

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
