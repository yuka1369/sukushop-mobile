package com.minamowish.backend

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 画像認識の答えの使い方。認識そのものは ML Kit が行うので、ここでは試さない */
@RunWith(RobolectricTestRunner::class)
class ImageGenreMapperTest {
  private fun genre(vararg labels: Pair<String, Float>) =
    ImageGenreMapper.genreFor(labels.map { (name, confidence) -> ImageLabel(name, confidence) })

  @Test fun `confident label becomes a genre`() {
    assertEquals("ファッション", genre("Shoe" to 0.95f, "Metal" to 0.99f))
    assertEquals("音楽", genre("Musical instrument" to 0.8f, "Chair" to 0.6f))
  }

  @Test fun `unsure or unrelated labels are ignored`() {
    assertNull("自信が低い", genre("Shoe" to 0.6f))
    assertNull("2つのジャンルで迷っている", genre("Chair" to 0.9f, "Dress" to 0.85f))
    assertNull("ジャンルと関係ない", genre("Sky" to 0.99f))
    assertNull(genre())
  }

  @Test fun `image is used only when the text says nothing`() {
    val shoe = "ファッション"
    assertEquals("文字で決まれば文字を優先", "本", OnDeviceOcrAnalyzer.chooseGenre("文庫本 新刊", shoe))
    assertEquals(shoe, OnDeviceOcrAnalyzer.chooseGenre("AB-1234 ブラック", shoe))
    assertEquals("その他", OnDeviceOcrAnalyzer.chooseGenre("AB-1234 ブラック", null))
  }

  @Test fun `only the product area of a tall screenshot is used`() {
    val cropped = OnDeviceImageLabeler.cropToProductPhoto(Bitmap.createBitmap(540, 1170, Bitmap.Config.ARGB_8888))
    assertEquals(540 to 540, cropped.width to cropped.height)
    val photo = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
    assertSame(photo, OnDeviceImageLabeler.cropToProductPhoto(photo))
  }
}
