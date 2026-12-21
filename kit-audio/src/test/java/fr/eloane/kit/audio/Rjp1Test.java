package fr.eloane.kit.audio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Morceaux RJP1 synthétiques, construits ici : aucune donnée de jeu. */
class Rjp1Test {

    /** Échantillons : 16 octets de silence (instrument 0), puis 64 octets de son (instrument 1). */
    static byte[] ins() {
        byte[] d = new byte[4 + 16 + 64];
        System.arraycopy("RJP1".getBytes(StandardCharsets.ISO_8859_1), 0, d, 0, 4);
        for (int i = 0; i < 64; i++) {
            d[4 + 16 + i] = (byte) (i % 2 == 0 ? 100 : -100);
        }
        return d;
    }

    /**
     * Partition : instrument 1 (son de 64 octets, boucle sur les 32 derniers, enveloppe 0 : attaque de
     * 0 à 64 en 2 images, maintien 64), sous-morceau 0 : séquence 1 sur la voie 0. Séquence 1 : motif 1
     * puis fin. Motif 1 : durée 2, instrument 1, note 0 (période 453), attente, fin. Motif 2 (bruitage) :
     * durée 1, instrument 1, note 54 (période 135), fin.
     */
    static byte[] sng() throws IOException {
        ByteArrayOutputStream inst = new ByteArrayOutputStream();
        inst.write(new byte[32]); // instrument 0
        inst.write(be32(16));     // échantillon
        inst.write(be32(0));
        inst.write(be32(0));
        inst.write(be16(0));      // enveloppe 0
        inst.write(be16(64));     // volume
        inst.write(be16(0));      // départ
        inst.write(be16(32));     // première lecture : 32 mots
        inst.write(be16(16));     // boucle : à 16 mots
        inst.write(be16(16));     // sur 16 mots
        inst.write(new byte[8]);
        byte[] env = {0, 64, 2, 64, 0, 4};
        byte[] subsongs = {1, 0, 0, 0};
        byte[] seqData = {1, 0, 0};
        byte[] patData = {(byte) 0x83, 2, (byte) 0x84, 1, 0, (byte) 0x87, (byte) 0x80,
            (byte) 0x83, 1, (byte) 0x84, 1, 54, (byte) 0x80};
        ByteArrayOutputStream seqTable = new ByteArrayOutputStream();
        seqTable.write(be32(0));
        seqTable.write(be32(0));
        ByteArrayOutputStream patTable = new ByteArrayOutputStream();
        patTable.write(be32(0));
        patTable.write(be32(0));
        patTable.write(be32(7));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("RJP1SMOD".getBytes(StandardCharsets.ISO_8859_1));
        for (byte[] b : new byte[][] {inst.toByteArray(), env, subsongs, seqTable.toByteArray(),
            patTable.toByteArray(), seqData, patData}) {
            out.write(be32(b.length));
            out.write(b);
        }
        return out.toByteArray();
    }

    @Test
    void readsTheSong() throws IOException {
        Rjp1Song s = Rjp1Song.read(sng(), ins());
        assertEquals(2, s.instrumentCount());
        assertEquals(1, s.subsongCount());
        assertEquals(3, s.patternCount());
        Rjp1Song.Instrument in = s.instrument(1);
        assertEquals(4 + 16, in.sample());
        assertEquals(64, in.length());
        assertEquals(32, in.loopStart());
        assertEquals(-1, in.vibrato());
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IOException.class, () -> Rjp1Song.read(new byte[64], ins()));
        assertThrows(IOException.class, () -> Rjp1Song.read(sng(), new byte[8]));
        byte[] cut = java.util.Arrays.copyOf(new byte[0], 0);
        assertThrows(IOException.class, () -> Rjp1Song.read(cut, ins()));
    }

    @Test
    void noteStartsOneFrameAfterItsStep() throws IOException {
        Paula p = new Paula(44100);
        Rjp1 music = Rjp1.of(sng(), ins(), p);
        music.play(0, false);
        Paula.Channel ch = p.channel(0);

        music.tick(); // image 1 : pas du séquenceur, voie coupée, volume de départ de l'enveloppe
        assertFalse(ch.playing());
        assertEquals(453, ch.period());
        assertEquals(0, ch.volume());

        music.tick(); // image 2 : la voie repart
        assertTrue(ch.playing());
        assertEquals(32, ch.volume());

        music.tick(); // image 3 : sommet de l'attaque
        assertEquals(64, ch.volume());
        music.tick();
        assertEquals(64, ch.volume(), "maintien");
        assertTrue(music.active(0));
    }

    @Test
    void noteLastsSpeedTimesDuration() throws IOException {
        Paula p = new Paula(44100);
        Rjp1 music = Rjp1.of(sng(), ins(), p);
        music.play(0, false);
        // note (2 pas de 6 images), attente (2 pas), puis fin de la séquence
        for (int i = 0; i < 24; i++) {
            music.tick();
            assertTrue(music.active(0), "image " + (i + 1));
        }
        music.tick();
        assertFalse(music.active(0));
        assertTrue(p.channel(0).playing(), "la voie garde sa boucle");
    }

    @Test
    void soundTakesTheChannelThenGivesItBack() throws IOException {
        Paula p = new Paula(44100);
        Rjp1 music = Rjp1.of(sng(), ins(), p);
        music.play(0, false);
        music.tick();
        music.tick();
        music.sound(0, 2);
        assertTrue(music.sounding(0));
        music.tick(); // le bruitage part : sa note coupe la voie
        assertEquals(135, p.channel(0).period());
        for (int i = 0; i < 6; i++) {
            music.tick();
        }
        assertFalse(music.sounding(0), "$80 termine le bruitage");
        assertTrue(music.active(0), "la musique a continué en silence");
    }

    @Test
    void fadeInRaisesTheVolumeEveryFourFrames() throws IOException {
        Paula p = new Paula(44100);
        Rjp1 music = Rjp1.of(sng(), ins(), p);
        music.play(0, true);
        assertEquals(0, music.fadeVolume(0));
        for (int i = 0; i < 8; i++) {
            music.tick();
        }
        assertEquals(2, music.fadeVolume(0));
        music.fullVolume();
        assertEquals(64, music.fadeVolume(3));
    }

    private static byte[] be32(int v) {
        return new byte[] {(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    private static byte[] be16(int v) {
        return new byte[] {(byte) (v >>> 8), (byte) v};
    }
}
