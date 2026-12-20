package fr.eloane.kit.amiga.pack;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Compresseurs de TEST : ils produisent des flux valides (pas optimaux) pour les formats du kit,
 * afin de tester les dépackers par aller-retour sans aucune donnée de jeu. Recherche de copies
 * gloutonne et naïve : réservé à des données de quelques dizaines de Ko.
 *
 * <pre>{@code
 * byte[] packed = PackFixtures.byteKiller(data);
 * assertArrayEquals(data, ByteKiller.unpack(packed));
 * }</pre>
 */
public final class PackFixtures {

    private PackFixtures() {
    }

    // ------------------------------------------------------------------ données d'essai

    /** Jeux de données variés : vide, un octet, zéros, aléatoire, texte répétitif, motifs, gros bloc. */
    public static List<byte[]> samples() {
        Random r = new Random(1987);
        List<byte[]> out = new ArrayList<>();
        out.add(new byte[] {42});
        out.add(new byte[300]);
        byte[] random = new byte[2000];
        r.nextBytes(random);
        out.add(random);
        StringBuilder text = new StringBuilder();
        String[] words = {"Amiga ", "Paula ", "Denise ", "Agnus ", "copper ", "blitter ", "68000 ", "\n"};
        while (text.length() < 20000) {
            text.append(words[r.nextInt(words.length)]);
        }
        out.add(text.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        byte[] pattern = new byte[9000];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = (byte) (i % 7 == 0 ? r.nextInt(256) : i / 300);
        }
        out.add(pattern);
        byte[] big = new byte[100_000];                    // plus grand que les fenêtres de 32 et 64 Ko
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (r.nextInt(8) == 0 ? r.nextInt(256) : big[Math.max(0, i - 1 - r.nextInt(40_000))]);
        }
        out.add(big);
        return out;
    }

    // ------------------------------------------------------------------ recherche de copies

    /** Plus longue copie de {@code data[at, …)} trouvée {@code d} octets plus tôt, {@code 1 <= d <= maxDist}. */
    private static int[] longestBefore(byte[] data, int at, int maxDist, int maxLen) {
        int bestLen = 0;
        int bestDist = 0;
        for (int d = 1; d <= maxDist && d <= at; d++) {
            int n = 0;
            while (n < maxLen && at + n < data.length && data[at + n] == data[at + n - d]) {
                n++;
            }
            if (n > bestLen) {
                bestLen = n;
                bestDist = d;
            }
        }
        return new int[] {bestLen, bestDist};
    }

    /** Pour les formats lus à rebours : copie de {@code data[at-n, at)} prise {@code d} octets plus loin. */
    private static int[] longestAfter(byte[] data, int at, int maxDist, int maxLen) {
        int bestLen = 0;
        int bestDist = 0;
        for (int d = 1; d <= maxDist && at + d <= data.length; d++) {
            int n = 0;
            while (n < maxLen && at - 1 - n >= 0 && data[at - 1 - n] == data[at - 1 - n + d]) {
                n++;
            }
            if (n > bestLen) {
                bestLen = n;
                bestDist = d;
            }
        }
        return new int[] {bestLen, bestDist};
    }

    // ------------------------------------------------------------------ LZH (LHA, =SB=)

    /** Écrivain de bits, poids fort d'abord. */
    private static final class MsbBits {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        int acc;
        int n;

        void put(int value, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                acc = acc << 1 | value >>> i & 1;
                if (++n == 8) {
                    out.write(acc);
                    acc = 0;
                    n = 0;
                }
            }
        }

        byte[] bytes() {
            if (n > 0) {
                out.write(acc << 8 - n);
                acc = 0;
                n = 0;
            }
            return out.toByteArray();
        }
    }

    /**
     * Flux LZH nu pour {@link Lzh#decode} : tables plates (littéraux et longueurs sur 9 bits,
     * classes de distance sur 5 bits), blocs d'au plus 16 384 symboles.
     */
    public static byte[] lzh(byte[] data, Lzh.Method m) {
        int window = 1 << m.dicbit;
        List<int[]> symbols = new ArrayList<>();             // {symbole, distance} ; distance -1 : littéral
        for (int at = 0; at < data.length; ) {
            int[] best = longestBefore(data, at, Math.min(window - 1, 4096), 256);
            if (best[0] >= 3) {
                symbols.add(new int[] {253 + best[0], best[1] - 1});
                at += best[0];
            } else {
                symbols.add(new int[] {data[at] & 0xFF, -1});
                at++;
            }
        }
        MsbBits w = new MsbBits();
        int pbit = m.np < 16 ? 4 : 5;
        for (int start = 0; start < symbols.size(); start += 16384) {
            int count = Math.min(16384, symbols.size() - start);
            w.put(count, 16);
            w.put(19, 5);                                    // arbre « pt » : 19 longueurs de 5
            for (int i = 0; i < 19; i++) {
                w.put(5, 3);
                if (i == 2) {
                    w.put(0, 2);                             // pas de zéros après le 3e
                }
            }
            w.put(510, 9);                                   // 510 codes de 9 bits : symbole 11 = 9 + 2
            for (int i = 0; i < 510; i++) {
                w.put(11, 5);
            }
            w.put(m.np, pbit);                               // np classes de distance de 5 bits
            for (int i = 0; i < m.np; i++) {
                w.put(5, 3);
            }
            for (int i = start; i < start + count; i++) {
                int[] s = symbols.get(i);
                w.put(s[0], 9);
                if (s[1] >= 0) {
                    int d = s[1];
                    int p = d == 0 ? 0 : 32 - Integer.numberOfLeadingZeros(d);
                    w.put(p, 5);
                    if (p > 1) {
                        w.put(d - (1 << p - 1), p - 1);
                    }
                }
            }
        }
        return w.bytes();
    }

    /** Fichier {@code =SB=} (en-tête de 12 octets et flux -lh6-). */
    public static byte[] sb(byte[] data) {
        byte[] s = lzh(data, Lzh.Method.LH6);
        byte[] f = new byte[12 + s.length];
        be32(f, 0, SbPack.MAGIC);
        be32(f, 4, data.length);
        be32(f, 8, s.length);
        System.arraycopy(s, 0, f, 12, s.length);
        return f;
    }

    // ------------------------------------------------------------------ flux à rebours

    /** Bits dans l'ordre de LECTURE d'un décodeur à rebours. */
    private static final class Bits {
        final List<Boolean> bits = new ArrayList<>();

        void put(int value, int n) {
            for (int i = n - 1; i >= 0; i--) {
                bits.add((value >>> i & 1) != 0);
            }
        }
    }

    /** ByteKiller : mots du flux dans l'ordre de la mémoire ; le premier lu (le dernier en mémoire) porte le marqueur. */
    private static int[] byteKillerWords(byte[] data) {
        Bits b = new Bits();
        int o = data.length;
        int lit = 0;                                         // littéraux en attente, de o+lit vers o
        while (o > 0) {
            int[] best = longestAfter(data, o, 4095, 256);
            int n = best[0];
            int d = best[1];
            boolean copy = n >= 2 && (n > 4 ? d < 4096 : n == 2 ? d < 256 : n == 3 ? d < 512 : d < 1024);
            if (!copy) {
                lit++;
                o--;
                if (lit == 264 || o == 0) {
                    flushLiterals(b, data, o, lit);
                    lit = 0;
                }
                continue;
            }
            if (lit > 0) {
                flushLiterals(b, data, o, lit);
                lit = 0;
            }
            if (n == 2) {
                b.put(0b01, 2);
                b.put(d, 8);
            } else if (n == 3 && d < 512) {
                b.put(0b100, 3);
                b.put(d, 9);
            } else if (n == 4 && d < 1024) {
                b.put(0b101, 3);
                b.put(d, 10);
            } else {
                b.put(0b110, 3);
                b.put(n - 1, 8);
                b.put(d, 12);
            }
            o -= n;
        }
        int m = b.bits.size() % 32;
        int words = b.bits.size() / 32 + 1;
        int[] w = new int[words];                            // w[0] : premier lu
        int at = 0;
        int first = 1 << m;
        for (int i = 0; i < m; i++) {
            first |= (b.bits.get(at++) ? 1 : 0) << i;
        }
        w[0] = first;
        for (int k = 1; k < words; k++) {
            int v = 0;
            for (int i = 0; i < 32; i++) {
                v |= (b.bits.get(at++) ? 1 : 0) << i;
            }
            w[k] = v;
        }
        int[] mem = new int[words];
        for (int k = 0; k < words; k++) {
            mem[words - 1 - k] = w[k];
        }
        return mem;
    }

    private static void flushLiterals(Bits b, byte[] data, int o, int lit) {
        // les littéraux s'écrivent de o+lit-1 vers o ; un code en prend 1 à 8 ou 9 à 264
        int top = o + lit;
        while (lit > 0) {
            int n = lit >= 9 ? Math.min(lit, 264) : Math.min(lit, 8);
            if (n >= 9) {
                b.put(0b111, 3);
                b.put(n - 9, 8);
            } else {
                b.put(0b00, 2);
                b.put(n - 1, 3);
            }
            for (int i = 0; i < n; i++) {
                b.put(data[--top] & 0xFF, 8);
            }
            lit -= n;
        }
    }

    /** ByteKiller à en-tête : taille packée, taille dépackée, somme, flux. */
    public static byte[] byteKiller(byte[] data) {
        int[] w = byteKillerWords(data);
        byte[] f = new byte[12 + w.length * 4];
        be32(f, 0, w.length * 4);
        be32(f, 4, data.length);
        int sum = 0;
        for (int i = 0; i < w.length; i++) {
            be32(f, 12 + i * 4, w[i]);
            sum ^= w[i];
        }
        be32(f, 8, sum);
        return f;
    }

    /** ByteKiller à taille en fin : flux puis taille dépackée. */
    public static byte[] byteKillerTrailer(byte[] data) {
        int[] w = byteKillerWords(data);
        byte[] f = new byte[w.length * 4 + 4];
        for (int i = 0; i < w.length; i++) {
            be32(f, i * 4, w[i]);
        }
        be32(f, w.length * 4, data.length);
        return f;
    }

    /** Fichier {@code PP20} ; largeurs d'efficacité 9, 10, 11, 12. */
    public static byte[] powerPacker(byte[] data) {
        int[] width = {9, 10, 11, 12};
        Bits b = new Bits();
        int o = data.length;
        while (o > 0) {
            int[] best = longestAfter(data, o, 4096, 255);
            if (!usable(best, width)) {
                int lit = 0;                                 // série de littéraux, jusqu'à une copie ou la fin
                while (o - lit > 0 && (lit == 0 || !usable(longestAfter(data, o - lit, 4096, 255), width))) {
                    lit++;
                }
                b.put(0, 1);
                int rest = lit - 1;
                while (rest >= 3) {
                    b.put(3, 2);
                    rest -= 3;
                }
                b.put(rest, 2);
                for (int i = 0; i < lit; i++) {
                    b.put(data[--o] & 0xFF, 8);
                }
                if (o == 0) {
                    break;
                }
                best = longestAfter(data, o, 4096, 255);
            } else {
                b.put(1, 1);
            }
            int n = best[0];
            int d = best[1] - 1;
            if (n <= 4 && d < 1 << width[n - 2]) {
                b.put(n - 2, 2);
                b.put(d, width[n - 2]);
            } else {
                n = Math.max(n, 5);
                b.put(3, 2);
                if (d < 128) {
                    b.put(0, 1);
                    b.put(d, 7);
                } else {
                    b.put(1, 1);
                    b.put(d, width[3]);
                }
                int rest = n - 5;
                while (rest >= 7) {
                    b.put(7, 3);
                    rest -= 7;
                }
                b.put(rest, 3);
            }
            o -= n;
        }
        int skip = (32 - b.bits.size() % 32) % 32;
        List<Boolean> all = new ArrayList<>();
        for (int i = 0; i < skip; i++) {
            all.add(false);
        }
        all.addAll(b.bits);
        int words = all.size() / 32;
        byte[] f = new byte[8 + words * 4 + 4];
        be32(f, 0, PowerPacker.MAGIC);
        for (int i = 0; i < 4; i++) {
            f[4 + i] = (byte) width[i];
        }
        for (int k = 0; k < words; k++) {                    // le mot k lu est à la place words-1-k
            int v = 0;
            for (int i = 0; i < 32; i++) {
                v |= (all.get(k * 32 + i) ? 1 : 0) << i;
            }
            be32(f, 8 + (words - 1 - k) * 4, v);
        }
        be32(f, f.length - 4, data.length << 8 | skip);
        return f;
    }

    /** Une copie PowerPacker est-elle codable ? (2 à 4 octets selon la largeur, 5 et plus jusqu'à 4096). */
    private static boolean usable(int[] best, int[] width) {
        int n = best[0];
        int d = best[1] - 1;
        if (n < 2) {
            return false;
        }
        return n >= 5 || d < 1 << width[n - 2];
    }

    // ------------------------------------------------------------------ Crunch-Mania CrM!

    /** Valeur de {@code getBits(n)} de Crunch-Mania : bit de poids faible lu d'abord. */
    private static void lsb(Bits b, int value, int n) {
        for (int i = 0; i < n; i++) {
            b.bits.add((value >>> i & 1) != 0);
        }
    }

    /**
     * Fichier {@code CrM!} (« FastDecruncher ») : littéraux, séries de littéraux (code spécial de
     * longueur 22) et copies dans les trois classes de distance.
     */
    public static byte[] crunchManiaFast(byte[] data) {
        Bits b = new Bits();
        int o = data.length;
        while (o > 0) {
            int[] best = longestAfter(data, o, 0x220 + 16383, 278);
            int n = best[0];
            int d = best[1];
            if (n < 2) {
                int run = 0;                                     // littéraux jusqu'à la prochaine copie
                while (o - run > 0 && run < 16398 && longestAfter(data, o - run, 0x220 + 16383, 278)[0] < 2) {
                    run++;
                }
                if (run >= 15) {
                    b.put(0, 1);
                    b.put(0b110, 3);
                    lsb(b, 15, 4);                               // longueur 22 : série de littéraux
                    if (run <= 46) {
                        b.put(1, 1);
                        lsb(b, run - 15, 5);
                    } else {
                        b.put(0, 1);
                        lsb(b, run - 15, 14);
                    }
                    for (int i = 0; i < run; i++) {
                        lsb(b, data[--o] & 0xFF, 8);
                    }
                } else {
                    b.put(1, 1);
                    lsb(b, data[--o] & 0xFF, 8);
                }
                continue;
            }
            b.put(0, 1);
            if (n <= 3) {
                b.put(0, 1);
                lsb(b, n - 2, 1);
            } else if (n <= 7) {
                b.put(0b10, 2);
                lsb(b, n - 4, 2);
            } else if (n <= 22) {
                b.put(0b110, 3);
                lsb(b, n - 8, 4);
            } else {
                b.put(0b111, 3);
                lsb(b, n - 23, 8);
            }
            if (d < 32) {
                b.put(0b10, 2);
                lsb(b, d, 5);
            } else if (d < 32 + 512) {
                b.put(0, 1);
                lsb(b, d - 32, 9);
            } else {
                b.put(0b11, 2);
                lsb(b, d - 0x220, 14);
            }
            o -= n;
        }
        // mot 0 (avant le mot final) : ses `first` bits du HAUT sont lus en premier ; puis des mots entiers
        int total = b.bits.size();
        int first = total % 16 == 0 ? 16 : total % 16;
        int words = 1 + (total - first + 15) / 16;
        int[] w = new int[Math.max(words, 2)];
        int at = 0;
        for (int j = 0; j < first; j++) {
            w[0] |= (b.bits.get(at++) ? 1 : 0) << 16 - first + j;
        }
        for (int k = 1; k < words; k++) {
            for (int j = 0; j < 16 && at < total; j++) {
                w[k] |= (b.bits.get(at++) ? 1 : 0) << j;
            }
        }
        int count = w.length;                                    // au moins deux mots : le décodeur en charge deux
        byte[] f = new byte[CrunchMania.HEADER + count * 2 + 2];
        be32(f, 0, CrunchMania.MAGIC_FAST);
        be32(f, 6, data.length);
        be32(f, 10, count * 2 + 2);
        for (int k = 0; k < count; k++) {                        // le mot k lu est à la place count-1-k
            int pos = CrunchMania.HEADER + (count - 1 - k) * 2;
            f[pos] = (byte) (w[k] >> 8);
            f[pos + 1] = (byte) w[k];
        }
        f[f.length - 2] = 0;
        f[f.length - 1] = (byte) first;
        return f;
    }

    // ------------------------------------------------------------------ TPWM

    /** Fichier TPWM. */
    public static byte[] tpwm(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] head = new byte[8];
        be32(head, 0, Tpwm.MAGIC);
        be32(head, 4, data.length);
        out.writeBytes(head);
        int at = 0;
        while (at < data.length) {
            int ctrl = 0;
            ByteArrayOutputStream group = new ByteArrayOutputStream();
            for (int k = 0; k < 8 && at < data.length; k++) {
                int[] best = longestBefore(data, at, 4095, 18);
                if (best[0] >= 3) {
                    ctrl |= 0x80 >> k;
                    group.write((best[1] >> 4 & 0xF0) | best[0] - 3);
                    group.write(best[1] & 0xFF);
                    at += best[0];
                } else {
                    group.write(data[at++]);
                }
            }
            out.write(ctrl);
            out.writeBytes(group.toByteArray());
        }
        return out.toByteArray();
    }

    static void be32(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 24);
        b[o + 1] = (byte) (v >> 16);
        b[o + 2] = (byte) (v >> 8);
        b[o + 3] = (byte) v;
    }
}
