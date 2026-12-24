package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ProTrackerTest {

    static final int RATE = 44100;

    /**
     * Un module M.K. synthétique : un instrument (carré de 32 octets en boucle, volume 64), un motif
     * de 64 lignes. {@code cells[row][ch]} : {période, instrument, effet (12 bits)} ou null.
     */
    static byte[] module(int[][][] cells, int... order) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes(new byte[20]);
        for (int i = 1; i <= 31; i++) {
            byte[] h = new byte[30];
            if (i == 1) {
                h[22] = 0; h[23] = 16;   // 16 mots
                h[25] = 64;              // volume
                h[26] = 0; h[27] = 0;    // boucle depuis 0
                h[28] = 0; h[29] = 16;   // sur 16 mots
            } else {
                h[29] = 1;
            }
            o.writeBytes(h);
        }
        o.write(order.length);
        o.write(127);
        int patterns = 0;
        for (int i = 0; i < 128; i++) {
            int p = i < order.length ? order[i] : 0;
            o.write(p);
            patterns = Math.max(patterns, p + 1);
        }
        o.writeBytes("M.K.".getBytes());
        for (int pat = 0; pat < patterns; pat++) {
            for (int row = 0; row < 64; row++) {
                for (int ch = 0; ch < 4; ch++) {
                    int[] c = pat == 0 && row < cells.length ? cells[row][ch] : null;
                    int period = c == null ? 0 : c[0], smp = c == null ? 0 : c[1], fx = c == null ? 0 : c[2];
                    o.write((smp & 0xf0) | (period >> 8));
                    o.write(period & 0xff);
                    o.write(((smp & 0x0f) << 4) | (fx >> 8));
                    o.write(fx & 0xff);
                }
            }
        }
        for (int i = 0; i < 32; i++) {
            o.write(i < 16 ? 100 : -100);
        }
        return o.toByteArray();
    }

    static int[][][] rows(int n) {
        return new int[n][4][];
    }

    static float[] render(Paula p, int frames) {
        float[] out = new float[frames * 2];
        p.mix(out, frames);
        return out;
    }

    static double energy(float[] out, int side) {
        double e = 0;
        for (int i = side; i < out.length; i += 2) {
            e += out[i] * out[i];
        }
        return e;
    }

    @Test
    void playsANoteOnItsChannel() throws IOException {
        int[][][] r = rows(1);
        r[0][1] = new int[] {428, 1, 0};
        Paula p = new Paula(RATE).crossfeed(0);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        float[] out = render(p, 4410);
        assertEquals(0, energy(out, 0));
        assertTrue(energy(out, 1) > 0);
        assertEquals(428, p.channel(1).period());
        assertEquals(64, p.channel(1).volume());
    }

    @Test
    void positionFollowsTheSong() throws IOException {
        // vitesse 6 : la ligne 0 est lue au premier pas, la ligne 63 au pas 378, puis on change de position
        Paula p = new Paula(RATE).crossfeed(0);
        ProTracker music = ProTracker.of(module(rows(1), 0, 0, 0), p).vblank(true);
        music.start();
        assertEquals(0, music.position());
        render(p, RATE * 377 / 50);
        assertEquals(0, music.position());
        render(p, RATE * 3 / 50);
        assertEquals(1, music.position());
    }

    @Test
    void readsTheSampleHeader() throws IOException {
        Module m = Module.read(module(rows(1), 0));
        assertEquals("M.K.", m.tag);
        assertEquals(16, m.samples[1].length);
        assertTrue(m.samples[1].loops());
        assertEquals(1, m.songLength);
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IOException.class, () -> Module.read(new byte[100]));
    }

    @Test
    void tempoSetsTheTickLength() throws IOException {
        // F7D (tempo 125) : 50 pas par seconde ; vitesse 1 : une ligne par pas ; ligne 63 : saut
        // de position. Avec un seul motif, le morceau repasse à la ligne 0 au bout de 64 pas.
        int[][][] r = rows(1);
        r[0][0] = new int[] {0, 0, 0xF01};
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        render(p, (int) (RATE * 63 / 50.0));
        assertEquals(0, music.loops());
        render(p, RATE * 3 / 50);
        assertEquals(1, music.loops());
    }

    @Test
    void vblankReplayerTakesEveryFxxAsASpeed() throws IOException {
        // F40 : tempo 64 en PT2.3 (64 lignes × 6 pas de 39 ms : 15 s le morceau) ; vitesse 64 pour
        // un lecteur VBlank (64 × 64 pas de 20 ms : 82 s).
        int[][][] r = rows(1);
        r[0][0] = new int[] {0, 0, 0xF40};
        Paula cia = new Paula(RATE), vbl = new Paula(RATE);
        ProTracker a = ProTracker.of(module(r, 0), cia), b = ProTracker.of(module(r, 0), vbl).vblank(true);
        a.start();
        b.start();
        for (int i = 0; i < 20; i++) {
            render(cia, RATE);
            render(vbl, RATE);
        }
        assertEquals(1, a.loops());
        assertEquals(0, b.loops());
    }

    @Test
    void volumeSlideFadesTheNote() throws IOException {
        int[][][] r = rows(2);
        r[0][0] = new int[] {428, 1, 0};
        r[1][0] = new int[] {0, 0, 0xA0F}; // -15 par pas (5 pas après le premier)
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        render(p, RATE * 6 / 50 + 10);    // ligne 0 jouée, ligne 1 lue
        assertEquals(64, p.channel(0).volume());
        render(p, RATE * 6 / 50);
        assertEquals(0, p.channel(0).volume());
    }

    @Test
    void positionJumpLoops() throws IOException {
        int[][][] r = rows(4);
        r[3][0] = new int[] {0, 0, 0xB00};  // retour à la position 0 après 4 lignes
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0, 0), p);
        music.start();
        render(p, RATE * 6 * 5 / 50);        // 5 lignes à la vitesse 6
        assertEquals(1, music.loops());
    }

    @Test
    void ledFilterCommand() throws IOException {
        int[][][] r = rows(2);
        r[0][0] = new int[] {0, 0, 0xE00};
        r[1][0] = new int[] {0, 0, 0xE01};
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        render(p, 100);
        assertTrue(p.filter());
        render(p, RATE * 6 / 50);
        assertFalse(p.filter());
    }

    @Test
    void effectBorrowsTheChannelThenGivesItBack() throws IOException {
        int[][][] r = rows(64);
        for (int i = 0; i < 64; i += 8) {
            r[i][0] = new int[] {428, 1, 0};
        }
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        render(p, 1000);
        byte[] fx = PaulaTest.square(200);
        music.effect(0, fx, 0, 200, 300, 40);
        assertTrue(music.lent(0));
        render(p, 441);                        // la musique change de ligne : elle n'écrit pas la voie
        assertEquals(300, p.channel(0).period());
        assertEquals(40, p.channel(0).volume());
        render(p, RATE / 5);                   // le son de 17 ms est fini
        assertFalse(music.lent(0));
        render(p, RATE * 6 * 8 / 50);          // note suivante de la musique
        assertEquals(428, p.channel(0).period());
    }

    @Test
    void fadeOutStops() throws IOException {
        int[][][] r = rows(1);
        r[0][0] = new int[] {428, 1, 0};
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(r, 0), p);
        music.start();
        render(p, 1000);
        music.fadeOut(200);
        assertTrue(music.playing());
        render(p, RATE / 4);
        assertFalse(music.playing());
        assertFalse(p.channel(0).playing());
    }

    @Test
    void stopLeavesLentChannelsAlone() throws IOException {
        Paula p = new Paula(RATE);
        ProTracker music = ProTracker.of(module(rows(1), 0), p);
        music.start();
        byte[] fx = PaulaTest.square(100);
        music.effect(2, fx, 0, 100, 428, 64);
        music.stop();
        assertTrue(p.channel(2).playing());
    }
}
