package fr.eloane.kit.amiga.pack;

/**
 * PowerPacker 2.0 (Nico François), {@code PP20} : une foule de démos et de jeux. LZ77 sans Huffman, lu <b>à rebours</b>.
 *
 * <h2>Fichier {@code PP20}</h2>
 * <pre>
 *   +0     4  'PP20'
 *   +4     4  efficacité : largeurs en bits des distances pour les 4 longueurs de copie (9 à 15)
 *   +8     …  flux de bits
 *   fin-4  3  taille dépackée (24 bits)
 *   fin-1  1  nombre de bits à jeter au début de la lecture
 * </pre>
 *
 * <h2>Le flux</h2>
 * Lu depuis la fin, mot long par mot long, bit de poids faible d'abord ; la sortie s'écrit aussi
 * depuis la fin. Bit 0 : une série de littéraux (longueur 1 + somme de paires de bits tant
 * qu'elles valent 3), suivie obligatoirement d'une copie. Copie : 2 bits {@code x}, longueur
 * {@code x + 2} ; pour {@code x = 3}, un bit choisit une distance sur 7 bits ou sur la largeur
 * d'efficacité, puis la longueur se prolonge par triplets tant qu'ils valent 7.
 *
 * <h2>Bloc à longueur en tête</h2>
 * Le même flux, mais le premier mot long donne la longueur du bloc (lui compris) à la place de
 * {@code PP20} : pour des blocs chargés par piste, sans fichier
 * ({@link #unpackBlock}, {@link #isBlock}).
 */
public final class PowerPacker {

    /** {@code 'PP20'}. */
    public static final int MAGIC = 0x50503230;

    private PowerPacker() {
    }

    /** Vrai si {@code d} commence par {@code PP20}. */
    public static boolean is(byte[] d) {
        return d != null && d.length >= 12 && Bytes.magic(d, 0, MAGIC);
    }

    /** Taille dépackée d'un fichier {@code PP20}. */
    public static int unpackedSize(byte[] d) {
        return Bytes.s32(d, d.length - 4) >>> 8;
    }

    /**
     * Dépacke un fichier {@code PP20} entier.
     *
     * @throws DepackException signature absente ou données abîmées
     */
    public static byte[] unpack(byte[] d) {
        if (!is(d)) {
            throw new DepackException("PowerPacker : signature PP20 absente");
        }
        return decode(d, 4, d.length);
    }

    /**
     * Vrai si un bloc à longueur en tête est plausible en {@code off} : une longueur qui tient
     * dans {@code d}, et quatre octets d'efficacité entre 9 et 15.
     */
    public static boolean isBlock(byte[] d, int off) {
        if (off < 0 || off + 12 > d.length) {
            return false;
        }
        long len = Bytes.u32(d, off);
        if (len < 12 || off + len > d.length) {
            return false;
        }
        for (int i = 4; i < 8; i++) {
            int e = d[off + i] & 0xFF;
            if (e < 9 || e > 15) {
                return false;
            }
        }
        return true;
    }

    /**
     * Dépacke un bloc à longueur en tête qui commence en {@code off}.
     *
     * @throws DepackException pas de bloc plausible, ou données abîmées
     */
    public static byte[] unpackBlock(byte[] d, int off) {
        if (!isBlock(d, off)) {
            throw new DepackException("PowerPacker : pas de bloc en " + off);
        }
        return decode(d, off + 4, off + Bytes.s32(d, off));
    }

    /**
     * Décode le flux dont les quatre octets d'efficacité sont en {@code eff} et dont le mot long
     * final (taille et bits à jeter) se termine en {@code end} : pour un encadrement maison.
     *
     * @throws DepackException données abîmées
     */
    public static byte[] decode(byte[] src, int eff, int end) {
        if (eff < 0 || end > src.length || end - eff < 8) {
            throw new DepackException("PowerPacker : bornes incohérentes");
        }
        int trailer = Bytes.s32(src, end - 4);
        int size = DepackException.size(trailer >>> 8, "PowerPacker");
        int[] width = {src[eff] & 0xFF, src[eff + 1] & 0xFF, src[eff + 2] & 0xFF, src[eff + 3] & 0xFF};
        byte[] out = new byte[size];
        Bits in = new Bits(src, eff + 4, end - 4);
        try {
            in.read(trailer & 0xFF);
            int o = size;
            while (o > 0) {
                if (in.read(1) == 0) {
                    int run = 1;
                    int x;
                    do {
                        x = in.read(2);
                        run += x;
                    } while (x == 3);
                    if (run > o) {
                        throw new DepackException("PowerPacker : littéraux hors limites");
                    }
                    for (int i = 0; i < run; i++) {
                        out[--o] = (byte) in.read(8);
                    }
                    if (o == 0) {
                        break;
                    }
                }
                int x = in.read(2);
                int run = x + 2;
                int offset;
                if (x == 3) {
                    offset = in.read(in.read(1) == 0 ? 7 : width[3]);
                    int y;
                    do {
                        y = in.read(3);
                        run += y;
                    } while (y == 7);
                } else {
                    offset = in.read(width[x]);
                }
                if (run > o || o + offset >= size) {
                    throw new DepackException("PowerPacker : copie hors limites");
                }
                for (int i = 0; i < run; i++) {
                    o--;
                    out[o] = out[o + offset + 1];
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            throw DepackException.corrupt("PowerPacker", e);
        }
        return out;
    }

    /** Bits lus à rebours, un mot long à la fois, bit de poids faible d'abord. */
    private static final class Bits {
        private final byte[] d;
        private final int start;
        private int pos;
        private int word;
        private int left;

        Bits(byte[] d, int start, int end) {
            this.d = d;
            this.start = start;
            this.pos = end;
        }

        int read(int n) {
            int x = 0;
            for (int i = 0; i < n; i++) {
                if (left == 0) {
                    pos -= 4;
                    if (pos < start) {
                        throw new DepackException("PowerPacker : flux épuisé");
                    }
                    word = Bytes.s32(d, pos);
                    left = 32;
                }
                x = x << 1 | word & 1;
                word >>>= 1;
                left--;
            }
            return x;
        }
    }
}
