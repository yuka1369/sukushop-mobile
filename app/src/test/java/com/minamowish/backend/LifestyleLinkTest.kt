package com.minamowish.backend

import com.minamowish.schema.EditableField
import com.minamowish.schema.LifestyleProfile
import com.minamowish.schema.RepeatCycle
import com.minamowish.schema.Wish
import com.minamowish.schema.WishStatus
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 最初の質問の回答が、通知の日時と届き方につながっていること */
class LifestyleLinkTest {
  private fun at(m: Int, d: Int, h: Int, min: Int = 0): Long =
    Calendar.getInstance().apply { clear(); set(2026, m - 1, d, h, min) }.timeInMillis

  private val answered = LifestyleProfile(
    payday = "25日", habit = "買ったのを忘れてまた買う", reminderPace = "毎日", isCompleted = true,
  )
  private val now = at(5, 10, 12) // 日曜
  private fun first(p: LifestyleProfile, limit: Long? = null) = ReminderSchedulerLogic.buildQuickChoices(p, limit, now).first()

  @Test fun `habit decides the first review day`() {
    assertEquals(at(5, 17, 20), first(answered.copy(habit = "勢いで買って後悔する")).remindAtMillis)
    assertEquals(at(5, 11, 20), first(answered.copy(habit = "迷いすぎて買えない")).remindAtMillis)
    assertEquals(at(5, 13, 20), first(answered).remindAtMillis)
    assertEquals("未回答なら今までどおり3日後", at(5, 13, 20), first(LifestyleProfile()).remindAtMillis)
  }

  @Test fun `pace moves automatic dates to the next allowed day`() {
    val weekly = answered.copy(reminderPace = "週に数回")
    assertEquals("木曜は土曜へ", at(5, 16, 20), ReminderSchedulerLogic.applyPace(at(5, 14, 20), weekly))
    assertEquals("水曜はそのまま", at(5, 13, 20), ReminderSchedulerLogic.applyPace(at(5, 13, 20), weekly))
    val milestones = answered.copy(reminderPace = "期限やお給料日のときだけ")
    assertEquals(at(5, 25, 20), ReminderSchedulerLogic.applyPace(at(5, 13, 20), milestones))
    assertEquals(at(5, 25, 20), ReminderSchedulerLogic.applyPace(at(5, 25, 20), milestones))
    assertEquals(at(5, 31, 20), ReminderSchedulerLogic.applyPace(at(5, 13, 20), milestones.copy(payday = "決まっていない")))
  }

  @Test fun `deadline is never delayed by pace`() {
    val limit = at(5, 24, 23, 59)
    val p = answered.copy(reminderPace = "期限やお給料日のときだけ")
    assertEquals(at(5, 21, 20), first(p, limit).remindAtMillis)
    val later = ReminderSchedulerLogic.postpone(Wish(name = "a", limitedUntil = limit), WishStatus.HOLD, p, now)
    assertEquals(at(5, 11, 20), later.remindAt)
  }

  @Test fun `deadline misser hears seven days before and again on the eve`() {
    val p = answered.copy(habit = "期間限定を買い逃す")
    val limit = at(5, 30, 23, 59)
    val planned = first(p, limit).remindAtMillis
    assertEquals(at(5, 23, 20), planned)
    val wish = Wish(name = "a", createdAt = now, limitedUntil = limit, remindAt = planned)
    val afterFirst = wish.copy(notifiedAt = planned)
    assertEquals(at(5, 29, 20), ReminderSchedulerLogic.nextAlarmAt(afterFirst, planned, p))
    assertNull("ほかのクセなら1回だけ", ReminderSchedulerLogic.nextAlarmAt(afterFirst, planned, answered))
    assertNull(ReminderSchedulerLogic.nextAlarmAt(wish.copy(notifiedAt = at(5, 29, 20)), at(5, 29, 20), p))
    assertNull("期限後は鳴らさない", ReminderSchedulerLogic.nextAlarmAt(afterFirst, at(5, 31, 9), p))
  }

  @Test fun `payday choice is hidden when payday is undecided`() {
    val ids = ReminderSchedulerLogic.buildQuickChoices(answered.copy(payday = "決まっていない"), null, now).map { it.id }
    assertEquals(listOf("soon", "weekend"), ids)
  }

  @Test fun `changed answers move only automatic dates`() {
    val p = answered.copy(reminderTime = "朝（6〜11時）", reminderPace = "週に数回")
    val auto = Wish(name = "a", remindAt = at(5, 14, 20))
    assertEquals(at(5, 16, 9), ReminderSchedulerLogic.replanFor(auto, p, now))
    assertNull(ReminderSchedulerLogic.replanFor(auto.copy(editedFields = setOf(EditableField.REMIND_AT)), p, now))
    assertEquals("繰り返しは時刻だけ", at(5, 14, 9), ReminderSchedulerLogic.replanFor(auto.copy(repeat = RepeatCycle.DAILY), p, now))
    assertNull("過ぎた予定は動かさない", ReminderSchedulerLogic.replanFor(auto.copy(remindAt = now - 1), p, now))
  }

  @Test fun `urgent and favourite items come first`() {
    val p = answered.copy(favoriteGenres = listOf("本"))
    fun w(name: String, genre: String = "その他", limit: Long? = null, status: WishStatus = WishStatus.WANTED) =
      Wish(name = name, category = genre, limitedUntil = limit, status = status, remindAt = now)
    val due = listOf(w("普通"), w("本", "本"), w("あとで", status = WishStatus.HOLD), w("期限", limit = at(5, 12, 23)))
    val delivery = ReminderSchedulerLogic.groupForDelivery(due, p, now)
    assertEquals(listOf("期限", "あとで"), delivery.individual.map { it.name })
    assertEquals(listOf("本", "普通"), delivery.summary.map { it.name })
  }
}
