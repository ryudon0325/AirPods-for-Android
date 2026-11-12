# AirPods Hub

AirPods ProをAndroidで使うための試作アプリです。接続状態の確認、メディア音量の操作、ノイズコントロールを一つの画面にまとめています。

現在のバージョンは **3.3** です。Galaxy S26とAirPods Pro 3での利用を想定していますが、実機での動作は未検証です。

## インストール

1. GitHubにログインして [AirPods-Hub.zip](AirPods-Hub.zip) をダウンロードします。リポジトリが非公開の場合は、アクセスできるアカウントが必要です。
2. Galaxyの「マイファイル」などでZIPを解凍します。
3. 中の `AirPods-Hub.apk` を開き、画面の案内に従ってインストールします。

APKはテスト用のデバッグ署名版です。Google Playから配布されるアプリではありません。以前の同一署名の版からは上書き更新できます。別の鍵でビルドしたAPKは上書きできないため、開発を継続する場合は署名鍵の管理が必要です。

## 使い方

1. GalaxyのBluetooth設定でAirPodsをペアリングします。
2. アプリを開き、「付近のデバイス」へのアクセスを許可します。
3. 未接続の場合は「接続」を押します。アプリからの接続に失敗した場合は、Bluetooth設定で接続してください。接続済みの端末を切断するときもBluetooth設定を使います。
4. メディア音量は画面右側の縦型コントロールをタップまたはドラッグして変更できます。
5. AirPodsとの設定通信用の接続が利用可能になると、ノイズコントロールを選択できます。選択状態はAirPodsからの通知を受けて更新します。

## クイック設定と画面上の通知

- 「監視 · OFF」を押すと、通知を表示しながら接続状態の監視を開始します。もう一度押すと停止します。
- Galaxyのクイック設定の編集画面で「AirPods ノイズ制御」タイルを追加できます。タイルは**監視中**かつ**AirPodsとの設定通信が利用可能で、現在のモードを取得済み**の場合に使用できます。順序はノイズキャンセリング → 外部音取り込み → 適応型 → ノイズキャンセリングです。
- 他のアプリの上に接続・モード変更の通知を表示するには、画面上部の「設定」から「画面上の通知をオン」を選び、表示される権限を許可します。通知の表示には接続状態の監視も必要です。

## 制限

- ノイズコントロールとアプリ内からの接続要求は、Androidの非公開Bluetooth APIと非公式のAirPods通信を使用します。OS・端末・ファームウェアにより動作しない場合があります。
- バッテリー表示、ケース開閉の自動検出、ケース開閉に連動するポップアップはありません。
- 会話検知用の通信処理はありますが、現在の画面には操作UIがありません。
- 詳細シートの背面ぼかしはAndroid 12以降で要求しますが、端末や設定によって表示されない場合があります。

詳しい仕様・権限・構成は [仕様書](docs/SPECIFICATION.md) を参照してください。

## 開発・ビルド

Android Studioでリポジトリを開き、Gradleを同期して `app` を実行してください。Android SDK 35とJDK 17以上を使用します。Gradleからビルドする場合は、Gradle 8.9で `gradle assembleDebug` を実行します。プロジェクトにはGradle Wrapperを含めていません。

主なソース：

- [画面と状態管理](app/src/main/kotlin/jp/airpodshub/app/MainActivity.kt)
- [接続監視とクイック設定タイル](app/src/main/kotlin/jp/airpodshub/app/ConnectionMonitorService.kt)
- [画面上の通知](app/src/main/kotlin/jp/airpodshub/app/StatusOverlay.kt)
- [AirPods通信](app/src/main/java/jp/airpodshub/app/AapClient.java)
- [権限とサービスの宣言](app/src/main/AndroidManifest.xml)

AirPodsはApple Inc.の商標です。本アプリはAppleの公式アプリではありません。
