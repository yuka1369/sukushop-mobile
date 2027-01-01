package com.minamowish.frontend

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.minamowish.app.AppContainer
import com.minamowish.backend.ReminderSchedulerLogic
import com.minamowish.backend.RoomLevel
import com.minamowish.schema.AppSettings
import com.minamowish.schema.EditableField
import com.minamowish.schema.LifestyleProfile
import com.minamowish.schema.Wish
import com.minamowish.schema.WishStatus
import com.minamowish.schema.extractHttpUrl
import com.minamowish.schema.sanitizeHttpUrl
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 取り込み画面の進行状態 */
sealed interface ImportState {
  data object Idle : ImportState
  data class Analyzing(val current: Int, val total: Int) : ImportState
  data class Done(val count: Int) : ImportState
  data class Error(val message: String) : ImportState
}

/** 画面全体で共有する状態 */
data class MinamoUiState(
  /** DBと設定の初回読み込みが終わったか（「見つからない」と「読み込み中」を区別する） */
  val isLoaded: Boolean = false,
  val wishes: List<Wish> = emptyList(),
  val drafts: List<Wish> = emptyList(),
  val settings: AppSettings = AppSettings(),
  val spotlightIndex: Int = 0,
  val importState: ImportState = ImportState.Idle,
  val message: String? = null,
  val undoDeletedWishId: String? = null,
) {
  val activeWishes: List<Wish>
    get() = wishes.filter { it.isActive }

  val dueWishes: List<Wish>
    get() = wishes.filter { it.isDue }.sortedBy { it.remindAt ?: Long.MAX_VALUE }

  val spotlightItems: List<Wish>
    get() = activeWishes.ifEmpty { wishes.take(4) }
}

class MinamoViewModel(
  private val container: AppContainer,
) : ViewModel() {
  private val wishRepo = container.wishRepository
  private val settingsRepo = container.settingsRepository
  private val imageStorage = container.imageStorage
  private val ocrAnalyzer = container.ocrAnalyzer
  private val alarmScheduler = container.alarmScheduler

  /** 約5.2秒ごとにホームの猫吹き出しを切り替える（画面を見ている間だけ動く） */
  private val spotlightTicker = flow {
    var index = 0
    while (true) {
      emit(index++)
      delay(5_200L)
    }
  }
  private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
  private val _message = MutableStateFlow<String?>(null)
  private val _undoDeletedWishId = MutableStateFlow<String?>(null)

  val message: StateFlow<String?> = _message.asStateFlow()

  val uiState: StateFlow<MinamoUiState> =
    combine(
      wishRepo.wishes,
      wishRepo.drafts,
      settingsRepo.settings,
      spotlightTicker,
      combine(_importState, _message, _undoDeletedWishId) { a, b, c -> Triple(a, b, c) },
    ) { wishes, drafts, settings, spotlightIdx, extras ->
      MinamoUiState(
        isLoaded = true,
        wishes = wishes,
        drafts = drafts,
        settings = settings,
        spotlightIndex = spotlightIdx,
        importState = extras.first,
        message = extras.second,
        undoDeletedWishId = extras.third,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = MinamoUiState(),
    )

  // uiState は画面表示中しか更新されないため、処理の中では保存済みの設定を直接読む
  private suspend fun currentSettings(): AppSettings = settingsRepo.settings.first()

  /** 予約を DB に合わせ直す（強制停止・通知の許可変更・取りこぼしからの復旧） */
  fun syncReminders() {
    viewModelScope.launch {
      alarmScheduler.rescheduleAll(wishRepo.listScheduled(), currentSettings())
    }
  }

  fun clearMessage() {
    _message.value = null
  }

  fun resetImportState() {
    _importState.value = ImportState.Idle
  }

  /** Photo Picker または共有メニューから受け取った画像を縮小＋端末内 OCR で下書き登録 */
  fun importScreenshots(uris: List<Uri>, sharedText: String? = null) {
    if (uris.isEmpty()) return
    val limited = uris.take(MAX_IMPORT_COUNT)
    val sharedUrl = extractHttpUrl(sharedText)
    viewModelScope.launch {
      _importState.value = ImportState.Analyzing(current = 0, total = limited.size)
      val lifestyle = currentSettings().lifestyle
      var successCount = 0

      limited.forEachIndexed { index, uri ->
        val wishId = UUID.randomUUID().toString()
        val savedPath = imageStorage.saveResizedFromUri(uri, wishId)
        if (savedPath != null) {
          val draft = ocrAnalyzer.analyzeToDraft(
            wishId = wishId,
            imagePath = savedPath,
            sharedUrl = sharedUrl,
            lifestyle = lifestyle,
          )
          wishRepo.save(draft)
          successCount++
        }
        _importState.value = ImportState.Analyzing(current = index + 1, total = limited.size)
      }

      if (successCount > 0) {
        _importState.value = ImportState.Done(successCount)
        _message.value = "${successCount}枚のスクショを読み取りました。内容を確認してね。"
      } else {
        _importState.value = ImportState.Error("画像を読み込めませんでした。別の画像をお試しください。")
      }
    }
  }

  /** テキスト入力だけでクイック登録（スクショ手元になくてもすぐ試せる） */
  fun addQuickTextWish(
    rawText: String,
    remindAtMillis: Long? = null,
    reminderReason: String? = null,
    onSaved: (Wish) -> Unit = {},
  ) {
    val trimmed = rawText.trim().take(MAX_QUICK_TEXT_LENGTH)
    if (trimmed.isEmpty()) return
    viewModelScope.launch {
      val lifestyle = currentSettings().lifestyle
      val parsed = ocrAnalyzer.parseOcrTextToWish(
        ocrText = trimmed,
        imagePath = null,
        sharedUrl = null,
        lifestyle = lifestyle,
      ).copy(
        isDraft = false,
        reminderReason = reminderReason ?: "手入力メモから登録しました。",
        editedFields = setOf(EditableField.NAME),
      ).let {
        if (remindAtMillis == null) it else it.copy(remindAt = remindAtMillis, editedFields = it.editedFields + EditableField.REMIND_AT)
      }
      wishRepo.save(parsed)
      alarmScheduler.sync(parsed, currentSettings())
      _message.value = "「${parsed.name}」を追加しました。"
      onSaved(parsed)
    }
  }

  /** 下書きを一括で欲しいものリストへ確定保存し、アラームを予約する */
  fun commitDrafts(onComplete: () -> Unit = {}) {
    viewModelScope.launch {
      val currentCount = wishRepo.wishes.first().size
      val draftList = wishRepo.drafts.first()
      if (draftList.isEmpty()) return@launch

      val beforeLv = RoomLevel.levelFor(currentCount)
      val afterLv = RoomLevel.levelFor(currentCount + draftList.size)

      wishRepo.commitDrafts()
      val settings = currentSettings()
      draftList.forEach { draft -> alarmScheduler.sync(draft.copy(isDraft = false), settings) }

      _importState.value = ImportState.Idle
      _message.value = if (afterLv > beforeLv) {
        val unlocked = RoomLevel.items[afterLv - 1].name
        "保存しました！猫のおへやに「$unlocked」が届いたよ"
      } else {
        "${draftList.size}こを欲しいものリストに保存しました。"
      }
      onComplete()
    }
  }

  /** 下書き1件を除外 */
  fun removeDraft(wishId: String) {
    viewModelScope.launch {
      wishRepo.deleteLogical(wishId)
    }
  }

  /** 詳細画面での保存（v6設計：変更した項目を editedFields に記録して上書きを防ぐ） */
  fun saveWish(original: Wish, updated: Wish, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      val edited = original.editedFields.toMutableSet()
      if (original.name != updated.name) edited += EditableField.NAME
      if (original.brand != updated.brand) edited += EditableField.BRAND
      if (original.category != updated.category) edited += EditableField.CATEGORY
      if (original.price != updated.price) edited += EditableField.PRICE
      if (original.shop != updated.shop) edited += EditableField.SHOP
      if (original.url != updated.url) edited += EditableField.URL
      if (original.description != updated.description) edited += EditableField.DESCRIPTION
      if (original.remindAt != updated.remindAt) edited += EditableField.REMIND_AT

      val finalWish = updated.copy(
        name = updated.name.trim(),
        url = sanitizeHttpUrl(updated.url),
        editedFields = edited,
        updatedAt = System.currentTimeMillis(),
      )
      wishRepo.save(finalWish)
      if (!finalWish.isDraft) {
        alarmScheduler.sync(finalWish, currentSettings())
      }
      _message.value = if (finalWish.isDraft) "確認内容を反映しました。" else "変更を保存しました。"
      onDone()
    }
  }

  /** ジャッジ画面での選択（欲しい！＝再予約 / 買った！ / もういらない） */
  fun decideWish(wish: Wish, choice: WishStatus) {
    viewModelScope.launch {
      val settings = currentSettings()
      val updated = if (choice.isActive) {
        ReminderSchedulerLogic.postpone(wish, choice, settings.lifestyle)
      } else {
        wish.copy(status = choice, remindAt = null)
      }
      wishRepo.save(updated)
      alarmScheduler.dismissNotification(updated.id)
      alarmScheduler.sync(updated, settings)
      _message.value = when (choice) {
        WishStatus.WANTED -> "「欲しい！」にしました。次のタイミングでまた聞くよ。"
        WishStatus.BOUGHT -> "「買った！」に整理しました。"
        WishStatus.UNNEEDED -> "「もういらない」に整理しました。"
        WishStatus.HOLD -> "「あとで」にしました。次のお知らせで見直そう。"
      }
    }
  }

  fun deleteWish(wish: Wish) {
    viewModelScope.launch {
      wishRepo.deleteLogical(wish.id)
      alarmScheduler.cancel(wish.id)
      alarmScheduler.dismissNotification(wish.id)
      _undoDeletedWishId.value = wish.id
      _message.value = "「${wish.name}」を削除しました。"
    }
  }

  fun undoDelete() {
    val id = _undoDeletedWishId.value ?: return
    viewModelScope.launch {
      wishRepo.restore(id)
      val restored = wishRepo.getById(id)
      if (restored != null) alarmScheduler.sync(restored, currentSettings())
      _undoDeletedWishId.value = null
      _message.value = "元に戻しました。"
    }
  }

  fun dismissUndo() {
    _undoDeletedWishId.value = null
  }

  fun setRemindersEnabled(enabled: Boolean) {
    viewModelScope.launch {
      settingsRepo.setRemindersEnabled(enabled)
      alarmScheduler.rescheduleAll(wishRepo.listScheduled(), currentSettings())
    }
  }

  fun setHidePrices(hide: Boolean) {
    viewModelScope.launch { settingsRepo.setHidePrices(hide) }
  }

  fun setScreenLockPrivacy(enabled: Boolean) {
    viewModelScope.launch { settingsRepo.setScreenLockPrivacy(enabled) }
  }

  fun markJudgeGuideSeen() {
    viewModelScope.launch { settingsRepo.markJudgeGuideSeen() }
  }

  fun markHelpSeen() {
    viewModelScope.launch { settingsRepo.markHelpSeen() }
  }

  fun saveLifestyle(profile: LifestyleProfile, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      settingsRepo.saveLifestyle(profile)
      // 自動で決めた予定だけを新しい時間帯・ペースに合わせ、予約を作り直す
      val settings = currentSettings()
      val replanned = wishRepo.listScheduled().mapNotNull { wish ->
        ReminderSchedulerLogic.replanFor(wish, settings.lifestyle)?.let { wish.copy(remindAt = it) }
      }
      if (replanned.isNotEmpty()) wishRepo.saveAll(replanned)
      alarmScheduler.rescheduleAll(wishRepo.listScheduled(), settings)
      _message.value = "生活スタイルを保存しました。"
      onDone()
    }
  }

  fun runImageGcNow() {
    viewModelScope.launch {
      val cleaned = wishRepo.runImageGc()
      _message.value = if (cleaned > 0) "${cleaned}件の不要な画像を整理しました。" else "整理する不要な画像はありませんでした。"
    }
  }

  suspend fun exportJson(): String = wishRepo.exportAsJson()

  fun deleteAllData() {
    viewModelScope.launch {
      val scheduled = wishRepo.listScheduled()
      scheduled.forEach { alarmScheduler.cancel(it.id) }
      alarmScheduler.dismissAllNotifications()
      wishRepo.deleteAllData()
      settingsRepo.clearAll()
      _undoDeletedWishId.value = null
      _message.value = "すべてのデータを削除しました。"
    }
  }

  fun canScheduleExactAlarms(): Boolean = alarmScheduler.canScheduleExact()

  companion object {
    private const val MAX_IMPORT_COUNT = 20
    private const val MAX_QUICK_TEXT_LENGTH = 2_000

    fun factory(container: AppContainer): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return MinamoViewModel(container) as T
        }
      }
  }
}
