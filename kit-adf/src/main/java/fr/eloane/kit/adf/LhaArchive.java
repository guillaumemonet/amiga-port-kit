package fr.eloane.kit.adf;

import fr.eloane.kit.amiga.pack.DepackException;
import fr.eloane.kit.amiga.pack.Lzh;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lecture séquentielle d'une archive LHA (format courant d'Aminet) : en-têtes de niveau 0 et
 * méthodes {@code -lh0-} (copie) et {@code -lh4-} à {@code -lh7-} (LZH, décodé par
 * {@link Lzh} de kit-amiga, le même décodeur que les fichiers {@code =SB=}). Le CRC-16 de chaque
 * fichier est vérifié.
 *
 * <pre>{@code
 * try (LhaArchive a = new LhaArchive(in)) {
 *     for (LhaArchive.Entry e = a.next(); e != null; e = a.next()) {
 *         a.extract(out);   // facultatif : une entrée non extraite est sautée
 *     }
 * }
 * }</pre>
 */
public final class LhaArchive implements AutoCloseable {

    /** Fichier de l'archive ; {@code name} avec des « / » comme separateurs. */
    public record Entry(String name, String method, long packedSize, long size, int crc) {
    }

    private final InputStream in;
    private Entry current;
    /** Octets compresses de l'entree courante pas encore lus. */
    private long left;

    public LhaArchive(Path file) throws IOException {
        this(new BufferedInputStream(Files.newInputStream(file), 1 << 16));
    }

    /** Vrai si les données commencent par un en-tête LHA ({@code -lh?-} à l'octet 2). */
    public static boolean isLha(byte[] head) {
        return head.length >= 7 && head[2] == '-' && head[3] == 'l' && head[4] == 'h' && head[6] == '-';
    }

    public LhaArchive(InputStream in) {
        this.in = in;
    }

    /** Entree suivante, ou null a la fin de l'archive. */
    public Entry next() throws IOException {
        while (left > 0) {
            long n = in.skip(left);
            if (n <= 0) {
                packedByte();
                n = 0;
            }
            left -= n;
        }
        int length = in.read();
        if (length <= 0) {
            current = null;
            return null;
        }
        byte[] h = new byte[length + 1];                   // somme de controle, puis l'en-tete
        int got = 0;
        for (int r; got < h.length && (r = in.read(h, got, h.length - got)) > 0; ) {
            got += r;
        }
        if (got != h.length || length < 22) {
            throw new EOFException("archive LHA tronquee");
        }
        int sum = 0;
        for (int i = 1; i < h.length; i++) {
            sum += h[i] & 0xFF;
        }
        if ((sum & 0xFF) != (h[0] & 0xFF)) {
            throw new IOException("en-tete LHA abime");
        }
        if (h[19] != 0) {
            throw new IOException("en-tete LHA de niveau " + h[19] + " non gere");
        }
        int nameLength = h[20] & 0xFF;
        if (21 + nameLength + 2 > h.length) {
            throw new IOException("en-tete LHA abime");
        }
        String name = new String(h, 21, nameLength, StandardCharsets.ISO_8859_1);
        int comment = name.indexOf('\0');                  // commentaire AmigaDOS apres le nom
        if (comment >= 0) {
            name = name.substring(0, comment);
        }
        int crc = (h[21 + nameLength] & 0xFF) | (h[22 + nameLength] & 0xFF) << 8;
        current = new Entry(name.replace('\\', '/'), new String(h, 1, 5, StandardCharsets.ISO_8859_1),
                le32(h, 6), le32(h, 10), crc);
        left = current.packedSize();
        return current;
    }

    private static long le32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    /** Decompresse l'entree courante ; echoue si son CRC ne correspond pas. */
    public void extract(OutputStream out) throws IOException {
        Sink sink = new Sink(out);
        Lzh.Method method = Lzh.Method.of(current.method());
        if (current.method().equals("-lh0-")) {
            byte[] b = new byte[1];
            for (long i = 0; i < current.size(); i++) {
                b[0] = (byte) packedByte();
                sink.write(b, 0, 1);
            }
        } else if (method != null) {
            try {
                Lzh.decode(() -> left > 0 ? packedByte() : -1, current.size(), method, sink::write);
            } catch (DepackException e) {
                throw new IOException("donnees LHA abimees : " + current.name(), e);
            }
        } else {
            throw new IOException("methode LHA " + current.method() + " non geree");
        }
        if (sink.crc != current.crc()) {
            throw new IOException("CRC incorrect : " + current.name());
        }
    }

    private int packedByte() throws IOException {
        int b = left > 0 ? in.read() : -1;
        if (b < 0) {
            throw new EOFException("archive LHA tronquee");
        }
        left--;
        return b;
    }

    @Override
    public void close() throws IOException {
        in.close();
    }

    private static final int[] CRC = new int[256];

    static {
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? c >>> 1 ^ 0xA001 : c >>> 1;
            }
            CRC[i] = c;
        }
    }

    /** Sortie d'une entree, avec son CRC-16. */
    private static final class Sink {
        final OutputStream out;
        int crc;

        Sink(OutputStream out) {
            this.out = out;
        }

        void write(byte[] b, int off, int len) throws IOException {
            for (int i = off; i < off + len; i++) {
                crc = crc >>> 8 ^ CRC[(crc ^ b[i]) & 0xFF];
            }
            out.write(b, off, len);
        }
    }
}
