package fr.eloane.kit.amiga.pack;

/**
 * File Imploder (Peter Struijk / Albert van der Berg) : {@code IMP!} et ses variantes de même
 * algorithme {@code ATN!}, {@code EDAM}, {@code M.H.}.
 *
 * <h2>Disposition</h2>
 * <pre>
 *   +0      4  signature
 *   +4      4  taille dépackée
 *   +8      4  fin des données packées (E, pair)
 *   +12     …  flux, lu À REBOURS depuis E
 *   E       12 les trois mots longs que l'en-tête a remplacés en tête de la sortie
 *   E+12    4  nombre de littéraux initial
 *   E+16    2  octet de bits en cours (bit 15 à 0 : le dernier octet du flux est entamé)
 *   E+18    16 8 mots : bases des distances
 *   E+34    12 largeurs en bits des distances
 *   E+46    4  somme de contrôle : somme des mots de [0, E+46) + 7 (valeur des signatures connues)
 * </pre>
 * Le dépackage se fait sur place dans l'original : les 12 premiers octets du flux sont donc
 * rangés en {@code E}, et le flux les relit en dernier.
 *
 * <h2>Le flux</h2>
 * Bits pris par le poids fort d'octets lus à rebours. Alternance « littéraux, puis copie » :
 * longueur de copie en code unaire (2 à 5, puis 6 + 3 bits, puis un octet entier, 0 valant
 * 256), nombre de littéraux suivants et distance choisis par la longueur, chacun en 3 classes.
 * Algorithme adapté de {@code ancient/IMPDecompressor} (Teemu Suutari, licence BSD à 2 clauses,
 * voir {@code THIRD-PARTY.md}).
 */
public final class Imploder {

    /** {@code 'IMP!'}. */
    public static final int MAGIC = 0x494D5021;
    /** Signatures de même algorithme : IMP!, ATN!, EDAM, M.H. */
    private static final int[] MAGICS = {MAGIC, 0x41544E21, 0x4544414D, 0x4D2E482E};

    private static final int[] LIT_BASE = {6, 10, 10, 18};
    private static final int[][] LIT_BITS = {{1, 1, 1, 1}, {2, 3, 3, 4}, {4, 5, 7, 14}};

    private Imploder() {
    }

    /** Vrai si un bloc Imploder valide (signature, bornes, somme de contrôle) commence en {@code off}. */
    public static boolean is(byte[] d, int off) {
        return packedSize(d, off) > 0;
    }

    /** Vrai si {@code d} commence par un bloc Imploder valide. */
    public static boolean is(byte[] d) {
        return is(d, 0);
    }

    /** Taille du bloc complet en {@code off} (en-tête, flux et table), ou -1 s'il n'est pas valide. */
    public static int packedSize(byte[] d, int off) {
        if (d == null || off < 0 || off + 0x32 > d.length) {
            return -1;
        }
        int m = Bytes.s32(d, off);
        boolean known = false;
        for (int k : MAGICS) {
            known |= m == k;
        }
        long raw = Bytes.u32(d, off + 4);
        long end = Bytes.u32(d, off + 8);
        if (!known || (end & 1) != 0 || end < 12 || raw == 0 || raw > DepackException.MAX_SIZE
                || off + end + 0x32 > d.length) {
            return -1;
        }
        int e = (int) end;
        int sum = 7;
        for (int i = 0; i < e + 0x2E; i += 2) {
            sum += Bytes.u16(d, off + i);
        }
        return sum == Bytes.s32(d, off + e + 0x2E) ? e + 0x32 : -1;
    }

    /** Dépacke le bloc Imploder au début de {@code d}. */
    public static byte[] unpack(byte[] d) {
        return unpack(d, 0);
    }

    /**
     * Dépacke le bloc Imploder qui commence en {@code off}.
     *
     * @throws DepackException bloc invalide (signature, somme de contrôle) ou flux abîmé
     */
    public static byte[] unpack(byte[] d, int off) {
        if (!is(d, off)) {
            throw new DepackException("Imploder : pas de bloc valide en " + off);
        }
        try {
            return new Decoder(d, off).run();
        } catch (ArrayIndexOutOfBoundsException e) {
            throw DepackException.corrupt("Imploder", e);
        }
    }

    private static final class Decoder {
        final byte[] p;
        final int base;
        final int end;
        /** Le flux tel qu'avant le packing : ses 12 premiers octets remis en place depuis E. */
        final byte[] stream;
        int cur;
        int bitBuf;
        int bitCount;

        Decoder(byte[] d, int off) {
            p = d;
            base = off;
            end = Bytes.s32(d, off + 8);
            stream = new byte[end];
            System.arraycopy(d, off, stream, 0, end);
            System.arraycopy(d, off + end + 8, stream, 0, 4);
            System.arraycopy(d, off + end + 4, stream, 4, 4);
            System.arraycopy(d, off + end, stream, 8, 4);
            cur = end;
            if ((u8(end + 16) & 0x80) == 0) {
                cur--;                                          // dernier octet entamé
            }
            int half = u8(end + 17);                            // bits restants, marqueur en bas
            for (int i = 0; i < 7; i++) {
                if ((half & 1 << i) != 0) {
                    bitBuf = half >>> i + 1;
                    bitCount = 7 - i;
                    break;
                }
            }
        }

        int u8(int rel) {
            return p[base + rel] & 0xFF;
        }

        /** Octet précédent du flux. */
        int readByte() {
            if (cur <= 0) {
                throw new DepackException("Imploder : flux épuisé");
            }
            return stream[--cur] & 0xFF;
        }

        int bits(int n) {
            if (n == 0) {
                return 0;
            }
            while (bitCount < n) {
                bitBuf = bitBuf << 8 | readByte();
                bitCount += 8;
            }
            bitCount -= n;
            return bitBuf >>> bitCount & (1 << n) - 1;
        }

        int bit() {
            if (bitCount == 0) {
                bitBuf = readByte();
                bitCount = 8;
            }
            return bitBuf >>> --bitCount & 1;
        }

        byte[] run() {
            int size = DepackException.size(Bytes.u32(p, base + 4), "Imploder");
            int[] distBase = new int[8];
            for (int i = 0; i < 8; i++) {
                distBase[i] = Bytes.u16(p, base + end + 18 + i * 2);
            }
            int[] distBits = new int[12];
            for (int i = 0; i < 12; i++) {
                distBits[i] = u8(end + 34 + i);
            }
            byte[] out = new byte[size];
            int o = size;
            long lit = Bytes.u32(p, base + end + 12);
            while (true) {
                if (lit > o) {
                    throw new DepackException("Imploder : littéraux hors limites");
                }
                for (int k = 0; k < lit; k++) {
                    out[--o] = (byte) readByte();
                }
                if (o == 0) {
                    break;
                }
                int len;
                int idx;
                if (bit() == 0) {
                    len = 2;
                    idx = 0;
                } else if (bit() == 0) {
                    len = 3;
                    idx = 1;
                } else if (bit() == 0) {
                    len = 4;
                    idx = 2;
                } else if (bit() == 0) {
                    len = 5;
                    idx = 3;
                } else if (bit() == 0) {
                    len = bits(3) + 6;
                    idx = 3;
                } else {
                    len = readByte();
                    if (len == 0) {
                        len = 256;                              // 0 vaut 256
                    }
                    idx = 3;
                }
                if (bit() == 0) {
                    lit = bits(LIT_BITS[0][idx]);
                } else if (bit() == 0) {
                    lit = 2 + bits(LIT_BITS[1][idx]);
                } else {
                    lit = LIT_BASE[idx] + bits(LIT_BITS[2][idx]);
                }
                int dist;
                if (bit() == 0) {
                    dist = bits(distBits[idx]);
                } else if (bit() == 0) {
                    dist = distBase[idx] + bits(distBits[idx + 4]);
                } else {
                    dist = distBase[idx + 4] + bits(distBits[idx + 8]);
                }
                dist++;
                if (len > o || o - 1 + dist >= size) {
                    throw new DepackException("Imploder : copie hors limites");
                }
                for (int k = 0; k < len; k++) {
                    o--;
                    out[o] = out[o + dist];
                }
            }
            if (cur != 0) {
                throw new DepackException("Imploder : flux mal consommé (" + cur + " octets restants)");
            }
            return out;
        }
    }
}
