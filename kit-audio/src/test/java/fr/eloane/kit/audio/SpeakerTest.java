package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SpeakerTest {

    /** Une sortie qui compte ses blocs, au rythme du temps réel. */
    static final class Counting implements Speaker.Sink {
        final AtomicInteger blocks = new AtomicInteger();
        final Speaker.Sink pace = new Speaker.Silence();
        volatile boolean paused, closed;

        @Override
        public boolean open(int rate, int blockFrames) {
            return pace.open(rate, blockFrames);
        }

        @Override
        public void write(short[] stereo, int frames) {
            blocks.incrementAndGet();
            pace.write(stereo, frames);
        }

        @Override
        public void pause(boolean on) {
            paused = on;
            pace.pause(on);
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public String name() {
            return "test";
        }
    }

    static final class Refusing implements Speaker.Sink {
        @Override
        public boolean open(int rate, int blockFrames) {
            return false;
        }

        @Override
        public void write(short[] stereo, int frames) {
            throw new AssertionError();
        }

        @Override
        public void pause(boolean on) {
        }

        @Override
        public void close() {
        }

        @Override
        public String name() {
            return "refusing";
        }
    }

    @Test
    void playsPausesAndCloses() throws InterruptedException {
        Counting sink = new Counting();
        Speaker s = Speaker.start(new Mixer(), new Refusing(), sink);
        Thread.sleep(200);
        assertEquals("test", s.output());
        assertTrue(sink.blocks.get() > 5);
        s.pause(true);
        Thread.sleep(50);
        int during = sink.blocks.get();
        Thread.sleep(150);
        assertEquals(during, sink.blocks.get());
        assertTrue(sink.paused);
        s.pause(false);
        Thread.sleep(100);
        assertTrue(sink.blocks.get() > during);
        assertFalse(sink.paused);
        s.pause(true);
        long t = System.nanoTime();
        s.close();
        assertTrue(System.nanoTime() - t < 500_000_000L);
        assertTrue(sink.closed);
    }

    @Test
    void silenceWhenNoOutputOpens() throws InterruptedException {
        try (Speaker s = Speaker.start(new Mixer(), new Refusing())) {
            Thread.sleep(100);
            assertEquals("silence", s.output());
        }
    }
}
