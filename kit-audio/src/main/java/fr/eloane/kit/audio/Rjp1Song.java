package fr.eloane.kit.audio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Un morceau au format RJP1 (lecteur de Richard Joseph) :
 * la partition ({@code .sng}, signature {@code RJP1SMOD}) et ses échantillons ({@code .ins},
 * signature {@code RJP1}), joué par {@link Rjp1}.
 *
 * <p>Le {@code .sng} : la signature puis 7 blocs (taille en long, puis contenu) : instruments
 * (32 octets), enveloppes (6 octets), sous-morceaux (4 octets, une séquence par voie), table des
 * séquences et table des motifs (longs, décalages dans les blocs 6 et 7), séquences, motifs. Le
 * {@code .ins} : la signature puis les échantillons bruts ; toutes les positions qui y renvoient
 * comptent à partir de l'octet 4.
 */
public final class Rjp1Song {

    /**
     * Un instrument (bloc 1). Positions dans le {@code .ins} déjà décalées de 4 (indices directs dans
     * {@link #samples}), longueurs en octets.
     *
     * @param sample       début de l'échantillon
     * @param vibrato      table de vibrato, -1 sans
     * @param tremolo      table de trémolo, -1 sans
     * @param envelope     numéro de l'enveloppe (bloc 2)
     * @param volume       volume de l'instrument, 0 à 64
     * @param start        début de la première lecture, en octets depuis {@code sample}
     * @param length       longueur de la première lecture, en octets
     * @param loopStart    début de la boucle, en octets depuis {@code sample}
     * @param loopLength   longueur de la boucle, en octets (2 : pas de boucle)
     * @param vibratoLoop  retour de la table de vibrato, en octets
     * @param vibratoLength longueur de la table de vibrato, en octets
     * @param tremoloLoop  retour de la table de trémolo, en octets
     * @param tremoloLength longueur de la table de trémolo, en octets
     */
    public record Instrument(int sample, int vibrato, int tremolo, int envelope, int volume, int start, int length,
                             int loopStart, int loopLength, int vibratoLoop, int vibratoLength,
                             int tremoloLoop, int tremoloLength) {
    }

    /** Une enveloppe de volume (bloc 2) : départ, sommet et durée de l'attaque, maintien et durée de la chute, durée du relâchement. */
    public record Envelope(int startVolume, int peak, int attack, int sustain, int decay, int release) {
    }

    final Instrument[] instruments;
    final Envelope[] envelopes;
    final int[][] subsongs;
    final int[] sequences;
    final int[] patterns;
    final byte[] sequenceData;
    final byte[] patternData;
    /** Les échantillons ({@code .ins} entier, copié : le lecteur y écrit comme celui d'origine). */
    final byte[] samples;

    private Rjp1Song(Instrument[] instruments, Envelope[] envelopes, int[][] subsongs, int[] sequences, int[] patterns,
                     byte[] sequenceData, byte[] patternData, byte[] samples) {
        this.instruments = instruments;
        this.envelopes = envelopes;
        this.subsongs = subsongs;
        this.sequences = sequences;
        this.patterns = patterns;
        this.sequenceData = sequenceData;
        this.patternData = patternData;
        this.samples = samples;
    }

    /** Vrai si {@code d} commence par la signature d'un {@code .sng} RJP1. */
    public static boolean isSong(byte[] d) {
        return d != null && d.length >= 8 && new String(d, 0, 8, StandardCharsets.ISO_8859_1).equals("RJP1SMOD");
    }

    /** Vrai si {@code d} commence par la signature d'un {@code .ins} RJP1. */
    public static boolean isSamples(byte[] d) {
        return d != null && d.length >= 4 && new String(d, 0, 4, StandardCharsets.ISO_8859_1).equals("RJP1");
    }

    /**
     * Lit une partition et ses échantillons.
     *
     * @throws IOException si l'un des deux n'est pas au format RJP1 ou si une position sort du fichier
     */
    public static Rjp1Song read(byte[] sng, byte[] ins) throws IOException {
        if (!isSong(sng)) {
            throw new IOException("pas une partition RJP1 (RJP1SMOD)");
        }
        if (!isSamples(ins)) {
            throw new IOException("pas des échantillons RJP1");
        }
        byte[][] blocks = new byte[7][];
        int p = 8;
        for (int i = 0; i < 7; i++) {
            if (p + 4 > sng.length) {
                throw new IOException("partition RJP1 tronquée (bloc " + (i + 1) + ")");
            }
            int size = u32(sng, p);
            p += 4;
            if (size < 0 || p + size > sng.length) {
                throw new IOException("partition RJP1 tronquée (bloc " + (i + 1) + ")");
            }
            blocks[i] = Arrays.copyOfRange(sng, p, p + size);
            p += size;
        }
        byte[] samples = ins.clone();

        byte[] b = blocks[0];
        Instrument[] instruments = new Instrument[b.length / 32];
        for (int i = 0; i < instruments.length; i++) {
            int o = i * 32;
            int vib = u32(b, o + 4);
            int trem = u32(b, o + 8);
            instruments[i] = new Instrument(4 + u32(b, o), vib == 0 ? -1 : 4 + vib, trem == 0 ? -1 : 4 + trem,
                    u16(b, o + 12) / 6, u16(b, o + 14), 2 * u16(b, o + 16), 2 * u16(b, o + 18),
                    2 * u16(b, o + 20), 2 * u16(b, o + 22), 2 * u16(b, o + 24), 2 * u16(b, o + 26),
                    2 * u16(b, o + 28), 2 * u16(b, o + 30));
            Instrument in = instruments[i];
            if (in.sample() > samples.length || in.vibrato() >= samples.length || in.tremolo() >= samples.length) {
                throw new IOException("instrument RJP1 " + i + " hors des échantillons");
            }
        }
        b = blocks[1];
        Envelope[] envelopes = new Envelope[b.length / 6];
        for (int i = 0; i < envelopes.length; i++) {
            int o = i * 6;
            envelopes[i] = new Envelope(b[o] & 0xFF, b[o + 1] & 0xFF, b[o + 2] & 0xFF, b[o + 3] & 0xFF,
                    b[o + 4] & 0xFF, b[o + 5] & 0xFF);
        }
        b = blocks[2];
        int[][] subsongs = new int[b.length / 4][4];
        for (int i = 0; i < subsongs.length; i++) {
            for (int c = 0; c < 4; c++) {
                subsongs[i][c] = b[i * 4 + c] & 0xFF;
            }
        }
        int[] sequences = longs(blocks[3], blocks[5].length, "séquence");
        int[] patterns = longs(blocks[4], blocks[6].length, "motif");
        return new Rjp1Song(instruments, envelopes, subsongs, sequences, patterns, blocks[5], blocks[6], samples);
    }

    /** Nombre de sous-morceaux. */
    public int subsongCount() {
        return subsongs.length;
    }

    /** Nombre d'instruments. */
    public int instrumentCount() {
        return instruments.length;
    }

    /** Nombre d'entrées de la table des motifs (motifs joués par la musique ou en bruitage). */
    public int patternCount() {
        return patterns.length;
    }

    /** L'instrument {@code n}. */
    public Instrument instrument(int n) {
        return instruments[n];
    }

    /** Les séquences du sous-morceau {@code n}, une par voie (0 : voie laissée telle quelle). */
    public int[] subsong(int n) {
        return subsongs[n].clone();
    }

    private static int[] longs(byte[] b, int limit, String what) throws IOException {
        int[] t = new int[b.length / 4];
        for (int i = 0; i < t.length; i++) {
            t[i] = u32(b, i * 4);
            if (t[i] < 0 || t[i] > limit) {
                throw new IOException(what + " RJP1 " + i + " hors de son bloc");
            }
        }
        return t;
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) << 8 | (b[o + 1] & 0xFF);
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF);
    }
}
