package com.minamowish.backend

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.minamowish.app.MainActivity
import com.minamowish.app.MinamoApp
import com.minamowish.R
import com.minamowish.schema.WishStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * リマインド通知の表示と、通知ボタン（買った！／あとで／いらない）の処理を担当する。
 * v6設計：ロック画面プライバシー保護（VISIBILITY_PRIVATE）を有効にする。
 */
class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val app = context.applicationContext as? MinamoApp ?: return
    val wishId = intent.getStringExtra(EXTRA_WISH_ID) ?: return

    when (val action = intent.action) {
      ACTION_SHOW_REMINDER -> runAsync(TAG) { showReminder(app, wishId) }
      ACTION_BOUGHT, ACTION_LATER, ACTION_UNNEEDED -> runAsync(TAG) { applyDecision(app, wishId, action) }
    }
  }

  /** 同じ時刻のアラームは一斉に届くので、1つずつ処理して同じ商品を二重に知らせない */
  private suspend fun showReminder(app: MinamoApp, wishId: String) = deliveryLock.withLock {
    val container = app.container
    val settings = container.settingsRepository.settings.first()
    if (!settings.remindersEnabled) return@withLock
    val lifestyle = settings.lifestyle
    val now = System.currentTimeMillis()

    // 予約後に日時が変わった・すでに通知した、などの古いアラームでは鳴らさない
    val due = container.wishRepository.listScheduled()
      .filter { ReminderSchedulerLogic.isNotificationDue(it, now, lifestyle) }
    val trigger = due.firstOrNull { it.id == wishId }
    if (trigger != null) {
      // 自分で日時を選んだ商品は単独で、自動で決めた商品はペースに合わせてまとめて知らせる
      val delivery = if (trigger.isRemindAtChosen) {
        ReminderDelivery(individual = listOf(trigger), summary = emptyList())
      } else {
        ReminderSchedulerLogic.groupForDelivery(due.filter { !it.isRemindAtChosen }, lifestyle, now)
      }
      for (wish in delivery.individual) {
        val reason = ReminderSchedulerLogic.recommendationReason(wish, lifestyle)
        // 通知が許可されていなければ記録しない。許可されたときに再予約される
        if (!showNotification(app, wish.id, wish.name, reason)) return@withLock
        container.wishRepository.markNotified(wish.id, now)
      }
      if (delivery.summary.isNotEmpty()) {
        if (!showSummary(app, delivery.summary.map { it.name })) return@withLock
        delivery.summary.forEach { container.wishRepository.markNotified(it.id, now) }
      }
    }
    container.wishRepository.getById(wishId)?.let { container.alarmScheduler.schedule(it, lifestyle) }
  }

  private suspend fun applyDecision(app: MinamoApp, wishId: String, action: String) {
    val container = app.container
    val wish = container.wishRepository.getById(wishId)
    // アプリ内で整理・削除済みの商品を、残っていた通知のボタンで復活させない
    if (wish != null && wish.isActive) {
      val settings = container.settingsRepository.settings.first()
      val updated = when (action) {
        ACTION_BOUGHT -> wish.copy(status = WishStatus.BOUGHT, remindAt = null)
        ACTION_UNNEEDED -> wish.copy(status = WishStatus.UNNEEDED, remindAt = null)
        else -> ReminderSchedulerLogic.postpone(wish, WishStatus.HOLD, settings.lifestyle)
      }
      container.wishRepository.save(updated)
      container.alarmScheduler.sync(updated, settings)
    }
    container.alarmScheduler.dismissNotification(wishId)
  }

  /** @return 実際に表示できたら true */
  private fun showNotification(context: Context, wishId: String, wishName: String, reason: String): Boolean {
    if (!canNotify(context)) return false

    ensureChannel(context)

    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      data = ReminderAlarmScheduler.wishUri(wishId)
      putExtra(EXTRA_OPEN_WISH_ID, wishId)
    }
    val contentPending = PendingIntent.getActivity(
      context,
      0,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle("「$wishName」を見直してみる？")
      .setContentText(reason)
      .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
      .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
      .setPublicVersion(publicVersion(context))
      .setContentIntent(contentPending)
      .setAutoCancel(true)
      .addAction(0, context.getString(R.string.action_bought), actionIntent(context, ACTION_BOUGHT, wishId))
      .addAction(0, context.getString(R.string.action_later), actionIntent(context, ACTION_LATER, wishId))
      .addAction(0, context.getString(R.string.action_unneeded), actionIntent(context, ACTION_UNNEEDED, wishId))
      .build()

    return post(context, wishId, notification)
  }

  /** 複数の商品を1通で知らせる。タップするとジャッジ画面を開く。 @return 実際に表示できたら true */
  private fun showSummary(context: Context, names: List<String>): Boolean {
    if (!canNotify(context)) return false

    ensureChannel(context)

    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      action = ACTION_OPEN_JUDGE
    }
    val contentPending = PendingIntent.getActivity(
      context,
      0,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val lines = NotificationCompat.InboxStyle()
    names.take(MAX_SUMMARY_LINES).forEach { lines.addLine(it) }
    if (names.size > MAX_SUMMARY_LINES) lines.setSummaryText("ほか${names.size - MAX_SUMMARY_LINES}件")

    val notification = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle("見直したいものが${names.size}件あります")
      .setContentText(names.joinToString("、"))
      .setStyle(lines)
      .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
      .setPublicVersion(publicVersion(context))
      .setContentIntent(contentPending)
      .setAutoCancel(true)
      .build()

    return post(context, SUMMARY_TAG, notification)
  }

  private fun post(context: Context, tag: String, notification: Notification): Boolean =
    try {
      NotificationManagerCompat.from(context).notify(tag, NOTIFICATION_ID, notification)
      true
    } catch (_: SecurityException) {
      false // 確認した直後に許可が取り消された
    }

  private fun canNotify(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) return false
    }

    return NotificationManagerCompat.from(context).areNotificationsEnabled()
  }

  /** ロック画面用。商品名は出さない */
  private fun publicVersion(context: Context): Notification =
    NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(context.getString(R.string.notification_private_title))
      .setContentText(context.getString(R.string.notification_private_text))
      .build()

  private fun actionIntent(context: Context, action: String, wishId: String): PendingIntent {
    val intent = Intent(context, ReminderReceiver::class.java).apply {
      this.action = action
      data = ReminderAlarmScheduler.wishUri(wishId)
      putExtra(EXTRA_WISH_ID, wishId)
    }
    return PendingIntent.getBroadcast(
      context,
      0,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  companion object {
    private const val TAG = "ReminderReceiver"
    private const val MAX_SUMMARY_LINES = 5
    private val deliveryLock = Mutex()
    const val NOTIFICATION_ID = 1
    const val SUMMARY_TAG = "summary"
    const val CHANNEL_ID = "minamo_reminders"
    const val ACTION_SHOW_REMINDER = "com.minamowish.action.SHOW_REMINDER"
    const val ACTION_BOUGHT = "com.minamowish.action.BOUGHT"
    const val ACTION_LATER = "com.minamowish.action.LATER"
    const val ACTION_UNNEEDED = "com.minamowish.action.UNNEEDED"
    const val ACTION_OPEN_JUDGE = "com.minamowish.action.OPEN_JUDGE"
    const val EXTRA_WISH_ID = "wish_id"
    const val EXTRA_OPEN_WISH_ID = "open_wish_id"

    fun ensureChannel(context: Context) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
          CHANNEL_ID,
          context.getString(R.string.notification_channel_name),
          NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
          description = context.getString(R.string.notification_channel_description)
          lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
      }
    }
  }
}
