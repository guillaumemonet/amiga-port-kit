package fr.eloane.kit.amiga.pack;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;

/**
 * Décodeur LZH, la compression de LHA ({@code -lh4-} à {@code -lh7-}) : LZ77 sur une fenêtre
 * glissante et codes de Huffman canoniques transmis par blocs. C'est le décodeur unique du kit
 * pour {@link fr.eloane.kit.amiga.pack.SbPack =SB=} et pour les archives
 * LHA de {@code kit-adf} ({@code LhaArchive}).
 *
 * <h2>Le flux</h2>
 * Bits lus du poids fort au poids faible, octet après octet ; au-delà de la fin, des zéros.
 * Chaque bloc commence par :
 * <ol>
 * <li>16 bits : nombre de symboles du bloc ;</li>
 * <li>l'arbre « pt » de 19 longueurs ({@code read_pt_len(19, 5, 3)} de {@code huf.c}) ;</li>
 * <li>les 510 longueurs littéraux/longueurs, codées avec cet arbre ({@code read_c_len}) ;</li>
 * <li>l'arbre des positions ({@code read_pt_len(np, pbit, -1)}).</li>
 * </ol>
 * Symbole &lt; 256 : un littéral ; sinon une recopie de {@code symbole - 253} octets (3 à 256),
 * dont la distance suit, codée par classe : classe {@code p} → {@code (1 << p-1) + p-1 bits},
 * et la copie part de {@code distance + 1} octets en arrière.
 *
 * <p>La fenêtre est <b>pré-remplie d'espaces</b> (comme {@code slide.c}) : une recopie peut viser
 * « avant le début » du fichier, et doit alors rendre des espaces.
 *
 * <h2>Les méthodes</h2>
 * Elles ne diffèrent que par la taille de fenêtre ({@code dicbit}) et le nombre de classes de
 * distance ({@code np}, codé sur 4 bits sous 16, 5 au-delà) : voir {@link Method}.
 *
 * <h2>Utilisation</h2>
 * <pre>{@code
 * byte[] out = Lzh.decode(packed, 12, packed.length, size, Lzh.Method.LH6);   // tout en mémoire
 * Lzh.decode(in::read, size, Lzh.Method.LH5, out::write);                        // en flux
 * }</pre>
 */
public final class Lzh {

    /** Une méthode LHA : taille de fenêtre {@code 1 << dicbit} et {@code np} classes de distance. */
    public enum Method {
        /** Fenêtre de 4 Ko. */
        LH4("-lh4-", 12, 14),
        /** Fenêtre de 8 Ko, la plus courante (Aminet). */
        LH5("-lh5-", 13, 14),
        /** Fenêtre de 32 Ko : celle de =SB=. */
        LH6("-lh6-", 15, 16),
        /** Fenêtre de 64 Ko. */
        LH7("-lh7-", 16, 17);

        /** Identifiant LHA, {@code -lh5-} par exemple. */
        public final String id;
        public final int dicbit;
        public final int np;

        Method(String id, int dicbit, int np) {
            this.id = id;
            this.dicbit = dicbit;
            this.np = np;
        }

        /** La méthode d'identifiant {@code id} ({@code -lh5-}…), ou null si ce n'est pas du LZH. */
        public static Method of(String id) {
            for (Method m : values()) {
                if (m.id.equals(id)) {
                    return m;
                }
            }
            return null;
        }
    }

    /** Source d'octets d'un décodage en flux : l'octet suivant (0-255), ou -1 à la fin. */
    @FunctionalInterface
    public interface Input {
        int read() throws IOException;
    }

    /** Destination d'un décodage en flux : reçoit la sortie par morceaux. */
    @FunctionalInterface
    public interface Output {
        void write(byte[] b, int off, int len) throws IOException;
    }

    private Lzh() {
    }

    /**
     * Décode {@code size} octets du flux qui occupe {@code src[off, end)}.
     *
     * @throws DepackException flux abîmé, ou qui déborde nettement de {@code end}
     */
    public static byte[] decode(byte[] src, int off, int end, int size, Method method) {
        DepackException.size(size, "LZH");
        if (off < 0 || end > src.length || off > end) {
            throw new DepackException("LZH : bornes hors des données");
        }
        byte[] out = new byte[size];
        int[] at = {off};
        int[] written = {0};
        Input in = () -> at[0] < end ? src[at[0]++] & 0xFF : overrun(at, end);
        try {
            new Decoder(in, method, (b, o, n) -> {
                System.arraycopy(b, o, out, written[0], n);
                written[0] += n;
            }).run(size);
        } catch (IOException e) {
            throw new UncheckedIOException(e);                 // impossible : tout est en mémoire
        } catch (RuntimeException e) {
            throw DepackException.corrupt("LZH", e);
        }
        return out;
    }

    /** Au-delà de la fin : quelques zéros de lecture anticipée, puis le flux est tenu pour tronqué. */
    private static int overrun(int[] at, int end) {
        if (++at[0] > end + 4) {
            throw new DepackException("LZH : flux tronqué");
        }
        return -1;
    }

    /**
     * Décode {@code size} octets lus dans {@code in} vers {@code out}, par morceaux d'au plus une
     * fenêtre. {@code in} peut rendre -1 : des zéros sont alors lus, comme après la fin d'un
     * fichier ; c'est à l'appelant de limiter ce qu'il lit.
     *
     * @throws DepackException flux abîmé
     */
    public static void decode(Input in, long size, Method method, Output out) throws IOException {
        try {
            new Decoder(in, method, out).run(size);
        } catch (RuntimeException e) {
            throw DepackException.corrupt("LZH", e);
        }
    }

    /** Un décodage : état du lecteur de bits, des trois tables et de la fenêtre. */
    private static final class Decoder {
        private static final int LITERALS = 510;            // NC = 256 + 256 - 3 + 1
        private static final int PRE = 19;                  // NT

        private final Input in;
        private final Output out;
        private final int np;
        private final int pbit;
        private final byte[] window;
        private final int mask;
        private int at;

        private int bits;
        private int count;

        private final Huffman codes = new Huffman(LITERALS);
        private final Huffman positions;
        private final Huffman lengths = new Huffman(PRE);

        Decoder(Input in, Method m, Output out) {
            this.in = in;
            this.out = out;
            this.np = m.np;
            this.pbit = m.np < 16 ? 4 : 5;                   // largeur du nombre de classes
            this.window = new byte[1 << m.dicbit];
            this.mask = window.length - 1;
            Arrays.fill(window, (byte) ' ');
            this.positions = new Huffman(np);
        }

        private void put(byte b) throws IOException {
            window[at++] = b;
            if (at == window.length) {
                out.write(window, 0, at);
                at = 0;
            }
        }

        /** Les 16 bits suivants, sans les consommer. */
        private int peek16() throws IOException {
            while (count < 16) {
                int b = in.read();
                bits = bits << 8 | (b < 0 ? 0 : b);
                count += 8;
            }
            return bits >>> count - 16 & 0xFFFF;
        }

        private int read(int n) throws IOException {
            if (n == 0) {
                return 0;
            }
            int v = peek16() >>> 16 - n;
            count -= n;
            return v;
        }

        private int symbol(Huffman h) throws IOException {
            int v = h.table[peek16() >>> 16 - h.bits];
            if (v < 0) {
                throw new DepackException("LZH : code de Huffman invalide");
            }
            count -= h.length[v];
            return v;
        }

        void run(long size) throws IOException {
            long done = 0;
            int block = 0;
            while (done < size) {
                if (block == 0) {
                    block = read(16);
                    if (block == 0) {
                        throw new DepackException("LZH : bloc vide");
                    }
                    readLengths(lengths, PRE, 5, 3);
                    readCodes();
                    readLengths(positions, np, pbit, -1);
                }
                block--;
                int c = symbol(codes);
                if (c < 256) {
                    put((byte) c);
                    done++;
                    continue;
                }
                int p = symbol(positions);
                int distance = p == 0 ? 0 : (1 << p - 1) + read(p - 1);
                int from = at - distance - 1;
                for (int n = c - 253; n > 0 && done < size; n--, done++) {
                    put(window[from++ & mask]);
                }
            }
            if (at > 0) {
                out.write(window, 0, at);
            }
        }

        /** {@code read_pt_len} : longueurs en 3 bits, prolongées en unaire au-delà de 6. */
        private void readLengths(Huffman h, int max, int bitsOfCount, int special) throws IOException {
            int n = read(bitsOfCount);
            if (n == 0) {
                h.single(read(bitsOfCount));
                return;
            }
            if (n > max) {
                throw new DepackException("LZH : table de longueurs trop longue");
            }
            Arrays.fill(h.length, 0);
            int i = 0;
            while (i < n) {
                int len = read(3);
                if (len == 7) {
                    while (read(1) == 1) {
                        if (++len > 16) {
                            throw new DepackException("LZH : longueur de code invalide");
                        }
                    }
                }
                h.length[i++] = len;
                if (i == special) {
                    i += read(2);                            // 0 à 3 longueurs nulles
                }
            }
            h.build();
        }

        /** {@code read_c_len} : les 510 longueurs, avec des séries de zéros (symboles 0, 1, 2). */
        private void readCodes() throws IOException {
            int n = read(9);
            if (n == 0) {
                codes.single(read(9));
                return;
            }
            if (n > LITERALS) {
                throw new DepackException("LZH : table de codes trop longue");
            }
            Arrays.fill(codes.length, 0);
            int i = 0;
            while (i < n) {
                int c = symbol(lengths);
                if (c > 2) {
                    codes.length[i++] = c - 2;
                } else {
                    i += c == 0 ? 1 : c == 1 ? read(4) + 3 : read(9) + 20;
                }
            }
            if (i > LITERALS) {
                throw new DepackException("LZH : série de zéros hors table");
            }
            codes.build();
        }
    }

    /**
     * Codes canoniques : table directe des {@code bits} bits à venir vers le symbole (-1 : code
     * invalide), {@code bits} étant la plus grande longueur de code du bloc (au plus 16).
     */
    private static final class Huffman {
        final int[] length;
        final short[] table = new short[1 << 16];
        int bits;

        Huffman(int symbols) {
            length = new int[symbols];
        }

        /** Bloc à un seul symbole, codé sur zéro bit. */
        void single(int symbol) {
            if (symbol >= length.length) {
                throw new DepackException("LZH : symbole unique hors table");
            }
            Arrays.fill(length, 0);
            bits = 0;
            table[0] = (short) symbol;
        }

        void build() {
            bits = 1;
            for (int l : length) {
                bits = Math.max(bits, l);
            }
            int size = 1 << bits;
            int at = 0;
            for (int len = 1; len <= bits; len++) {
                for (int s = 0; s < length.length; s++) {
                    if (length[s] == len) {
                        int end = at + (1 << bits - len);
                        if (end > size) {
                            throw new DepackException("LZH : longueurs de code incohérentes");
                        }
                        Arrays.fill(table, at, end, (short) s);
                        at = end;
                    }
                }
            }
            Arrays.fill(table, at, size, (short) -1);
        }
    }
}
