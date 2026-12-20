package fr.eloane.kit.amiga.pack;

/**
 * Crunch-Mania (Thomas Schwarz), {@code CrM!} et {@code CrM2}. Décodeur adapté de
 * {@code ancient/CRMDecompressor} (Teemu Suutari, licence BSD à 2 clauses, voir
 * {@code THIRD-PARTY.md}).
 *
 * <h2>En-tête (14 octets)</h2>
 * <pre>
 *   +0  4  'CrM!' (LZ simple) ou 'CrM2' (LZ + Huffman)
 *   +4  2  marge du dépackage sur place
 *   +6  4  taille dépackée
 *   +10 4  taille packée (le flux qui suit)
 * </pre>
 * Les variantes {@code Crm!} / {@code Crm2} (minuscule, échantillons codés en delta) ne sont pas
 * gérées. Des fichiers portent une autre signature devant le même en-tête : {@link #decode}.
 *
 * <h2>Le flux</h2>
 * Lu <b>à rebours</b> octet par octet, bit de poids faible d'abord ; la sortie s'écrit aussi depuis
 * la fin. Le dernier mot du flux donne le nombre {@code n} de bits utiles du mot qui le précède
 * (ses {@code n} bits de poids fort).
 * <ul>
 * <li>{@code CrM!} : bit 1 = un littéral ; bit 0 = une copie (longueur en 4 classes de 1, 2, 4 et 8
 *     bits, distance en 3 classes de 5, 9 et 14 bits). La longueur 23 annonce une série de
 *     littéraux.</li>
 * <li>{@code CrM2} : blocs de deux tables de Huffman canoniques (longueurs et littéraux sur 9 bits,
 *     classes de distance sur 4 bits), 16 bits de nombre de symboles moins un, puis un bit « bloc
 *     suivant ». Symbole avec le bit 8 : un littéral ; sinon une copie de {@code symbole + 3}
 *     octets, distance {@code (1 << classe | classe bits) + 1} (classe 0 : 1 bit, plus 1).</li>
 * </ul>
 */
public final class CrunchMania {

    /** {@code 'CrM!'}. */
    public static final int MAGIC_FAST = 0x43724D21;
    /** {@code 'CrM2'}. */
    public static final int MAGIC_LZH = 0x43724D32;
    /** Taille de l'en-tête. */
    public static final int HEADER = 14;

    private CrunchMania() {
    }

    /** Vrai si un en-tête {@code CrM!} ou {@code CrM2} commence en {@code off}. */
    public static boolean is(byte[] d, int off) {
        return d != null && off >= 0 && off + HEADER <= d.length
                && (Bytes.magic(d, off, MAGIC_FAST) || Bytes.magic(d, off, MAGIC_LZH));
    }

    /** Vrai si {@code d} commence par un en-tête Crunch-Mania. */
    public static boolean is(byte[] d) {
        return is(d, 0);
    }

    /** Taille dépackée annoncée par l'en-tête en {@code off}. */
    public static int unpackedSize(byte[] d, int off) {
        return Bytes.s32(d, off + 6);
    }

    /** Taille totale du bloc en {@code off}, en-tête compris. */
    public static int packedSize(byte[] d, int off) {
        return HEADER + Bytes.s32(d, off + 10);
    }

    /** Dépacke le fichier Crunch-Mania {@code d}. */
    public static byte[] unpack(byte[] d) {
        return unpack(d, 0);
    }

    /**
     * Dépacke le bloc Crunch-Mania qui commence en {@code off}.
     *
     * @throws DepackException en-tête absent ou flux abîmé
     */
    public static byte[] unpack(byte[] d, int off) {
        if (!is(d, off)) {
            throw new DepackException("Crunch-Mania : signature absente en " + off);
        }
        int size = DepackException.size(Bytes.u32(d, off + 6), "Crunch-Mania");
        long packed = Bytes.u32(d, off + 10);
        if (off + HEADER + packed > d.length || packed < 6) {
            throw new DepackException("Crunch-Mania : bloc tronqué");
        }
        int start = off + HEADER;
        return decode(d, start, start + (int) packed, size, Bytes.magic(d, off, MAGIC_LZH));
    }

    /**
     * Décode un flux sans son en-tête : {@code src[start, end)}, {@code size} octets en sortie ;
     * {@code lzh} pour un flux {@code CrM2}. Pour les fichiers dont l'en-tête porte une
     * autre signature.
     *
     * @throws DepackException flux abîmé
     */
    public static byte[] decode(byte[] src, int start, int end, int size, boolean lzh) {
        DepackException.size(size, "Crunch-Mania");
        if (start < 0 || end > src.length || end - start < 6) {
            throw new DepackException("Crunch-Mania : bornes incohérentes");
        }
        Decoder dec = new Decoder(src, start, end, size);
        if (lzh) {
            dec.lzh();
        } else {
            dec.fast();
        }
        return dec.out;
    }

    /** Table de Huffman canonique : nombre de codes par longueur, symboles dans l'ordre des codes. */
    private record Huffman(int[] counts, int[] symbols) {
    }

    private static final class Decoder {
        /** Classes de longueur de {@code CrM!} : première longueur et bits à lire. */
        private static final int[] LENGTH_BASE = {2, 4, 8, 24};
        private static final int[] LENGTH_BITS = {1, 2, 4, 8};
        /** Longueur réservée : une série de littéraux suit. */
        private static final int LITERAL_RUN = 23;

        final byte[] src;
        final int start;
        final byte[] out;
        int in;              // lecture, recule
        int pos;             // écriture, recule
        int buffer;          // bits lus d'avance, le prochain en bas
        int available;

        Decoder(byte[] src, int start, int end, int size) {
            this.src = src;
            this.start = start;
            this.out = new byte[size];
            this.pos = size;
            int used = Bytes.u16(src, end - 2);
            if (used > 16) {
                throw new DepackException("Crunch-Mania : fin de flux incohérente");
            }
            this.in = end - 4;
            this.buffer = Bytes.u16(src, in) >>> 16 - used;
            this.available = used;
        }

        /** {@code n} bits (0 à 16), le premier lu en bas. */
        int bits(int n) {
            while (available < n) {
                if (in <= start) {
                    throw new DepackException("Crunch-Mania : flux épuisé");
                }
                buffer |= (src[--in] & 0xFF) << available;
                available += 8;
            }
            int v = buffer & (1 << n) - 1;
            buffer >>>= n;
            available -= n;
            return v;
        }

        void literal(int b) {
            if (pos == 0) {
                throw new DepackException("Crunch-Mania : sortie débordée");
            }
            out[--pos] = (byte) b;
        }

        /** Recopie {@code count} octets écrits {@code distance} octets plus loin. */
        void copy(int distance, int count) {
            if (distance < 1 || count > pos || pos - 1 + distance >= out.length) {
                throw new DepackException("Crunch-Mania : copie hors limites");
            }
            for (int i = 0; i < count; i++) {
                pos--;
                out[pos] = out[pos + distance];
            }
        }

        // ---------------------------------------------------------- CrM2

        void lzh() {
            do {
                Huffman lengths = table(9);
                Huffman distances = table(4);
                for (int items = bits(16) + 1; items > 0; items--) {
                    int symbol = symbol(lengths);
                    if ((symbol & 0x100) != 0) {
                        literal(symbol);
                        continue;
                    }
                    int width = symbol(distances);
                    int distance = width == 0 ? bits(1) : 1 << width | bits(width);
                    copy(distance + 1, symbol + 3);
                }
            } while (bits(1) != 0);
            if (pos != 0) {
                throw new DepackException("Crunch-Mania : " + pos + " octets non écrits");
            }
        }

        /** Lit une table : profondeur, nombre de codes de chaque longueur, puis les symboles. */
        Huffman table(int symbolBits) {
            int depth = bits(4);
            int[] counts = new int[depth + 1];
            int total = 0;
            for (int length = 1; length <= depth; length++) {
                counts[length] = bits(Math.min(length, symbolBits));
                total += counts[length];
            }
            int[] symbols = new int[total];
            for (int i = 0; i < total; i++) {
                symbols[i] = bits(symbolBits);
            }
            return new Huffman(counts, symbols);
        }

        int symbol(Huffman h) {
            int code = 0;
            int first = 0;                                       // premier code de cette longueur
            int index = 0;                                       // son rang dans les symboles
            for (int length = 1; length < h.counts.length; length++) {
                code = code << 1 | bits(1);
                int count = h.counts[length];
                int rank = code - first;
                if (rank >= 0 && rank < count) {
                    return h.symbols[index + rank];
                }
                index += count;
                first = first + count << 1;
            }
            throw new DepackException("Crunch-Mania : code de Huffman invalide");
        }

        // ---------------------------------------------------------- CrM!

        void fast() {
            while (pos > 0) {
                if (bits(1) != 0) {
                    literal(bits(8));
                    continue;
                }
                int c = 0;                                       // classe : 0, 10, 110 ou 111
                while (c < 3 && bits(1) != 0) {
                    c++;
                }
                int count = LENGTH_BASE[c] + bits(LENGTH_BITS[c]);
                if (count == LITERAL_RUN) {
                    for (int n = 15 + bits(bits(1) != 0 ? 5 : 14); n > 0; n--) {
                        literal(bits(8));
                    }
                    continue;
                }
                if (count > LITERAL_RUN) {
                    count--;                                     // la longueur réservée ne compte pas
                }
                int distance;
                if (bits(1) == 0) {
                    distance = 32 + bits(9);
                } else if (bits(1) == 0) {
                    distance = bits(5);
                } else {
                    distance = 32 + 512 + bits(14);
                }
                copy(distance, count);
            }
        }
    }
}
