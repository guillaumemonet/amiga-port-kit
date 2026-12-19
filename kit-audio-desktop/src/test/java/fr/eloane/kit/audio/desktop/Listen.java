package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.ProTracker;
import fr.eloane.kit.audio.Speaker;

import java.nio.file.Files;
import java.nio.file.Path;

/** Joue un module (argument) pendant 20 secondes par la sortie son du kit, pour l'écouter. */
public final class Listen {

    public static void main(String[] args) throws Exception {
        Mixer mixer = new Mixer();
        ProTracker music = ProTracker.of(Files.readAllBytes(Path.of(args[0])), mixer.paula());
        try (Speaker speaker = DesktopAudio.start(mixer)) {
            music.start();
            Thread.sleep(300);
            System.out.println("Output: " + speaker.output());
            Thread.sleep(Long.getLong("kit.listen.ms", 20_000));
        }
    }
}
