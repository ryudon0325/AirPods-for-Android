package jp.airpodshub.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class ConnectionMonitorService : Service() {
    companion object { @Volatile var running = false; const val CYCLE = "jp.airpodshub.app.CYCLE" }
    private var adapter: BluetoothAdapter? = null
    private var profile: BluetoothProfile? = null
    private var client: AapClient? = null
    private lateinit var overlay: StatusOverlay
    private var previousMode = 0
    private var wasConnected = false
    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(p: Int, proxy: BluetoothProfile) { profile = proxy; refresh() }
        override fun onServiceDisconnected(p: Int) { profile = null; closeClient() }
    }
    private val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { refresh() } }
    override fun onCreate() {
        super.onCreate(); running = true; overlay = StatusOverlay(this)
        val channel = NotificationChannel("connection", "AirPods接続の監視", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(101, NotificationCompat.Builder(this, "connection").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("AirPods Hub").setContentText("Bluetoothの接続状態を監視しています").setContentIntent(open).setOngoing(true).build())
        adapter = getSystemService(BluetoothManager::class.java)?.adapter
        ContextCompat.registerReceiver(this, receiver, IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        try { adapter?.getProfileProxy(this, listener, BluetoothProfile.A2DP) } catch (_: SecurityException) { stopSelf() }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CYCLE) {
            val c = client
            if (c?.isReady == true) {
                val next = when (c.mode) { 2 -> AncMode.TRANSPARENCY; 3 -> AncMode.ADAPTIVE; 4 -> AncMode.ANC; else -> null }
                if (next != null) ControlBridge.send(next)
            }
        }
        return START_NOT_STICKY
    }
    private fun refresh() {
        try {
            val device = adapter?.bondedDevices?.firstOrNull { it.name?.contains("airpods", true) == true && profile?.getConnectionState(it) == BluetoothProfile.STATE_CONNECTED }
            if (device == null) { wasConnected = false; previousMode = 0; closeClient(); return }
            if (!wasConnected) { wasConnected = true; overlay.show("AirPods 接続済み") }
            if (client == null) { val c = AapClient(adapter, device) {
                val mode = client?.mode ?: 0
                if (previousMode != 0 && mode != 0 && previousMode != mode) overlay.show(when(mode) { 1 -> "オフ"; 2 -> "ノイズキャンセリング"; 3 -> "外部音取り込み"; 4 -> "適応型"; else -> "モード変更" })
                if (mode != 0) previousMode = mode
                TileService.requestListeningState(this, android.content.ComponentName(this, NoiseTileService::class.java))
            }; client = c; ControlBridge.client = c; c.start() }
        } catch (_: SecurityException) { closeClient() }
    }
    private fun closeClient() { val c = client; if (ControlBridge.client === c) ControlBridge.client = null; c?.stop(); client = null }
    override fun onDestroy() { overlay.remove(); closeClient(); unregisterReceiver(receiver); profile?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }; running = false; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}

class NoiseTileService : TileService() {
    override fun onStartListening() { super.onStartListening(); updateTile() }
    private fun updateTile() {
        val c = ControlBridge.client
        qsTile?.apply { label = "AirPods ノイズ制御"; subtitle = when { !ConnectionMonitorService.running -> "アプリで監視を開始"; c?.isReady != true -> "接続待ち"; c.mode !in 2..4 -> "モード取得待ち"; else -> when(c.mode) { 2 -> "ノイズキャンセリング"; 3 -> "外部音取り込み"; else -> "適応型" } }; state = if (ConnectionMonitorService.running && c?.isReady == true && c.mode in 2..4) Tile.STATE_ACTIVE else Tile.STATE_UNAVAILABLE; updateTile() }
    }
    override fun onClick() {
        super.onClick()
        if (ConnectionMonitorService.running && ControlBridge.client?.isReady == true && ControlBridge.client?.mode in 2..4) startService(Intent(this, ConnectionMonitorService::class.java).setAction(ConnectionMonitorService.CYCLE))
        updateTile()
    }
}
