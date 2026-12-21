package fr.eloane.kit.adf;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fabrique des images ADF synthétiques (DD) pour les tests : aucune donnée originale n'est
 * nécessaire. Formate un volume OFS ou FFS, international ou non, avec répertoires et fichiers de
 * toute taille (blocs d'extension compris), et calcule toutes les sommes de contrôle.
 *
 * <pre>{@code
 * byte[] adf = AdfBuilder.ffs("Demo")
 *         .file("s/startup-sequence", "demo\n".getBytes())
 *         .file("data/level1.bin", bytes)
 *         .build();
 * }</pre>
 */
public final class AdfBuilder {

    private static final int B = Adf.BLOCK_SIZE;
    private static final int ROOT = Adf.DD_BLOCKS / 2;
    private static final int HASH = 72;

    private final byte[] img = new byte[Adf.DD_SIZE];
    private final boolean ffs;
    private final boolean intl;
    private final Map<String, Integer> dirs = new HashMap<>();
    private final List<Integer> checksummed = new ArrayList<>();
    private int next = 2;

    private AdfBuilder(String volume, int dosType) {
        this.ffs = (dosType & 1) != 0;
        this.intl = (dosType & 6) != 0;
        img[0] = 'D';
        img[1] = 'O';
        img[2] = 'S';
        img[3] = (byte) dosType;
        put(ROOT, 0, Adf.T_HEADER);
        put(ROOT, 3, HASH);
        put(ROOT, 78, -1);
        put(ROOT, 127, Adf.ST_ROOT);
        name(ROOT, volume);
        dirs.put("", ROOT);
        checksummed.add(ROOT);
    }

    /** Volume Fast File System (DOS\1). */
    public static AdfBuilder ffs(String volume) {
        return new AdfBuilder(volume, 1);
    }

    /** Volume Old File System (DOS\0). */
    public static AdfBuilder ofs(String volume) {
        return new AdfBuilder(volume, 0);
    }

    /** Volume avec un type DOS précis (DOS\0 à DOS\5). */
    public static AdfBuilder dos(String volume, int dosType) {
        return new AdfBuilder(volume, dosType);
    }

    /** Disquette sans système de fichiers : amorce maison, données brutes à partir du secteur 2. */
    public static byte[] raw(String bootId, byte[] data) {
        byte[] img = new byte[Adf.DD_SIZE];
        byte[] id = bootId.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(id, 0, img, 0, Math.min(4, id.length));
        System.arraycopy(data, 0, img, 2 * B, Math.min(data.length, img.length - 2 * B));
        return img;
    }

    /**
     * Disquette au format {@link SensiDisk} : répertoire {@code "Sensi disk"}
     * au bloc 22, fichiers chaînés à partir de la piste 3 en sautant un secteur sur deux (comme sur
     * les vraies disquettes). Les noms et contenus alternent : nom, données, nom, données…
     */
    public static byte[] sensi(Object... namesAndData) {
        byte[] img = new byte[Adf.DD_SIZE];
        byte[] magic = SensiDisk.MAGIC.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(magic, 0, img, SensiDisk.DIRECTORY, magic.length);
        int track = 3;
        int sector = 0;
        for (int i = 0; i < namesAndData.length; i += 2) {
            int e = SensiDisk.DIRECTORY + 32 * (1 + i / 2);
            byte[] name = ((String) namesAndData[i]).getBytes(StandardCharsets.ISO_8859_1);
            byte[] data = (byte[]) namesAndData[i + 1];
            System.arraycopy(name, 0, img, e, Math.min(15, name.length));
            img[e + 26] = (byte) track;
            img[e + 27] = (byte) sector;
            for (int k = 0; k < 4; k++) {
                img[e + 28 + k] = (byte) (data.length >>> (24 - 8 * k));
            }
            for (int done = 0; done < data.length; ) {
                int o = (track * 11 + sector) * B;
                int n = Math.min(B - 2, data.length - done);
                System.arraycopy(data, done, img, o, n);
                done += n;
                sector += 2;
                if (sector >= 11) {
                    sector -= 11;
                    track++;
                }
                img[o + B - 2] = (byte) track;
                img[o + B - 1] = (byte) sector;
            }
            track++;
            sector = 0;
        }
        return img;
    }

    /** Crée un répertoire (et ses parents). */
    public AdfBuilder dir(String path) {
        mkdirs(Adf.pathOf(path));
        return this;
    }

    /** Ajoute un fichier (les répertoires parents sont créés). */
    public AdfBuilder file(String path, byte[] data) {
        String p = Adf.pathOf(path);
        int cut = p.lastIndexOf('/');
        int parent = mkdirs(cut < 0 ? "" : p.substring(0, cut));
        String n = cut < 0 ? p : p.substring(cut + 1);
        int header = alloc();
        put(header, 0, Adf.T_HEADER);
        put(header, 1, header);
        put(header, 81, data.length);
        put(header, 125, parent);
        put(header, 127, Adf.ST_FILE);
        name(header, n);
        link(parent, header, n);
        checksummed.add(header);

        int per = ffs ? B : B - 24;
        int count = (data.length + per - 1) / per;
        int[] blocks = new int[count];
        for (int i = 0; i < count; i++) {
            blocks[i] = alloc();
        }
        // Table des blocs : 72 par bloc (en-tête puis extensions), rangés à l'envers.
        int holder = header;
        for (int i = 0; i < count; i++) {
            int slot = i % HASH;
            if (i > 0 && slot == 0) {
                int ext = alloc();
                put(ext, 0, Adf.T_LIST);
                put(ext, 1, ext);
                put(ext, 125, header);
                put(ext, 127, Adf.ST_FILE);
                put(holder, 126, ext);
                checksummed.add(ext);
                holder = ext;
            }
            put(holder, 6 + HASH - 1 - slot, blocks[i]);
            put(holder, 2, slot + 1);
        }
        if (count > 0) {
            put(header, 4, blocks[0]);
        }
        for (int i = 0; i < count; i++) {
            int len = Math.min(per, data.length - i * per);
            if (ffs) {
                System.arraycopy(data, i * per, img, blocks[i] * B, len);
            } else {
                int d = blocks[i];
                put(d, 0, Adf.T_DATA);
                put(d, 1, header);
                put(d, 2, i + 1);
                put(d, 3, len);
                put(d, 4, i + 1 < count ? blocks[i + 1] : 0);
                System.arraycopy(data, i * per, img, d * B + 24, len);
                checksummed.add(d);
            }
        }
        return this;
    }

    /** L'image terminée, sommes de contrôle calculées. */
    public byte[] build() {
        for (int b : checksummed) {
            put(b, 5, 0);
            int sum = 0;
            for (int i = 0; i < 128; i++) {
                sum += get(b, i);
            }
            put(b, 5, -sum);
        }
        // Somme de l'amorce : complément de la somme avec retenue des 1024 octets.
        put(0, 1, 0);
        long sum = 0;
        for (int i = 0; i < 256; i++) {
            sum += get(0, i) & 0xffffffffL;
            if (sum > 0xffffffffL) {
                sum = (sum & 0xffffffffL) + 1;
            }
        }
        put(0, 1, (int) ~sum);
        return img.clone();
    }

    private int mkdirs(String path) {
        Integer known = dirs.get(path.toUpperCase(Locale.ROOT));
        if (known != null) {
            return known;
        }
        int cut = path.lastIndexOf('/');
        int parent = mkdirs(cut < 0 ? "" : path.substring(0, cut));
        String n = cut < 0 ? path : path.substring(cut + 1);
        int b = alloc();
        put(b, 0, Adf.T_HEADER);
        put(b, 1, b);
        put(b, 125, parent);
        put(b, 127, Adf.ST_USERDIR);
        name(b, n);
        link(parent, b, n);
        checksummed.add(b);
        dirs.put(path.toUpperCase(Locale.ROOT), b);
        return b;
    }

    private void link(int dir, int entry, String n) {
        int slot = Adf.hash(n, intl);
        put(entry, 124, get(dir, 6 + slot));
        put(dir, 6 + slot, entry);
    }

    private int alloc() {
        if (next == ROOT) {
            next += 2; // racine et bloc de bitmap
        }
        if (next >= Adf.DD_BLOCKS) {
            throw new IllegalStateException("disquette pleine");
        }
        return next++;
    }

    private void name(int b, String n) {
        byte[] s = n.getBytes(StandardCharsets.ISO_8859_1);
        img[b * B + 432] = (byte) s.length;
        System.arraycopy(s, 0, img, b * B + 433, Math.min(30, s.length));
    }

    private void put(int block, int index, int v) {
        int o = block * B + index * 4;
        img[o] = (byte) (v >>> 24);
        img[o + 1] = (byte) (v >>> 16);
        img[o + 2] = (byte) (v >>> 8);
        img[o + 3] = (byte) v;
    }

    private int get(int block, int index) {
        int o = block * B + index * 4;
        return (img[o] & 0xff) << 24 | (img[o + 1] & 0xff) << 16 | (img[o + 2] & 0xff) << 8 | (img[o + 3] & 0xff);
    }
}
