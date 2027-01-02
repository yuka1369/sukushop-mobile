package com.minamowish.backend

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * 端末内完結の画像認識（ML Kit Image Labeling）。画像に何が写っているかを英語のラベルで返す。
 * OCR と同じく、モデルはアプリに同梱し、画像は端末外へ出さない。
 */
class OnDeviceImageLabeler {
  private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

  /** 読み取れなければ空のリスト */
  suspend fun label(imagePath: String): List<ImageLabel> = withContext(Dispatchers.Default) {
    // モデルは画像を小さくしてから見るので、半分の大きさで読んでメモリを節約する
    val options = BitmapFactory.Options().apply { inSampleSize = 2 }
    val bitmap = BitmapFactory.decodeFile(imagePath, options) ?: return@withContext emptyList()
    val image = InputImage.fromBitmap(cropToProductPhoto(bitmap), 0)
    suspendCancellableCoroutine { cont ->
      labeler.process(image)
        .addOnSuccessListener { labels ->
          if (cont.isActive) cont.resume(labels.map { ImageLabel(it.text, it.confidence) })
        }
        .addOnFailureListener {
          if (cont.isActive) cont.resume(emptyList())
        }
    }
  }

  companion object {
    /** 縦がこの倍率より長い画像は、スマホの画面のスクショとみなす */
    private const val SCREENSHOT_RATIO = 1.5f

    /** 通販画面の上にある時計や検索欄の高さ（全体に対する割合） */
    private const val HEADER_RATIO = 0.1f

    /** 縦長のスクショなら、商品写真がありそうな「検索欄のすぐ下の正方形」だけを切り抜く */
    internal fun cropToProductPhoto(bitmap: Bitmap): Bitmap {
      val width = bitmap.width
      if (bitmap.height < width * SCREENSHOT_RATIO) return bitmap
      return Bitmap.createBitmap(bitmap, 0, (bitmap.height * HEADER_RATIO).toInt(), width, width)
    }
  }
}
