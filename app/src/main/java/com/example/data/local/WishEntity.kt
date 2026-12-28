package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.LimitedKind
import com.example.domain.model.RepeatCycle
import com.example.domain.model.Wish
import com.example.domain.model.WishStatus

/**
 * Room テーブル定義（SSOT）。
 * v6設計：主キーは UUID、updatedAt / deletedAt（論理削除）/ editedFieldsCsv（上書き防止）を最初から保持する。
 */
@Entity(tableName = "wishes")
data class WishEntity(
  @PrimaryKey val id: String,
  val name: String,
  val brand: String?,
  val category: String,
  val price: Long?,
  val currency: String,
  val shop: String?,
  val imagePath: String?,
  val description: String,
  val rawOcrText: String,
  val url: String?,
  val isIdentified: Boolean,
  val createdAt: Long,
  val updatedAt: Long,
  val deletedAt: Long?,
  val remindAt: Long?,
  val notifiedAt: Long?,
  val reminderReason: String?,
  val limitedUntil: Long?,
  val limitedKind: String?,
  val repeat: String,
  val status: String,
  val editedFieldsCsv: String,
  val isDraft: Boolean,
)

fun WishEntity.toDomain(): Wish =
  Wish(
    id = id,
    name = name,
    brand = brand,
    category = category,
    price = price,
    currency = currency,
    shop = shop,
    imagePath = imagePath,
    description = description,
    rawOcrText = rawOcrText,
    url = url,
    isIdentified = isIdentified,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    remindAt = remindAt,
    notifiedAt = notifiedAt,
    reminderReason = reminderReason,
    limitedUntil = limitedUntil,
    limitedKind = limitedKind?.let { runCatching { LimitedKind.valueOf(it) }.getOrNull() },
    repeat = runCatching { RepeatCycle.valueOf(repeat) }.getOrDefault(RepeatCycle.NONE),
    status = runCatching { WishStatus.valueOf(status) }.getOrDefault(WishStatus.WANTED),
    editedFields = editedFieldsCsv.split(",").filter { it.isNotBlank() }.toSet(),
    isDraft = isDraft,
  )

fun Wish.toEntity(): WishEntity =
  WishEntity(
    id = id,
    name = name,
    brand = brand,
    category = category,
    price = price,
    currency = currency,
    shop = shop,
    imagePath = imagePath,
    description = description,
    rawOcrText = rawOcrText,
    url = url,
    isIdentified = isIdentified,
    createdAt = createdAt,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    remindAt = remindAt,
    notifiedAt = notifiedAt,
    reminderReason = reminderReason,
    limitedUntil = limitedUntil,
    limitedKind = limitedKind?.name,
    repeat = repeat.name,
    status = status.name,
    editedFieldsCsv = editedFields.sorted().joinToString(","),
    isDraft = isDraft,
  )
