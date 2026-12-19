package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MixerTest {

    @Test
    void limiterNeverClips() {
        Mixer m = new Mixer();
        m.add((out, frames) -> {
            for (int i = 0; i < frames * 2; i++) {
                out[i] += (i % 4 < 2 ? 3f : -3f);
            }
        });
        short[] out = new short[2000];
        m.render(out, 1000);
        for (short s : out) {
            assertTrue(Math.abs(s) <= 32767);
        }
        assertTrue(out[1998] > 30000 || out[1998] < -30000);
    }

    @Test
    void quietSoundIsUntouched() {
        assertEquals(Math.round(0.5f * 32767), Mixer.toShort(0.5f));
        assertEquals(-Math.round(0.25f * 32767), Mixer.toShort(-0.25f));
    }

    @Test
    void volumeIsSmoothedToSilence() {
        Mixer m = new Mixer();
        m.add((out, frames) -> {
            for (int i = 0; i < frames * 2; i++) {
                out[i] += 0.5f;
            }
        });
        m.volume(0);
        short[] out = new short[2 * 4410];
        m.render(out, 4410);
        assertTrue(out[0] > 10000);           // pas de saut brutal
        assertEquals(0, out[out.length - 1]); // silence au bout de 100 ms
    }

    @Test
    void sourcesAreSummed() {
        Mixer m = new Mixer();
        Source s = (out, frames) -> {
            for (int i = 0; i < frames * 2; i++) {
                out[i] += 0.1f;
            }
        };
        m.add(s);
        m.add((out, frames) -> {
            for (int i = 0; i < frames * 2; i++) {
                out[i] += 0.2f;
            }
        });
        short[] out = new short[20];
        m.render(out, 10);
        assertEquals(Math.round(0.3f * 32767), out[0], 2);
        m.remove(s);
        m.render(out, 10);
        assertEquals(Math.round(0.2f * 32767), out[0], 2);
    }
}
