package com.minamowish.backend

/** 画像認識の答え。英語の名前（例："Shoe"）と、どのくらい自信があるか（0〜1） */
data class ImageLabel(val name: String, val confidence: Float)

/**
 * 画像認識の答え（英語のラベル）を、minamo のジャンルに置き換える。
 * ML Kit の決まった447種類のうち、ジャンルがはっきり決まるものだけを使う。
 * 「本」にあたるラベルはないので、本は文字だけで見分ける。
 */
object ImageGenreMapper {
  /** これより自信が低い答えは使わない */
  private const val MIN_CONFIDENCE = 0.7f

  /** 2番目のジャンルとの差がこれより小さいときは、迷っているとみなして使わない */
  private const val MIN_LEAD = 0.1f

  private val genreByLabel: Map<String, String> = buildMap {
    put("コスメ", "Lipstick")
    put(
      "ファッション",
      "Dress, Shoe, Sneakers, Jacket, Jeans, Denim, Shorts, Blazer, Outerwear, Gown, Hat, Cap, Beanie, Scarf, Tie, " +
        "Handbag, Bag, Sunglasses, Glasses, Necklace, Bracelet, Bangle, Ring, Jewellery, Swimwear, Leggings, Tights, " +
        "Jersey, Polo, Tuxedo, Costume, Sari, Umbrella",
    )
    put(
      "家具・インテリア",
      "Couch, Loveseat, Chair, Desk, Bench, Shelf, Cabinetry, Drawer, Curtain, Pillow, Cushion, Lampshade, Bunk bed, " +
        "Flowerpot, Bedroom, Armrest",
    )
    put("暮らし", "Tableware, Cookware and bakeware, Cutlery, Cup, Saucer, Porcelain, Cappuccino, Coffee, Placemat")
    put("文具・ガジェット", "Computer, Mobile phone, Television, Subwoofer")
    put("推し活", "Stuffed toy, Plush, Doll, Ragdoll, Toy")
    put("音楽", "Musical instrument, Piano")
  }.flatMap { (genre, labels) -> labels.split(", ").map { it to genre } }.toMap()

  /** ラベルからジャンルを決める。自信がなければ null */
  fun genreFor(labels: List<ImageLabel>): String? {
    val bestByGenre = labels
      .filter { it.name in genreByLabel }
      .groupBy { genreByLabel.getValue(it.name) }
      .mapValues { (_, found) -> found.maxOf { it.confidence } }
    val ranked = bestByGenre.entries.sortedByDescending { it.value }
    val first = ranked.firstOrNull() ?: return null
    val secondConfidence = ranked.getOrNull(1)?.value ?: 0f
    val isSure = first.value >= MIN_CONFIDENCE && first.value - secondConfidence >= MIN_LEAD
    return first.key.takeIf { isSure }
  }
}
