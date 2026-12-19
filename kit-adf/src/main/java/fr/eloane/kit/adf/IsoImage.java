package fr.eloane.kit.adf;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lecture d'une image de CD-ROM ISO 9660 (jeux Amiga CD et CD32) : image {@code .iso} en secteurs de
 * 2048 octets, ou piste de données {@code .bin} brute en secteurs de 2352 octets (MODE1 ou MODE2
 * forme 1, comme à côté d'un {@code .cue}). Les noms Rock Ridge ({@code NM}) sont préférés aux noms
 * ISO quand ils existent ; sinon le nom ISO perd son « ;1 » et son point final.
 *
 * <pre>{@code
 * try (IsoImage iso = IsoImage.open(Path.of("jeu.bin"))) {
 *     for (IsoImage.Entry e : iso.entries()) {
 *         if (!e.directory()) iso.extract(e, out);
 *     }
 * }
 * }</pre>
 */
public final class IsoImage implements AutoCloseable {

    /** Fichier ou dossier de l'image ; {@code path} avec des « / », sans « / » initial. */
    public record Entry(String path, long lba, long size, boolean directory) {
    }

    private static final int SECTOR = 2048;
    private static final byte[] SYNC = {0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0};

    private final SeekableByteChannel ch;
    private final int stride;
    private final int offset;
    private final String volume;
    private final List<Entry> entries;

    private IsoImage(SeekableByteChannel ch, int stride, int offset) throws IOException {
        this.ch = ch;
        this.stride = stride;
        this.offset = offset;
        byte[] pvd = sectors(16, 1);
        volume = new String(pvd, 40, 32, StandardCharsets.ISO_8859_1).trim();
        List<Entry> out = new ArrayList<>();
        walk(u32(pvd, 156 + 2), u32(pvd, 156 + 10), "", out, 0);
        entries = Collections.unmodifiableList(out);
    }

    public static IsoImage open(Path file) throws IOException {
        SeekableByteChannel ch = Files.newByteChannel(file, StandardOpenOption.READ);
        try {
            return open(ch);
        } catch (IOException | RuntimeException e) {
            ch.close();
            throw e;
        }
    }

    /** Ouvre une image ; le canal est fermé avec l'image. */
    public static IsoImage open(SeekableByteChannel ch) throws IOException {
        int[][] layouts = {{SECTOR, 0}, {2352, 16}, {2352, 24}, {2336, 8}};
        for (int[] l : layouts) {
            if (descriptorAt(ch, (long) 16 * l[0] + l[1])) {
                return new IsoImage(ch, l[0], l[1]);
            }
        }
        throw new AdfFormatException("pas une image ISO 9660");
    }

    /** Vrai si le fichier est une image ISO 9660 (2048 ou 2352 octets par secteur). */
    public static boolean isIso(Path file) {
        try (SeekableByteChannel ch = Files.newByteChannel(file, StandardOpenOption.READ)) {
            return descriptorAt(ch, 16L * SECTOR) || descriptorAt(ch, 16L * 2352 + 16)
                    || descriptorAt(ch, 16L * 2352 + 24) || descriptorAt(ch, 16L * 2336 + 8);
        } catch (IOException e) {
            return false;
        }
    }

    /** Vrai si l'en-tête commence comme un secteur brut de CD (motif de synchronisation). */
    public static boolean isRawSector(byte[] head) {
        if (head.length < SYNC.length) {
            return false;
        }
        for (int i = 0; i < SYNC.length; i++) {
            if (head[i] != SYNC[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean descriptorAt(SeekableByteChannel ch, long pos) throws IOException {
        if (ch.size() < pos + 6) {
            return false;
        }
        ByteBuffer b = ByteBuffer.allocate(6);
        ch.position(pos);
        while (b.hasRemaining() && ch.read(b) > 0) {
            // lecture complète
        }
        byte[] d = b.array();
        return d[0] == 1 && d[1] == 'C' && d[2] == 'D' && d[3] == '0' && d[4] == '0' && d[5] == '1';
    }

    /** Nom du volume (descripteur primaire). */
    public String volume() {
        return volume;
    }

    /** Dossiers et fichiers, dans l'ordre des répertoires (un dossier avant son contenu). */
    public List<Entry> entries() {
        return entries;
    }

    /** Lit un fichier en entier (au plus 2 Go). */
    public byte[] read(Entry e) throws IOException {
        if (e.size() > Integer.MAX_VALUE - 8) {
            throw new IOException("fichier trop grand : " + e.path());
        }
        byte[] all = sectors(e.lba(), (int) ((e.size() + SECTOR - 1) / SECTOR));
        return all.length == e.size() ? all : java.util.Arrays.copyOf(all, (int) e.size());
    }

    /** Copie un fichier dans {@code out}, par morceaux. */
    public void extract(Entry e, OutputStream out) throws IOException {
        long left = e.size();
        long lba = e.lba();
        while (left > 0) {
            int n = (int) Math.min(256, (left + SECTOR - 1) / SECTOR);
            byte[] b = sectors(lba, n);
            int len = (int) Math.min(left, b.length);
            out.write(b, 0, len);
            left -= len;
            lba += n;
        }
    }

    /** {@code count} secteurs logiques de 2048 octets à partir de {@code lba}. */
    private byte[] sectors(long lba, int count) throws IOException {
        byte[] out = new byte[count * SECTOR];
        if (stride == SECTOR) {
            readFully(lba * SECTOR, out, 0, out.length);
        } else {
            for (int i = 0; i < count; i++) {
                readFully((lba + i) * stride + offset, out, i * SECTOR, SECTOR);
            }
        }
        return out;
    }

    private void readFully(long pos, byte[] dst, int off, int len) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(dst, off, len);
        ch.position(pos);
        while (b.hasRemaining()) {
            if (ch.read(b) < 0) {
                throw new AdfFormatException("image ISO tronquée");
            }
        }
    }

    private void walk(long lba, long length, String prefix, List<Entry> out, int depth) throws IOException {
        if (depth > 32 || length > (64L << 20)) {
            throw new AdfFormatException("répertoire ISO invalide");
        }
        byte[] d = sectors(lba, (int) ((length + SECTOR - 1) / SECTOR));
        int p = 0;
        while (p < length) {
            int len = d[p] & 0xFF;
            if (len == 0) {
                p = (p / SECTOR + 1) * SECTOR;          // un enregistrement ne franchit pas un secteur
                continue;
            }
            if (p + len > d.length || len < 34) {
                throw new AdfFormatException("répertoire ISO invalide");
            }
            long elba = u32(d, p + 2);
            long esize = u32(d, p + 10);
            boolean dir = (d[p + 25] & 2) != 0;
            int nl = d[p + 32] & 0xFF;
            boolean self = nl == 1 && (d[p + 33] == 0 || d[p + 33] == 1);
            if (!self) {
                String name = rockRidgeName(d, p + 33 + nl + ((nl & 1) == 0 ? 1 : 0), p + len);
                if (name == null) {
                    name = isoName(new String(d, p + 33, nl, StandardCharsets.ISO_8859_1));
                }
                if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/")) {
                    throw new AdfFormatException("nom ISO refusé : " + name);
                }
                String path = prefix + name;
                out.add(new Entry(path, elba, esize, dir));
                if (dir) {
                    walk(elba, esize, path + "/", out, depth + 1);
                }
            }
            p += len;
        }
    }

    /** Nom Rock Ridge (entrées {@code NM} de la zone système), ou null. */
    private static String rockRidgeName(byte[] d, int from, int end) {
        StringBuilder sb = null;
        int p = from;
        while (p + 4 <= end) {
            int len = d[p + 2] & 0xFF;
            if (len < 4 || p + len > end) {
                break;
            }
            if (d[p] == 'N' && d[p + 1] == 'M' && len >= 5) {
                if (sb == null) {
                    sb = new StringBuilder();
                }
                sb.append(new String(d, p + 5, len - 5, StandardCharsets.ISO_8859_1));
            }
            p += len;
        }
        return sb == null || sb.length() == 0 ? null : sb.toString();
    }

    private static String isoName(String n) {
        int semi = n.indexOf(';');
        if (semi >= 0) {
            n = n.substring(0, semi);
        }
        return n.endsWith(".") ? n.substring(0, n.length() - 1) : n;
    }

    private static long u32(byte[] d, int p) {
        return (d[p] & 0xFFL) | (d[p + 1] & 0xFFL) << 8 | (d[p + 2] & 0xFFL) << 16 | (d[p + 3] & 0xFFL) << 24;
    }

    @Override
    public void close() throws IOException {
        ch.close();
    }
}
