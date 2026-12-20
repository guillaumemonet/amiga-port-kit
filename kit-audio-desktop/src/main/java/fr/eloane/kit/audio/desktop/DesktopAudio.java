package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

/**
 * Le son d'un portage desktop : OpenAL, ou Java Sound si OpenAL ne s'ouvre pas.
 * {@code -Dkit.audio=openal|javasound|none} force une sortie.
 *
 * <pre>{@code
 * Speaker speaker = DesktopAudio.open();     // à la fréquence du périphérique
 * Paula paula = speaker.mixer().paula();
 * ...
 * // à chaque pas du jeu, après sa logique :
 * speaker.step();
 * ...
 * speaker.close();
 * }</pre>
 */
public final class DesktopAudio {

    private DesktopAudio() {
    }

    /** Sortie à la fréquence du périphérique, avec son mélangeur ; le jeu appelle {@link Speaker#step}. */
    public static Speaker open() {
        return Speaker.open(sinks());
    }

    /** Sortie à la fréquence de ce mélangeur ; le jeu appelle {@link Speaker#step}. */
    public static Speaker open(Mixer mixer) {
        return Speaker.open(mixer, sinks());
    }

    /** Sortie avec son propre fil, pour un jeu qui ne passe pas par des pas. */
    public static Speaker start(Mixer mixer) {
        return open(mixer).play();
    }

    private static Speaker.Sink[] sinks() {
        return switch (System.getProperty("kit.audio", "")) {
            case "openal" -> new Speaker.Sink[]{new OpenAlSink()};
            case "javasound" -> new Speaker.Sink[]{new JavaSoundSink()};
            case "none" -> new Speaker.Sink[0];
            default -> new Speaker.Sink[]{new OpenAlSink(), new JavaSoundSink()};
        };
    }
}
