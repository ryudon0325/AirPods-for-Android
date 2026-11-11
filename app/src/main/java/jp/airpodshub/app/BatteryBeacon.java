package jp.airpodshub.app;
/** Approximate battery levels from an AirPods Pro 3 proximity advertisement. */
final class BatteryBeacon {
    static int[] parse(byte[] p) {
        if (p == null) return null;
        int offset = 0;
        while (offset + 2 <= p.length) {
            int type = p[offset] & 255, size = p[offset + 1] & 255;
            if (offset + 2 + size > p.length) return null;
            if (type == 7 && size >= 25 && (p[offset+3]&255) == 0x27 && (p[offset+4]&255) == 0x20) break;
            offset += 2 + size;
        }
        if (offset + 27 > p.length || (p[offset]&255) != 7 || (p[offset+1]&255) < 25 || (p[offset+3]&255) != 0x27 || (p[offset+4]&255) != 0x20) return null;
        if (offset != 0) p = java.util.Arrays.copyOfRange(p, offset, p.length);
        int flags = p[5]&255, b = p[6]&255, box = p[7]&15;
        int primary = b >> 4, secondary = b & 15;
        return new int[]{level((flags & 0x20) != 0 ? primary : secondary), level((flags & 0x20) != 0 ? secondary : primary), level(box)};
    }
    private static int level(int v) { return v <= 10 ? v * 10 : -1; }
}
