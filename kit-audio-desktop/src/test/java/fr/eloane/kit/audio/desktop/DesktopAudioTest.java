package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DesktopAudioTest {

    /** Une sortie s'ouvre toujours : OpenAL, Java Sound, ou le silence sur une machine sans son. */
    @Test
    void opensAnOutputOrSilence() throws InterruptedException {
        try (Speaker s = DesktopAudio.start(new Mixer())) {
            for (int i = 0; i < 50 && s.output().equals("…"); i++) {
                Thread.sleep(20);
            }
            assertTrue(s.output().equals("OpenAL") || s.output().equals("Java Sound") || s.output().equals("silence"),
                    s.output());
            s.pause(true);
            s.pause(false);
        }
    }

    @Test
    void forcedSilence() throws InterruptedException {
        String before = System.getProperty("kit.audio");
        System.setProperty("kit.audio", "none");
        try (Speaker s = DesktopAudio.start(new Mixer())) {
            Thread.sleep(100);
            assertEquals("silence", s.output());
        } finally {
            if (before == null) {
                System.clearProperty("kit.audio");
            } else {
                System.setProperty("kit.audio", before);
            }
        }
    }
}
