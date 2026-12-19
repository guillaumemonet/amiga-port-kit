package fr.eloane.kit.adf;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Images ISO 9660 synthétiques pour les tests : un dossier racine et des sous-dossiers d'un niveau,
 * noms ISO en majuscules ({@code NOM.EXT;1}), en secteurs de 2048 octets ou en piste brute MODE1 de
 * 2352 octets (comme un {@code .bin} à côté d'un {@code .cue}).
 */
public final class IsoFixtures {

    private static final int S = 2048;

    private IsoFixtures() {
    }

    /**
     * Image dont les fichiers sont donnés par chemin ({@code "I/LEVELS.DAT"}, au plus un dossier).
     *
     * @param raw secteurs bruts de 2352 octets (MODE1) au lieu de 2048
     */
    public static byte[] image(String volume, Map<String, byte[]> files, boolean raw) {
        Map<String, Map<String, byte[]>> dirs = new LinkedHashMap<>();
        dirs.put("", new LinkedHashMap<>());
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            int slash = f.getKey().indexOf('/');
            String dir = slash < 0 ? "" : f.getKey().substring(0, slash);
            dirs.computeIfAbsent(dir, k -> new LinkedHashMap<>()).put(f.getKey().substring(slash + 1), f.getValue());
        }
        // secteurs : 16 PVD, 17 fin, 18 racine, 19.. sous-dossiers, puis les fichiers
        Map<String, Integer> dirLba = new LinkedHashMap<>();
        int next = 18;
        for (String d : dirs.keySet()) {
            dirLba.put(d, next++);
        }
        Map<String, int[]> fileLoc = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, byte[]>> d : dirs.entrySet()) {
            for (Map.Entry<String, byte[]> f : d.getValue().entrySet()) {
                fileLoc.put(d.getKey() + "/" + f.getKey(), new int[] {next, f.getValue().length});
                next += Math.max(1, (f.getValue().length + S - 1) / S);
            }
        }
        byte[] iso = new byte[next * S];
        byte[] pvd = new byte[S];
        pvd[0] = 1;
        put(pvd, 1, "CD001");
        pvd[6] = 1;
        put(pvd, 8, pad("AMIGA", 32));
        put(pvd, 40, pad(volume, 32));
        System.arraycopy(record(dirLba.get(""), S, true, new byte[] {0}), 0, pvd, 156, 34);
        System.arraycopy(pvd, 0, iso, 16 * S, S);
        iso[17 * S] = (byte) 255;
        put(iso, 17 * S + 1, "CD001");
        for (Map.Entry<String, Map<String, byte[]>> d : dirs.entrySet()) {
            List<byte[]> recs = new ArrayList<>();
            recs.add(record(dirLba.get(d.getKey()), S, true, new byte[] {0}));
            recs.add(record(dirLba.get(""), S, true, new byte[] {1}));
            if (d.getKey().isEmpty()) {
                for (String sub : dirs.keySet()) {
                    if (!sub.isEmpty()) {
                        recs.add(record(dirLba.get(sub), S, true, sub.getBytes(StandardCharsets.ISO_8859_1)));
                    }
                }
            }
            for (Map.Entry<String, byte[]> f : d.getValue().entrySet()) {
                int[] loc = fileLoc.get(d.getKey() + "/" + f.getKey());
                recs.add(record(loc[0], loc[1], false, (f.getKey() + ";1").getBytes(StandardCharsets.ISO_8859_1)));
                System.arraycopy(f.getValue(), 0, iso, loc[0] * S, f.getValue().length);
            }
            int p = dirLba.get(d.getKey()) * S;
            for (byte[] r : recs) {
                System.arraycopy(r, 0, iso, p, r.length);
                p += r.length;
            }
        }
        return raw ? mode1(iso) : iso;
    }

    /** Piste MODE1 brute : synchronisation, en-tête, 2048 octets de données, 288 octets EDC/ECC (nuls ici). */
    public static byte[] mode1(byte[] iso) {
        int n = iso.length / S;
        byte[] out = new byte[n * 2352];
        for (int i = 0; i < n; i++) {
            int p = i * 2352;
            for (int k = 1; k <= 10; k++) {
                out[p + k] = (byte) 0xFF;
            }
            int lba = i + 150;
            out[p + 12] = (byte) bcd(lba / 75 / 60);
            out[p + 13] = (byte) bcd(lba / 75 % 60);
            out[p + 14] = (byte) bcd(lba % 75);
            out[p + 15] = 1;
            System.arraycopy(iso, i * S, out, p + 16, S);
        }
        return out;
    }

    private static int bcd(int v) {
        return v / 10 << 4 | v % 10;
    }

    private static byte[] record(int lba, int size, boolean dir, byte[] name) {
        int len = 33 + name.length + ((name.length & 1) == 0 ? 1 : 0);
        byte[] r = new byte[len];
        r[0] = (byte) len;
        both32(r, 2, lba);
        both32(r, 10, size);
        r[25] = (byte) (dir ? 2 : 0);
        r[28] = 1;
        r[31] = 1;
        r[32] = (byte) name.length;
        System.arraycopy(name, 0, r, 33, name.length);
        return r;
    }

    private static void both32(byte[] r, int p, int v) {
        for (int i = 0; i < 4; i++) {
            r[p + i] = (byte) (v >> 8 * i);
            r[p + 7 - i] = (byte) (v >> 8 * i);
        }
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) {
            b.append(' ');
        }
        return b.toString();
    }

    private static void put(byte[] d, int p, String s) {
        byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(b, 0, d, p, b.length);
    }
}
