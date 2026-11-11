package jp.airpodshub.app;

/** Community-documented AAP packets. See README for sources and compatibility. */
final class AapCodec {
    interface Events { void battery(int component, int level, int status); void mode(int mode); default void packet(int opcode) {} default void conversation(boolean enabled) {} }
    private byte[] pending = new byte[0];
    void accept(byte[] data, int length, Events events) {
        byte[] joined = new byte[pending.length + length];
        System.arraycopy(pending, 0, joined, 0, pending.length);
        System.arraycopy(data, 0, joined, pending.length, length);
        int i = 0;
        while (i + 6 <= joined.length) {
            if (joined[i] != 4 || joined[i+1] != 0 || joined[i+2] != 4 || joined[i+3] != 0) { i++; continue; }
            int opcode = (joined[i+4] & 255) | ((joined[i+5] & 255) << 8);
            if (opcode == 4) {
                if (i + 7 > joined.length) break;
                int count = joined[i+6] & 255;
                if (count > 10) { i++; continue; }
                int end = i + 7 + 5 * count;
                if (end > joined.length) break;
                events.packet(opcode);
                for (int n = 0; n < count; n++) {
                    int p = i + 7 + n * 5, component = joined[p] & 255, level = joined[p+2] & 255;
                    if ((component == 2 || component == 4 || component == 8) && level <= 100)
                        events.battery(component, level, joined[p+3] & 255);
                }
                i = end;
            } else if (opcode == 9) {
                if (i + 11 > joined.length) break;
                events.packet(opcode);
                if ((joined[i+6] & 255) == 13) {
                    int mode = joined[i+7] & 255;
                    if (mode >= 1 && mode <= 4) events.mode(mode);
                }
                if ((joined[i+6] & 255) == 0x28) {
                    int value = joined[i+7] & 255;
                    if (value == 1 || value == 2) events.conversation(value == 1);
                }
                i += 11;
            } else { events.packet(opcode); i += 4; }
        }
        int remaining = joined.length - i;
        if (remaining > 512) remaining = 0;
        pending = new byte[remaining];
        System.arraycopy(joined, joined.length - remaining, pending, 0, remaining);
    }
    static byte[] conversationCommand(boolean enabled) { return new byte[]{4,0,4,0,9,0,0x28,(byte)(enabled ? 1 : 2),0,0,0}; }
    static byte[] command(int mode) { return new byte[]{4,0,4,0,9,0,13,(byte)mode,0,0,0}; }
}
