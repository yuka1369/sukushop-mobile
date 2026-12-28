package com.example.app

import android.app.Application
import androidx.work.Configuration
import com.example.backend.ImageGcWorker
import com.example.backend.ReminderReceiver

class MinamoApp : Application(), Configuration.Provider {
  lateinit var container: AppContainer
    private set

  // WorkManager は必要になったときに初期化する（自動初期化はマニフェストで無効化）
  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder().build()

  override fun onCreate() {
    super.onCreate()
    container = AppContainer(this)
    ReminderReceiver.ensureChannel(this)
    ImageGcWorker.schedulePeriodic(this)
  }
}
