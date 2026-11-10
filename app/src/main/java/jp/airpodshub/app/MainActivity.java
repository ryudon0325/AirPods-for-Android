package jp.airpodshub.app;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final int GREEN = Color.rgb(56, 106, 91), DARK = Color.rgb(25, 28, 26), MUTED = Color.rgb(64, 73, 67);
    private static final int SURFACE = Color.rgb(247, 250, 245), CONTAINER = Color.rgb(233, 240, 233);
    private BluetoothAdapter adapter;
    private BluetoothProfile audioProfile;
    private boolean receiverRegistered;
    private LinearLayout page;
    private AapClient aap;
    private ScrollView currentScroll;
    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) { audioProfile = proxy; render(); }
        @Override public void onServiceDisconnected(int profile) { audioProfile = null; render(); }
    };
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { render(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        BluetoothManager manager = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        else registerReceiver(receiver, filter);
        receiverRegistered = true;
        render();
        if (hasPermission()) connectProfile();
    }
    @Override protected void onResume() { super.onResume(); render(); }
    @Override protected void onStop() { super.onStop(); if (aap != null) { aap.stop(); aap = null; } }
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
        render();
    }
    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable bg(int color, int radius) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setLineSpacing(dp(3), 1f);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return t;
    }
    private void addText(LinearLayout parent, String s, int size, int color, boolean bold, int top) {
        TextView t = text(s, size, color, bold); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); parent.addView(t, p);
    }
    private LinearLayout card(int color) {
        MaterialCardView surface = new MaterialCardView(this);
        surface.setRadius(dp(24)); surface.setCardElevation(0); surface.setStrokeWidth(0); surface.setCardBackgroundColor(color);
        LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(-1, -2); outer.topMargin = dp(12); page.addView(surface, outer);
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setPadding(dp(20), dp(20), dp(20), dp(20)); surface.addView(content); return content;
    }
    private void button(LinearLayout parent, String label, boolean primary, Runnable action) {
        MaterialButton b = primary ? new MaterialButton(this) : new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label); b.setAllCaps(false); b.setTextSize(14); b.setMinHeight(dp(48)); b.setCornerRadius(dp(24));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(12); parent.addView(b, p); b.setOnClickListener(v -> action.run());
    }
    private void noiseChoices(LinearLayout parent) {
        ChipGroup group = new ChipGroup(this); group.setSingleSelection(true); group.setChipSpacingHorizontal(dp(8)); group.setChipSpacingVertical(dp(4));
        String[] names = {"オフ", "ノイズキャンセリング", "外部音取り込み", "適応型"};
        for (int i = 0; i < names.length; i++) {
            final int value = i + 1;
            Chip chip = new Chip(this); chip.setText(names[i]); chip.setCheckable(true); chip.setChecked(aap.mode == value);
            chip.setOnClickListener(v -> { if (aap != null) { aap.setMode(value); render(); } });
            group.addView(chip);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.topMargin = dp(8); parent.addView(group, params);
    }
    private void batteryValues(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        int[] levels = {aap.left, aap.right, aap.box}; String[] labels = {"左", "右", "ケース"};
        for (int i = 0; i < 3; i++) {
            LinearLayout column = new LinearLayout(this); column.setOrientation(LinearLayout.VERTICAL); column.setPadding(dp(4), dp(12), dp(4), dp(12));
            TextView value = text(percent(levels[i]), 22, DARK, true); value.setGravity(Gravity.CENTER); column.addView(value);
            TextView label = text(labels[i], 12, MUTED, false); label.setGravity(Gravity.CENTER); column.addView(label);
            row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.topMargin = dp(8); parent.addView(row, params);
    }
    private void bluetoothSettings() { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
    private void render() {
        int previousScroll = currentScroll == null ? 0 : currentScroll.getScrollY();
        ScrollView scroll = new ScrollView(this); currentScroll = scroll; scroll.setFillViewport(true); scroll.setBackgroundColor(SURFACE); scroll.setClipToPadding(false);
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom); return insets;
        });
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(dp(16), dp(18), dp(16), dp(36)); scroll.addView(page); setContentView(scroll);
        scroll.post(() -> { if (currentScroll == scroll) scroll.scrollTo(0, previousScroll); });
        addText(page, "AirPods Hub", 22, DARK, false, 0);
        addText(page, "デバイス", 14, GREEN, true, 24);
        LinearLayout status = card(CONTAINER);
        if (adapter == null) {
            addText(status, "Bluetoothを利用できません", 20, DARK, true, 12);
            addText(status, "この端末はBluetoothに対応していないか、利用できない状態です。", 14, MUTED, false, 8);
        } else if (!hasPermission()) {
            addText(status, "デバイスへのアクセス", 20, DARK, true, 12);
            addText(status, "ペアリング済みのAirPodsと接続状態を確認するには、付近のデバイスへのアクセスを許可してください。", 14, MUTED, false, 8);
            button(status, "アクセスを許可", true, () -> { if (Build.VERSION.SDK_INT >= 31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1); });
            button(status, "アプリの権限設定を開く", false, () -> { Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS); i.setData(android.net.Uri.parse("package:" + getPackageName())); startActivity(i); });
        } else {
            try {
                if (!adapter.isEnabled()) {
                    addText(status, "Bluetoothがオフです", 20, DARK, true, 12);
                    addText(status, "Bluetoothをオンにして、AirPodsを接続しましょう。", 14, MUTED, false, 8);
                } else {
                    List<BluetoothDevice> devices = new ArrayList<>();
                    for (BluetoothDevice d : adapter.getBondedDevices()) {
                        String name = d.getName();
                        if (name != null && name.toLowerCase(Locale.ROOT).contains("airpods")) devices.add(d);
                    }
                    if (devices.isEmpty()) {
                        addText(status, "AirPodsが見つかりません", 20, DARK, true, 12);
                        addText(status, "ケースを開いてペアリングモードにし、Bluetooth設定から接続してください。名前を変更したAirPodsは検出されない場合があります。", 14, MUTED, false, 8);
                    } else {
                        for (BluetoothDevice d : devices) {
                            addText(status, d.getName(), 21, DARK, true, 14);
                            String state = audioProfile == null ? "接続状態を確認中" : audioProfile.getConnectionState(d) == BluetoothProfile.STATE_CONNECTED ? "●  オーディオ接続中" : "○  ペアリング済み・未接続";
                            addText(status, state, 14, GREEN, true, 5);
                        }
                        addText(status, "接続・切断や出力先の変更はBluetooth設定で行えます。", 13, MUTED, false, 12);
                    }
                }
                button(status, "Bluetooth設定を開く  ↗", true, this::bluetoothSettings);
            } catch (SecurityException e) { addText(status, "権限が変更されました。アプリを開き直してください。", 14, MUTED, false, 12); }
        }
        addText(page, "AirPodsの設定", 16, DARK, true, 24);
        LinearLayout controls = card(Color.WHITE);
        if (aap == null) {
            addText(controls, "バッテリーとノイズコントロール", 16, DARK, true, 0);
            addText(controls, "AirPodsをBluetooth接続し、設定通信に接続してください。", 13, MUTED, false, 8);
            button(controls, "AirPodsの設定に接続", true, this::startAap);
        } else {
            addText(controls, aap.status, 13, MUTED, false, 0);
            addText(controls, "バッテリー", 16, DARK, true, 16);
            batteryValues(controls);
            addText(controls, "数値を取得できない場合は — と表示します。ケースの残量は開閉状態によって更新されません。", 12, MUTED, false, 6);
            addText(controls, "ノイズコントロール", 16, DARK, true, 18);
            addText(controls, "現在: " + modeName(aap.mode), 13, MUTED, false, 5);
            if (aap.isReady()) {
                noiseChoices(controls);
            }
            button(controls, "設定を再接続", false, () -> { aap.stop(); aap = null; startAap(); });
        }
        addText(page, "使い方", 16, DARK, true, 24);
        LinearLayout guide = card(CONTAINER);
        addText(guide, "01   ペアリング", 15, DARK, true, 0);
        addText(guide, "AirPodsのケースを開いてペアリングモードにし、GalaxyのBluetooth設定で選択します。", 13, MUTED, false, 6);
        addText(guide, "02   接続を確認", 15, DARK, true, 18);
        addText(guide, "この画面に戻ると、ペアリング済みのAirPodsとオーディオ接続状態を確認できます。", 13, MUTED, false, 6);
        addText(page, "設定について", 16, DARK, true, 24);
        LinearLayout info = card(Color.WHITE);
        addText(info, "実験的な対応", 15, DARK, true, 0);
        addText(info, "ノイズコントロールとバッテリー表示は非公式の通信方式を使用します。GalaxyやAirPodsのOS・ファームウェアによっては利用できません。", 13, MUTED, false, 8);
        addText(page, "AirPods は Apple Inc. の商標です。", 11, MUTED, false, 26);
    }
    private String percent(int level) { return level < 0 ? "—" : level + "%"; }
    private String modeName(int mode) { switch (mode) { case 1: return "オフ"; case 2: return "ノイズキャンセリング"; case 3: return "外部音取り込み"; case 4: return "適応型"; default: return "取得待ち"; } }
    private void startAap() {
        if (adapter == null || !hasPermission()) { android.widget.Toast.makeText(this, "Bluetoothの権限を許可してください", 0).show(); return; }
        try {
            if (!adapter.isEnabled()) { bluetoothSettings(); return; }
            java.util.List<BluetoothDevice> found = new java.util.ArrayList<>();
            for (BluetoothDevice d : adapter.getBondedDevices()) if (d.getName() != null && d.getName().toLowerCase(Locale.ROOT).contains("airpods")) found.add(d);
            if (found.size() != 1) { android.widget.Toast.makeText(this, found.isEmpty() ? "AirPodsを先にペアリングしてください" : "AirPodsが複数あります。使わない機器のペアリングを解除してください", 1).show(); return; }
            if (audioProfile == null || audioProfile.getConnectionState(found.get(0)) != BluetoothProfile.STATE_CONNECTED) { android.widget.Toast.makeText(this, "先にBluetooth設定でAirPodsを接続してください", 1).show(); return; }
            aap = new AapClient(adapter, found.get(0), this::render); aap.start(); render();
        } catch (SecurityException e) { android.widget.Toast.makeText(this, "Bluetoothの権限を確認してください", 1).show(); }
    }

}
