package fr.eloane.kit.amiga.pack;

/**
 * ByteKiller (Lord Blitter, 1987), le packer de domaine public le plus copié de l'Amiga, sans
 * signature. Il se rencontre sous deux encadrements :
 * <ul>
 * <li><b>en-tête</b> ({@link #unpack(byte[], int)}) : tailles et somme de
 *     contrôle devant le flux ;</li>
 * <li><b>taille en fin</b> ({@link #unpackTrailer}) : la taille dépackée derrière le
 *     flux.</li>
 * </ul>
 *
 * <h2>Encadrement à en-tête</h2>
 * <pre>
 *   +0  4  taille packée P (le flux, sans l'en-tête)
 *   +4  4  taille dépackée
 *   +8  4  somme de contrôle : OU exclusif de tous les mots longs du flux, doit donner 0
 *   +12 P  flux
 * </pre>
 * Un fichier à en-tête est reconnu si son premier mot long vaut sa longueur moins 12
 * ({@link #isHeader}).
 *
 * <h2>Encadrement à taille en fin</h2>
 * Le dernier mot long donne la taille dépackée, le flux le précède ; pas de somme de contrôle.
 *
 * <h2>Le flux</h2>
 * Lu <b>à rebours</b> par mots longs, bit de poids faible d'abord ; le premier mot lu ne compte
 * que sous son bit à 1 le plus haut (marqueur), les suivants comptent entiers. Sortie écrite depuis
 * la fin :
 * <pre>
 *   0 0 n(3)            n+1 littéraux          1 00 d(9)         copie de 3
 *   0 1 d(8)            copie de 2             1 01 d(10)        copie de 4
 *   1 11 n(8)           n+9 littéraux          1 10 n(8) d(12)   copie de n+1
 * </pre>
 * Une copie reprend la sortie {@code d} octets plus loin (déjà écrite, puisque l'on recule).
 */
public final class ByteKiller {

    /** Taille de l'en-tête. */
    public static final int HEADER = 12;

    private ByteKiller() {
    }

    /** Vrai si {@code d} est un fichier à en-tête dont la taille packée vaut exactement le reste. */
    public static boolean isHeader(byte[] d) {
        return d != null && d.length > HEADER && Bytes.u32(d, 0) == d.length - HEADER;
    }

    /** Dépacke un fichier à en-tête qui commence en 0. */
    public static byte[] unpack(byte[] d) {
        return unpack(d, 0);
    }

    /**
     * Dépacke le bloc à en-tête qui commence en {@code off} ; la somme de contrôle est vérifiée.
     *
     * @throws DepackException bloc tronqué, flux abîmé, somme fausse
     */
    public static byte[] unpack(byte[] d, int off) {
        if (off < 0 || off + HEADER > d.length) {
            throw new DepackException("ByteKiller : en-tête hors des données");
        }
        long packed = Bytes.u32(d, off);
        if (off + HEADER + packed > d.length || packed < 4 || (packed & 3) != 0) {
            throw new DepackException("ByteKiller : taille packée incohérente (" + packed + ")");
        }
        int size = DepackException.size(Bytes.u32(d, off + 4), "ByteKiller");
        Decoder k = new Decoder(d, off + HEADER, off + HEADER + (int) packed, Bytes.s32(d, off + 8));
        byte[] out = k.run(size);
        if (k.sum != 0) {
            throw new DepackException("ByteKiller : somme de contrôle fausse");
        }
        return out;
    }

    /** Vrai si le dernier mot long de {@code d} est une taille dépackée plausible (au plus {@code maxRatio} fois plus). */
    public static boolean isTrailer(byte[] d, int maxRatio) {
        if (d == null || d.length < 12) {
            return false;
        }
        long size = Bytes.u32(d, d.length - 4);
        return size > d.length && size < (long) d.length * maxRatio;
    }

    /**
     * Dépacke un fichier à taille en fin, sans somme de contrôle.
     *
     * @throws DepackException flux abîmé
     */
    public static byte[] unpackTrailer(byte[] d) {
        if (d.length < 8) {
            throw new DepackException("ByteKiller : fichier trop court");
        }
        int size = DepackException.size(Bytes.u32(d, d.length - 4), "ByteKiller");
        return new Decoder(d, 0, d.length - 4, 0).run(size);
    }

    /** Lecture à rebours : {@code src[start, end)}, le premier mot lu est le dernier. */
    private static final class Decoder {
        final byte[] src;
        final int start;
        int pos;
        int bits;
        int sum;

        Decoder(byte[] src, int start, int end, int sum) {
            this.src = src;
            this.start = start;
            this.pos = end;
            this.sum = sum;
        }

        int next() {
            pos -= 4;
            if (pos < start) {
                throw new DepackException("ByteKiller : flux épuisé");
            }
            int v = Bytes.s32(src, pos);
            sum ^= v;
            return v;
        }

        int bit() {
            int c = bits & 1;
            bits >>>= 1;
            if (bits == 0) {
                int v = next();
                c = v & 1;
                bits = v >>> 1 | 0x80000000;
            }
            return c;
        }

        int read(int n) {
            int r = 0;
            for (int i = 0; i < n; i++) {
                r = r << 1 | bit();
            }
            return r;
        }

        byte[] run(int size) {
            byte[] out = new byte[size];
            bits = next();
            if (bits == 0) {
                throw new DepackException("ByteKiller : premier mot sans marqueur");
            }
            int o = size;
            while (o > 0) {
                int n;
                int width;
                if (bit() == 0) {
                    if (bit() == 0) {
                        o = literals(out, o, read(3) + 1);
                        continue;
                    }
                    n = 2;
                    width = 8;
                } else {
                    int t = read(2);
                    if (t == 3) {
                        o = literals(out, o, read(8) + 9);
                        continue;
                    }
                    if (t < 2) {
                        n = t + 3;
                        width = 9 + t;
                    } else {
                        n = read(8) + 1;
                        width = 12;
                    }
                }
                int d = read(width);
                if (n > o || o - 1 + d >= size) {
                    throw new DepackException("ByteKiller : copie hors limites");
                }
                for (int i = 0; i < n; i++) {
                    o--;
                    out[o] = out[o + d];
                }
            }
            return out;
        }

        int literals(byte[] out, int o, int n) {
            if (n > o) {
                throw new DepackException("ByteKiller : littéraux hors limites");
            }
            for (int i = 0; i < n; i++) {
                out[--o] = (byte) read(8);
            }
            return o;
        }
    }
}
