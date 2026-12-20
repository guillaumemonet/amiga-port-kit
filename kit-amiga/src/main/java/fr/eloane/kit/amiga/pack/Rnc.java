package fr.eloane.kit.amiga.pack;

/**
 * Rob Northen Compression « ProPack » ({@code RNC\1} et {@code RNC\2}), le format le plus courant
 * des jeux Amiga du début des années 90. Souvent dans des fichiers, parfois en blocs au milieu d'un exécutable.
 *
 * <h2>En-tête (18 octets)</h2>
 * <pre>
 *   +0  3  'RNC'
 *   +3  1  méthode : 1 ou 2
 *   +4  4  taille dépackée
 *   +8  4  taille packée (sans l'en-tête)
 *   +12 2  CRC-16 des données dépackées
 *   +14 2  CRC-16 des données packées
 *   +16 1  « leeway » (marge du dépackage sur place)
 *   +17 1  nombre de morceaux
 * </pre>
 * Le CRC des données dépackées (CRC-16/ARC, polynôme $A001) est vérifié : un fichier abîmé, ou une
 * clé fausse, lève une {@link DepackException}. Celui des données packées ne l'est pas (un flux
 * abîmé fait de toute façon échouer le premier).
 *
 * <h2>Méthode 1</h2>
 * Flux de bits pris par le bit de poids faible dans des mots de 16 bits petit-boutistes, entrelacé
 * avec les octets littéraux bruts. Chaque morceau : trois tables de Huffman (longueurs des séries
 * de littéraux, distances, longueurs de copie ; au plus 16 symboles, longueurs sur 4 bits), puis
 * 16 bits de nombre de séries ; chaque série de littéraux est suivie d'une copie, sauf la dernière.
 * Une valeur de classe {@code v >= 2} vaut {@code (1 << v-1) | v-1 bits}.
 *
 * <p><b>Protection « -K »</b> (option du packer) : chaque octet littéral est combiné par OU
 * exclusif à l'octet bas d'une clé de 16 bits, tournée d'un bit à droite après chaque série de
 * littéraux. Les copies reprennent la sortie déjà décodée et ne sont pas touchées. La clé n'est
 * pas dans le fichier : c'est le jeu qui la passe. Clé 0 = fichier
 * non protégé.
 *
 * <h2>Méthode 2</h2>
 * Flux d'octets dont les bits sont pris par le poids fort, sans Huffman : codes de longueur et de
 * distance fixes.
 */
public final class Rnc {

    /** {@code 'RNC\1'}. */
    public static final int MAGIC1 = 0x524E4301;
    /** {@code 'RNC\2'}. */
    public static final int MAGIC2 = 0x524E4302;
    /** Taille de l'en-tête. */
    public static final int HEADER = 18;

    private Rnc() {
    }

    /** Vrai si un en-tête RNC (méthode 1 ou 2) commence en {@code off}. */
    public static boolean is(byte[] d, int off) {
        return d != null && off >= 0 && off + HEADER <= d.length && method(d, off) > 0;
    }

    /** Vrai si {@code d} commence par un en-tête RNC. */
    public static boolean is(byte[] d) {
        return is(d, 0);
    }

    /** Méthode de l'en-tête en {@code off} (1 ou 2), ou 0 s'il n'y en a pas. */
    public static int method(byte[] d, int off) {
        if (Bytes.magic(d, off, MAGIC1)) {
            return 1;
        }
        return Bytes.magic(d, off, MAGIC2) ? 2 : 0;
    }

    /** Taille dépackée annoncée par l'en-tête en {@code off}. */
    public static int unpackedSize(byte[] d, int off) {
        return Bytes.s32(d, off + 4);
    }

    /** Taille totale du bloc packé en {@code off}, en-tête compris : pour enchaîner des blocs. */
    public static int packedSize(byte[] d, int off) {
        return HEADER + Bytes.s32(d, off + 8);
    }

    /** Dépacke le fichier RNC {@code d} (méthode 1 ou 2, sans clé). */
    public static byte[] unpack(byte[] d) {
        return unpack(d, 0, 0);
    }

    /** Dépacke le bloc RNC qui commence en {@code off} (méthode 1 ou 2, sans clé). */
    public static byte[] unpack(byte[] d, int off) {
        return unpack(d, off, 0);
    }

    /**
     * Dépacke le bloc RNC en {@code off} ; {@code key} est la clé de protection « -K » (méthode 1
     * seulement, 0 sans protection).
     *
     * @throws DepackException en-tête absent, données abîmées, CRC faux (ou clé fausse)
     */
    public static byte[] unpack(byte[] d, int off, int key) {
        int method = is(d, off) ? method(d, off) : 0;
        if (method == 0) {
            throw new DepackException("RNC : signature absente en " + off);
        }
        int size = DepackException.size(Bytes.u32(d, off + 4), "RNC");
        long packed = Bytes.u32(d, off + 8);
        if (off + HEADER + packed > d.length) {
            throw new DepackException("RNC : bloc tronqué (" + packed + " octets annoncés)");
        }
        int start = off + HEADER;
        int end = start + (int) packed;
        byte[] out;
        try {
            out = method == 1 ? method1(d, start, end, size, key) : method2(d, start, end, size);
        } catch (RuntimeException e) {
            throw DepackException.corrupt("RNC", e);
        }
        if (Bytes.crc16(out, 0, size) != Bytes.u16(d, off + 12)) {
            throw new DepackException(key != 0 ? String.format("RNC : CRC faux (clé $%04X fausse ?)", key)
                    : "RNC : CRC des données dépackées faux (fichier protégé par une clé ?)");
        }
        return out;
    }

    /** CRC-16/ARC de {@code d[off, off+len)}, celui des en-têtes RNC. */
    public static int crc16(byte[] d, int off, int len) {
        return Bytes.crc16(d, off, len);
    }

    // ------------------------------------------------------------------ méthode 1

    /** Flux de bits de la méthode 1 : mots de 16 bits petit-boutistes, bit de poids faible d'abord. */
    private static final class Bits {
        final byte[] d;
        final int end;
        /** Position du dernier mot chargé dans {@link #buf} : les littéraux bruts partent de là. */
        int p;
        int cnt;
        long buf;

        Bits(byte[] d, int p, int end) {
            this.d = d;
            this.p = p;
            this.end = end;
            buf = word(p);
            cnt = 16;
        }

        /** Mot à {@code q} ; au-delà de la fin du bloc, des zéros (lecture anticipée). */
        int word(int q) {
            if (q + 1 < end) {
                return d[q] & 0xFF | (d[q + 1] & 0xFF) << 8;
            }
            if (q > end + 8) {
                throw new DepackException("RNC : flux tronqué");
            }
            return q < end ? d[q] & 0xFF : 0;
        }

        void skip(int n) {
            buf >>>= n;
            cnt -= n;
            if (cnt < 16) {
                p += 2;
                buf |= (long) word(p) << cnt;
                cnt += 16;
            }
        }

        int read(int n) {
            int r = (int) (buf & (1L << n) - 1);
            skip(n);
            return r;
        }

        /** Après des littéraux bruts : recharge le mot d'avance à la nouvelle position. */
        void refill() {
            cnt -= 16;
            buf &= (1L << cnt) - 1;
            buf |= (long) word(p) << cnt;
            cnt += 16;
        }
    }

    /** Table de Huffman d'un morceau : codes (bits inversés), longueurs, symboles. */
    private static final class Table {
        final int[] code = new int[16];
        final int[] mask = new int[16];
        final int[] len = new int[16];
        final int[] value = new int[16];
        int size;

        Table(Bits bs) {
            int num = bs.read(5);
            if (num == 0) {
                return;
            }
            if (num > 16) {
                throw new DepackException("RNC : table de Huffman trop longue");
            }
            int[] ll = new int[num];
            for (int j = 0; j < num; j++) {
                ll[j] = bs.read(4);
            }
            int c = 0;
            for (int l = 1; l <= 16; l++) {
                for (int j = 0; j < num; j++) {
                    if (ll[j] == l) {
                        code[size] = Integer.reverse(c) >>> 32 - l;
                        mask[size] = (1 << l) - 1;
                        len[size] = l;
                        value[size++] = j;
                        c++;
                    }
                }
                c <<= 1;
            }
        }

        int decode(Bits bs) {
            for (int i = 0; i < size; i++) {
                if ((bs.buf & mask[i]) == code[i]) {
                    bs.skip(len[i]);
                    int v = value[i];
                    if (v < 2) {
                        return v;
                    }
                    return 1 << v - 1 | bs.read(v - 1);
                }
            }
            throw new DepackException("RNC : code de Huffman invalide");
        }
    }

    private static byte[] method1(byte[] d, int start, int end, int size, int key) {
        byte[] out = new byte[size];
        int n = 0;
        int k = key & 0xFFFF;
        Bits bs = new Bits(d, start, end);
        bs.skip(2);                                          // drapeaux « verrou » et « clé »
        while (n < size) {
            Table raw = new Table(bs);
            Table dist = new Table(bs);
            Table len = new Table(bs);
            int runs = bs.read(16);
            if (runs == 0) {
                throw new DepackException("RNC : morceau vide");
            }
            while (true) {
                int l = raw.decode(bs);
                if (l != 0) {
                    if (n + l > size || bs.p + l > end) {
                        throw new DepackException("RNC : littéraux hors limites");
                    }
                    int kb = k & 0xFF;
                    for (int i = 0; i < l; i++) {
                        out[n++] = (byte) (d[bs.p + i] ^ kb);
                    }
                    k = (k >>> 1 | (k & 1) << 15) & 0xFFFF;
                    bs.p += l;
                    bs.refill();
                }
                if (--runs == 0) {
                    break;
                }
                int from = n - dist.decode(bs) - 1;
                int count = len.decode(bs) + 2;
                if (from < 0 || n + count > size) {
                    throw new DepackException("RNC : copie hors limites");
                }
                for (int i = 0; i < count; i++) {
                    out[n++] = out[from + i];
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ méthode 2

    private static byte[] method2(byte[] d, int start, int end, int size) {
        M2 m = new M2(d, start, end, size);
        m.run();
        if (m.n != size) {
            throw new DepackException("RNC : " + m.n + " octets dépackés, " + size + " annoncés");
        }
        return m.out;
    }

    /** Méthode 2 : bits pris par le poids fort d'octets, un bit marqueur pour recharger. */
    private static final class M2 {
        final byte[] d;
        final int end;
        final byte[] out;
        int n;
        int p;
        int bits = 0x80;

        M2(byte[] d, int start, int end, int size) {
            this.d = d;
            this.p = start;
            this.end = end;
            this.out = new byte[size];
        }

        int bit() {
            int v = bits << 1;
            int c = v >> 8 & 1;
            v &= 0xFF;
            if (v == 0) {
                int b = b();
                v = (b << 1 | 1) & 0xFF;
                c = b >> 7;
            }
            bits = v;
            return c;
        }

        int b() {
            if (p >= end) {
                if (p++ > end + 16) {
                    throw new DepackException("RNC : flux tronqué");
                }
                return 0;
            }
            return d[p++] & 0xFF;
        }

        void put(int v) {
            if (n == out.length) {
                throw new DepackException("RNC : sortie plus longue qu'annoncé");
            }
            out[n++] = (byte) v;
        }

        void copy(int dist, int len) {
            int s = n - dist - 1;
            if (s < 0) {
                throw new DepackException("RNC : copie hors limites");
            }
            for (int i = 0; i < len; i++) {
                put(out[s + i]);
            }
        }

        void run() {
            bit();
            bit();
            while (true) {
                while (bit() == 0) {
                    put(b());
                }
                int len = 2;
                int dist;
                if (bit() == 0) {
                    len = len << 1 | bit();
                    if (bit() != 0) {
                        len = (len - 1) << 1 | bit();
                        if (len == 9) {                      // série de littéraux
                            int c = 0;
                            for (int i = 0; i < 4; i++) {
                                c = c << 1 | bit();
                            }
                            for (int i = (c + 3) * 4; i > 0; i--) {
                                put(b());
                            }
                            continue;
                        }
                    }
                } else {
                    if (bit() == 0) {
                        copy(b(), 2);
                        continue;
                    }
                    len = 3;
                    if (bit() != 0) {
                        len = b();
                        if (len == 0) {
                            if (bit() != 0) {
                                continue;                    // fin de morceau
                            }
                            break;                           // fin du flux
                        }
                        len += 8;
                    }
                }
                if (bit() == 0) {
                    dist = b();
                } else {
                    dist = bit();
                    if (bit() != 0) {
                        dist = (dist << 1 | bit()) | 4;
                        if (bit() == 0) {
                            dist = dist << 1 | bit();
                        }
                    } else if (dist == 0) {
                        dist = 2 | bit();
                    }
                    dist = dist << 8 & 0xFF00 | b();
                }
                copy(dist, len);
            }
        }
    }
}
