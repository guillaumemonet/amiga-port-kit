package fr.eloane.kit.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Un module ProTracker / SoundTracker à 4 voies (fichier MOD), lu en mémoire ; joué par
 * {@link ProTracker}.
 *
 * <p>Parser for 4-channel ProTracker / SoundTracker MOD files.
 * <p>
 * Supports 31-instrument modules ("M.K.", "M!K!", "M&amp;K!", "FLT4", "4CHN", "N.T.") and falls back to
 * the original 15-instrument SoundTracker layout when no known tag is present. All header fields are
 * big-endian; lengths / repeat values are stored in the file as 16-bit words and are exposed here in words
 * too (as ProTracker's replayer uses them).
 */
public final class Module {

    /** One instrument header. Lengths are in words (2 bytes). */
    public static final class Sample {
        public final String name;
        /** sample length in words */
        public final int length;
        /** finetune 0..15 (8..15 = -8..-1) */
        public final int finetune;
        /** default volume 0..64 */
        public final int volume;
        /** repeat start in words */
        public final int repeatStart;
        /** repeat length in words (1 = no loop) */
        public final int repeatLength;
        /** byte offset of this sample's data in {@link Module#sampleData} */
        public final int offset;

        Sample(String name, int length, int finetune, int volume, int repeatStart, int repeatLength, int offset) {
            this.name = name;
            this.length = length;
            this.finetune = finetune;
            this.volume = volume;
            this.repeatStart = repeatStart;
            this.repeatLength = repeatLength;
            this.offset = offset;
        }

        public boolean loops() {
            return repeatLength > 1;
        }
    }

    public static final int CHANNELS = 4;
    public static final int ROWS = 64;

    public final String title;
    public final String tag;
    /** number of instruments in the file (15 or 31) */
    public final int numInstruments;
    /** index 1..31; index 0 and missing instruments are empty samples */
    public final Sample[] samples = new Sample[32];
    public final int songLength;
    public final int restartPos;
    public final int[] order = new int[128];
    public final int numPatterns;
    /** raw pattern data, 1024 bytes per pattern (64 rows x 4 channels x 4 bytes) */
    final byte[] patterns;
    /** all sample data concatenated (signed 8-bit), padded with a few zero bytes */
    final byte[] sampleData;

    /** Lit un module ; IOException s'il n'est pas un MOD à 4 voies lisible. */
    public static Module read(byte[] d) throws IOException {
        return new Module(d);
    }

    private Module(byte[] d) throws IOException {
        if (d == null || d.length < 600) {
            throw new IOException("MOD file too short");
        }
        String t = d.length >= 1084 ? new String(d, 1080, 4, StandardCharsets.ISO_8859_1) : "";
        boolean is31 = switch (t) {
            case "M.K.", "M!K!", "M&K!", "FLT4", "4CHN", "N.T.", "LARD", "NSMS" -> true;
            default -> false;
        };
        if (!is31 && (t.equals("6CHN") || t.equals("8CHN") || t.equals("FLT8") || t.endsWith("CH")
                || t.endsWith("CHN"))) {
            throw new IOException("Unsupported channel count: " + t);
        }
        numInstruments = is31 ? 31 : 15;
        tag = is31 ? t : "ST15";
        title = cstr(d, 0, 20);

        int hdr = 20;
        int[] len = new int[32], ft = new int[32], vol = new int[32], rs = new int[32], rl = new int[32];
        String[] names = new String[32];
        for (int i = 1; i <= numInstruments; i++) {
            int o = hdr + (i - 1) * 30;
            names[i] = cstr(d, o, 22);
            len[i] = u16(d, o + 22);
            ft[i] = d[o + 24] & 0x0F;
            vol[i] = Math.min(64, d[o + 25] & 0xFF);
            rs[i] = u16(d, o + 26);
            rl[i] = u16(d, o + 28);
        }
        int p = hdr + numInstruments * 30;
        int sl = d[p] & 0xFF;
        restartPos = d[p + 1] & 0xFF;
        if (sl < 1) {
            sl = 1;
        }
        songLength = Math.min(128, sl);
        int maxPat = 0;
        for (int i = 0; i < 128; i++) {
            order[i] = d[p + 2 + i] & 0x7F;
            // ProTracker scans all 128 entries to count patterns
            maxPat = Math.max(maxPat, order[i]);
        }
        numPatterns = maxPat + 1;
        int patOff = p + 2 + 128 + (is31 ? 4 : 0);
        patterns = new byte[numPatterns * 1024];
        int avail = Math.max(0, Math.min(patterns.length, d.length - patOff));
        if (avail < patterns.length && avail < numPatterns * 1024 - 1024) {
            // allow a slightly truncated last pattern, but nothing worse
            throw new IOException("MOD pattern data truncated");
        }
        System.arraycopy(d, patOff, patterns, 0, avail);

        int smpOff = patOff + numPatterns * 1024;
        long total = 0;
        for (int i = 1; i <= numInstruments; i++) {
            total += len[i] * 2L;
        }
        sampleData = new byte[(int) total + 4];
        int pos = 0;
        for (int i = 1; i <= 31; i++) {
            if (i > numInstruments) {
                samples[i] = new Sample("", 0, 0, 0, 0, 1, pos);
                continue;
            }
            int bytes = len[i] * 2;
            int src = smpOff + pos;
            int n = Math.max(0, Math.min(bytes, d.length - src));
            if (n > 0) {
                System.arraycopy(d, src, sampleData, pos, n);
            }
            int l = len[i], s = rs[i], r = rl[i];
            if (!is31) {
                // SoundTracker repeat start is in bytes
                s >>= 1;
            }
            if (r == 0) {
                r = 1;
            }
            if (l > 0 && s + r > l) {
                // common broken-loop fix: some trackers stored repeat start in bytes
                if (s / 2 + r <= l) {
                    s /= 2;
                } else if (s < l) {
                    r = Math.max(1, l - s);
                } else {
                    s = 0;
                    r = 1;
                }
            }
            samples[i] = new Sample(names[i], l, ft[i], vol[i], s, r, pos);
            pos += bytes;
        }
        samples[0] = new Sample("", 0, 0, 0, 0, 1, 0);
    }

    /** Les échantillons de tous les instruments, bout à bout (8 bits signés). */
    public byte[] sampleData() {
        return sampleData;
    }

    /** Raw 4-byte cell, packed big-endian into an int. */
    public int cell(int pattern, int row, int ch) {
        int o = pattern * 1024 + row * 16 + ch * 4;
        return ((patterns[o] & 0xFF) << 24) | ((patterns[o + 1] & 0xFF) << 16)
                | ((patterns[o + 2] & 0xFF) << 8) | (patterns[o + 3] & 0xFF);
    }

    private static int u16(byte[] d, int o) {
        return ((d[o] & 0xFF) << 8) | (d[o + 1] & 0xFF);
    }

    private static String cstr(byte[] d, int o, int n) {
        int e = o;
        while (e < o + n && d[e] != 0) {
            e++;
        }
        return new String(d, o, e - o, StandardCharsets.ISO_8859_1).trim();
    }
}
