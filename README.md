# AirPods-for-Android
AirPodsをAndroidで使えるようにするソフトウエアの開発。

## インストール

GitHubにログインして [AirPods-Hub.zip](AirPods-Hub.zip) をダウンロードし、Galaxyの「マイファイル」で解凍して中のAPKを開いてください。バージョン2.1は以前と同じ署名鍵で署名しているため、以前のバージョンを更新できます。

## 機能

バージョン1.4で接続状態、バッテリー、ノイズコントロールを確認しやすい画面に更新しました。


Bluetooth設定への移動、ペアリング済みAirPodsの検出とオーディオ接続状態。バージョン1.1では実験的にAirPodsのバッテリー情報とノイズコントロールを追加しました。Bluetoothで接続後「AirPodsの設定に接続」を押してください。対応する通信が開けない端末では利用できません。ケースの残量はケースの状態で更新されない場合があります。Galaxy S26 / AirPods Pro 3の実機検証は未実施です。

AirPodsが複数登録されている場合は、現バージョンでは1台にする必要があります。AirPodsという名前を含まない機器は検出できません。設定通信はアプリが画面に表示されている間だけ有効です。

## 開発

Android Studio、Android SDK 35、JDK 17以上。Android 8.0以上。AAPはAppleが公開していないプロトコルであり、端末やファームウェアによって動作しないことがあります。

通信仕様は[LibrePodsのAAP資料](https://github.com/librepods-org/librepods/blob/main/docs/AAP%20Definitions.md)と[GreenPodsの実装](https://github.com/andrewkomkov/GreenPods)を参照しています。非公開Android APIへのアクセスに[HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)を利用します。

AirPods Pro 3の近接広告から、選択した近くの端末の推定バッテリーを表示できます（10%刻み、端末の識別は要確認）。

残量検索はBluetooth信号の受信のため位置情報権限を要求します。端末の位置を取得・送信しません。
