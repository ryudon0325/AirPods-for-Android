package jp.airpodshub.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.bluetooth.le.ScanFilter;
import android.location.LocationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int INK = Color.rgb(30, 31, 33), SUB = Color.rgb(115, 118, 123);
    private static final int BLUE = Color.rgb(36, 115, 230), BACKGROUND = Color.rgb(246, 247, 249);
    private BluetoothAdapter adapter;
    private BluetoothProfile audioProfile;
    private boolean receiverRegistered;
    private LinearLayout page;
    private AapClient aap;
    private ScrollView currentScroll;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean connecting;
    private boolean foreground;
    private int genericBattery = -1;
    private int[] beaconBattery = {-1,-1,-1};
    private long beaconUpdated;
    private String beaconAddress;
    private BluetoothLeScanner scanner;
    private int scanTotal, appleTotal;
    private int scanError;
    private final java.util.LinkedHashSet<String> scanFormats = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashMap<String, Integer> candidates = new java.util.LinkedHashMap<>();
    private final ScanCallback scanCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            scanTotal++;
            if (result.getScanRecord() == null) return;
            byte[] apple = result.getScanRecord().getManufacturerSpecificData(0x004c);
            if (apple != null) {
                appleTotal++;
                StringBuilder format = new StringBuilder("長さ ").append(apple.length).append(" / 先頭 ");
                for (int i = 0; i < Math.min(5, apple.length); i++) format.append(String.format(Locale.ROOT, "%02X ", apple[i] & 255));
                if (scanFormats.size() < 8) scanFormats.add(format.toString());
            }
            int[] values = BatteryBeacon.parse(apple);
            if (values == null) return;
            String address;
            try { address = result.getDevice().getAddress(); } catch (SecurityException e) { return; }
            candidates.put(address, result.getRssi());
            if (address.equals(beaconAddress)) { beaconBattery = values; beaconUpdated = android.os.SystemClock.elapsedRealtime(); render(); }
        }
        @Override public void onScanFailed(int code) { scanError = code; Toast.makeText(MainActivity.this, "Bluetooth検索エラー: " + code, Toast.LENGTH_LONG).show(); }
    };
    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { audioProfile = proxy; render(); maybeStartAap(); }
        @Override public void onServiceDisconnected(int profile) { audioProfile = null; render(); }
    };
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if ("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED".equals(intent.getAction())) {
                BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                List<BluetoothDevice> paired = pairedAirPods();
                if (d != null && paired.size() == 1 && d.equals(paired.get(0))) { int v = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1); genericBattery = v >= 0 && v <= 100 ? v : -1; }
            }
            if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(intent.getAction()) && intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_DISCONNECTED) {
                BluetoothDevice changed = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                List<BluetoothDevice> paired = pairedAirPods();
                if (changed != null && paired.size() == 1 && changed.equals(paired.get(0))) { if (aap != null) aap.stop(); aap = null; genericBattery = -1; }
            }
            render(); maybeStartAap();
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        BluetoothManager manager = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(receiver, filter);
        receiverRegistered = true;
        render();
        if (hasPermission()) connectProfile();
    }
    @Override protected void onResume() { super.onResume(); foreground = true; render(); maybeStartAap(); }
    @Override protected void onStop() { stopScan(); beaconAddress = null; beaconUpdated = 0; foreground = false; super.onStop(); if (aap != null) { aap.stop(); aap = null; } }
    @Override protected void onDestroy() {
        if (receiverRegistered) unregisterReceiver(receiver);
        if (adapter != null && audioProfile != null) adapter.closeProfileProxy(BluetoothProfile.A2DP, audioProfile);
        super.onDestroy();
    }
    private boolean hasPermission() { return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED; }
    private void connectProfile() {
        if (adapter != null && hasPermission() && audioProfile == null) {
            try { adapter.getProfileProxy(this, profileListener, BluetoothProfile.A2DP); } catch (SecurityException ignored) { }
        }
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 1 && hasPermission()) connectProfile();
        if (request == 2 && canScan()) searchBattery();
        if (request == 3 && canScan() && hasPreciseLocation()) searchBattery();
        render();
    }
    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable shape(int color, int radius) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color); t.setLineSpacing(dp(2), 1f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
    private void line(LinearLayout parent, String value, int size, int color, boolean bold, int top) {
        TextView t = text(value, size, color, bold); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); parent.addView(t, p);
    }
    private LinearLayout card() {
        MaterialCardView card = new MaterialCardView(this); card.setRadius(dp(18)); card.setCardElevation(0); card.setStrokeWidth(0); card.setCardBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(12); page.addView(card, p);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setPadding(dp(20), dp(19), dp(20), dp(19)); card.addView(content); return content;
    }
    private void button(LinearLayout parent, String label, boolean primary, Runnable action) {
        MaterialButton b = primary ? new MaterialButton(this) : new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label); b.setAllCaps(false); b.setTextSize(14); b.setMinHeight(dp(48)); b.setCornerRadius(dp(24));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(12); parent.addView(b, p); b.setOnClickListener(v -> action.run());
    }
    private void bluetoothSettings() { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
    private List<BluetoothDevice> pairedAirPods() {
        List<BluetoothDevice> devices = new ArrayList<>();
        if (adapter == null || !hasPermission()) return devices;
        try {
            if (!adapter.isEnabled()) return devices;
            for (BluetoothDevice d : adapter.getBondedDevices()) {
                String name = d.getName();
                if (name != null && name.toLowerCase(Locale.ROOT).contains("airpods")) devices.add(d);
            }
        } catch (SecurityException ignored) { }
        return devices;
    }
    private boolean audioConnected(BluetoothDevice d) {
        try { return d != null && audioProfile != null && audioProfile.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED; }
        catch (SecurityException e) { return false; }
    }
    private void render() {
        int oldScroll = currentScroll == null ? 0 : currentScroll.getScrollY();
        ScrollView scroll = new ScrollView(this); currentScroll = scroll; scroll.setFillViewport(true); scroll.setBackgroundColor(BACKGROUND); scroll.setClipToPadding(false);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom); return insets;
        });
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(dp(20), dp(12), dp(20), dp(30)); scroll.addView(page); setContentView(scroll);
        ViewCompat.requestApplyInsets(scroll);
        scroll.post(() -> { if (currentScroll == scroll) scroll.scrollTo(0, oldScroll); });
        List<BluetoothDevice> devices = pairedAirPods();
        BluetoothDevice device = devices.size() == 1 ? devices.get(0) : null;
        boolean audio = audioConnected(device);
        String deviceName = "AirPods";
        try { if (device != null && device.getName() != null) deviceName = device.getName(); } catch (SecurityException ignored) { }
        line(page, "AirPods Hub", 13, SUB, true, 4);
        TextView title = text(deviceName, 25, INK, true); title.setMaxLines(2);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2); titleParams.topMargin = dp(10); titleParams.bottomMargin = dp(12); page.addView(title, titleParams);

        LinearLayout deviceCard = card();
        String status = adapter == null ? "Bluetoothを利用できません" : !hasPermission() ? "Bluetoothの許可が必要です" : devices.size() > 1 ? "AirPodsが複数あります" : device == null ? "AirPodsが見つかりません" : audioProfile == null ? "接続状態を確認中" : audio ? "接続済み" : "未接続";
        line(deviceCard, "接続状態", 13, SUB, false, 0);
        line(deviceCard, status, 18, INK, true, 4);
        if (!hasPermission() && adapter != null) {
            line(deviceCard, "AirPodsの状態を確認するには、付近のデバイスを許可してください。", 13, SUB, false, 8);
            button(deviceCard, "アクセスを許可", true, () -> { if (Build.VERSION.SDK_INT >= 31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1); });
            button(deviceCard, "アプリの権限設定", false, () -> { Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS); i.setData(android.net.Uri.parse("package:" + getPackageName())); startActivity(i); });
        } else {
            line(deviceCard, "バッテリー", 13, SUB, false, 20);
            batteryValues(deviceCard);
            if (beaconUpdated > 0 && android.os.SystemClock.elapsedRealtime() - beaconUpdated < 60000) line(deviceCard, "未取得の項目に近くのAirPodsの推定値を表示（10%刻み）", 12, SUB, false, 8);
            button(deviceCard, "残量を探す", false, this::searchBattery);
            if (device != null && audio) {
                int reported = readSystemBattery(device);
                if (reported >= 0) genericBattery = reported;
                if (genericBattery >= 0) line(deviceCard, "端末が報告する残量: " + genericBattery + "%", 12, SUB, false, 8);
            } else genericBattery = -1;
            if (device != null && !audio) button(deviceCard, connecting ? "接続中…" : "接続する", true, () -> connectAudio(device));
            if (devices.size() > 1) line(deviceCard, "使用するAirPods以外のペアリングを解除してください。", 13, SUB, false, 6);
            button(deviceCard, "Bluetooth設定", false, this::bluetoothSettings);
        }

        LinearLayout noise = card();
        line(noise, "ノイズコントロール", 17, INK, true, 0);
        line(noise, aap != null && aap.mode != 0 ? modeName(aap.mode) : "設定を取得していません", 13, SUB, false, 5);
        noiseChoices(noise);
        if (aap == null) {
            line(noise, "バッテリーの表示とモードの切り替えには接続が必要です。", 12, SUB, false, 12);
            button(noise, "詳細機能に接続", true, this::startAap);
        } else {
            line(noise, aap.status, 12, SUB, false, 14);
            button(noise, "設定通信の診断", false, this::showAapDiagnostics);
            if (!aap.isReady()) button(noise, "再接続", false, () -> { if (aap != null) aap.stop(); aap = null; startAap(); });
        }
        TextView info = text("このアプリについて", 13, SUB, false); info.setGravity(Gravity.CENTER); info.setMinHeight(dp(54));
        info.setOnClickListener(v -> new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("AirPodsの設定について")
            .setMessage("バッテリーとノイズコントロールは非公式の通信方式を使用します。GalaxyのOSやAirPodsの状態によって利用できないことがあります。ケースの残量は状態によって更新されません。")
            .setPositiveButton("閉じる", null).show());
        page.addView(info);
    }
    private void batteryValues(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        int[] levels = aap == null ? new int[]{-1,-1,-1} : new int[]{aap.left,aap.right,aap.box};
        if (beaconUpdated > 0 && android.os.SystemClock.elapsedRealtime() - beaconUpdated < 60000) for (int i=0; i<3; i++) if (levels[i] < 0) levels[i] = beaconBattery[i];
        String[] labels = {"左", "右", "ケース"};
        for (int i = 0; i < 3; i++) {
            LinearLayout column = new LinearLayout(this); column.setGravity(Gravity.CENTER); column.setOrientation(LinearLayout.VERTICAL); column.setPadding(0, dp(15), 0, dp(4));
            TextView value = text(levels[i] < 0 ? "—" : levels[i] + "%", 21, INK, true); value.setGravity(Gravity.CENTER); column.addView(value);
            TextView label = text(labels[i], 12, SUB, false); label.setGravity(Gravity.CENTER); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(3); column.addView(label, lp);
            row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        }
        parent.addView(row);
    }
    private void noiseChoices(LinearLayout parent) {
        String[] names = {"オフ", "ノイズキャンセリング", "外部音取り込み", "適応型"};
        boolean enabled = aap != null && aap.isReady();
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2); rowParams.topMargin = dp(r == 0 ? 14 : 8); parent.addView(row, rowParams);
            for (int col = 0; col < 2; col++) {
                int index = r * 2 + col; final int value = index + 1;
                boolean selected = aap != null && aap.mode == value;
                TextView choice = text(names[index], 13, selected ? BLUE : enabled ? INK : SUB, selected);
                choice.setGravity(Gravity.CENTER); choice.setMinHeight(dp(48)); choice.setPadding(dp(5), dp(4), dp(5), dp(4));
                choice.setBackground(shape(selected ? Color.rgb(226, 238, 255) : Color.rgb(244, 245, 247), 12));
                choice.setEnabled(enabled); choice.setSelected(selected);
                choice.setContentDescription(names[index] + (selected ? "、選択中" : "") + (!enabled ? "、接続が必要" : ""));
                choice.setOnClickListener(v -> { if (aap != null && aap.isReady()) { aap.setMode(value); render(); } });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); if (col == 1) p.leftMargin = dp(8); row.addView(choice, p);
            }
        }
    }
    private void showAapDiagnostics() {
        if (aap == null) return;
        String result = "設定通信: " + aap.status + "\n受信回数: " + aap.readCount + "\n受信バイト数: " + aap.bytesReceived + "\nバッテリー通知: " + aap.batteryPackets + "\n有効なバッテリー項目: " + aap.batteryRecords + "\n設定通知: " + aap.controlPackets + "\nその他の通知: " + aap.otherPackets;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("設定通信の診断").setMessage(result)
            .setPositiveButton("コピー", (d,w) -> { android.content.ClipboardManager clip = (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE); clip.setPrimaryClip(android.content.ClipData.newPlainText("設定通信の診断", result)); Toast.makeText(this, "コピーしました", Toast.LENGTH_SHORT).show(); })
            .setNegativeButton("閉じる", null).show();
    }
    private boolean canScan() {
        return Build.VERSION.SDK_INT >= 31 ? checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED : checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private boolean hasPreciseLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    private void stopScan() {
        if (scanner != null) { try { scanner.stopScan(scanCallback); } catch (SecurityException ignored) { } scanner = null; }
    }
    private void searchBattery() {
        if (adapter == null || !hasPermission()) { Toast.makeText(this, "付近のデバイスを許可してください", Toast.LENGTH_LONG).show(); return; }
        if (!canScan()) { requestPermissions(new String[]{Build.VERSION.SDK_INT >= 31 ? Manifest.permission.BLUETOOTH_SCAN : Manifest.permission.ACCESS_FINE_LOCATION}, 2); return; }
        if (!hasPreciseLocation()) {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("位置情報の権限について")
                .setMessage("AirPodsのバッテリー情報を含むBluetooth信号を受信するため、Androidの位置情報権限が必要です。このアプリは端末の位置を取得・送信しません。次の画面で「正確な位置情報」と「アプリの使用中のみ」を選んでください。")
                .setPositiveButton("続ける", (d,w) -> requestPermissions(Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION} : new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 3))
                .setNegativeButton("キャンセル", null).show(); return;
        }
        try {
            stopScan(); candidates.clear(); scanTotal = 0; appleTotal = 0; scanError = 0; scanFormats.clear(); beaconAddress = null; beaconUpdated = 0;
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) { Toast.makeText(this, "Bluetoothをオンにしてください", Toast.LENGTH_LONG).show(); return; }
            scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
            Toast.makeText(this, "ケースを開いて近づけてください。約20秒間検索します", Toast.LENGTH_LONG).show();
            handler.postDelayed(() -> {
                if (!foreground || scanner == null || scanTotal > 0) return;
                try {
                    scanner.stopScan(scanCallback);
                    ScanFilter appleFilter = new ScanFilter.Builder().setManufacturerData(0x004c, new byte[0]).build();
                    scanner.startScan(java.util.Collections.singletonList(appleFilter), new ScanSettings.Builder().setLegacy(false).setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback);
                } catch (SecurityException | IllegalArgumentException e) { scanError = -1; }
            }, 10000);
            handler.postDelayed(() -> {
                if (!foreground || scanner == null) return;
                if (candidates.isEmpty()) { stopScan(); String diagnostics = "検出したBLE通知: " + scanTotal + "\nApple製品の通知: " + appleTotal + "\n位置情報権限: " + (hasPreciseLocation() ? "許可" : "未許可") + "\n検索エラー: " + (scanError == 0 ? "なし" : scanError) + "\n位置情報サービス: " + (Build.VERSION.SDK_INT < 28 ? "不明" : ((LocationManager)getSystemService(LOCATION_SERVICE)).isLocationEnabled() ? "オン" : "オフ") + "\n" + (scanFormats.isEmpty() ? "形式情報なし" : android.text.TextUtils.join("\n", scanFormats));
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("残量の情報が見つかりません")
                        .setMessage("ケースを開き、イヤホンを入れた状態でもう一度試してください。解決しない場合は、下の診断情報を共有してください。\n\n" + diagnostics)
                        .setPositiveButton("診断情報をコピー", (d,w) -> { android.content.ClipboardManager clip = (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE); clip.setPrimaryClip(android.content.ClipData.newPlainText("BLE診断", diagnostics)); Toast.makeText(this, "コピーしました", Toast.LENGTH_SHORT).show(); })
                        .setNegativeButton("閉じる", null).show(); return; }
                java.util.List<String> addresses = new ArrayList<>(candidates.keySet());
                String[] labels = new String[addresses.size()];
                for (int i=0; i<labels.length; i++) labels[i] = "AirPods Pro 3  ·  " + addresses.get(i) + "  (電波 " + candidates.get(addresses.get(i)) + " dBm)";
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle("残量を表示するAirPodsを選択")
                    .setMessage("近くにある別のAirPodsも表示されます。ケースを手元で開き、対象を確認してください。")
                    .setItems(labels, (dialog, which) -> { beaconAddress = addresses.get(which); Toast.makeText(this, "ケースを開いたまま残量の受信を待っています", Toast.LENGTH_LONG).show(); handler.postDelayed(() -> { stopScan(); if (foreground) render(); }, 30000); handler.postDelayed(() -> { if (foreground) render(); }, 92000); })
                    .setNegativeButton("キャンセル", (d,w) -> stopScan()).setOnCancelListener(d -> stopScan()).show();
            }, 20000);
        } catch (SecurityException e) { stopScan(); Toast.makeText(this, "Bluetoothの検索権限を確認してください", Toast.LENGTH_LONG).show(); }
    }
    private void maybeStartAap() {
        if (!foreground || aap != null || !hasPermission()) return;
        List<BluetoothDevice> devices = pairedAirPods();
        if (devices.size() == 1 && audioConnected(devices.get(0))) {
            aap = new AapClient(adapter, devices.get(0), this::render); aap.start(); render();
        }
    }
    private int readSystemBattery(BluetoothDevice device) {
        try {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothDevice;");
            Object result = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(device);
            int level = (Integer) result; return level >= 0 && level <= 100 ? level : -1;
        } catch (Exception | LinkageError e) { return -1; }
    }
    private void connectAudio(BluetoothDevice device) {
        if (connecting) return;
        if (adapter == null || !hasPermission()) { bluetoothSettings(); return; }
        if (audioProfile == null) {
            connectProfile();
            Toast.makeText(this, "Bluetoothの準備中です。少し待ってからもう一度お試しください", Toast.LENGTH_LONG).show();
            return;
        }
        connecting = true; render();
        BluetoothProfile profile = audioProfile;
        new Thread(() -> {
            boolean requested = false;
            try {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothDevice;", "Landroid/bluetooth/BluetoothA2dp;");
                Object result = BluetoothDevice.class.getMethod("connect").invoke(device);
                requested = result instanceof Integer ? ((Integer) result) == 0 : Boolean.TRUE.equals(result);
            } catch (Exception | LinkageError ignored) { }
            if (!requested) {
                try {
                    Object result = profile.getClass().getMethod("connect", BluetoothDevice.class).invoke(profile, device);
                    requested = Boolean.TRUE.equals(result);
                } catch (Exception | LinkageError ignored) { }
            }
            final boolean started = requested;
            handler.postDelayed(() -> {
                connecting = false;
                if (!foreground) return;
                if (!audioConnected(device)) {
                    Toast.makeText(this, "アプリから接続できませんでした。Bluetooth設定で接続してください", Toast.LENGTH_LONG).show();
                    bluetoothSettings();
                } else { render(); maybeStartAap(); }
            }, started ? 12000 : 1000);
        }, "connect-airpods").start();
    }
    private String modeName(int mode) { switch (mode) { case 1: return "オフ"; case 2: return "ノイズキャンセリング"; case 3: return "外部音取り込み"; case 4: return "適応型"; default: return "取得待ち"; } }
    private void startAap() {
        if (adapter == null || !hasPermission()) { Toast.makeText(this, "Bluetoothの権限を許可してください", Toast.LENGTH_SHORT).show(); return; }
        try {
            if (!adapter.isEnabled()) { bluetoothSettings(); return; }
            List<BluetoothDevice> found = pairedAirPods();
            if (found.size() != 1) { Toast.makeText(this, found.isEmpty() ? "AirPodsを先にペアリングしてください" : "使用するAirPods以外のペアリングを解除してください", Toast.LENGTH_LONG).show(); return; }
            if (!audioConnected(found.get(0))) { Toast.makeText(this, "先にBluetooth設定でAirPodsを接続してください", Toast.LENGTH_LONG).show(); return; }
            aap = new AapClient(adapter, found.get(0), this::render); aap.start(); render();
        } catch (SecurityException e) { Toast.makeText(this, "Bluetoothの権限を確認してください", Toast.LENGTH_LONG).show(); }
    }
}
