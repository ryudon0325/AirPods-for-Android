package jp.airpodshub.app;
/** Approximate battery levels from an AirPods Pro 3 proximity advertisement. */
final class BatteryBeacon {
    static int[] parse(byte[] p) {
        if (p == null || p.length != 27 || (p[0]&255) != 7 || (p[1]&255) != 25 || (p[3]&255) != 0x27 || (p[4]&255) != 0x20) return null;
        int flags = p[5]&255, b = p[6]&255, box = p[7]&15;
        int primary = b >> 4, secondary = b & 15;
        return new int[]{level((flags & 0x20) != 0 ? primary : secondary), level((flags & 0x20) != 0 ? secondary : primary), level(box)};
    }
    private static int level(int v) { return v <= 10 ? v * 10 : -1; }
}
