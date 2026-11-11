package jp.airpodshub.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.io.IOException;
import java.lang.reflect.Constructor;

/** Experimental Classic Bluetooth AAP connection, active only while the screen is open. */
public final class AapClient {
    interface Listener { void changed(); }
    private final BluetoothAdapter adapter;
    private final BluetoothDevice device;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile BluetoothSocket socket;
    private volatile boolean stopped, ready, confirmed;
    volatile String status = "接続を準備中…";
    volatile int left = -1, right = -1, box = -1, mode = 0;
    volatile int conversation = -1;
    volatile int readCount, bytesReceived, batteryPackets, batteryRecords, controlPackets, otherPackets;
    AapClient(BluetoothAdapter adapter, BluetoothDevice device, Listener listener) { this.adapter = adapter; this.device = device; this.listener = listener; }
    boolean isReady() { return ready && confirmed && !stopped; }
    void start() {
        new Thread(() -> {
            try {
                status = "AirPodsの設定に接続中…"; update();
                BluetoothSocket created = makeSocket();
                synchronized (this) { if (stopped) { created.close(); return; } socket = created; }
                main.postDelayed(() -> { if (!confirmed && !stopped) { status = "設定通信に応答がありません。Bluetoothを再接続するか、他のAirPodsアプリを閉じてください。"; closeSocket(); update(); } }, 12000);
                created.connect();
                synchronized (this) { if (stopped) return; }
                byte[] handshake = {0,0,4,0,1,0,2,0,0,0,0,0,0,0,0,0};
                byte[] capabilities = {4,0,4,0,0x4d,0,(byte)0xff,0,0,0,0,0,0,0};
                byte[] notifications = {4,0,4,0,15,0,(byte)255,(byte)255,(byte)254,(byte)255};
                created.getOutputStream().write(handshake); created.getOutputStream().write(capabilities); created.getOutputStream().write(notifications); created.getOutputStream().flush();
                ready = true; status = "AirPodsからの応答を待っています…"; update();
                AapCodec codec = new AapCodec(); byte[] buffer = new byte[2048]; int n;
                while (!stopped && (n = created.getInputStream().read(buffer)) != -1) {
                    confirmed = true; readCount++; bytesReceived += n; status = "設定通信のデータを受信中";
                    codec.accept(buffer, n, new AapCodec.Events() {
                        public void packet(int opcode) { if (opcode == 4) batteryPackets++; else if (opcode == 9) controlPackets++; else otherPackets++; }
                        public void battery(int component, int level, int charge) { batteryRecords++; if (component == 4) left = level; else if (component == 2) right = level; else if (component == 8) box = level; }
                        public void mode(int value) { mode = value; }
                        public void conversation(boolean enabled) { conversation = enabled ? 1 : 0; }
                    }); update();
                }
                if (!stopped && confirmed) { status = "設定接続が切れました。再接続してください。"; update(); }
            } catch (Exception e) {
                if (!stopped && !status.startsWith("設定通信に応答")) { status = "設定通信に接続できません。このGalaxyのOSやAirPodsの状態によっては利用できません。"; update(); }
            } finally { ready = false; confirmed = false; closeSocket(); if (!stopped) update(); }
        }, "airpods-aap").start();
    }
    private BluetoothSocket makeSocket() throws Exception {
        HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothSocket;", "Landroid/bluetooth/BluetoothDevice;");
        ParcelUuid uuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a");
        Object[][] candidates = {{adapter, device, 3, true, true, 0x1001, uuid}, {device, 3, true, true, 0x1001, uuid}, {device, 3, 1, true, true, 0x1001, uuid}, {3, 1, true, true, device, 0x1001, uuid}, {3, true, true, device, 0x1001, uuid}};
        for (Object[] args : candidates) {
            Class<?>[] types = new Class<?>[args.length];
            for (int i = 0; i < args.length; i++) types[i] = args[i] instanceof Integer ? int.class : args[i] instanceof Boolean ? boolean.class : args[i].getClass();
            try { Constructor<BluetoothSocket> c = BluetoothSocket.class.getDeclaredConstructor(types); c.setAccessible(true); return c.newInstance(args); } catch (NoSuchMethodException ignored) { }
        }
        throw new IOException("Secure L2CAP unavailable");
    }
    void setMode(int value) {
        if (!isReady()) return;
        new Thread(() -> { try { BluetoothSocket s = socket; if (s == null || !isReady()) return; synchronized (this) { s.getOutputStream().write(AapCodec.command(value)); s.getOutputStream().flush(); } status = "切り替えを送信しました。AirPodsからの反映を確認中…"; update(); } catch (Exception e) { status = "切り替えを送信できませんでした。再接続してください。"; update(); } }, "airpods-command").start();
    }
    void setConversation(boolean enabled) {
        if (!isReady()) return;
        new Thread(() -> { try { synchronized (this) { BluetoothSocket s = socket; if (s == null || !isReady()) return; s.getOutputStream().write(AapCodec.conversationCommand(enabled)); s.getOutputStream().flush(); } status = "会話検知の反映を確認中…"; update(); } catch (Exception e) { status = "会話検知を送信できませんでした"; update(); } }, "airpods-conversation").start();
    }
    void stop() { stopped = true; ready = false; closeSocket(); }
    private synchronized void closeSocket() { BluetoothSocket s = socket; socket = null; if (s != null) try { s.close(); } catch (IOException ignored) { } }
    private void update() { main.post(() -> { if (!stopped) listener.changed(); }); }
}
