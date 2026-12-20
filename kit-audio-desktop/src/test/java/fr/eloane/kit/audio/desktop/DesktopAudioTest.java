package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DesktopAudioTest {

    /** Une sortie s'ouvre toujours : OpenAL, Java Sound, ou le silence sur une machine sans son. */
    @Test
    void opensAnOutputOrSilence() throws InterruptedException {
        try (Speaker s = DesktopAudio.open()) {
            assertTrue(s.output().startsWith("OpenAL") || s.output().startsWith("Java Sound")
                    || s.output().startsWith("silence"), s.output());
            for (int i = 0; i < 10; i++) {
                s.step();
                Thread.sleep(20);
            }
            s.pause(true);
            s.step();
            s.pause(false);
            s.step();
        }
    }

    @Test
    void forcedSilence() throws InterruptedException {
        String before = System.getProperty("kit.audio");
        System.setProperty("kit.audio", "none");
        try (Speaker s = DesktopAudio.start(new Mixer())) {
            Thread.sleep(100);
            assertTrue(s.output().startsWith("silence"), s.output());
        } finally {
            if (before == null) {
                System.clearProperty("kit.audio");
            } else {
                System.setProperty("kit.audio", before);
            }
        }
    }
}
