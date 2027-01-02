package com.minamowish.backend

import java.text.Normalizer

/**
 * 商品のジャンル分け。通信も AI モデルも使わず、辞書だけで動く軽い自然言語処理。
 *
 * 1. 文字をそろえる（全角・半角・大文字・小文字）
 * 2. 辞書にある最も長い語で区切る（最長一致）。「サングラス」を「グラス」と読まない
 * 3. 日本語は後ろの語が本体なので、ひと続きの言葉の最後の語を重く数える。「シングルベッド」はベッド
 * 4. 価格までの行（商品名のある所）を重く数え、メニューや「関連商品」以降は数えない
 *
 * 辞書やルールを変えたら GenreAccuracyTest で正解率を確かめる。
 */
object GenreClassifier {
  const val OTHER = "その他"

  private val vocabulary: List<Pair<String, String>> = listOf(
    "コスメ" to """
      リップ リップクリーム 口紅 グロス ティント ファンデ ファンデーション コスメ 化粧品 アイシャドウ アイブロウ 眉マスカラ マスカラ
      化粧水 美容液 乳液 美白 洗顔 洗顔料 クレンジング チーク ハイライト コンシーラー アイライナー アイライン アイパレット パレット
      日焼け止め UVクリーム スキンケア メイク メイクブラシ 香水 オードトワレ オードパルファム フレグランス ネイル マニキュア 下地
      フェイスパウダー パウダー フェイスマスク シートマスク フェイスパック ヘアオイル ヘアミルク ヘアワックス ハンドクリーム
      ボディクリーム ビューラー つけまつげ 美顔器 コットンパフ トナー セラム
    """,
    "ファッション" to """
      ワンピース スカート パンツ ズボン ジーンズ デニム スラックス レギンス ニット セーター カーディガン ジャケット コート アウター
      ダウン ブルゾン ベスト シャツ ブラウス カットソー トップス パーカー スウェット トレーナー スーツ ドレス 水着 浴衣 着物
      パジャマ ルームウェア 下着 ブラジャー ショーツ 靴下 ソックス タイツ ストッキング スニーカー ブーツ パンプス サンダル
      ローファー ヒール シューズ 靴 革靴 バッグ トート リュック バックパック ポーチ 財布 カードケース 名刺入れ キーケース ベルト
      ネクタイ マフラー ストール スカーフ 手袋 帽子 キャップ ニット帽 ハット 傘 日傘 サングラス 眼鏡 メガネ 腕時計 アクセサリー
      ピアス イヤリング ネックレス ペンダント ブレスレット リング 指輪 ヘアアクセ ヘアクリップ コーデ 洋服
    """,
    "家具・インテリア" to """
      ソファ ソファー ラグ カーペット 絨毯 マット カーテン ブラインド 照明 ランプ ライト シーリングライト デスクライト テーブル
      デスク 机 チェア 椅子 座椅子 スツール ベンチ 棚 本棚 ラック シェルフ ブックシェルフ キャビネット チェスト タンス ドレッサー
      収納 収納ケース 収納ボックス ハンガー ハンガーラック インテリア 観葉植物 造花 ベッド マットレス 布団 毛布 枕 シーツ 寝具
      クッション 花瓶 フラワーベース 鏡 ミラー 姿見 テレビ台 テレビボード ポスターフレーム 壁掛け時計 掛け時計 置き時計 家具
    """,
    "暮らし" to """
      マグ マグカップ コップ カップ グラス 食器 お皿 皿 プレート 茶碗 お椀 小鉢 器 陶器 箸 カトラリー スプーン フォーク
      キッチン 鍋 フライパン やかん 包丁 まな板 ボウル トング コーヒー コーヒーミル 紅茶 ティー ティーポット 急須 タオル
      バスタオル ブランケット 雑貨 お弁当 弁当箱 ランチボックス 水筒 タンブラー ボトル 保存容器 アロマ キャンドル お香
      ディフューザー フォトアルバム フォトフレーム 写真立て エプロン カゴ バスケット 調理器具 レジャーシート
    """,
    "日用品" to """
      洗剤 洗濯洗剤 柔軟剤 漂白剤 シャンプー トリートメント コンディショナー ボディソープ 石鹸 入浴剤 ティッシュ トイレットペーパー
      キッチンペーパー ウェットティッシュ 歯ブラシ 歯磨き 歯磨き粉 マウスウォッシュ ハンドソープ 消毒 除菌 消臭剤 芳香剤 ゴミ袋
      ラップ スポンジ クリーナー マスク 電池 カミソリ 綿棒 絆創膏 生理用品 ナプキン おむつ 防虫剤 殺虫剤 カイロ 日用品
    """,
    "文具・ガジェット" to """
      イヤホン ヘッドホン ヘッドセット キーボード マウス マウスパッド モニター ディスプレイ 充電器 充電ケーブル ケーブル バッテリー
      モバイルバッテリー アダプター アダプタ 電源 プラグ スマホ スマートフォン iPhone iPad タブレット パソコン
      ノートパソコン ノートPC SSD HDD USB HDMI Bluetooth ワイヤレス スピーカー カメラ レンズ 三脚
      ドライブレコーダー スマートウォッチ プロジェクター プリンター ルーター ゲーム機 コントローラー テレビ ガジェット 家電 冷蔵庫
      洗濯機 掃除機 炊飯器 電子レンジ トースター ケトル ホットプレート ミキサー ブレンダー 加湿器 除湿機 空気清浄機 扇風機
      サーキュレーター ヒーター エアコン ドライヤー ヘアアイロン シェーバー 電卓 ノート ペン ボールペン シャープペンシル シャーペン
      鉛筆 消しゴム マーカー 蛍光ペン インク 筆箱 ペンケース 文具 文房具 手帳 シール 付箋 万年筆 マスキングテープ ファイル
      バインダー クリップ ホッチキス はさみ ハサミ カッター 定規 便箋 封筒 メモ帳 スタンプ
    """,
    "本" to """
      本 漫画 マンガ まんが コミック コミックス 小説 単行本 文庫 新書 新刊 書籍 雑誌 写真集 画集 エッセイ 絵本 詩集 児童書
      図鑑 辞書 辞典 事典 参考書 問題集 教科書 単語帳 攻略本 ビジネス書 実用書 ラノベ ライトノベル 全巻 ムック 同人誌 電子書籍
    """,
    "推し活" to """
      推し 推し活 アクスタ アクリルスタンド アクリルキーホルダー アクキー キーホルダー ラバスト 缶バッジ トレカ トレーディングカード
      ぬい ぬいぐるみ ペンライト うちわ チェキ ブロマイド 生写真 フィギュア プラモデル コラボグッズ 公式グッズ キャラクターグッズ
      痛バ 痛バッグ 銀テープ 一番くじ ガチャ カプセルトイ クリアファイル
    """,
    "音楽" to """
      CD DVD Blu-ray ブルーレイ レコード アナログレコード レコードプレーヤー アナログ アルバム シングル ライブ コンサート
      チケット 楽器 ギター ベースギター エレキベース ウクレレ ピアノ キーボードスタンド ドラム バイオリン フルート トランペット
      サックス シンセサイザー 楽譜 アンプ エフェクター サントラ サウンドトラック 音楽
    """,
  )

  val categories: List<String> = vocabulary.map { it.first } + OTHER

  /** ジャンルの語を偶然含むだけの語。ここで先に区切り、数えない（ブラック⊃ラック、クリック⊃リック など） */
  private const val NEUTRAL_WORDS = """
      ブラック ブラケット ホワイトボード 日本 本体 本日 本店 本物 本革 本格 基本 本人 資本 グリップ クリック スリップ ストリップ
      トリップ パーティー ビューティー クオリティー コミュニティー ドライブ ライブラリ アーカイブ ユニット ボンネット トラック
      リラックス フラグ マグネット マグロ まぐろ スカイライト ハイライトシーン シールド フィールド ダウンロード カウントダウン
      クールダウン サイズダウン ヒールド コートジボワール スーツケース マットな マット仕上げ スタートアップ メイクアップアーティスト
      メモリーカード ギフトカード クレジットカード ポイントカード プレートナンバー リップル レコーダー ラップトップ ペンキ ペンション
      オープン スープ キャップ付き カップ麺 カップラーメン ティーン プロフィール ポスト セルフケア メンズ レディース ファイルサイズ
      コーヒー色 ブランド アカウント ボトルネック タブレット菓子 カメラマン ノートン
    """

  /** ここから下は別の商品が並ぶ、とみなす見出し */
  private val otherItemsHeadings = listOf(
    "関連商品", "関連する商品", "おすすめ商品", "おすすめの商品", "この商品を見た", "この商品を買った",
    "こんな商品も", "最近チェック", "閲覧履歴", "よく一緒に", "一緒に購入", "あわせて買いたい", "スポンサー",
  )

  private const val NAME_WEIGHT = 3
  private const val HEAD_WEIGHT = 2
  private const val MENU_GENRE_COUNT = 3

  /** 語 → ジャンル（数えない語は null） */
  private val dictionary: Map<String, String?> = buildMap {
    words(NEUTRAL_WORDS).forEach { put(it, null) }
    vocabulary.forEach { (genre, text) -> words(text).forEach { put(it, genre) } }
  }
  private val longestWord = dictionary.keys.maxOf { it.length }

  private val separators = Regex("[^\\p{L}\\p{N}ー-]+")
  private val priceMark = Regex("[¥￥]\\s?[0-9]|[0-9]\\s?円")

  fun classify(text: String): String {
    val lines = text.lines().filter { it.isNotBlank() }
    val lastNameLine = lines.indexOfFirst { priceMark.containsMatchIn(it) }
    val total = mutableMapOf<String, Int>()

    for ((index, line) in lines.withIndex()) {
      if (total.isNotEmpty() && otherItemsHeadings.any { it in line }) break
      val scores = scoreLine(line)
      if (scores.size >= MENU_GENRE_COUNT) continue
      val weight = if (index <= lastNameLine) NAME_WEIGHT else 1
      scores.forEach { (genre, score) -> total[genre] = (total[genre] ?: 0) + score * weight }
    }
    return categories.filter { it in total }.maxByOrNull { total.getValue(it) } ?: OTHER
  }

  private fun scoreLine(line: String): Map<String, Int> {
    val scores = mutableMapOf<String, Int>()
    for (token in normalize(line).split(separators)) {
      val found = segment(token)
      found.forEachIndexed { i, word ->
        val genre = dictionary[word] ?: return@forEachIndexed
        val weight = if (i == found.lastIndex) HEAD_WEIGHT else 1
        scores[genre] = (scores[genre] ?: 0) + density(word) * weight
      }
    }
    return scores
  }

  /** 左から順に、辞書にある最も長い語を取り出す */
  private fun segment(token: String): List<String> {
    val found = mutableListOf<String>()
    var start = 0
    while (start < token.length) {
      val word = (minOf(longestWord, token.length - start) downTo 1).firstNotNullOfOrNull { length ->
        token.substring(start, start + length).takeIf { it in dictionary && isWholeWord(token, start, it) }
      }
      if (word != null) found += word
      start += word?.length ?: 1
    }
    return found
  }

  private fun isWholeWord(token: String, start: Int, word: String): Boolean {
    val before = token.getOrNull(start - 1)
    val after = token.getOrNull(start + word.length)
    return when {
      // LCD の CD など、英数字の途中は語とみなさない
      word.all { it.isAsciiWordChar() } ->
        before?.isAsciiLetter() != true && after?.isAsciiLetter() != true
      // 1文字の語は誤りやすいので、言葉の最後だけ（「3本」は数なので除く）。「〜器」は家電が多い
      word.length == 1 ->
        after == null && before?.isDigit() != true && (word != "器" || before == null || before in 'ぁ'..'ん')
      else -> true
    }
  }

  /** 漢字は1文字の情報量が多いので、かな2文字ぶんに数える */
  private fun density(word: String): Int = word.sumOf { if (it in '一'..'龠') 2L else 1L }.toInt()

  private fun Char.isAsciiLetter() = this in 'a'..'z'

  private fun Char.isAsciiWordChar() = isAsciiLetter() || this in '0'..'9' || this == '-'

  private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()

  private fun words(text: String): List<String> = normalize(text).split(Regex("\\s+")).filter { it.isNotEmpty() }
}
