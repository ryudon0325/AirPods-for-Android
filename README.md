# AirPods-for-Android
AirPodsをAndroidで使えるようにするソフトウエアの開発

## APKのインストール

[AirPods Hub APKをダウンロード](AirPods-Hub-debug.apk)（GitHubのファイル画面でダウンロードボタンを押してください）。非公開リポジトリの場合、GitHubへのログインが必要です。GalaxyでAPKを開いてインストールし、「付近のデバイス」を許可してください。

このAPKはテスト用のデバッグ版です。Galaxy実機での動作確認はまだ行っていません。更新版は同じ署名鍵で署名する必要があります。

## 対応機能

ペアリング済みで名前にAirPodsを含む端末の表示、メディアオーディオ接続状態の確認、AndroidのBluetooth設定への移動。接続と切断はBluetooth設定で行います。名前を変更したAirPodsは検出されない場合があります。

ノイズコントロール、操作の割り当て、左右・ケース別のバッテリー表示には対応していません。

## ビルド

Android Studioで開いてGradle同期し、Android SDK 35とJDK 17以上を使ってビルドしてください。Android 8.0以降に対応します。
