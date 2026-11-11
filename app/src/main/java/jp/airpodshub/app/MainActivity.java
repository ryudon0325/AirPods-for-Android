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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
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
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(dp(16), dp(12), dp(16), dp(30)); scroll.addView(page); setContentView(scroll);
        scroll.post(() -> { if (currentScroll == scroll) scroll.scrollTo(0, oldScroll); });
        List<BluetoothDevice> devices = pairedAirPods();
        BluetoothDevice device = devices.size() == 1 ? devices.get(0) : null;
        boolean audio = audioConnected(device);
        String deviceName = "AirPods";
        try { if (device != null && device.getName() != null) deviceName = device.getName(); } catch (SecurityException ignored) { }
        TextView title = text(deviceName, 21, INK, true); title.setGravity(Gravity.CENTER_VERTICAL); title.setMaxLines(2);
        page.addView(title, new LinearLayout.LayoutParams(-1, dp(48)));
        EarbudsArt art = new EarbudsArt(this); art.setContentDescription("AirPodsのイラスト");
        page.addView(art, new LinearLayout.LayoutParams(-1, dp(205)));

        LinearLayout deviceCard = card();
        String status = adapter == null ? "Bluetoothを利用できません" : !hasPermission() ? "Bluetoothの許可が必要です" : devices.size() > 1 ? "AirPodsが複数あります" : device == null ? "AirPodsが見つかりません" : audioProfile == null ? "接続状態を確認中" : audio ? "接続済み" : "未接続";
        line(deviceCard, status, 17, INK, true, 0);
        if (!hasPermission() && adapter != null) {
            line(deviceCard, "AirPodsの状態を確認するには、付近のデバイスを許可してください。", 13, SUB, false, 8);
            button(deviceCard, "アクセスを許可", true, () -> { if (Build.VERSION.SDK_INT >= 31) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1); });
            button(deviceCard, "アプリの権限設定", false, () -> { Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS); i.setData(android.net.Uri.parse("package:" + getPackageName())); startActivity(i); });
        } else {
            batteryValues(deviceCard);
            if (devices.size() > 1) line(deviceCard, "使用するAirPods以外のペアリングを解除してください。", 13, SUB, false, 6);
            button(deviceCard, "Bluetooth設定", false, this::bluetoothSettings);
        }

        LinearLayout noise = card();
        line(noise, "ノイズコントロール", 17, INK, true, 0);
        line(noise, aap != null && aap.mode != 0 ? modeName(aap.mode) : "設定を取得していません", 13, SUB, false, 5);
        noiseChoices(noise);
        if (aap == null) {
            line(noise, "切り替えとバッテリー表示にはAirPodsの設定への接続が必要です。", 12, SUB, false, 12);
            button(noise, "AirPodsの設定に接続", true, this::startAap);
        } else {
            line(noise, aap.status, 12, SUB, false, 14);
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
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"オフ", "ノイキャン", "外部音", "適応型"};
        boolean enabled = aap != null && aap.isReady();
        for (int i = 0; i < names.length; i++) {
            final int value = i + 1; boolean selected = aap != null && aap.mode == value;
            LinearLayout choice = new LinearLayout(this); choice.setGravity(Gravity.CENTER_HORIZONTAL); choice.setOrientation(LinearLayout.VERTICAL);
            choice.setPadding(0, dp(10), 0, dp(5)); choice.setEnabled(enabled); choice.setSelected(selected);
            choice.setContentDescription(names[i] + (selected ? "、選択中" : "") + (!enabled ? "、接続が必要" : ""));
            NoiseIcon icon = new NoiseIcon(this, value, selected, enabled); choice.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView label = text(names[i], 12, selected ? BLUE : enabled ? INK : SUB, selected); label.setGravity(Gravity.CENTER); label.setMaxLines(1);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(6); choice.addView(label, lp);
            choice.setOnClickListener(v -> { if (aap != null && aap.isReady()) { aap.setMode(value); render(); } });
            row.addView(choice, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(8); parent.addView(row, p);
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
    private static final class NoiseIcon extends View {
        final int mode; final boolean selected, enabled; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        NoiseIcon(Context c, int mode, boolean selected, boolean enabled) { super(c); this.mode = mode; this.selected = selected; this.enabled = enabled; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas); float w = getWidth(), h = getHeight(); canvas.save(); canvas.scale(w / 48f, h / 48f);
            p.setStyle(Paint.Style.FILL); p.setColor(selected ? BLUE : Color.rgb(239, 241, 244)); canvas.drawCircle(24, 24, 24, p);
            p.setColor(selected ? Color.WHITE : enabled ? Color.rgb(90, 95, 101) : Color.rgb(162, 167, 174)); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawArc(new RectF(13, 12, 35, 34), 145, 250, false, p);
            canvas.drawLine(19, 22, 19, 29, p); canvas.drawLine(29, 22, 29, 29, p);
            if (mode == 1) canvas.drawLine(13, 34, 35, 12, p);
            else if (mode == 3) { canvas.drawArc(new RectF(8, 8, 40, 40), 305, 65, false, p); canvas.drawArc(new RectF(8, 8, 40, 40), 125, 65, false, p); }
            else if (mode == 4) { canvas.drawLine(24, 9, 24, 13, p); canvas.drawLine(22, 11, 26, 11, p); }
            p.setStyle(Paint.Style.FILL); canvas.restore();
        }
    }
    private static final class EarbudsArt extends View {
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        EarbudsArt(Context c) { super(c); }
        private void rounded(Canvas c, float l, float t, float r, float b, float radius, int color) { p.setColor(color); p.setStyle(Paint.Style.FILL); c.drawRoundRect(l,t,r,b,radius,radius,p); }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c); float scale = Math.min(getWidth() / 300f, getHeight() / 190f); c.save(); c.translate((getWidth()-300*scale)/2f, (getHeight()-190*scale)/2f); c.scale(scale,scale);
            p.setColor(Color.argb(14, 50, 60, 70)); c.drawOval(58,158,242,174,p);
            rounded(c,76,72,224,163,30,Color.rgb(218,222,226)); rounded(c,78,70,222,160,29,Color.WHITE);
            p.setColor(Color.rgb(228,230,233)); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f); c.drawRoundRect(78,70,222,160,29,29,p); c.drawLine(80,109,220,109,p); p.setStyle(Paint.Style.FILL);
            rounded(c,145,126,155,130,2,Color.rgb(216,220,223));
            c.save(); c.rotate(-11, 100, 65); rounded(c,87,51,107,117,10,Color.rgb(224,227,230)); rounded(c,85,49,105,114,10,Color.WHITE); p.setColor(Color.WHITE); c.drawOval(69,35,111,67,p); p.setColor(Color.rgb(92,98,104)); c.drawOval(72,44,80,52,p); c.restore();
            c.save(); c.rotate(11, 200, 65); rounded(c,193,51,213,117,10,Color.rgb(224,227,230)); rounded(c,195,49,215,114,10,Color.WHITE); p.setColor(Color.WHITE); c.drawOval(189,35,231,67,p); p.setColor(Color.rgb(92,98,104)); c.drawOval(220,44,228,52,p); c.restore();
            c.restore();
        }
    }
}
