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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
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
        setContent { LaunchedEffect(Unit) { while (true) { model.updateNoise(); model.setMonitoring(ConnectionMonitorService.running); kotlinx.coroutines.delay(1000) } }; val state by model.state.collectAsState(); HubTheme { AirPodsScreen(state, state.controlAvailable, onNoise = model::setNoise, onConversation = model::setConversation, onVolume = model::setVolume, onPermission = { if (Build.VERSION.SDK_INT >= 31) requestBluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT) }, onBluetooth = { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }, onConnect = ::connectAirPods, onOverlay = ::toggleOverlay, overlayEnabled = overlayEnabled, onMonitor = { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestNotification.launch(Manifest.permission.POST_NOTIFICATIONS) else startMonitoring() }, onStopMonitor = { stopService(Intent(this, ConnectionMonitorService::class.java)); model.setMonitoring(false) }, hasPermission = hasBluetooth()) } }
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
@Composable private fun HubTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(context) else darkColorScheme(
        primary = Color(0xFFC8C3FF), onPrimary = Color(0xFF302C60),
        primaryContainer = Color(0xFF484379), onPrimaryContainer = Color(0xFFE4DFFF),
        secondaryContainer = Color(0xFF45465A), onSecondaryContainer = Color(0xFFE1E0F9),
        surface = Color(0xFF14131B), onSurface = Color(0xFFE7E1EC),
        surfaceVariant = Color(0xFF49454F), onSurfaceVariant = Color(0xFFCAC4D0), outline = Color(0xFF938F99)
    )
    MaterialExpressiveTheme(colorScheme = colors, content = content)
}
private val glassShape = RoundedCornerShape(28.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun AirPodsScreen(state: AirPodsUiState, controlAvailable: Boolean, onNoise: (AncMode) -> Unit, onConversation: (Boolean) -> Unit, onVolume: (Float) -> Unit, onPermission: () -> Unit, onBluetooth: () -> Unit, onConnect: () -> Unit, onOverlay: () -> Unit, overlayEnabled: Boolean, onMonitor: () -> Unit, onStopMonitor: () -> Unit, hasPermission: Boolean) {
    val colors = MaterialTheme.colorScheme
    val white = colors.onSurface
    var sheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
            @Suppress("DEPRECATION")
            window.statusBarColor = colors.surface.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colors.surface.toArgb()
        }
    }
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
    Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { scaffoldPadding ->
        Box(Modifier.fillMaxSize().background(colors.surface).padding(scaffoldPadding).systemBarsPadding()) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val volumeHeight = (maxHeight * 0.29f).coerceIn(100.dp, 190.dp)
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(state.deviceName, color = white, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                            Text(state.connection, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        TextButton(onClick = { sheet = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("設定", color = white) }
                    }
                    Spacer(Modifier.weight(1f))
                    NoiseModeCard(state.noiseMode, controlAvailable) { mode -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onNoise(mode) }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth().height(volumeHeight + 20.dp).background(colors.surfaceContainerHigh, glassShape).padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("メディア", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            Text("${(state.volume * 100).toInt()}%", color = white, style = MaterialTheme.typography.headlineMedium)
                        }
                        VolumeControl(state.volume, volumeHeight) { onVolume(it) }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val connected = state.connection == "接続済み"
                        ActionButton(if (!hasPermission) "権限を許可" else if (connected) "接続済み・設定" else "接続", Modifier.weight(1f), false) { if (!hasPermission) onPermission() else if (connected) onBluetooth() else onConnect() }
                        ActionButton(if (state.monitoring) "監視中 · ON" else "監視 · OFF", Modifier.weight(1f), state.monitoring) { if (state.monitoring) onStopMonitor() else onMonitor() }
                    }
                }
            }
            AnimatedVisibility(pillVisible, modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp), enter = androidx.compose.animation.expandHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)), exit = androidx.compose.animation.shrinkHorizontally(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))) {
                Text(pillText, modifier = Modifier.background(Color.Black, CircleShape).padding(horizontal = 24.dp, vertical = 12.dp), color = white, fontSize = 13.sp)
            }
            if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = colors.surfaceContainerHigh, contentColor = white) {
                SheetBackgroundBlur()
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                    Text("設定", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = onBluetooth, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Bluetooth設定を開く", color = white) }
                    TextButton(onClick = onOverlay, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if (overlayEnabled) "画面上の通知をオフ" else "画面上の通知をオン", color = white) }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable private fun ActionButton(label: String, modifier: Modifier = Modifier, active: Boolean, action: () -> Unit) {
    FilledTonalButton(onClick = action, modifier = modifier.height(52.dp), shape = RoundedCornerShape(26.dp),
        colors = if (active) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) else ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable private fun NoiseModeCard(selected: AncMode?, enabled: Boolean, onMode: (AncMode) -> Unit) {
    val modes = listOf(AncMode.OFF, AncMode.TRANSPARENCY, AncMode.ADAPTIVE, AncMode.ANC)
    val labels = listOf("オフ", "外部音取込", "適応型", "ノイキャン")
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxWidth(), shape = glassShape, color = colors.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
            Text("ノイズコントロール", modifier = Modifier.padding(start = 10.dp, bottom = 6.dp), color = colors.onSurface, style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                modes.forEachIndexed { i, mode ->
                    val isSelected = selected == mode
                    Column(Modifier.weight(1f).heightIn(min = 84.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        FilledIconToggleButton(checked = isSelected, onCheckedChange = { onMode(mode) }, enabled = enabled,
                            modifier = Modifier.size(56.dp).semantics { contentDescription = labels[i] },
                            colors = IconButtonDefaults.filledIconToggleButtonColors(
                                containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer,
                                checkedContainerColor = colors.primary, checkedContentColor = colors.onPrimary,
                                disabledContainerColor = colors.onSurface.copy(alpha = .12f), disabledContentColor = colors.onSurface.copy(alpha = .38f))) {
                            ModeGlyph(i, LocalContentColor.current)
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(labels[i], color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .6f), style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable private fun ModeGlyph(index: Int, tint: Color) {
    Canvas(Modifier.size(26.dp)) {
        val w = size.width; val stroke = w * .075f
        drawArc(tint, 145f, 250f, false, topLeft = Offset(w*.14f,w*.12f), size = androidx.compose.ui.geometry.Size(w*.72f,w*.72f), style = Stroke(stroke, cap = StrokeCap.Round))
        drawLine(tint, Offset(w*.34f,w*.46f), Offset(w*.34f,w*.72f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w*.66f,w*.46f), Offset(w*.66f,w*.72f), stroke, StrokeCap.Round)
        when (index) {
            0 -> drawLine(tint, Offset(w*.16f,w*.82f), Offset(w*.84f,w*.14f), stroke, StrokeCap.Round)
            1 -> { drawArc(tint, 300f, 58f, false, topLeft = Offset(0f,0f), size = size, style = Stroke(stroke, cap = StrokeCap.Round)); drawArc(tint, 120f, 58f, false, topLeft = Offset(0f,0f), size = size, style = Stroke(stroke, cap = StrokeCap.Round)) }
            2 -> { drawLine(tint, Offset(w*.5f,0f), Offset(w*.5f,w*.17f), stroke, StrokeCap.Round); drawLine(tint, Offset(w*.42f,w*.08f), Offset(w*.58f,w*.08f), stroke, StrokeCap.Round) }
        }
    }
}

@Composable fun VolumeControl(value: Float, height: Dp = 240.dp, onValue: (Float) -> Unit) {
    val animated by animateFloatAsState(value, springSpec, label = "volume")
    val haptic = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(46.dp)
    Box(Modifier.width(92.dp).height(height).clip(shape).background(colors.surfaceVariant).border(1.dp, colors.outline, shape)
        .semantics { contentDescription = "メディア音量"; progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f); setProgress { onValue(it.coerceIn(0f, 1f)); true } }
        .pointerInput(Unit) { detectTapGestures { offset -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onValue((1f - offset.y / size.height).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectDragGestures(onDragStart = { offset -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onValue((1f - offset.y / size.height).coerceIn(0f, 1f)) }) { change, _ -> onValue((1f - change.position.y / size.height).coerceIn(0f, 1f)); change.consume() } }, contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(animated.coerceIn(0f, 1f)).background(colors.primary))
        SpeakerGlyph(if (value > .18f) colors.onPrimary else colors.onSurfaceVariant, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).size(26.dp))
    }
}
@Composable private fun SpeakerGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val p = Path().apply { moveTo(w*.1f,w*.36f); lineTo(w*.30f,w*.36f); lineTo(w*.55f,w*.15f); lineTo(w*.55f,w*.85f); lineTo(w*.30f,w*.64f); lineTo(w*.1f,w*.64f); close() }
        drawPath(p, color)
        drawArc(color, -55f, 110f, false, topLeft = Offset(w*.36f,w*.22f), size = androidx.compose.ui.geometry.Size(w*.53f,w*.56f), style = Stroke(w*.065f, cap = StrokeCap.Round))
    }
}
@Preview(showBackground = true, widthDp = 360, heightDp = 800) @Composable fun AirPodsPreview() { HubTheme { AirPodsScreen(AirPodsUiState(connection = "接続済み", noiseMode = AncMode.ANC, controlAvailable = true), true, {}, {}, {}, {}, {}, {}, {}, false, {}, {}, true) } }

@Composable fun SheetBackgroundBlur() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        if (Build.VERSION.SDK_INT >= 31 && window != null) { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND); window.attributes = window.attributes.apply { setBlurBehindRadius(30) } }
        onDispose { if (Build.VERSION.SDK_INT >= 31 && window != null) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND) }
    }
}
