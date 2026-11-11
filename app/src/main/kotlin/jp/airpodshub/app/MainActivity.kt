package jp.airpodshub.app

import android.Manifest
import android.app.Application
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
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AncMode(val label: String) { OFF("オフ"), TRANSPARENCY("外部音取り込み"), ADAPTIVE("適応型"), ANC("ノイズキャンセリング") }
data class AirPodsUiState(val deviceName: String = "AirPods Pro 3", val connection: String = "接続状態を確認中", val volume: Float = 0.5f, val noiseMode: AncMode? = null, val monitoring: Boolean = false, val controlAvailable: Boolean = false, val conversation: Boolean? = null)

/** Android has no public API to control the AirPods-specific ANC protocol. */
interface NoiseControlGateway { val available: Boolean; fun setMode(mode: AncMode): Boolean }
class UnavailableNoiseControl : NoiseControlGateway { override val available = false; override fun setMode(mode: AncMode) = false }
object ControlBridge {
    var client: AapClient? = null
    fun send(mode: AncMode): Boolean { val c = client ?: return false; if (!c.isReady) return false; c.setMode(when(mode) { AncMode.OFF -> 1; AncMode.ANC -> 2; AncMode.TRANSPARENCY -> 3; AncMode.ADAPTIVE -> 4 }); return true }
}
class AirPodsViewModel(app: Application) : AndroidViewModel(app) {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val _state = MutableStateFlow(AirPodsUiState())
    val state = _state.asStateFlow()
    val noiseControl: NoiseControlGateway = object : NoiseControlGateway {
        override val available get() = ControlBridge.client?.isReady == true
        override fun setMode(mode: AncMode) = ControlBridge.send(mode)
    }
    fun updateNoise() { val c = ControlBridge.client; _state.update { it.copy(noiseMode = when(c?.mode) { 1 -> AncMode.OFF; 2 -> AncMode.ANC; 3 -> AncMode.TRANSPARENCY; 4 -> AncMode.ADAPTIVE; else -> null }, controlAvailable = c?.isReady == true, conversation = when(c?.conversation) { 1 -> true; 0 -> false; else -> null }) } }
    fun setConversation(enabled: Boolean) { val c = ControlBridge.client; if (c?.isReady == true) c.setConversation(enabled) }
    fun setNoise(mode: AncMode) { noiseControl.setMode(mode); updateNoise() }
    fun refreshVolume() { val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); _state.update { it.copy(volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max) } }
    fun setVolume(v: Float) { val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC); audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0f,1f)*max).toInt(), 0); refreshVolume() }
    fun setConnection(name: String?, connected: Boolean?) { _state.update { it.copy(deviceName = name ?: "AirPods Pro 3", connection = if (connected == true) "接続済み" else if (connected == false) "未接続" else "接続状態を確認中") } }
    fun setMonitoring(value: Boolean) { _state.update { it.copy(monitoring = value) } }
}

class MainActivity : ComponentActivity() {
    private lateinit var model: AirPodsViewModel
    private var adapter: BluetoothAdapter? = null
    private var profile: BluetoothProfile? = null
    private var registered = false
    private var localClient: AapClient? = null
    private var overlayRequestPending = false
    private var overlayEnabled by mutableStateOf(false)
    private val requestBluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) connectProfile(); refreshConnection() }
    private val requestNotification = registerForActivityResult(ActivityResultContracts.RequestPermission()) { startMonitoring() }
    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(p: Int, proxy: BluetoothProfile) { profile = proxy; refreshConnection() }
        override fun onServiceDisconnected(p: Int) { profile = null; refreshConnection() }
    }
    private val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { refreshConnection(); model.refreshVolume() } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = androidx.lifecycle.ViewModelProvider(this)[AirPodsViewModel::class.java]
        adapter = getSystemService(BluetoothManager::class.java)?.adapter
        val filter = IntentFilter().apply { addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(BluetoothAdapter.ACTION_STATE_CHANGED); addAction("android.media.VOLUME_CHANGED_ACTION") }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED); registered = true
        if (hasBluetooth()) connectProfile()
        setContent { LaunchedEffect(Unit) { while (true) { model.updateNoise(); model.setMonitoring(ConnectionMonitorService.running); kotlinx.coroutines.delay(1000) } }; val state by model.state.collectAsState(); AirPodsScreen(state, state.controlAvailable, onNoise = model::setNoise, onConversation = model::setConversation, onVolume = model::setVolume, onPermission = { if (Build.VERSION.SDK_INT >= 31) requestBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) }, onBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }, onConnect = ::connectAirPods, onOverlay = ::toggleOverlay, overlayEnabled = overlayEnabled, onMonitor = { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS) else startMonitoring() }, onStopMonitor = { stopService(Intent(this, ConnectionMonitorService::class.java)); model.setMonitoring(false) }, hasPermission = hasBluetooth()) }
    }
    override fun onResume() { super.onResume(); AppVisibility.foreground = true; if (overlayRequestPending) { overlayRequestPending = false; if (Settings.canDrawOverlays(this)) getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("overlay", true).apply() }; overlayEnabled = Settings.canDrawOverlays(this) && getSharedPreferences("settings", MODE_PRIVATE).getBoolean("overlay", false); model.refreshVolume(); refreshConnection() }
    override fun onStop() { AppVisibility.foreground = false; stopLocalClient(); super.onStop() }
    override fun onDestroy() { if (registered) unregisterReceiver(receiver); profile?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }; super.onDestroy() }
    private fun hasBluetooth() = Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private fun connectProfile() { try { if (profile == null) adapter?.getProfileProxy(this, listener, BluetoothProfile.A2DP) } catch (_: SecurityException) {} }
    private fun refreshConnection() {
        if (!hasBluetooth()) { model.setConnection(null, false); return }
        try {
            val paired = adapter?.bondedDevices?.filter { it.name?.contains("airpods", ignoreCase = true) == true }.orEmpty()
            val device = paired.firstOrNull { profile?.getConnectionState(it) == BluetoothProfile.STATE_CONNECTED } ?: paired.firstOrNull()
            val connected = if (device == null) false else profile?.getConnectionState(device)?.let { it == BluetoothProfile.STATE_CONNECTED }
            model.setConnection(device?.name, connected)
            if (connected == true && device != null && !ConnectionMonitorService.running && localClient == null) {
                val client = AapClient(adapter, device) { model.updateNoise() }; localClient = client; ControlBridge.client = client; client.start(); model.updateNoise()
            } else if (connected == false && localClient != null) stopLocalClient()
        } catch (_: SecurityException) { model.setConnection(null, null) }
    }
    private fun toggleOverlay() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        if (Settings.canDrawOverlays(this) && prefs.getBoolean("overlay", false)) prefs.edit().putBoolean("overlay", false).apply()
        else if (Settings.canDrawOverlays(this)) prefs.edit().putBoolean("overlay", true).apply()
        else { overlayRequestPending = true; startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + packageName))) }
        overlayEnabled = Settings.canDrawOverlays(this) && prefs.getBoolean("overlay", false)
    }
    private fun connectAirPods() {
        try {
            val device = adapter?.bondedDevices?.firstOrNull { it.name?.contains("airpods", true) == true }
            if (device == null) { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return }
            val currentProfile = profile
            Thread {
                var requested = false
                try {
                    org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothDevice;", "Landroid/bluetooth/BluetoothA2dp;")
                    val result = BluetoothDevice::class.java.getMethod("connect").invoke(device)
                    requested = if (result is Int) result == 0 else result == true
                } catch (_: Exception) { }
                if (!requested && currentProfile != null) try { requested = currentProfile.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(currentProfile, device) == true } catch (_: Exception) { }
                android.os.Handler(mainLooper).postDelayed({ if (!isFinishing && profile?.getConnectionState(device) != BluetoothProfile.STATE_CONNECTED) startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }, if (requested) 12000 else 1000)
            }.start()
        } catch (_: SecurityException) { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }
    private fun stopLocalClient() { val c = localClient; if (ControlBridge.client === c) ControlBridge.client = null; c?.stop(); localClient = null; model.updateNoise() }
    private fun startMonitoring() {
        if (!hasBluetooth()) { if (Build.VERSION.SDK_INT >= 31) requestBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT); return }
        try { stopLocalClient(); ContextCompat.startForegroundService(this, Intent(this, ConnectionMonitorService::class.java)); model.setMonitoring(true) } catch (_: Exception) { model.setMonitoring(false) }
    }
}

private val springSpec = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
private val ink = Color(0xFF202A3C)
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AirPodsScreen(state: AirPodsUiState, controlAvailable: Boolean, onNoise: (AncMode) -> Unit, onConversation: (Boolean) -> Unit, onVolume: (Float) -> Unit, onPermission: () -> Unit, onBluetooth: () -> Unit, onConnect: () -> Unit, onOverlay: () -> Unit, overlayEnabled: Boolean, onMonitor: () -> Unit, onStopMonitor: () -> Unit, hasPermission: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    var pillText by remember { mutableStateOf("") }
    var pillVisible by remember { mutableStateOf(false) }
    var lastConnection by remember { mutableStateOf<String?>(null) }
    var lastMode by remember { mutableStateOf<AncMode?>(null) }
    LaunchedEffect(state.connection, state.noiseMode) {
        val message = when {
            lastConnection != null && lastConnection != state.connection && state.connection == "接続済み" -> "AirPods 接続済み"
            lastMode != null && state.noiseMode != null && lastMode != state.noiseMode -> state.noiseMode.label
            else -> null
        }
        lastConnection = state.connection; lastMode = state.noiseMode
        if (message != null) { pillText = message; pillVisible = true; kotlinx.coroutines.delay(2000); pillVisible = false }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFFE9EDF3))) {
        Box(Modifier.offset(x = (-90).dp, y = 20.dp).size(300.dp).blur(70.dp).background(Color(0xFFB6CFFF), CircleShape))
        Box(Modifier.align(Alignment.BottomEnd).offset(x = 80.dp, y = 70.dp).size(290.dp).blur(70.dp).background(Color(0xFFD4C8ED), CircleShape))
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column { Text("AIRPODS HUB", color = ink.copy(alpha = .58f), fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(state.deviceName, color = ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold) }
                TextButton(onClick = { sheet = true }) { Text("詳細", color = ink) }
            }
            Spacer(Modifier.height(12.dp)); Text(state.connection, color = ink.copy(alpha = .65f), fontSize = 14.sp, modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(24.dp))
            VolumeControl(state.volume) { v -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onVolume(v) }
            Spacer(Modifier.height(26.dp)); Text("音量", color = ink, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(26.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().clickable { expanded = !expanded; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text("ノイズコントロール", fontWeight = FontWeight.SemiBold, color = ink); Text(state.noiseMode?.label ?: "接続待ち", fontSize = 12.sp, color = ink.copy(alpha = .58f)) }; Text(if (expanded) "⌃" else "⌄", color = ink, fontSize = 22.sp)
                }
                AnimatedVisibility(expanded, enter = expandVertically(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)), exit = shrinkVertically(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))) {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) { AncMode.entries.forEach { mode -> Text(mode.label + if (!controlAvailable) "  ·  利用不可" else "", color = ink.copy(alpha = if (controlAvailable) 1f else .45f), modifier = Modifier.fillMaxWidth().clickable(enabled = controlAvailable) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onNoise(mode) }.padding(vertical = 8.dp)) } }
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth()) { Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { Column { Text("会話検知", color = ink, fontWeight = FontWeight.SemiBold); Text(if (!controlAvailable) "接続待ち" else if (state.conversation == null) "現在の設定は未確認" else if (state.conversation) "オン" else "オフ", color = ink.copy(alpha = .58f), fontSize = 12.sp) }; Switch(checked = state.conversation == true, onCheckedChange = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onConversation(it) }, enabled = controlAvailable) } }
            Spacer(Modifier.height(22.dp)); if (!hasPermission) Button(onClick = onPermission) { Text("Bluetoothの権限を許可") } else { if (state.connection == "未接続") Button(onClick = onConnect) { Text("接続する") }; OutlinedButton(onClick = onBluetooth) { Text("Bluetooth設定を開く") } }
            TextButton(onClick = onOverlay) { Text(if (overlayEnabled) "画面上の通知をオフ" else "画面上の通知をオン", color = ink.copy(alpha = .75f)) }
            Text("画面上の通知は接続状態の監視中に表示されます", color = ink.copy(alpha = .58f), fontSize = 12.sp)
            TextButton(onClick = if (state.monitoring) onStopMonitor else onMonitor) { Text(if (state.monitoring) "接続状態の監視を停止" else "接続状態を監視", color = ink.copy(alpha = .75f)) }
        }
        AnimatedVisibility(pillVisible, modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp), enter = androidx.compose.animation.expandHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)), exit = androidx.compose.animation.shrinkHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))) {
            Text(pillText, modifier = Modifier.background(Color(0xFF17191D), CircleShape).padding(horizontal = 24.dp, vertical = 12.dp), color = Color.White, fontSize = 13.sp)
        }
        if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = Color(0xFFF1F4F9).copy(alpha = 0.88f)) { SheetBackgroundBlur(); DeviceDetails(state); Spacer(Modifier.height(32.dp)) }
    }
}
@Composable fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) { Column(modifier.background(Color.White.copy(alpha = .48f), RoundedCornerShape(30.dp)).border(1.dp, Color.White.copy(alpha = .6f), RoundedCornerShape(30.dp)), content = content) }
@Composable fun VolumeControl(value: Float, onValue: (Float) -> Unit) {
    val animated by animateFloatAsState(value, springSpec, label = "volume")
    BoxWithConstraints(Modifier.width(104.dp).height(250.dp).background(Color.White.copy(alpha = .42f), RoundedCornerShape(36.dp)).border(1.dp, Color.White.copy(alpha = .7f), RoundedCornerShape(36.dp)).semantics { contentDescription = "メディア音量"; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f); setProgress { onValue(it); true } }.pointerInput(Unit) { detectVerticalDragGestures { change, _ -> onValue(1f - change.position.y / size.height); change.consume() } }, contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(animated.coerceIn(0f,1f)).background(Color.White.copy(alpha = .78f), RoundedCornerShape(36.dp)))
        Text("♪", modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), color = ink.copy(alpha = .7f), fontSize = 24.sp)
    }
    Slider(value = value, onValueChange = onValue, modifier = Modifier.width(220.dp), colors = SliderDefaults.colors(thumbColor = Color(0xFF627796), activeTrackColor = Color(0xFF627796)))
}
@Composable fun DeviceDetails(state: AirPodsUiState) { Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp)) { Text(state.deviceName, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = ink); Spacer(Modifier.height(8.dp)); Text(state.connection, color = ink.copy(alpha = .65f)); Spacer(Modifier.height(20.dp)); Text("ケースの開閉はAndroidの標準APIでは取得できません。", color = ink.copy(alpha = .65f), fontSize = 14.sp) } }
@Preview(showBackground = true) @Composable fun AirPodsPreview() { AirPodsScreen(AirPodsUiState(connection = "接続済み"), false, {}, {}, {}, {}, {}, {}, {}, false, {}, {}, true) }

/** Blur behind the actual sheet window when the OS and device support cross-window blur. */
@Composable fun SheetBackgroundBlur() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        if (Build.VERSION.SDK_INT >= 31 && window != null) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { setBlurBehindRadius(30) }
        }
        onDispose { if (Build.VERSION.SDK_INT >= 31 && window != null) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
    }
}
