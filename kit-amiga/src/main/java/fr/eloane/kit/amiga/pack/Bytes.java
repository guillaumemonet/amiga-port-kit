package fr.eloane.kit.amiga.pack;

/** Lectures gros-boutistes (ordre du 68000), communes aux dépackers. */
final class Bytes {

    private Bytes() {
    }

    static int u8(byte[] d, int o) {
        return d[o] & 0xFF;
    }

    static int u16(byte[] d, int o) {
        return (d[o] & 0xFF) << 8 | d[o + 1] & 0xFF;
    }

    static int s32(byte[] d, int o) {
        return (d[o] & 0xFF) << 24 | (d[o + 1] & 0xFF) << 16 | (d[o + 2] & 0xFF) << 8 | d[o + 3] & 0xFF;
    }

    static long u32(byte[] d, int o) {
        return s32(d, o) & 0xFFFFFFFFL;
    }

    /** Vrai si {@code d} contient les quatre octets {@code magic} en {@code o}. */
    static boolean magic(byte[] d, int o, int magic) {
        return d != null && o >= 0 && o + 4 <= d.length && s32(d, o) == magic;
    }

    /** CRC-16/ARC (polynôme $A001, réfléchi), celui de LHA et de RNC. */
    static int crc16(byte[] d, int off, int len) {
        int c = 0;
        for (int i = off; i < off + len; i++) {
            c = c >>> 8 ^ CRC16[(c ^ d[i]) & 0xFF];
        }
        return c;
    }

    static final int[] CRC16 = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? c >>> 1 ^ 0xA001 : c >>> 1;
            }
            CRC16[i] = c;
        }
    }
}
