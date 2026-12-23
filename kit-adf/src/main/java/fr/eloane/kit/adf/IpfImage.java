package fr.eloane.kit.adf;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;

/**
 * Image de disquette IPF (format de préservation SPS, ex-CAPS) : le flux MFM de chaque piste tel
 * que l'a relevé la Software Preservation Society, écrit en Java d'après la description publique
 * du format (enregistrements {@code CAPS}, {@code INFO}, {@code IMGE}, {@code DATA}).
 *
 * <ul>
 *   <li>{@link #track(int, int)} rebâtit le flux MFM d'une piste (une révolution), pour les jeux à
 *       chargeur maison qui décodent leurs pistes eux-mêmes ;</li>
 *   <li>{@link #toAdf()} décode les pistes AmigaDOS (synchro {@code $4489}, 11 ou 22 secteurs) en
 *       image ADF ordinaire : c'est ainsi qu'{@link AdfImages} lit un {@code .ipf} ; l'ADF obtenu
 *       garde l'IPF ({@link Adf#ipf()}), et un import range le fichier {@code .ipf} tel quel ;</li>
 *   <li>{@link #release()} et {@link #diskNumber()} identifient la disquette : ils sont inscrits
 *       dans le fichier par la SPS et ne dépendent pas du contenu des pistes.</li>
 * </ul>
 *
 * <p>Les encodeurs CAPS (1) et SPS (2) sont pris en charge. Les zones « floues » (bits faibles des
 * protections) sont rendues par des zéros : une seule révolution est rebâtie. Les blancs entre
 * blocs sont remplis avec leur motif, sans reproduire leur longueur exacte au bit près.
 */
public final class IpfImage {

    /** Signature d'un fichier IPF (premier enregistrement). */
    public static boolean isIpf(byte[] data) {
        return data.length >= 12 && data[0] == 'C' && data[1] == 'A' && data[2] == 'P' && data[3] == 'S';
    }

    /** Le flux MFM d'une piste : {@code bitLength} bits, poids fort en premier. */
    public record MfmTrack(int cylinder, int head, byte[] bits, int bitLength) {

        /** Le bit {@code i} (modulo la longueur : la piste est circulaire). */
        public int bit(int i) {
            int p = Math.floorMod(i, bitLength);
            return (bits[p >> 3] >> (7 - (p & 7))) & 1;
        }

        /** {@code n} bits (au plus 32) à partir du bit {@code i}, en tournant sur la piste. */
        public int bits(int i, int n) {
            int v = 0;
            for (int k = 0; k < n; k++) {
                v = (v << 1) | bit(i + k);
            }
            return v;
        }

        /**
         * Les secteurs AmigaDOS de la piste (en-tête {@code $FF}, sommes de contrôle vérifiées),
         * rangés par numéro ; {@code null} pour un secteur absent ou abîmé.
         */
        public byte[][] dosSectors(int sectorsPerTrack) {
            byte[][] out = new byte[sectorsPerTrack][];
            if (bitLength < 64) {
                return out;
            }
            // Copie doublée : un secteur peut chevaucher l'index.
            byte[] twice = new byte[(bitLength * 2 + 7) / 8 + 8];
            for (int i = 0; i < bitLength * 2; i++) {
                if (bit(i) != 0) {
                    twice[i >> 3] |= (byte) (0x80 >> (i & 7));
                }
            }
            int reg = 0;
            for (int q = 0; q < bitLength + 31; q++) {
                reg = (reg << 1) | ((twice[q >> 3] >> (7 - (q & 7))) & 1);
                if (q < 31 || reg != 0x44894489) {
                    continue;
                }
                int p = q - 31;
                int h = p + 32;
                if (h + (2 + 8 + 2 + 2 + 256) * 32 > bitLength * 2) {
                    break;
                }
                int info = oddEven(twice, h, 0, 1);
                int format = info >>> 24;
                int sector = (info >>> 8) & 0xff;
                if (format != 0xff || sector >= sectorsPerTrack || out[sector] != null) {
                    continue;
                }
                int headerSum = 0;
                for (int i = 0; i < 10; i++) {
                    headerSum ^= long32(twice, h + i * 32);
                }
                int storedHeader = oddEven(twice, h + 10 * 32, 0, 1);
                int storedData = oddEven(twice, h + 12 * 32, 0, 1);
                int dataStart = h + 14 * 32;
                int dataSum = 0;
                for (int i = 0; i < 256; i++) {
                    dataSum ^= long32(twice, dataStart + i * 32);
                }
                if ((headerSum & 0x55555555) != storedHeader || (dataSum & 0x55555555) != storedData) {
                    continue;
                }
                byte[] sec = new byte[512];
                for (int i = 0; i < 128; i++) {
                    int v = oddEven(twice, dataStart, i, 128);
                    sec[i * 4] = (byte) (v >>> 24);
                    sec[i * 4 + 1] = (byte) (v >>> 16);
                    sec[i * 4 + 2] = (byte) (v >>> 8);
                    sec[i * 4 + 3] = (byte) v;
                }
                out[sector] = sec;
                q = dataStart + 256 * 32 - 1;
                reg = 0;
            }
            return out;
        }

        private static int word(byte[] b, int p) {
            int v = 0;
            for (int k = 0; k < 16; k++) {
                int q = p + k;
                v = (v << 1) | ((b[q >> 3] >> (7 - (q & 7))) & 1);
            }
            return v;
        }

        private static int long32(byte[] b, int p) {
            return (word(b, p) << 16) | word(b, p + 16);
        }

        /** Long décodé d'un bloc en bits impairs puis pairs de {@code count} longs. */
        private static int oddEven(byte[] b, int start, int index, int count) {
            int odd = long32(b, start + index * 32) & 0x55555555;
            int even = long32(b, start + (count + index) * 32) & 0x55555555;
            return (odd << 1) | even;
        }
    }

    private final String name;
    private final int encoder;
    private final int minCylinder;
    private final int maxCylinder;
    private final int release;
    private final int revision;
    private final long originCrc;
    private final int diskNumber;
    private final Map<Integer, MfmTrack> tracks = new TreeMap<>();
    /** Le fichier IPF tel quel, pour le ranger sans perte (import). */
    private byte[] data;

    /**
     * @param info enregistrement INFO, en mots de 32 bits : type, encodeur, révision de l'encodeur,
     *             release, révision, CRC d'origine, premier et dernier cylindres, première et dernière
     *             faces, date, heure, plateformes (4 mots), numéro de disquette, auteur, réservé
     */
    private IpfImage(String name, int[] info) {
        this.name = name;
        this.encoder = info[1];
        this.release = info[3];
        this.revision = info[4];
        this.originCrc = info[5] & 0xffffffffL;
        this.minCylinder = info[6];
        this.maxCylinder = info[7];
        this.diskNumber = info.length > 16 ? info[16] : 0;
    }

    /** Lit un fichier {@code .ipf}. */
    public static IpfImage read(Path file) throws IOException {
        return of(file.getFileName().toString(), Files.readAllBytes(file));
    }

    /**
     * Une image IPF en mémoire.
     *
     * @throws AdfFormatException si le fichier n'est pas un IPF lisible (CRC, enregistrement tronqué)
     */
    public static IpfImage of(String name, byte[] data) throws AdfFormatException {
        if (!isIpf(data)) {
            throw new AdfFormatException(name + " : ce n'est pas une image IPF");
        }
        Map<Integer, int[]> imges = new TreeMap<>();
        Map<Integer, byte[]> datas = new TreeMap<>();
        int[] info = null;
        int pos = 0;
        while (pos + 12 <= data.length) {
            String type = new String(data, pos, 4, StandardCharsets.ISO_8859_1);
            int len = u32(data, pos + 4);
            int crc = u32(data, pos + 8);
            if (len < 12 || pos + len > data.length) {
                throw new AdfFormatException(name + " : enregistrement " + type + " tronqué");
            }
            CRC32 c = new CRC32();
            c.update(data, pos, 8);
            c.update(new byte[4]);
            c.update(data, pos + 12, len - 12);
            if ((int) c.getValue() != crc) {
                throw new AdfFormatException(name + " : enregistrement " + type + " abîmé (CRC)");
            }
            int body = pos + 12;
            switch (type) {
                case "INFO" -> {
                    info = new int[(len - 12) / 4];
                    for (int i = 0; i < info.length; i++) {
                        info[i] = u32(data, body + i * 4);
                    }
                }
                case "IMGE" -> {
                    int[] f = new int[17];
                    for (int i = 0; i < 17; i++) {
                        f[i] = u32(data, body + i * 4);
                    }
                    imges.put(f[13], f);
                }
                case "DATA" -> {
                    int dlen = u32(data, body);
                    int dcrc = u32(data, body + 8);
                    int key = u32(data, body + 12);
                    if (dlen < 0 || pos + len + dlen > data.length) {
                        throw new AdfFormatException(name + " : données de piste tronquées");
                    }
                    if (dlen > 0) {
                        CRC32 dc = new CRC32();
                        dc.update(data, pos + len, dlen);
                        if ((int) dc.getValue() != dcrc) {
                            throw new AdfFormatException(name + " : données de piste abîmées (CRC)");
                        }
                    }
                    byte[] d = new byte[dlen];
                    System.arraycopy(data, pos + len, d, 0, dlen);
                    datas.put(key, d);
                    pos += dlen;
                }
                default -> {
                    // CAPS, CTEI, CTEX... : rien d'utile pour rebâtir les pistes
                }
            }
            pos += len;
        }
        if (info == null || info.length < 10) {
            throw new AdfFormatException(name + " : enregistrement INFO absent");
        }
        if (info[0] != 1) {
            throw new AdfFormatException(name + " : IPF qui n'est pas une disquette (type " + info[0] + ")");
        }
        int enc = info[1];
        if (enc != 1 && enc != 2) {
            throw new AdfFormatException(name + " : encodeur IPF " + enc + " non pris en charge");
        }
        IpfImage img = new IpfImage(name, info);
        img.data = data.clone();
        for (Map.Entry<Integer, int[]> e : imges.entrySet()) {
            byte[] d = datas.get(e.getKey());
            int[] f = e.getValue();
            if (d == null || f[10] == 0) {
                continue;
            }
            MfmTrack t = img.build(f, d);
            img.tracks.put(f[0] * 2 + f[1], t);
        }
        return img;
    }

    /** Nom affiché dans les messages. */
    public String name() {
        return name;
    }

    /** Copie du fichier IPF d'origine. */
    public byte[] bytes() {
        return data.clone();
    }

    /** Premier et dernier cylindres décrits par l'image. */
    public int minCylinder() {
        return minCylinder;
    }

    /** Dernier cylindre décrit par l'image. */
    public int maxCylinder() {
        return maxCylinder;
    }

    /**
     * Numéro de release SPS, tel qu'inscrit par la Software Preservation Society : il désigne un
     * jeu dans une édition donnée, et toutes les disquettes de cette édition le partagent.
     */
    public int release() {
        return release;
    }

    /** Révision de la release SPS, telle qu'inscrite par la Software Preservation Society. */
    public int revision() {
        return revision;
    }

    /**
     * Numéro de la disquette dans la release (1, 2…), tel qu'inscrit par la Software Preservation
     * Society ; 0 pour un jeu à une seule disquette.
     */
    public int diskNumber() {
        return diskNumber;
    }

    /** CRC du relevé d'origine (32 bits non signés), tel qu'inscrit par la Software Preservation Society. */
    public long originCrc() {
        return originCrc;
    }

    /**
     * Vrai si au moins un secteur AmigaDOS est lisible. Faux pour une disquette entièrement au
     * format maison : {@link #toAdf()} la refuse, {@link AdfImages} la rend « pistes seulement »
     * ({@link Adf#tracksOnly()}).
     */
    public boolean hasDosTracks() {
        int spt = sectorsPerTrack();
        for (MfmTrack t : tracks.values()) {
            for (byte[] s : t.dosSectors(spt)) {
                if (s != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 22 secteurs par piste en HD, reconnue à la longueur des pistes ; 11 en DD. */
    private int sectorsPerTrack() {
        for (MfmTrack t : tracks.values()) {
            if (t.bitLength() > 150_000) {
                return 22;
            }
        }
        return 11;
    }

    /** Le flux MFM d'une piste, ou {@code null} si elle n'est pas enregistrée (piste vide). */
    public MfmTrack track(int cylinder, int head) {
        return tracks.get(cylinder * 2 + head);
    }

    /**
     * Décode les pistes AmigaDOS en image ADF (DD, ou HD si les pistes portent 22 secteurs). Les
     * secteurs illisibles restent à zéro ; {@link #toAdf()} refuse une image sans aucun secteur
     * AmigaDOS (disquette entièrement au format maison).
     */
    public byte[] toAdfImage() throws AdfFormatException {
        int spt = sectorsPerTrack();
        int cylinders = Adf.CYLINDERS;
        byte[][][] decoded = new byte[(maxCylinder + 1) * 2][][];
        int found = 0;
        for (Map.Entry<Integer, MfmTrack> e : tracks.entrySet()) {
            byte[][] secs = e.getValue().dosSectors(spt);
            decoded[e.getKey()] = secs;
            for (byte[] s : secs) {
                if (s != null) {
                    found++;
                    cylinders = Math.max(cylinders, Math.min(e.getKey() / 2 + 1, Adf.CYLINDERS + 4));
                }
            }
        }
        if (found == 0) {
            throw new AdfFormatException(name + " : aucune piste AmigaDOS dans l'image IPF (format maison)");
        }
        byte[] out = new byte[cylinders * 2 * spt * Adf.BLOCK_SIZE];
        for (int t = 0; t < cylinders * 2 && t < decoded.length; t++) {
            if (decoded[t] == null) {
                continue;
            }
            for (int s = 0; s < spt; s++) {
                if (decoded[t][s] != null) {
                    System.arraycopy(decoded[t][s], 0, out, (t * spt + s) * Adf.BLOCK_SIZE, Adf.BLOCK_SIZE);
                }
            }
        }
        return out;
    }

    /**
     * L'image ADF décodée (voir {@link #toAdfImage()}), nommée d'après l'IPF en {@code .adf}. Elle
     * garde cette image IPF : {@link Adf#ipf()}.
     *
     * @throws AdfFormatException si aucune piste n'est au format AmigaDOS ; {@link AdfImages} accepte
     *                            ces disquettes
     */
    public Adf toAdf() throws AdfFormatException {
        return Adf.fromIpf(adfName(), toAdfImage(), this);
    }

    private String adfName() {
        return name.toLowerCase(java.util.Locale.ROOT).endsWith(".ipf")
                ? name.substring(0, name.length() - 4) + ".adf" : name;
    }

    // --- reconstruction du flux d'une piste ---

    private MfmTrack build(int[] f, byte[] d) throws AdfFormatException {
        int blocks = f[10];
        BitWriter w = new BitWriter(Math.max(f[9], 1024));
        try {
            for (int b = 0; b < blocks; b++) {
                int o = b * 32;
                int dataBits = u32(d, o);
                int gapBits = u32(d, o + 4);
                int gapOffset = encoder == 2 ? u32(d, o + 8) : 0;
                int flags = u32(d, o + 20);
                int gapDefault = u32(d, o + 24);
                int dataOffset = u32(d, o + 28);
                boolean inBits = (flags & 4) != 0;
                int start = w.length();
                int p = dataOffset;
                while (true) {
                    int h = d[p++] & 0xff;
                    int type = h & 0x1f;
                    int width = h >>> 5;
                    if (type == 0) {
                        break;
                    }
                    int n = 0;
                    for (int k = 0; k < width; k++) {
                        n = (n << 8) | (d[p++] & 0xff);
                    }
                    int nbits = inBits ? n : n * 8;
                    switch (type) {
                        case 1, 4 -> { // synchro, MFM brut
                            w.raw(d, p, nbits);
                            p += (nbits + 7) / 8;
                        }
                        case 2, 3 -> { // données, ou octets de blanc : encodés en MFM
                            w.mfm(d, p, nbits);
                            p += (nbits + 7) / 8;
                        }
                        case 5 -> w.mfmZeros(nbits); // zone floue : une révolution, des zéros
                        default -> throw new AdfFormatException(name + " : élément de flux " + type + " inconnu");
                    }
                }
                // Blanc après le bloc : motif du flux de blanc (SPS) ou valeur par défaut.
                if (gapBits > 0) {
                    byte[] sample = {(byte) gapDefault};
                    int sampleBits = 8;
                    if (encoder == 2 && (flags & 3) != 0) {
                        int q = gapOffset;
                        while (true) {
                            int h = d[q++] & 0xff;
                            int type = h & 0x1f;
                            int width = h >>> 5;
                            if (type == 0) {
                                break;
                            }
                            int n = 0;
                            for (int k = 0; k < width; k++) {
                                n = (n << 8) | (d[q++] & 0xff);
                            }
                            if (type == 2 && n > 0) {
                                sample = new byte[(n + 7) / 8];
                                System.arraycopy(d, q, sample, 0, sample.length);
                                sampleBits = n;
                                q += sample.length;
                            }
                        }
                    }
                    for (int i = 0; i < gapBits; i++) {
                        int k = i % sampleBits;
                        w.bit((sample[k >> 3] >> (7 - (k & 7))) & 1);
                    }
                }
                if (w.length() - start <= 0 && dataBits > 0) {
                    throw new AdfFormatException(name + " : bloc vide piste " + f[0] + "." + f[1]);
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new AdfFormatException(name + " : flux de la piste " + f[0] + "." + f[1] + " tronqué");
        }
        return new MfmTrack(f[0], f[1], w.bytes(), w.length());
    }

    private static int u32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    /** Écriture bit à bit, avec le dernier bit pour le codage MFM (bit d'horloge). */
    private static final class BitWriter {
        private byte[] buf;
        private int len;

        BitWriter(int bits) {
            buf = new byte[bits / 8 + 16];
        }

        int length() {
            return len;
        }

        void bit(int v) {
            if ((len >> 3) >= buf.length) {
                buf = java.util.Arrays.copyOf(buf, buf.length * 2);
            }
            if (v != 0) {
                buf[len >> 3] |= (byte) (0x80 >> (len & 7));
            }
            len++;
        }

        int last() {
            if (len == 0) {
                return 0;
            }
            int p = len - 1;
            return (buf[p >> 3] >> (7 - (p & 7))) & 1;
        }

        void raw(byte[] d, int off, int nbits) {
            for (int i = 0; i < nbits; i++) {
                bit((d[off + (i >> 3)] >> (7 - (i & 7))) & 1);
            }
        }

        void mfm(byte[] d, int off, int nbits) {
            int prev = last();
            for (int i = 0; i < nbits; i++) {
                int v = (d[off + (i >> 3)] >> (7 - (i & 7))) & 1;
                bit(prev == 0 && v == 0 ? 1 : 0);
                bit(v);
                prev = v;
            }
        }

        void mfmZeros(int nbits) {
            int prev = last();
            for (int i = 0; i < nbits; i++) {
                bit(prev == 0 ? 1 : 0);
                bit(0);
                prev = 0;
            }
        }

        byte[] bytes() {
            return java.util.Arrays.copyOf(buf, (len + 7) / 8);
        }
    }

    /**
     * Pour {@link AdfImages} : lit l'IPF et rend l'ADF décodé, ou une disquette « pistes seulement »
     * si toutes ses pistes sont au format maison. Un IPF sans aucune piste reste une erreur.
     */
    static Adf decodeToAdf(String name, byte[] data) throws IOException {
        IpfImage ipf = of(name, data);
        if (ipf.tracks.isEmpty()) {
            throw new AdfFormatException(name + " : aucune piste dans l'image IPF");
        }
        return ipf.hasDosTracks() ? ipf.toAdf() : Adf.tracksOnly(ipf.adfName(), ipf);
    }
}
