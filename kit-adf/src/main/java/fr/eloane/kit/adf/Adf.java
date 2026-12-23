package fr.eloane.kit.adf;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;

/**
 * Une image de disquette Amiga (ADF) : 880 Ko (DD) ou 1,76 Mo (HD).
 *
 * <p>Deux façons de la lire :
 * <ul>
 *   <li><b>AmigaDOS</b> (OFS, FFS, modes international et cache de répertoires) : {@link #list},
 *       {@link #walk}, {@link #find}, {@link #read(String)} ;</li>
 *   <li><b>brut</b>, pour les jeux qui chargent leurs pistes eux-mêmes : {@link #block},
 *       {@link #sectors}, {@link #track}, {@link #buffer}.</li>
 * </ul>
 *
 * <p>Une disquette lue dans un {@code .ipf} dont aucune piste n'est au format AmigaDOS est « pistes
 * seulement » ({@link #tracksOnly()}) : son image ne contient que des zéros, et le jeu lit ses
 * pistes MFM par {@link #ipf()}.
 *
 * <p>Les chemins sont séparés par {@code /} et, comme sous AmigaDOS, la casse ne compte pas. Un
 * préfixe de volume ({@code "DEMO:"}) est accepté et ignoré.
 *
 * <p>Une instance est immuable et peut être partagée entre threads.
 */
public final class Adf {

    /** Taille d'un bloc (d'un secteur). */
    public static final int BLOCK_SIZE = 512;
    /** Nombre de blocs d'une disquette DD (880 Ko). */
    public static final int DD_BLOCKS = 1760;
    /** Nombre de blocs d'une disquette HD (1,76 Mo). */
    public static final int HD_BLOCKS = 3520;
    /** Taille d'une image DD. */
    public static final int DD_SIZE = DD_BLOCKS * BLOCK_SIZE;
    /** Taille d'une image HD. */
    public static final int HD_SIZE = HD_BLOCKS * BLOCK_SIZE;
    /** Cylindres d'une disquette standard. */
    public static final int CYLINDERS = 80;
    /** Faces d'une disquette. */
    public static final int HEADS = 2;

    static final int T_HEADER = 2;
    static final int T_DATA = 8;
    static final int T_LIST = 16;
    static final int ST_ROOT = 1;
    static final int ST_USERDIR = 2;
    static final int ST_SOFTLINK = 3;
    static final int ST_LINKDIR = 4;
    static final int ST_FILE = -3;
    static final int ST_LINKFILE = -4;

    private static final int LONGS = BLOCK_SIZE / 4;          // 128
    private static final int HASH_SIZE = LONGS - 56;          // 72
    private static final int L_HIGH_SEQ = 2;
    private static final int L_DATA_SIZE = 3;
    private static final int L_CHECKSUM = 5;
    private static final int L_TABLE = 6;                      // table de hachage / de blocs
    private static final int L_PROTECT = 80;
    private static final int L_BYTE_SIZE = 81;
    private static final int O_COMMENT = 328;
    private static final int L_DAYS = 105;
    private static final int O_NAME = 432;
    private static final int L_REAL_ENTRY = 117;
    private static final int L_HASH_CHAIN = 124;
    private static final int L_EXTENSION = 126;
    private static final int L_SEC_TYPE = 127;
    private static final int OFS_HEADER = 24;
    private static final LocalDate AMIGA_EPOCH = LocalDate.of(1978, 1, 1);

    private final String name;
    private final byte[] image;
    private final int blocks;
    private final int root;
    /** L'image IPF dont les pistes AmigaDOS ont donné celle-ci ; null pour un ADF ordinaire. */
    private final IpfImage ipf;
    /** Aucune piste AmigaDOS : l'image est vide, seul l'IPF a du contenu. */
    private final boolean tracksOnly;

    private Adf(String name, byte[] image, IpfImage ipf, boolean tracksOnly) {
        this.name = name;
        this.image = image;
        this.blocks = image.length / BLOCK_SIZE;
        this.root = blocks >= HD_BLOCKS ? HD_BLOCKS / 2 : DD_BLOCKS / 2;
        this.ipf = ipf;
        this.tracksOnly = tracksOnly;
    }

    /**
     * Une image en mémoire. Le tableau est copié.
     *
     * @param name nom affiché dans les messages (souvent le nom du fichier)
     * @throws AdfFormatException si ce n'est pas une image de disquette exploitable
     */
    public static Adf of(String name, byte[] image) throws AdfFormatException {
        if (image.length >= 8) {
            String magic = new String(image, 0, 8, StandardCharsets.ISO_8859_1);
            if (magic.equals("UAE--ADF") || magic.equals("UAE-1ADF")) {
                throw new AdfFormatException(name + " : ADF étendu (pistes MFM brutes), non pris en charge ;"
                        + " convertissez-le en ADF standard");
            }
        }
        // Images DD ou HD, avec jusqu'à 4 cylindres de plus (certaines copies vont jusqu'à 84).
        int extraDd = 4 * HEADS * 11 * BLOCK_SIZE;
        int extraHd = 4 * HEADS * 22 * BLOCK_SIZE;
        boolean dd = image.length >= DD_SIZE && image.length <= DD_SIZE + extraDd;
        boolean hd = image.length >= HD_SIZE && image.length <= HD_SIZE + extraHd;
        if (!(dd || hd) || image.length % BLOCK_SIZE != 0) {
            throw new AdfFormatException(name + " : " + image.length + " octets, ce n'est pas une image"
                    + " de disquette (" + DD_SIZE + " ou " + HD_SIZE + " attendus)");
        }
        return new Adf(name, image.clone(), null, false);
    }

    /** Pour {@link IpfImage#toAdf()} : l'ADF décodé, qui garde l'IPF d'origine. */
    static Adf fromIpf(String name, byte[] image, IpfImage ipf) throws AdfFormatException {
        return new Adf(name, of(name, image).image, ipf, false);
    }

    /** Pour {@link AdfImages} : une disquette entièrement au format maison, à l'image vide. */
    static Adf tracksOnly(String name, IpfImage ipf) {
        return new Adf(name, new byte[DD_SIZE], ipf, true);
    }

    /** Lit un fichier {@code .adf}, {@code .adz} ou {@code .adf.gz}. Voir {@link AdfImages}. */
    public static Adf read(Path file) throws IOException {
        List<Adf> all = AdfImages.read(file);
        if (all.size() != 1) {
            throw new AdfFormatException(file.getFileName() + " : " + all.size() + " disquettes trouvées, une seule attendue");
        }
        return all.get(0);
    }

    // ------------------------------------------------------------------ identité

    /** Nom donné à l'image (en général le nom du fichier). */
    public String name() {
        return name;
    }

    /** Nombre de blocs de 512 octets. */
    public int blockCount() {
        return blocks;
    }

    /** Taille de l'image en octets. */
    public int size() {
        return image.length;
    }

    /** Vrai pour une disquette HD (1,76 Mo). */
    public boolean isHd() {
        return blocks >= HD_BLOCKS;
    }

    /** Secteurs par piste : 11 en DD, 22 en HD. */
    public int sectorsPerTrack() {
        return isHd() ? 22 : 11;
    }

    /**
     * Empreinte SHA-256 de l'image entière, en hexadécimal minuscule. Pour une disquette « pistes
     * seulement » ({@link #tracksOnly()}), dont l'image est vide, c'est l'empreinte du fichier
     * {@code .ipf} lui-même.
     */
    public String sha256() {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(tracksOnly ? ipf.bytes() : image);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ bloc d'amorce

    /**
     * Les quatre premiers octets du bloc d'amorce, par exemple {@code "DOS\1"} ou une signature
     * maison. Vide pour une disquette « pistes seulement » ({@link #tracksOnly()}).
     */
    public String bootId() {
        return tracksOnly ? "" : new String(image, 0, 4, StandardCharsets.ISO_8859_1);
    }

    /** Type DOS (« DOS » suivi d'un octet d'options), ou -1 si l'amorce n'est pas AmigaDOS. */
    public int dosType() {
        return image[0] == 'D' && image[1] == 'O' && image[2] == 'S' ? image[3] & 0xff : -1;
    }

    /** Vrai si l'amorce annonce un système de fichiers AmigaDOS. */
    public boolean isDos() {
        return dosType() >= 0;
    }

    /** Fast File System (sinon Old File System). */
    public boolean isFfs() {
        int t = dosType();
        return t >= 0 && (t & 1) != 0;
    }

    /** Mode international : la casse des lettres accentuées compte dans le hachage des noms. */
    public boolean isInternational() {
        int t = dosType();
        return t >= 0 && (t & 6) != 0;
    }

    /** Cache de répertoires (DOS\4, DOS\5). Les tables de hachage restent valides et sont utilisées. */
    public boolean hasDirCache() {
        int t = dosType();
        return t >= 0 && (t & 4) != 0;
    }

    /** Vrai si la somme de contrôle du bloc d'amorce (1024 octets) est juste : l'Amiga démarrerait dessus. */
    public boolean isBootable() {
        long sum = 0;
        for (int i = 0; i < 256; i++) {
            sum += u32(0, i) & 0xffffffffL;
            if (sum > 0xffffffffL) {
                sum = (sum & 0xffffffffL) + 1;
            }
        }
        return sum == 0xffffffffL;
    }

    // ------------------------------------------------------------------ accès brut

    /** Copie d'un bloc de 512 octets. */
    public byte[] block(int block) {
        return sectors(block, 1);
    }

    /** Copie de {@code count} secteurs consécutifs à partir de {@code first}, comme un chargeur de pistes les lirait. */
    public byte[] sectors(int first, int count) {
        if (first < 0 || count < 0 || first + count > blocks) {
            throw new IndexOutOfBoundsException("secteurs " + first + ".." + (first + count) + " hors de la disquette (" + blocks + ")");
        }
        byte[] out = new byte[count * BLOCK_SIZE];
        System.arraycopy(image, first * BLOCK_SIZE, out, 0, out.length);
        return out;
    }

    /** Copie d'une piste : cylindre 0..79, face 0 (bas) ou 1 (haut). */
    public byte[] track(int cylinder, int head) {
        int spt = sectorsPerTrack();
        return sectors((cylinder * HEADS + head) * spt, spt);
    }

    /** Copie de l'image entière. */
    public byte[] image() {
        return image.clone();
    }

    /**
     * L'image IPF d'où vient cette disquette, quand elle a été lue dans un {@code .ipf} : elle garde
     * toutes les pistes, y compris celles au format maison que l'ADF décodé laisse à zéro (voir
     * {@link IpfImage#track(int, int)}). Vide pour un ADF ordinaire.
     */
    public Optional<IpfImage> ipf() {
        return Optional.ofNullable(ipf);
    }

    /**
     * Vrai pour une disquette lue dans un {@code .ipf} dont aucune piste n'est au format AmigaDOS :
     * {@link #ipf()} est présent et porte tout le contenu ; l'image, elle, ne contient que des zéros
     * (ni amorce, ni système de fichiers, ni nom de volume).
     */
    public boolean tracksOnly() {
        return tracksOnly;
    }

    /** Vue en lecture seule de l'image, sans copie. */
    public ByteBuffer buffer() {
        return ByteBuffer.wrap(image).asReadOnlyBuffer();
    }

    // ------------------------------------------------------------------ AmigaDOS

    /** Vrai si le bloc racine est une racine AmigaDOS valide (indépendamment du bloc d'amorce). */
    public boolean hasFileSystem() {
        return u32(root, 0) == T_HEADER && u32(root, L_SEC_TYPE) == ST_ROOT && checksumOk(root);
    }

    /** Nom du volume, s'il y a un système de fichiers. */
    public Optional<String> volumeName() {
        return hasFileSystem() ? Optional.of(entryName(root)) : Optional.empty();
    }

    /**
     * Contenu d'un répertoire (sans descendre dans les sous-répertoires).
     *
     * @param directory chemin du répertoire, {@code ""} ou {@code "/"} pour la racine
     */
    public List<AdfEntry> list(String directory) throws IOException {
        requireFileSystem();
        int dir = resolve(directory, true);
        String prefix = pathOf(directory);
        List<AdfEntry> out = new ArrayList<>();
        BitSet seen = new BitSet(blocks);
        for (int slot = 0; slot < HASH_SIZE; slot++) {
            for (int b = u32(dir, L_TABLE + slot); b != 0; b = u32(b, L_HASH_CHAIN)) {
                checkBlock(b);
                if (seen.get(b)) {
                    throw new AdfFormatException(name + " : chaîne de hachage en boucle (bloc " + b + ")");
                }
                seen.set(b);
                AdfEntry e = entry(prefix, b);
                if (e != null) {
                    out.add(e);
                }
            }
        }
        out.sort((a, c) -> a.name().compareToIgnoreCase(c.name()));
        return out;
    }

    /** Contenu de la racine. */
    public List<AdfEntry> list() throws IOException {
        return list("");
    }

    /** Toutes les entrées du volume, sous-répertoires compris, dans l'ordre d'un parcours en profondeur. */
    public List<AdfEntry> walk() throws IOException {
        List<AdfEntry> out = new ArrayList<>();
        walk("", out, 0);
        return out;
    }

    private void walk(String dir, List<AdfEntry> out, int depth) throws IOException {
        if (depth > 64) {
            throw new AdfFormatException(name + " : arborescence trop profonde (boucle ?)");
        }
        for (AdfEntry e : list(dir)) {
            out.add(e);
            if (e.isDirectory()) {
                walk(e.path(), out, depth + 1);
            }
        }
    }

    /** L'entrée d'un chemin, si elle existe. */
    public Optional<AdfEntry> find(String path) throws IOException {
        if (!hasFileSystem()) {
            return Optional.empty();
        }
        String p = pathOf(path);
        if (p.isEmpty()) {
            return Optional.empty();
        }
        int b = resolve(p, false);
        if (b < 0) {
            return Optional.empty();
        }
        int cut = p.lastIndexOf('/');
        return Optional.ofNullable(entry(cut < 0 ? "" : p.substring(0, cut), b));
    }

    /** Vrai si le chemin désigne un fichier. */
    public boolean exists(String path) throws IOException {
        return find(path).map(AdfEntry::isFile).orElse(false);
    }

    /**
     * Contenu d'un fichier.
     *
     * @throws NoSuchFileException si le fichier n'existe pas
     */
    public byte[] read(String path) throws IOException {
        requireFileSystem();
        String p = pathOf(path);
        int b = resolve(p, false);
        if (b < 0) {
            throw new NoSuchFileException(name + ":" + p);
        }
        b = followHardLink(b);
        if (u32(b, L_SEC_TYPE) != ST_FILE) {
            throw new NoSuchFileException(name + ":" + p, null, "ce n'est pas un fichier");
        }
        return readFile(b);
    }

    /** Contenu d'un fichier déjà trouvé par {@link #list}, {@link #walk} ou {@link #find}. */
    public byte[] read(AdfEntry entry) throws IOException {
        int b = followHardLink(entry.headerBlock());
        if (u32(b, L_SEC_TYPE) != ST_FILE) {
            throw new NoSuchFileException(name + ":" + entry.path(), null, "ce n'est pas un fichier");
        }
        return readFile(b);
    }

    // ------------------------------------------------------------------ interne

    private void requireFileSystem() throws AdfFormatException {
        if (!hasFileSystem()) {
            throw new AdfFormatException(name + " : pas de système de fichiers AmigaDOS (disquette à chargeur de pistes ?)"
                    + " ; utilisez sectors() ou track()");
        }
    }

    /** Chemin normalisé : sans volume, sans / en tête ni en fin, sans segments vides. */
    static String pathOf(String path) {
        String p = path == null ? "" : path.replace('\\', '/');
        int colon = p.indexOf(':');
        if (colon >= 0) {
            p = p.substring(colon + 1);
        }
        StringBuilder sb = new StringBuilder();
        for (String s : p.split("/")) {
            if (!s.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append('/');
                }
                sb.append(s);
            }
        }
        return sb.toString();
    }

    /**
     * Bloc d'en-tête d'un chemin, ou -1 s'il n'existe pas. Avec {@code directory}, le chemin doit
     * être un répertoire et son absence est une erreur.
     */
    private int resolve(String path, boolean directory) throws IOException {
        String p = pathOf(path);
        int b = root;
        if (!p.isEmpty()) {
            for (String part : p.split("/")) {
                b = followHardLink(b);
                int sec = u32(b, L_SEC_TYPE);
                if (sec != ST_ROOT && sec != ST_USERDIR) {
                    b = -1;
                    break;
                }
                b = lookup(b, part);
                if (b < 0) {
                    break;
                }
            }
        }
        if (directory) {
            if (b < 0) {
                throw new NoSuchFileException(name + ":" + p);
            }
            b = followHardLink(b);
            int sec = u32(b, L_SEC_TYPE);
            if (sec != ST_ROOT && sec != ST_USERDIR) {
                throw new NoSuchFileException(name + ":" + p, null, "ce n'est pas un répertoire");
            }
        }
        return b;
    }

    private int lookup(int dir, String part) throws IOException {
        int guard = 0;
        for (int b = u32(dir, L_TABLE + hash(part, isInternational())); b != 0; b = u32(b, L_HASH_CHAIN)) {
            checkBlock(b);
            if (++guard > blocks) {
                throw new AdfFormatException(name + " : chaîne de hachage en boucle (bloc " + b + ")");
            }
            if (sameName(entryName(b), part)) {
                return b;
            }
        }
        return -1;
    }

    private int followHardLink(int b) throws IOException {
        int sec = u32(b, L_SEC_TYPE);
        if (sec == ST_LINKFILE || sec == ST_LINKDIR) {
            int real = u32(b, L_REAL_ENTRY);
            checkBlock(real);
            return real;
        }
        return b;
    }

    private AdfEntry entry(String parent, int b) {
        AdfEntry.Kind kind = AdfEntry.Kind.of(u32(b, L_SEC_TYPE));
        if (kind == null || u32(b, 0) != T_HEADER) {
            return null;
        }
        String n = entryName(b);
        String path = parent.isEmpty() ? n : pathOf(parent) + "/" + n;
        int size = kind == AdfEntry.Kind.FILE ? u32(b, L_BYTE_SIZE) : 0;
        int commentLen = Math.min(image[b * BLOCK_SIZE + O_COMMENT] & 0xff, 79);
        String comment = new String(image, b * BLOCK_SIZE + O_COMMENT + 1, commentLen, StandardCharsets.ISO_8859_1);
        return new AdfEntry(path, n, kind, size, b, u32(b, L_PROTECT), comment, date(b));
    }

    private Instant date(int b) {
        long days = u32(b, L_DAYS) & 0xffffffffL;
        long minutes = u32(b, L_DAYS + 1) & 0xffffffffL;
        long ticks = u32(b, L_DAYS + 2) & 0xffffffffL;
        if (days > 100_000 || minutes >= 1440 || ticks >= 3000) {
            return Instant.EPOCH;
        }
        return AMIGA_EPOCH.plusDays(days).atStartOfDay(ZoneOffset.UTC).toInstant()
                .plusSeconds(minutes * 60).plusMillis(ticks * 20);
    }

    private byte[] readFile(int header) throws IOException {
        int size = u32(header, L_BYTE_SIZE);
        if (size < 0 || size > image.length) {
            throw new AdfFormatException(name + " : taille de fichier invalide (" + size + ") au bloc " + header);
        }
        byte[] out = new byte[size];
        int at = 0;
        int guard = 0;
        // Les numéros des blocs de données sont rangés à l'envers à partir du mot 77, dans l'en-tête
        // puis dans chaque bloc d'extension (T_LIST). En OFS, chaque bloc de données porte un en-tête
        // de 24 octets ; en FFS, il n'y a que des données.
        for (int h = header; h != 0 && at < size; h = u32(h, L_EXTENSION)) {
            checkBlock(h);
            if (++guard > blocks) {
                throw new AdfFormatException(name + " : blocs d'extension en boucle (bloc " + h + ")");
            }
            if (h != header && u32(h, 0) != T_LIST) {
                throw new AdfFormatException(name + " : bloc d'extension " + h + " invalide");
            }
            int count = Math.min(u32(h, L_HIGH_SEQ), HASH_SIZE);
            for (int k = 0; k < count && at < size; k++) {
                int d = u32(h, L_TABLE + HASH_SIZE - 1 - k);
                checkBlock(d);
                boolean ofs = isDos() ? !isFfs() : (u32(d, 0) == T_DATA && u32(d, 1) == header);
                int n;
                int off;
                if (ofs) {
                    off = OFS_HEADER;
                    n = Math.min(u32(d, L_DATA_SIZE), BLOCK_SIZE - OFS_HEADER);
                } else {
                    off = 0;
                    n = BLOCK_SIZE;
                }
                n = Math.min(n, size - at);
                if (n < 0) {
                    throw new AdfFormatException(name + " : bloc de données " + d + " invalide");
                }
                System.arraycopy(image, d * BLOCK_SIZE + off, out, at, n);
                at += n;
            }
        }
        if (at < size) {
            throw new AdfFormatException(name + " : fichier tronqué au bloc " + header + " (" + at + " octets sur " + size + ")");
        }
        return out;
    }

    private String entryName(int block) {
        int len = Math.min(image[block * BLOCK_SIZE + O_NAME] & 0xff, 30);
        return new String(image, block * BLOCK_SIZE + O_NAME + 1, len, StandardCharsets.ISO_8859_1);
    }

    private boolean checksumOk(int block) {
        int sum = 0;
        for (int i = 0; i < LONGS; i++) {
            sum += u32(block, i);
        }
        return sum == 0;
    }

    private void checkBlock(int b) throws AdfFormatException {
        if (b <= 1 || b >= blocks) {
            throw new AdfFormatException(name + " : bloc " + b + " hors de la disquette");
        }
    }

    private boolean sameName(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        boolean intl = isInternational();
        for (int i = 0; i < a.length(); i++) {
            if (upper(a.charAt(i), intl) != upper(b.charAt(i), intl)) {
                return false;
            }
        }
        return true;
    }

    /** Majuscule AmigaDOS : ASCII seulement, ou aussi Latin-1 (à-þ sauf ÷) en mode international. */
    static int upper(int c, boolean international) {
        if (c >= 'a' && c <= 'z') {
            return c - 32;
        }
        if (international && c >= 0xe0 && c <= 0xfe && c != 0xf7) {
            return c - 32;
        }
        return c;
    }

    /** Hachage AmigaDOS d'un nom : l'emplacement de la table où commence sa chaîne. */
    static int hash(String n, boolean international) {
        int h = n.length();
        for (int i = 0; i < n.length(); i++) {
            h = (h * 13 + upper(n.charAt(i) & 0xff, international)) & 0x7ff;
        }
        return h % HASH_SIZE;
    }

    /** Mot long (big-endian) numéro {@code index} du bloc {@code block}. */
    private int u32(int block, int index) {
        int o = block * BLOCK_SIZE + index * 4;
        return (image[o] & 0xff) << 24 | (image[o + 1] & 0xff) << 16 | (image[o + 2] & 0xff) << 8 | (image[o + 3] & 0xff);
    }

    @Override
    public String toString() {
        if (tracksOnly) {
            return "Adf[" + name + ", pistes seulement, SPS " + ipf.release() + "." + ipf.diskNumber() + "]";
        }
        return "Adf[" + name + ", " + (isHd() ? "HD" : "DD") + ", " + bootId().replaceAll("[^\\x20-\\x7e]", "?")
                + volumeName().map(v -> ", " + v).orElse("") + "]";
    }
}
