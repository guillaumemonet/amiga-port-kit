package fr.eloane.kit.adf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.IntPredicate;
import java.util.zip.CRC32;

/**
 * Images IPF synthétiques pour les tests : une image ADF (DD) réécrite en pistes AmigaDOS MFM,
 * enregistrée comme le fait l'encodeur CAPS (un bloc par secteur : synchro brute, puis les
 * octets du secteur en bits impairs et pairs, à encoder en MFM). Aucune image réelle n'est utilisée.
 */
public final class IpfFixtures {

    /** CRC du relevé d'origine inscrit dans les images synthétiques. */
    public static final long ORIGIN_CRC = 0xCAFE1234L;

    private IpfFixtures() {
    }

    /** Un IPF qui contient les 80 cylindres de l'image DD {@code adf}. */
    public static byte[] fromAdf(byte[] adf) {
        return fromAdf(adf, -1);
    }

    /**
     * Comme {@link #fromAdf(byte[])}, avec la piste {@code customTrack} (cylindre × 2 + tête)
     * remplacée par une piste au format maison (synchro {@code $4489} puis des octets
     * quelconques), sans secteur AmigaDOS ; {@code -1} : aucune.
     */
    public static byte[] fromAdf(byte[] adf, int customTrack) {
        return build(adf, t -> t == customTrack, 9999, 1, 0);
    }

    /** Comme {@link #fromAdf(byte[])}, avec l'identité SPS inscrite dans l'enregistrement INFO. */
    public static byte[] fromAdf(byte[] adf, int release, int revision, int diskNumber) {
        return build(adf, t -> false, release, revision, diskNumber);
    }

    /** Un IPF dont les 160 pistes sont au format maison : aucun secteur AmigaDOS. */
    public static byte[] custom(int release, int revision, int diskNumber) {
        return build(null, t -> true, release, revision, diskNumber);
    }

    private static byte[] build(byte[] adf, IntPredicate customTrack, int release, int revision, int diskNumber) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        record(out, "CAPS", new byte[0]);
        int[] info = new int[21];
        info[0] = 1;   // disquette
        info[1] = 1;   // encodeur CAPS
        info[2] = 1;
        info[3] = release;
        info[4] = revision;
        info[5] = (int) ORIGIN_CRC;
        info[6] = 0;
        info[7] = 79;
        info[8] = 0;
        info[9] = 1;
        info[16] = diskNumber;
        record(out, "INFO", ints(info));
        ByteArrayOutputStream dataRecs = new ByteArrayOutputStream();
        for (int t = 0; t < 160; t++) {
            byte[][] blocks;
            if (customTrack.test(t)) {
                byte[] payload = "custom track data".getBytes(StandardCharsets.ISO_8859_1);
                blocks = new byte[][]{block(new byte[]{0x44, (byte) 0x89, 0x44, (byte) 0x89}, payload)};
            } else {
                blocks = new byte[11][];
                for (int s = 0; s < 11; s++) {
                    blocks[s] = block(new byte[]{0x44, (byte) 0x89, 0x44, (byte) 0x89},
                            sectorBytes(adf, t, s));
                }
            }
            // Descripteurs (32 octets par bloc) puis flux de données.
            ByteArrayOutputStream extra = new ByteArrayOutputStream();
            int offset = blocks.length * 32;
            int dataBits = 0;
            int[][] desc = new int[blocks.length][];
            for (int b = 0; b < blocks.length; b++) {
                int bits = (blocks[b].length - 1) * 8; // approximatif : sert seulement au contrôle
                desc[b] = new int[]{bits, 8 * 16, 0, 0, 1, 0, 0xaa, offset};
                offset += blocks[b].length;
                dataBits += bits;
            }
            for (int[] d : desc) {
                extra.writeBytes(ints(d));
            }
            for (byte[] b : blocks) {
                extra.writeBytes(b);
            }
            byte[] ex = extra.toByteArray();
            int key = t + 1;
            int[] imge = new int[17];
            imge[0] = t / 2;
            imge[1] = t % 2;
            imge[2] = 1;
            imge[3] = 1;
            imge[7] = dataBits;
            imge[8] = blocks.length * 128;
            imge[9] = dataBits + imge[8];
            imge[10] = blocks.length;
            imge[13] = key;
            record(out, "IMGE", ints(imge));
            CRC32 c = new CRC32();
            c.update(ex);
            ByteArrayOutputStream rec = new ByteArrayOutputStream();
            rec.writeBytes(ints(new int[]{ex.length, ex.length * 8, (int) c.getValue(), key}));
            dataRecs.writeBytes(recordBytes("DATA", rec.toByteArray()));
            dataRecs.writeBytes(ex);
        }
        out.writeBytes(dataRecs.toByteArray());
        return out.toByteArray();
    }

    /** Flux d'un bloc : deux octets nuls, la synchro brute, les octets à encoder, fin. */
    private static byte[] block(byte[] sync, byte[] data) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0x22);           // données, longueur sur 1 octet
        b.write(2);
        b.write(0);
        b.write(0);
        b.write(0x21);           // synchro brute
        b.write(sync.length);
        b.writeBytes(sync);
        b.write(0x42);           // données, longueur sur 2 octets
        b.write(data.length >>> 8);
        b.write(data.length);
        b.writeBytes(data);
        b.write(0);              // fin du flux
        return b.toByteArray();
    }

    /** Les 1084 octets d'un secteur AmigaDOS, en bits impairs puis pairs par zone. */
    private static byte[] sectorBytes(byte[] adf, int track, int sector) {
        int[] info = {0xff000000 | (track << 16) | (sector << 8) | (11 - sector)};
        int[] label = new int[4];
        int[] data = new int[128];
        int base = (track * 11 + sector) * 512;
        for (int i = 0; i < 128; i++) {
            int o = base + i * 4;
            data[i] = ((adf[o] & 0xff) << 24) | ((adf[o + 1] & 0xff) << 16) | ((adf[o + 2] & 0xff) << 8) | (adf[o + 3] & 0xff);
        }
        int hsum = sum(info) ^ sum(label);
        int dsum = sum(data);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        split(b, info);
        split(b, label);
        split(b, new int[]{hsum});
        split(b, new int[]{dsum});
        split(b, data);
        return b.toByteArray();
    }

    /** Somme AmigaDOS : ou exclusif des longs MFM masqués, calculé sur les moitiés impaires et paires. */
    private static int sum(int[] v) {
        int s = 0;
        for (int x : v) {
            s ^= (x >>> 1) & 0x55555555;
            s ^= x & 0x55555555;
        }
        return s;
    }

    /** Bits impairs de chaque long (16 bits), puis bits pairs. */
    private static void split(ByteArrayOutputStream b, int[] v) {
        for (int x : v) {
            put16(b, compact(x >>> 1));
        }
        for (int x : v) {
            put16(b, compact(x));
        }
    }

    private static int compact(int x) {
        int r = 0;
        for (int i = 15; i >= 0; i--) {
            r = (r << 1) | ((x >>> (i * 2)) & 1);
        }
        return r;
    }

    private static void put16(ByteArrayOutputStream b, int v) {
        b.write(v >>> 8);
        b.write(v);
    }

    private static byte[] ints(int[] v) {
        byte[] b = new byte[v.length * 4];
        for (int i = 0; i < v.length; i++) {
            b[i * 4] = (byte) (v[i] >>> 24);
            b[i * 4 + 1] = (byte) (v[i] >>> 16);
            b[i * 4 + 2] = (byte) (v[i] >>> 8);
            b[i * 4 + 3] = (byte) v[i];
        }
        return b;
    }

    private static void record(ByteArrayOutputStream out, String type, byte[] body) {
        out.writeBytes(recordBytes(type, body));
    }

    private static byte[] recordBytes(String type, byte[] body) {
        byte[] r = new byte[12 + body.length];
        System.arraycopy(type.getBytes(StandardCharsets.ISO_8859_1), 0, r, 0, 4);
        int len = r.length;
        r[4] = (byte) (len >>> 24);
        r[5] = (byte) (len >>> 16);
        r[6] = (byte) (len >>> 8);
        r[7] = (byte) len;
        System.arraycopy(body, 0, r, 12, body.length);
        CRC32 c = new CRC32();
        c.update(r);
        int crc = (int) c.getValue();
        r[8] = (byte) (crc >>> 24);
        r[9] = (byte) (crc >>> 16);
        r[10] = (byte) (crc >>> 8);
        r[11] = (byte) crc;
        return r;
    }
}
