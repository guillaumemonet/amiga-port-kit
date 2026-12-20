package fr.eloane.kit.audio.formats;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Écrit un module ProTracker « M.K. » (4 voies, 31 instruments, 64 lignes par motif) : ce que
 * produisent tous les convertisseurs de ce paquet.
 */
final class ModWriter {

    /** Périodes ProTracker des notes 1 à 36 (do-1 à si-3), sans finetune. */
    static final int[] PERIODS = {856, 808, 762, 720, 678, 640, 604, 570, 538, 508, 480, 453,
        428, 404, 381, 360, 339, 320, 302, 285, 269, 254, 240, 226,
        214, 202, 190, 180, 170, 160, 151, 143, 135, 127, 120, 113};

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private int samples;

    ModWriter(String title) {
        byte[] t = title == null ? new byte[0] : title.getBytes(StandardCharsets.ISO_8859_1);
        byte[] name = new byte[20];
        System.arraycopy(t, 0, name, 0, Math.min(20, t.length));
        out.writeBytes(name);
    }

    /** Un instrument : longueur, début et longueur de boucle en mots ({@code repLen} 1 : sans boucle). */
    ModWriter sample(int lengthWords, int finetune, int volume, int repStartWords, int repLenWords) {
        out.writeBytes(new byte[22]);
        word(lengthWords);
        out.write(finetune);
        out.write(volume);
        word(repStartWords);
        word(repLenWords);
        samples++;
        return this;
    }

    /** Complète à 31 instruments vides, puis la liste des positions et la signature. */
    ModWriter order(int[] positions) {
        while (samples < 31) {
            sample(0, 0, 0, 0, 1);
        }
        out.write(positions.length);
        out.write(127);
        for (int i = 0; i < 128; i++) {
            out.write(i < positions.length ? positions[i] : 0);
        }
        out.writeBytes("M.K.".getBytes(StandardCharsets.ISO_8859_1));
        return this;
    }

    /** Une case : période, instrument (1 à 31, 0 : aucun), effet sur 12 bits (commande, paramètre). */
    ModWriter cell(int period, int instrument, int effect) {
        out.write((instrument & 0x10) | ((period >> 8) & 0x0F));
        out.write(period & 0xFF);
        out.write(((instrument & 0x0F) << 4) | ((effect >> 8) & 0x0F));
        out.write(effect & 0xFF);
        return this;
    }

    /** Octets bruts (cases déjà codées, échantillons). */
    ModWriter bytes(byte[] b, int offset, int length) {
        out.write(b, offset, length);
        return this;
    }

    ModWriter bytes(byte[] b) {
        return bytes(b, 0, b.length);
    }

    private void word(int v) {
        out.write((v >> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    byte[] toByteArray() {
        return out.toByteArray();
    }

    static int u8(byte[] d, int o) {
        return d[o] & 0xFF;
    }

    static int u16(byte[] d, int o) {
        return (d[o] & 0xFF) << 8 | (d[o + 1] & 0xFF);
    }

    /** Glissement de volume en octet signé (+ monte, - descend) → paramètre ProTracker {@code xy}. */
    static int signedSlide(int v) {
        int s = (byte) v;
        return s >= 0 ? (Math.min(15, s) << 4) : Math.min(15, -s);
    }
}
