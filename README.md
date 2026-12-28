# minamo

スクリーンショットから「欲しいもの」を整理し、見直す時期を知らせる Android アプリです。
サーバー・ログイン・課金・広告はなく、データは端末の中に保存します。

## 開発

必要なもの：Android Studio、Android SDK 37。API キーは不要です。

`debug.keystore` がない場合は、プロジェクト直下に作ります。

```bash
keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -dname "CN=Android Debug" -keyalg RSA -validity 10000
```

テストと Lint（`app/build/screenshots` に主要画面の画像も出力されます）：

```bash
./gradlew testDebugUnitTest lintRelease
```

公開用ファイル（AAB）の作成は [docs/release/checklist.md](docs/release/checklist.md) を参照してください。

## 構成（`app/src/main/java/com/example`）

| 場所 | 役割 |
|---|---|
| `domain/` | 画面や OS に依存しないモデルと計算（次に通知する時刻、ジャンル分類、URL 検証） |
| `data/` | 保存（Room、DataStore、画像ファイル）と文字の読み取り（ML Kit） |
| `system/` | OS との接点（アラーム、通知、外部アプリからの Intent の検証、定期清掃） |
| `ui/` | Compose の画面と `MinamoViewModel` |

## 変更するときの注意

- DB の項目を変えたら `AppDatabase` の `version` を上げ、`MIGRATIONS` とテストを追加する。`app/schemas/` もコミットする。
- 通知時刻の判断は `ReminderSchedulerLogic.nextAlarmAt` に集約している。別の場所で計算しない。
- `MainActivity` は他のアプリから呼び出せる。受け取る値は必ず `parseIncomingRequest` を通す。
- 通信や外部 SDK を追加したら、アプリ内のプライバシーポリシー（`strings.xml`）、`docs/release/` の文書、Play Console の申告も更新する。
- `*.jks` / `*.keystore` / パスワードはコミットしない。
