package fr.eloane.kit.amiga.pack;

import fr.eloane.kit.amiga.HunkFile;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * StoneCracker 4 (Jouni Korhonen), signature {@code S404}, dans un fichier ou dans un exécutable qui
 * se déplie en mémoire ; le même flux existe sans signature. Décodeur adapté de
 * {@code ancient/StoneCrackerDecompressor} (Teemu Suutari, licence BSD à 2 clauses, voir
 * {@code THIRD-PARTY.md}).
 *
 * <h2>Bloc {@code S404}</h2>
 * <pre>
 *   +0  4  'S404'
 *   +4  4  marge du dépackage sur place
 *   +8  4  taille dépackée
 *   +12 4  taille packée P
 *   +12+P  3 mots : largeur en bits des grandes distances (10 à 14), dernier mot du flux, nombre
 *          de ses bits utiles (en haut du mot)
 * </pre>
 * Le flux se lit <b>à rebours</b> par mots de 16 bits, bit de poids fort d'abord ; la sortie s'écrit
 * depuis la fin. Codes :
 * <pre>
 *   0                 1 littéral
 *   11      n(1)      copie de 2 + n
 *   101     n(2)      copie de 4 + n
 *   10010   n(3)      copie de 8 + n
 *   100110  n(2)      copie de 16 + n
 *   1001110 n(1)      copie de 20 + n
 *   10011110          copie de 22
 *   1000    n(8)      copie de 23 + n, prolongée par octets tant qu'ils valent 255
 *   10011111 n(5)     14 + n littéraux
 *   distance, moins 1 : 1 → grande (largeur d'en-tête) + 544 ; 01 → 5 bits ; 00 → 9 bits + 32
 * </pre>
 * Le décodage s'arrête quand la sortie est pleine.
 *
 * <h2>Exécutable packé</h2>
 * {@link #unpackExe} : l'exécutable a un petit hunk de code et un hunk alloué bien plus grand que
 * chargé, qui contient le bloc {@code S404}. Son contenu dépacké est un <b>flux de hunks</b>
 * ({@link #load}) : nombre de hunks moins un, tailles en mots longs (les deux bits hauts donnent le
 * type de mémoire), puis des blocs jusqu'au mot {@code $FFFF} :
 * <pre>
 *   mot non nul   passe au hunk suivant ; avec le bit 14, un mot de longueur (en mots longs) et les données
 *   mot nul       relocations du hunk en cours, par groupes alignés sur un mot : nombre (0 : fin),
 *                 hunk visé, puis un mot long (octet haut : largeur des écarts, reste : première
 *                 position) et les écarts jusqu'aux positions suivantes
 * </pre>
 * Cette partie ne vient pas d'{@code ancient}, qui ne traite que le bloc {@code S404} : la
 * disposition ci-dessus a été relevée en étudiant le dépackeur d'un exécutable packé (désassemblage
 * compris), et le code est écrit d'après cette description, sans reprise du sien.
 */
public final class StoneCracker {

    /** {@code 'S404'}. */
    public static final int MAGIC = 0x53343034;

    private StoneCracker() {
    }

    /** Vrai si un bloc {@code S404} commence en {@code off}. */
    public static boolean is(byte[] d, int off) {
        return d != null && off >= 0 && off + 16 <= d.length && Bytes.magic(d, off, MAGIC);
    }

    /**
     * Dépacke le bloc {@code S404} qui commence en {@code off} (dans un fichier, ou dans le hunk
     * d'un exécutable).
     *
     * @throws DepackException bloc absent ou flux abîmé
     */
    public static byte[] unpack(byte[] d, int off) {
        if (!is(d, off)) {
            throw new DepackException("StoneCracker : signature S404 absente en " + off);
        }
        int size = DepackException.size(Bytes.u32(d, off + 8), "StoneCracker");
        long words = off + 12 + Bytes.u32(d, off + 12);
        if (words + 6 > d.length) {
            throw new DepackException("StoneCracker : bloc tronqué");
        }
        return decode(d, off + 16, (int) words, size, false);
    }

    /**
     * Décode un flux sans signature : ses trois mots de tête sont en {@code words}, le flux occupe
     * {@code src[start, words)}.
     *
     * @param exact exiger que le flux soit consommé jusqu'à {@code start} exactement
     * @throws DepackException flux abîmé
     */
    public static byte[] decode(byte[] src, int start, int words, int size, boolean exact) {
        DepackException.size(size, "StoneCracker");
        if (start < 0 || words + 6 > src.length || words < start) {
            throw new DepackException("StoneCracker : bornes incohérentes");
        }
        Decoder dec = new Decoder(src, start, words, size);
        dec.run();
        if (exact && dec.in != start) {
            throw new DepackException("StoneCracker : flux mal consommé (" + (dec.in - start) + " octets restants)");
        }
        return dec.out;
    }

    private static final class Decoder {
        /** Classes de longueur de copie : première longueur et bits à lire. */
        private static final int[] COUNT_BASE = {2, 4, 8, 16, 20, 22};
        private static final int[] COUNT_BITS = {1, 2, 3, 2, 1, 0};

        final byte[] src;
        final int start;
        final byte[] out;
        final int farBits;   // largeur des grandes distances
        int in;              // lecture, recule par mots
        int pos;             // écriture, recule
        int buffer;          // dernier mot lu
        int available;       // ses bits encore à prendre, en bas

        Decoder(byte[] src, int start, int words, int size) {
            this.src = src;
            this.start = start;
            this.out = new byte[size];
            this.pos = size;
            this.in = words;
            this.farBits = Bytes.u16(src, words);
            this.available = Bytes.u16(src, words + 4);
            if (farBits < 10 || farBits > 14 || available > 16) {
                throw new DepackException("StoneCracker : fin de flux incohérente");
            }
            this.buffer = Bytes.u16(src, words + 2) >>> 16 - available;
        }

        /** {@code n} bits, le premier lu en haut. */
        int bits(int n) {
            int v = 0;
            while (n > 0) {
                if (available == 0) {
                    if (in - 2 < start) {
                        throw new DepackException("StoneCracker : flux épuisé");
                    }
                    in -= 2;
                    buffer = Bytes.u16(src, in);
                    available = 16;
                }
                int k = Math.min(n, available);
                available -= k;
                v = v << k | buffer >>> available & (1 << k) - 1;
                n -= k;
            }
            return v;
        }

        void run() {
            while (pos > 0) {
                if (bits(1) == 0) {
                    literals(1);
                } else if (bits(1) != 0) {
                    copy(count(0));
                } else if (bits(1) != 0) {
                    copy(count(1));
                } else if (bits(1) == 0) {
                    copy(longCount());
                } else {
                    int c = 2;
                    while (c < COUNT_BASE.length && bits(1) != 0) {
                        c++;
                    }
                    if (c < COUNT_BASE.length) {
                        copy(count(c));
                    } else {
                        literals(14 + bits(5));
                    }
                }
            }
        }

        int count(int c) {
            return COUNT_BASE[c] + bits(COUNT_BITS[c]);
        }

        int longCount() {
            int count = 23;
            int n;
            do {
                n = bits(8);
                count += n;
            } while (n == 255 && count <= pos);
            return count;
        }

        void copy(int count) {
            int distance;
            if (bits(1) != 0) {
                distance = 32 + 512 + bits(farBits);
            } else if (bits(1) != 0) {
                distance = bits(5);
            } else {
                distance = 32 + bits(9);
            }
            distance++;
            if (count > pos || pos - 1 + distance >= out.length) {
                throw new DepackException("StoneCracker : copie hors limites");
            }
            for (int i = 0; i < count; i++) {
                pos--;
                out[pos] = out[pos + distance];
            }
        }

        void literals(int n) {
            if (n > pos) {
                throw new DepackException("StoneCracker : littéraux hors limites");
            }
            for (int i = 0; i < n; i++) {
                out[--pos] = (byte) bits(8);
            }
        }
    }

    // ------------------------------------------------------------------ exécutable packé

    /** Un exécutable déplié : ses hunks, leur taille allouée et leur type de mémoire. */
    public record Image(List<byte[]> hunks, List<Integer> sizes, List<Boolean> chip) {
    }

    /**
     * Déplie un exécutable packé par StoneCracker : trouve {@code S404} dans son deuxième hunk,
     * dépacke, puis déroule le flux de hunks ({@link #load}) avec les bases parlantes
     * {@code i << 28}.
     *
     * @throws DepackException pas un exécutable packé, ou flux abîmé
     */
    public static Image unpackExe(byte[] exe) {
        return load(unpackExeStream(exe), null);
    }

    /** Comme {@link #unpackExe}, hunks relogés aux adresses {@code bases} (une par hunk). */
    public static Image unpackExe(byte[] exe, int[] bases) {
        return load(unpackExeStream(exe), bases);
    }

    /** Le flux de hunks dépacké d'un exécutable StoneCracker, avant {@link #load}. */
    public static byte[] unpackExeStream(byte[] exe) {
        HunkFile f;
        try {
            f = HunkFile.read(exe);
        } catch (RuntimeException e) {
            throw new DepackException("StoneCracker : exécutable illisible", e);
        }
        for (HunkFile.Hunk h : f.hunks()) {
            int x = indexOf(h.data(), MAGIC);
            if (x >= 0) {
                return unpack(h.data(), x);
            }
        }
        throw new DepackException("StoneCracker : pas de marqueur S404, exécutable non packé ?");
    }

    /**
     * Déroule un flux de hunks : chaque hunk est relogé à {@code bases[i]}, ou à {@code i << 28} si
     * {@code bases} est null (une adresse relue dans le code dit alors d'elle-même dans quel hunk
     * elle tombe).
     *
     * @throws DepackException flux de hunks abîmé
     */
    public static Image load(byte[] blob, int[] bases) {
        try {
            return new HunkStream(blob, bases).read();
        } catch (IndexOutOfBoundsException | BufferUnderflowException | IllegalArgumentException e) {
            throw DepackException.corrupt("StoneCracker", e);
        }
    }

    /** Lecture d'un flux de hunks (disposition en tête de classe). */
    private static final class HunkStream {
        private static final int END = 0xFFFF;
        private static final int HAS_DATA = 0x4000;

        final ByteBuffer in;                                     // gros-boutiste, comme le format
        final int[] bases;
        final List<byte[]> hunks = new ArrayList<>();
        final List<Integer> sizes = new ArrayList<>();
        final List<Boolean> chip = new ArrayList<>();

        HunkStream(byte[] blob, int[] bases) {
            this.in = ByteBuffer.wrap(blob);
            this.bases = bases;
        }

        int word() {
            return in.getShort() & 0xFFFF;
        }

        Image read() {
            int count = in.getInt() + 1;
            if (count <= 0 || count > 1000) {
                throw new DepackException("StoneCracker : nombre de hunks invraisemblable");
            }
            for (int i = 0; i < count; i++) {
                int entry = in.getInt();
                chip.add(entry >>> 30 != 0);
                sizes.add(DepackException.size((entry & 0x3FFFFFFFL) * 4, "StoneCracker"));
            }
            sizes.forEach(size -> hunks.add(new byte[size]));
            int current = -1;
            for (int kind = word(); kind != END; kind = word()) {
                if (kind == 0) {
                    relocate(hunks.get(current));
                    continue;
                }
                current++;
                if ((kind & HAS_DATA) != 0) {
                    in.get(hunks.get(current), 0, word() * 4);
                }
            }
            return new Image(hunks, sizes, chip);
        }

        void relocate(byte[] hunk) {
            ByteBuffer code = ByteBuffer.wrap(hunk);
            while (true) {
                in.position(in.position() + 1 & ~1);             // groupes alignés sur un mot
                int count = word();
                if (count == 0) {
                    return;
                }
                int target = word();
                int base = bases != null ? bases[target] : target << 28;
                if (target >= hunks.size()) {
                    throw new DepackException("StoneCracker : relocation vers un hunk inconnu");
                }
                int first = in.getInt();
                int width = gapBytes(first >>> 24);
                int at = first & 0xFFFFFF;
                code.putInt(at, code.getInt(at) + base);
                for (int i = 1; i < count; i++) {
                    int gap = 0;
                    for (int k = 0; k < width; k++) {
                        gap = gap << 8 | in.get() & 0xFF;
                    }
                    at += gap;
                    code.putInt(at, code.getInt(at) + base);
                }
            }
        }

        /** Largeur des écarts en octets : 3 pour le code 2, 2 pour 4 et 6, 1 pour 8 et 10, 0 pour 12 et 14. */
        static int gapBytes(int code) {
            if (code < 2 || code > 14 || (code & 1) != 0) {
                throw new DepackException("StoneCracker : largeur d'écart inconnue " + code);
            }
            return 3 - (code >> 2);
        }
    }

    private static int indexOf(byte[] d, int magic) {
        for (int i = 0; i + 4 <= d.length; i++) {
            if (Bytes.s32(d, i) == magic) {
                return i;
            }
        }
        return -1;
    }
}
