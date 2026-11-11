# AirPods Hub

AirPods Pro向けのAndroidアプリ。バージョン3.3ではJetpack Composeで音量とノイズコントロールを表示します。

## インストール

[AirPods-Hub.zip](AirPods-Hub.zip) をダウンロードして解凍し、APKを開いてください。以前のバージョンと同じ署名のデバッグ版です。

## 操作

- ペアリングと接続はBluetooth設定で行えます。アプリ内からの接続要求はAndroidのバージョンや機種によって制限されます。
- 音量は端末のメディア音量を変更します。
- ノイズコントロールは従来の非公開Bluetooth APIと非公式AirPods通信を使います。接続できない場合は選択できません。実際のモード通知を受けてから選択状態を更新します。
- 「接続状態を監視」を押すと、通知を表示するフォアグラウンドサービスが動作します。このサービスが稼働中で、AirPodsの現在モードが取得できた場合のみ、クイック設定タイルからモードを順送りできます。
- 会話検知はAAP経由で要求し、応答した状態を表示します。他アプリ上の通知はアプリ内で権限を許可し接続状態の監視を開始した場合に表示します。ケース開閉の自動検出は未対応です。詳細シートは手動で開きます。バッテリー表示はありません。

GalaxyとAirPodsの実機で動作することは未検証です。非公開APIは機種・OSにより機能しない場合があります。

## 開発

Android Studio、Android SDK 35、JDK 17以上。Compose UIと状態管理: `app/src/main/kotlin/jp/airpodshub/app/MainActivity.kt`、クイック設定とサービス: `ConnectionMonitorService.kt`、権限とサービス宣言: `app/src/main/AndroidManifest.xml`。AAP通信: `AapClient.java` / `AapCodec.java`。

詳細シートはAndroid 12以降でウィンドウ背面ぼかしを要求します。対応可否は端末・設定に依存します。

バージョン3.3ではダーク画面、直接操作できる縦型音量スライダー、常時表示のノイズモードを追加しました。接続済み状態からの切断はBluetooth設定で行います。
