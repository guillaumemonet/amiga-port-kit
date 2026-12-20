package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpeakerTest {

    /**
     * Une sortie simulée sur une horloge de test : le matériel prend des tranches de {@code burst}
     * trames à intervalles réguliers, et compte un manque quand la tranche n'est pas là.
     */
    static class SimSink implements Speaker.Sink {
        final int rate, burst, capacity;
        long now, nextBurst, written, consumed;
        boolean started;
        int underruns, rejected, resets;

        SimSink(int rate, int burst) {
            this.rate = rate;
            this.burst = burst;
            this.capacity = rate / 4;
        }

        void advance() {
            long period = burst * 1_000_000_000L / rate;
            while (started && nextBurst <= now) {
                long have = written - consumed;
                if (have >= burst) {
                    consumed += burst;
                } else {
                    consumed = written;
                    underruns++;
                    started = false; // repart à la prochaine écriture, comme une vraie sortie
                }
                nextBurst += period;
            }
        }

        @Override
        public boolean open(int r) {
            return true;
        }

        @Override
        public int rate() {
            return rate;
        }

        @Override
        public int capacity() {
            return capacity;
        }

        @Override
        public int burst() {
            return burst;
        }

        @Override
        public int write(short[] stereo, int offset, int frames) {
            advance();
            int n = (int) Math.max(0, Math.min(frames, capacity - (written - consumed)));
            rejected += frames - n;
            written += n;
            if (!started && n > 0) {
                started = true;
                nextBurst = now + burst * 1_000_000_000L / rate;
            }
            return n;
        }

        @Override
        public int buffered() {
            advance();
            return (int) (written - consumed);
        }

        @Override
        public int underruns() {
            return underruns;
        }

        @Override
        public void reset() {
            advance();
            written = consumed;
            started = false;
            resets++;
        }

        @Override
        public void close() {
        }

        @Override
        public String name() {
            return "sim";
        }
    }

    static final int RATE = 48000;

    /**
     * Le jeu sur un écran à {@code refresh} Hz, {@code stepsPerSecond} pas par seconde ; mesure ce
     * qui reste dans la sortie juste avant le son de chaque pas (ce qu'on entend en retard).
     */
    static final class Run {
        final SimSink sink = new SimSink(RATE, RATE / 100);
        final Speaker speaker = new Speaker(new Mixer(RATE), sink, () -> sink.now);
        double maxMs, sumMs;
        int samples;

        void play(double refresh, double stepsPerSecond, double seconds, boolean measure) {
            double due = 0;
            long frame = Math.round(1e9 / refresh);
            for (long t = 0; t < seconds * 1e9; t += frame) {
                sink.now += frame;
                due += stepsPerSecond / refresh;
                while (due >= 1) {
                    due -= 1;
                    double ms = sink.buffered() * 1000.0 / RATE; // ce qui reste avant le son du pas
                    speaker.step();
                    if (measure) {
                        maxMs = Math.max(maxMs, ms);
                        sumMs += ms;
                        samples++;
                    }
                }
            }
        }

        double avgMs() {
            return sumMs / samples;
        }

        @Override
        public String toString() {
            return String.format(java.util.Locale.ROOT, "moyenne %.1f ms, max %.1f ms, manques %d, refusé %d",
                    avgMs(), maxMs, sink.underruns, sink.rejected);
        }
    }

    @Test
    void holdsAShortSteadyLatencyAt50Hz() {
        Run r = new Run();
        r.play(50, 50, 2, false);
        int u = r.sink.underruns;
        r.play(50, 50, 10, true);
        System.out.println("50 Hz : " + r);
        assertEquals(u, r.sink.underruns);
        assertEquals(0, r.sink.rejected);
        assertTrue(r.maxMs < 50 && r.avgMs() < 45, r.toString());
    }

    @Test
    void neverStarvesOnA60HzScreen() {
        Run r = new Run();
        r.play(60, 50, 5, false); // la cible s'ajuste au trou de 33 ms une image sur six
        int u = r.sink.underruns;
        r.play(60, 50, 10, true);
        System.out.println("60 Hz : " + r);
        assertEquals(u, r.sink.underruns);
        assertEquals(0, r.sink.rejected);
        assertTrue(r.maxMs < 65 && r.avgMs() < 50, r.toString());
    }

    @Test
    void followsAGameThatRunsFast() {
        Run r = new Run();
        r.play(60, 52, 3, false); // 4 % trop vite : le son du pas raccourcit, le retard ne monte pas
        r.play(60, 52, 20, true);
        System.out.println("trop vite : " + r);
        assertEquals(0, r.sink.rejected);
        assertTrue(r.maxMs < 65 && r.avgMs() < 50, r.toString());
        r.play(60, 48, 3, false); // puis trop lent
        int u = r.sink.underruns;
        r.play(60, 48, 10, true);
        assertEquals(u, r.sink.underruns);
    }

    @Test
    void restartsWithoutLagAfterAStallOrAPause() {
        Run r = new Run();
        r.play(50, 50, 3, false);
        r.sink.now += 500_000_000L; // chargement : le jeu ne fait plus de pas pendant 0,5 s
        int resets = r.sink.resets;
        r.play(50, 50, 0.1, false);
        assertEquals(resets + 1, r.sink.resets);
        r.speaker.pause(true);
        r.play(50, 50, 1, false); // en pause, les pas ne font aucun son
        r.speaker.pause(false);
        r.play(50, 50, 2, true);
        System.out.println("après pause : " + r);
        assertEquals(resets + 2, r.sink.resets);
        assertTrue(r.maxMs < 50 && r.avgMs() < 45, r.toString());
    }

    @Test
    void ownThreadAndSilenceWhenNoOutputOpens() throws InterruptedException {
        Speaker.Sink refusing = new SimSink(RATE, 480) {
            @Override
            public boolean open(int r) {
                return false;
            }
        };
        try (Speaker s = Speaker.open(new Mixer(), refusing).play()) {
            Thread.sleep(100);
            assertTrue(s.output().startsWith("silence"));
            s.pause(true);
            assertTrue(s.paused());
        }
    }
}
