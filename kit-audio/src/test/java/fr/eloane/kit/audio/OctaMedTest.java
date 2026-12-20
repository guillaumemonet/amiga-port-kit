package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class OctaMedTest {

    static final int RATE = 44100;

    /**
     * Un module MMD1 : un bloc de 64 lignes sur 4 pistes, un instrument (carré de 64 octets en
     * boucle). {@code cells[row][track]} : {note, instrument, commande, argument} ou null.
     */
    static byte[] module(int[][][] cells, int flags, int tempo, int speed, int hold, int decay) {
        int song = 52, blockArr = song + 788, block = blockArr + 4, smplArr = block + 8 + 64 * 16;
        int smp = smplArr + 4, exp = smp + 6 + 64, ext = exp + 52, total = ext + 4;
        ByteBuffer b = ByteBuffer.allocate(total);
        b.put(0, "MMD1".getBytes()).putInt(4, total).putInt(8, song).putInt(16, blockArr)
                .putInt(24, smplArr).putInt(32, exp);
        b.putShort(song, (short) 0).putShort(song + 2, (short) 32).put(song + 6, (byte) 64);
        b.putShort(song + 504, (short) 1).putShort(song + 506, (short) 1);
        b.putShort(song + 764, (short) tempo).put(song + 767, (byte) flags).put(song + 768, (byte) 7)
                .put(song + 769, (byte) speed).put(song + 786, (byte) 64).put(song + 787, (byte) 1);
        for (int t = 0; t < 16; t++) {
            b.put(song + 770 + t, (byte) 64);
        }
        b.putInt(blockArr, block).putShort(block, (short) 4).putShort(block + 2, (short) 63);
        for (int r = 0; r < cells.length; r++) {
            for (int t = 0; t < 4; t++) {
                int[] c = cells[r][t];
                if (c != null) {
                    int o = block + 8 + (r * 4 + t) * 4;
                    b.put(o, (byte) c[0]).put(o + 1, (byte) c[1]).put(o + 2, (byte) c[2]).put(o + 3, (byte) c[3]);
                }
            }
        }
        b.putInt(smplArr, smp).putInt(smp, 64).putShort(smp + 4, (short) 0);
        for (int i = 0; i < 64; i++) {
            b.put(smp + 6 + i, (byte) (i < 32 ? 100 : -100));
        }
        b.putInt(exp + 4, ext).putShort(exp + 8, (short) 1).putShort(exp + 10, (short) 4);
        b.put(ext, (byte) hold).put(ext + 1, (byte) decay);
        return b.array();
    }

    static byte[] module(int[][][] cells, int flags) {
        return module(cells, flags, 33, 6, 0, 0);
    }

    static int[][][] rows(int n) {
        return new int[n][4][];
    }

    /** Rend {@code ticks} pas de la minuterie MED au tempo 33 (470 000 / 33 cycles CIA). */
    static void ticks(Paula p, double ticks) {
        int frames = (int) Math.round(ticks * 470000.0 / 33 / 709379.0 * RATE);
        p.mix(new float[frames * 2], frames);
    }

    @Test
    void readsTheModule() throws IOException {
        int[][][] r = rows(1);
        r[0][0] = new int[]{13, 1, 0, 0};
        byte[] m = module(r, 0);
        assertTrue(OctaMed.is(m));
        assertEquals(1, OctaMed.of(m, new Paula(RATE)).length());
        assertFalse(OctaMed.is(new byte[60]));
        assertThrows(IOException.class, () -> OctaMed.of(new byte[100], new Paula(RATE)));
        assertThrows(IOException.class, () -> OctaMed.of(java.util.Arrays.copyOf(m, 80), new Paula(RATE)));
    }

    @Test
    void playsANoteAtItsPeriod() throws IOException {
        int[][][] r = rows(1);
        r[0][1] = new int[]{13, 1, 0, 0};     // do-2
        r[0][2] = new int[]{40, 1, 0, 0};     // au-delà de si-3 : replié sur la dernière octave (ré#-3)
        Paula p = new Paula(RATE);
        OctaMed.of(module(r, 0), p).start();
        ticks(p, 0.5);
        assertEquals(428, p.channel(1).period());
        assertEquals(64, p.channel(1).volume());
        assertTrue(p.channel(1).playing());
        assertEquals(180, p.channel(2).period());
    }

    @Test
    void volumeIsHexOrDecimal() throws IOException {
        int[][][] r = rows(1);
        r[0][0] = new int[]{13, 1, 0x0C, 0x20};
        Paula hex = new Paula(RATE), dec = new Paula(RATE);
        OctaMed.of(module(r, 0x10), hex).start();
        OctaMed.of(module(r, 0x00), dec).start();
        ticks(hex, 0.5);
        ticks(dec, 0.5);
        assertEquals(32, hex.channel(0).volume());
        assertEquals(20, dec.channel(0).volume());
    }

    @Test
    void slidesSkipTheFirstTickOnlyInSoundTrackerMode() throws IOException {
        int[][][] r = rows(2);
        r[0][0] = new int[]{13, 1, 0x0C, 0x10};
        r[1][0] = new int[]{0, 0, 0x0D, 0x02}; // une ligne : 6 pas de -2
        Paula st = new Paula(RATE), med = new Paula(RATE);
        OctaMed.of(module(r, 0x30), st).start();
        OctaMed.of(module(r, 0x10), med).start();
        ticks(st, 12.5);
        ticks(med, 12.5);
        assertEquals(16 - 10, st.channel(0).volume());
        assertEquals(16 - 12, med.channel(0).volume());
    }

    @Test
    void arpeggioGoesLowNibbleHighNibbleThenNote() throws IOException {
        int[][][] r = rows(1);
        r[0][0] = new int[]{13, 1, 0x00, 0x47}; // +7, +4
        Paula p = new Paula(RATE);
        OctaMed.of(module(r, 0), p).start();
        ticks(p, 0.5);
        assertEquals(ProTracker.ptPeriod(0, 12 + 7), p.channel(0).period());
        ticks(p, 1);
        assertEquals(ProTracker.ptPeriod(0, 12 + 4), p.channel(0).period());
        ticks(p, 1);
        assertEquals(428, p.channel(0).period());
    }

    @Test
    void holdThenDecayFadesTheNote() throws IOException {
        int[][][] r = rows(1);
        r[0][0] = new int[]{13, 1, 0, 0};
        Paula p = new Paula(RATE);
        OctaMed.of(module(r, 0, 33, 6, 3, 16), p).start(); // tenu 3 pas, puis -16 par pas
        ticks(p, 2.5);
        assertEquals(64, p.channel(0).volume());
        ticks(p, 2);
        assertEquals(32, p.channel(0).volume());
        ticks(p, 3);
        assertEquals(0, p.channel(0).volume());
    }

    @Test
    void tempoFollowsTheCiaTimer() throws IOException {
        // vitesse 1, 64 lignes : le morceau boucle au bout de 64 pas de 470 000 / 33 cycles CIA
        int[][][] r = rows(1);
        r[0][0] = new int[]{13, 1, 0, 0};
        Paula p = new Paula(RATE);
        OctaMed med = OctaMed.of(module(r, 0, 33, 1, 0, 0), p);
        med.start();
        ticks(p, 63.5);
        assertEquals(0, med.loops());
        ticks(p, 1);
        assertEquals(1, med.loops());
    }

    @Test
    void stopSongCommandEndsThePlayback() throws IOException {
        int[][][] r = rows(2);
        r[0][0] = new int[]{13, 1, 0, 0};
        r[1][0] = new int[]{0, 0, 0x0F, 0xFE};
        Paula p = new Paula(RATE);
        OctaMed med = OctaMed.of(module(r, 0), p);
        med.start();
        ticks(p, 7);
        assertFalse(med.playing());
        assertFalse(p.channel(0).playing());
    }
}
