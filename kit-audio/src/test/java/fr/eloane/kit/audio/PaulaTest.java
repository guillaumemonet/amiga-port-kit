package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaulaTest {

    static final int RATE = 44100;

    /** Un carré de {@code bytes} octets : moitié +100, moitié -100. */
    static byte[] square(int bytes) {
        byte[] d = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            d[i] = (byte) (i < bytes / 2 ? 100 : -100);
        }
        return d;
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
    void oneShotStopsAndRaisesTheInterrupt() {
        Paula p = new Paula(RATE);
        Paula.Channel c = p.channel(0);
        // 100 octets à la période 428 : 8 287 octets par seconde, environ 12 ms
        c.play(square(100), 0, 100, 428, 64);
        assertTrue(c.playing());
        render(p, 500);              // 11,3 ms : pas encore fini
        assertTrue(c.playing());
        render(p, 100);
        assertFalse(c.playing());
        assertEquals(1, c.ended());
        float[] after = render(p, 100);
        assertEquals(0, energy(after, 0));
    }

    @Test
    void loopKeepsPlaying() {
        Paula p = new Paula(RATE);
        byte[] d = square(100);
        p.channel(0).play(d, 0, 100, 428, 64).loop(d, 0, 100);
        render(p, RATE);
        assertTrue(p.channel(0).playing());
        assertEquals(0, p.channel(0).ended());
    }

    @Test
    void loopCountThenSilence() {
        Paula p = new Paula(RATE);
        byte[] d = square(100);
        p.channel(1).play(d, 0, 100, 428, 64).loop(d, 0, 100, 2);
        render(p, 441 * 3);          // 30 ms : 2 blocs et demi de 12 ms
        assertTrue(p.channel(1).playing());
        render(p, 441 * 2);          // le 3e se termine
        assertFalse(p.channel(1).playing());
        assertEquals(1, p.channel(1).ended());
    }

    @Test
    void loopStartsAtOnceOnAnIdleChannel() {
        Paula p = new Paula(RATE);
        byte[] d = square(100);
        p.channel(0).trigger(d, 0, 0); // en marche, muette
        assertFalse(p.channel(0).playing());
        p.channel(0).period(428).volume(64).loop(d, 0, 100);
        assertTrue(p.channel(0).playing());
    }

    @Test
    void hardStereoChannelsWithoutCrossfeed() {
        Paula p = new Paula(RATE).crossfeed(0);
        byte[] d = square(100);
        p.channel(0).play(d, 0, 100, 428, 64).loop(d, 0, 100);
        float[] out = render(p, 1000);
        assertTrue(energy(out, 0) > 0);
        assertEquals(0, energy(out, 1));
        p.channel(0).stop();
        p.channel(2).play(d, 0, 100, 428, 64).loop(d, 0, 100);
        out = render(p, 1000);
        assertEquals(0, energy(out, 0));
        assertTrue(energy(out, 1) > 0);
    }

    @Test
    void periodSetsThePitch() {
        Paula p = new Paula(RATE).crossfeed(0);
        byte[] d = square(32);
        // 32 octets par période du carré à 3 546 895 / 254 Hz : 436 Hz
        p.channel(0).play(d, 0, 32, 254, 64).loop(d, 0, 32);
        float[] out = render(p, RATE);
        int rises = 0;
        for (int i = 2; i < out.length; i += 2) {
            if (out[i - 2] < 0 && out[i] > 0) {
                rises++;
            }
        }
        assertEquals(3546895.0 / 254 / 32, rises, 2);
    }

    @Test
    void ledFilterSoftensHighNotes() {
        byte[] d = square(4); // 3 546 895 / 124 / 4 : 7,1 kHz
        Paula plain = new Paula(RATE).crossfeed(0);
        Paula led = new Paula(RATE).crossfeed(0).filter(true);
        for (Paula p : new Paula[] {plain, led}) {
            p.channel(0).play(d, 0, 4, 124, 64).loop(d, 0, 4);
        }
        assertTrue(energy(render(led, 4410), 0) < energy(render(plain, 4410), 0) / 4);
    }

    @Test
    void tickersRunAtTheirOwnPace() {
        Paula p = new Paula(RATE);
        int[] ticks = {0};
        p.add(() -> {
            ticks[0]++;
            return 1 / 50.0;
        });
        for (int i = 0; i < 100; i++) {
            render(p, 441); // 100 blocs de 10 ms
        }
        assertEquals(50, ticks[0], 1);
    }

    @Test
    void tickerStopsItself() {
        Paula p = new Paula(RATE);
        int[] ticks = {0};
        p.add(() -> ++ticks[0] < 3 ? 0.01 : 0);
        render(p, RATE);
        assertEquals(3, ticks[0]);
    }

    @Test
    void panPlacesAChannelAnywhere() {
        Paula p = new Paula(RATE).crossfeed(0);
        byte[] s = square(64);
        p.channel(0).play(s, 0, s.length, 428, 64).loop(s, 0, s.length).pan(1f); // voie de gauche, à droite
        float[] out = render(p, 4410);
        assertEquals(0, energy(out, 0), 1e-9);
        assertTrue(energy(out, 1) > 0);
        p.channel(0).pan(0f);                                                     // au centre
        out = render(p, 4410);
        assertEquals(energy(out, 0), energy(out, 1), energy(out, 0) * 1e-6);
        p.channel(0).pan(Float.NaN);                                              // de son côté
        out = render(p, 4410);
        assertEquals(0, energy(out, 1), 1e-9);
    }
}
