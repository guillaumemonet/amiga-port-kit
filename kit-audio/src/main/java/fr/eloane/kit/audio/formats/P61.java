package fr.eloane.kit.audio.formats;

import fr.eloane.kit.audio.Module;

import java.io.IOException;

/**
 * The Player 6.1A (Jarno Paananen) → module ProTracker « M.K. ». Écrit
 * d'après la description publique du format, celle de l'outil
 * <a href="https://github.com/howprice/p61aconv">p61aconv</a> de Howard Price (licence MIT), sans rien
 * emprunter au lecteur d'origine.
 *
 * <pre>
 *   ['P61A']                signature facultative
 *   WORD  début des échantillons, depuis l'en-tête (après la signature)
 *   BYTE  nombre de motifs
 *   BYTE  nombre d'instruments ; bit 7 : échantillons en delta ; bit 6 : empaquetés sur 4 bits
 *   [LONG taille décompressée, si le bit 6 est mis]
 *   6 octets par instrument : longueur en mots, finetune et compression, volume,
 *                             début de boucle en mots (0xffff : sans boucle)
 *   4 WORD par motif : début de chaque piste
 *   positions, terminées par 0xff, puis les pistes, puis les échantillons
 * </pre>
 *
 * <p>Les instruments empaquetés sur 4 bits (compression destructive, rare) restent muets.
 */
public final class P61 {

    private P61() {
    }

    /** Périodes sans finetune sur cinq octaves (les notes P61A partent de l'octave 1). */
    private static final int[] PERIODS = {
        1712, 1616, 1525, 1440, 1357, 1281, 1209, 1141, 1077, 1017, 961, 907,
        856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453,
        428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226,
        214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113,
        107, 101, 95, 90, 85, 80, 76, 71, 67, 64, 60, 57,
    };

    private static final int NO_NOTE = -1;

    /** Le module joué par le lecteur du kit. */
    public static Module module(byte[] data) throws IOException {
        return Module.read(toMod(data, ""));
    }

    /** Le fichier MOD équivalent. */
    public static byte[] toMod(byte[] data, String title) throws IOException {
        try {
            return convert(data, title);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("P61A : fichier tronqué ou illisible", e);
        }
    }

    private static byte[] convert(byte[] data, String title) throws IOException {
        int at = 0;
        if (data.length >= 4 && data[0] == 'P' && data[1] == '6' && data[2] == '1' && data[3] == 'A') {
            at = 4;
        }
        int sampleDataOffset = at + ModWriter.u16(data, at); // compté depuis l'en-tête, après la signature
        int patternCount = data[at + 2] & 0xFF;
        int raw = data[at + 3] & 0xFF;
        at += 4;
        boolean packed = (raw & 0x40) != 0, delta = (raw & 0x80) != 0;
        int sampleCount = raw & 0x3F;
        if (packed) {
            at += 4; // taille décompressée
        }
        if (patternCount == 0 || patternCount > 128 || sampleCount == 0 || sampleCount > 31) {
            throw new IOException("P61A : " + patternCount + " motif(s) et " + sampleCount + " instrument(s)");
        }
        int[] length = new int[sampleCount], repeat = new int[sampleCount];
        boolean[] packedSample = new boolean[sampleCount];
        ModWriter out = new ModWriter(title);
        for (int i = 0; i < sampleCount; i++) {
            length[i] = ModWriter.u16(data, at);
            int ft = data[at + 2] & 0xFF, volume = data[at + 3] & 0xFF;
            repeat[i] = ModWriter.u16(data, at + 4);
            packedSample[i] = (ft & 0x80) != 0;
            at += 6;
            if (repeat[i] != 0xFFFF) {
                out.sample(length[i], ft & 0x0F, Math.min(64, volume), repeat[i], length[i] - repeat[i]);
            } else {
                out.sample(length[i], ft & 0x0F, Math.min(64, volume), 0, 1);
            }
        }
        int[][] tracks = new int[patternCount][4];
        for (int p = 0; p < patternCount; p++) {
            for (int c = 0; c < 4; c++) {
                tracks[p][c] = ModWriter.u16(data, at);
                at += 2;
            }
        }
        int start = at;
        while (at < data.length && (data[at] & 0xFF) != 0xFF) {
            at++;
        }
        if (at >= data.length) {
            throw new IOException("P61A : positions sans fin");
        }
        int[] order = new int[at - start];
        for (int i = 0; i < order.length; i++) {
            order[i] = data[start + i] & 0xFF;
        }
        at++;
        if (sampleDataOffset < at || sampleDataOffset > data.length) {
            throw new IOException("P61A : échantillons à " + sampleDataOffset + ", hors du fichier");
        }
        byte[] patternData = java.util.Arrays.copyOfRange(data, at, sampleDataOffset);
        out.order(order);
        for (int p = 0; p < patternCount; p++) {
            pattern(patternData, tracks[p], out);
        }
        int s = sampleDataOffset;
        for (int i = 0; i < sampleCount; i++) {
            int bytes = length[i] * 2;
            if (packedSample[i]) {
                out.bytes(new byte[bytes]);
                s += length[i];
                continue;
            }
            if (s + bytes > data.length) {
                throw new IOException("P61A : instrument " + (i + 1) + " au-delà du fichier");
            }
            byte[] pcm = java.util.Arrays.copyOfRange(data, s, s + bytes);
            if (delta) {
                byte previous = 0;
                for (int b = 0; b < bytes; b++) {
                    previous = (byte) (previous - pcm[b]);
                    pcm[b] = previous;
                }
            }
            out.bytes(pcm);
            s += bytes;
        }
        return out.toByteArray();
    }

    /** État d'une piste pendant le décodage : il porte les répétitions. */
    private static final class Track {
        int at, sample, note = NO_NOTE, effect, emptyRows, repeatRows, repeatChunks, afterRepeat;
    }

    private static void pattern(byte[] data, int[] offsets, ModWriter out) throws IOException {
        Track[] tracks = new Track[4];
        for (int c = 0; c < 4; c++) {
            tracks[c] = new Track();
            tracks[c].at = offsets[c];
        }
        int maxRow = 64, row = 0;
        for (; row < maxRow; row++) {
            for (int c = 0; c < 4; c++) {
                Track t = tracks[c];
                maxRow = stepRow(data, t, maxRow, row);
                out.cell(t.note == NO_NOTE ? 0 : PERIODS[t.note], t.sample, t.effect);
            }
        }
        for (; row < 64; row++) { // un saut de motif le raccourcit : le reste est vide
            for (int c = 0; c < 4; c++) {
                out.cell(0, 0, 0);
            }
        }
    }

    /** Avance une piste d'une ligne ; renvoie la ligne de fin du motif. */
    private static int stepRow(byte[] data, Track t, int maxRow, int row) throws IOException {
        for (int guard = 0; guard < 1024; guard++) {
            long r = chunk(data, t, maxRow, row);
            if ((r >>> 32) != 0) {
                return (int) r;
            }
            maxRow = (int) r;
        }
        throw new IOException("P61A : piste sans fin à la ligne " + row);
    }

    private static void silent(Track t) {
        t.note = NO_NOTE;
        t.sample = 0;
        t.effect = 0;
    }

    /** Un morceau du flux ; renvoie (ligne produite ? 1 : 0) << 32 | ligne de fin. */
    private static long chunk(byte[] data, Track t, int maxRow, int row) {
        long done = 1L << 32;
        if (t.emptyRows > 0) {
            silent(t);
            t.emptyRows--;
            return done | maxRow;
        }
        if (t.repeatRows > 0) {
            t.repeatRows--; // note, instrument et effet restent
            return done | maxRow;
        }
        if (t.at < 0 || t.at >= data.length || need(data, t.at) > data.length - t.at) {
            t.at = data.length; // la piste n'a plus rien à dire : le reste est silencieux
            silent(t);
            return done | maxRow;
        }
        int c0 = data[t.at++] & 0xFF;
        int note = 0, sample = 0, effect = 0;
        if ((c0 & 0x7F) == 0x7F) {
            note = 0; // case vide
        } else if ((c0 & 0x78) == 0x70) { // note et instrument : o1110nnn nnnsssss
            int c1 = data[t.at++] & 0xFF;
            note = ((c0 & 0x07) << 3) | (c1 >> 5);
            sample = c1 & 0x1F;
        } else if ((c0 & 0x70) == 0x60) { // effet seul : o110cccc bbbbbbbb
            int c1 = data[t.at++] & 0xFF;
            effect = effect(((c0 & 0x0F) << 8) | c1);
        } else { // note, instrument, effet : onnnnnns sssscccc bbbbbbbb
            int c1 = data[t.at++] & 0xFF, c2 = data[t.at++] & 0xFF;
            note = (c0 >> 1) & 0x3F;
            sample = ((c0 & 1) << 4) | ((c1 >> 4) & 0x0F);
            effect = effect(((c1 & 0x0F) << 8) | c2);
        }
        t.note = note >= 1 ? note - 1 + 12 : NO_NOTE;
        t.sample = sample;
        t.effect = effect;
        if ((t.effect & 0xF00) == 0xD00) {
            return done | row; // saut de motif : plus rien au-delà
        }
        if ((c0 & 0x80) != 0) {
            int compression = data[t.at++] & 0xFF;
            int type = compression & 0xC0, count = compression & 0x3F;
            if (type == 0x00) {
                t.emptyRows = count;
            } else if (type == 0x80) {
                t.repeatRows = count;
            } else { // retour en arrière, pour rejouer des morceaux déjà lus
                t.repeatChunks = count + 1;
                int distance;
                if (type == 0x40) {
                    distance = data[t.at++] & 0xFF;
                } else {
                    int high = data[t.at++] & 0xFF, low = data[t.at++] & 0xFF;
                    distance = (high << 8) | low;
                }
                t.afterRepeat = t.at;
                t.at -= distance;
                return maxRow; // la case n'était qu'une porteuse : on relit
            }
        }
        if (t.repeatChunks > 0 && --t.repeatChunks == 0) {
            t.at = t.afterRepeat;
        }
        return done | maxRow;
    }

    private static int need(byte[] data, int at) {
        int c0 = data[at] & 0xFF;
        if ((c0 & 0x7F) == 0x7F) {
            return 1;
        }
        return (c0 & 0x78) == 0x70 || (c0 & 0x70) == 0x60 ? 2 : 3;
    }

    /** Effet P61A → ProTracker : 8xy est l'arpège 0xy ; un glissement de volume négatif monte. */
    private static int effect(int e) {
        int command = (e >> 8) & 0xF;
        return switch (command) {
            case 0x0 -> 0;
            case 0x8 -> e & 0xFF;
            case 0x5, 0x6, 0xA -> {
                byte v = (byte) e;
                yield v >= 0 ? e : (e & 0xF00) | (((-v) << 4) & 0xF0);
            }
            default -> e;
        };
    }
}
