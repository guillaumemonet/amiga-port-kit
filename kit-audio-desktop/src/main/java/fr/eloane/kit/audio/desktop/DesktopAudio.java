package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

/**
 * Le son d'un portage desktop : OpenAL, ou Java Sound si OpenAL ne s'ouvre pas.
 * {@code -Dkit.audio=openal|javasound|none} force une sortie.
 *
 * <pre>{@code
 * Mixer mixer = new Mixer();
 * Paula paula = mixer.paula();
 * Speaker speaker = DesktopAudio.start(mixer);
 * ...
 * speaker.close();
 * }</pre>
 */
public final class DesktopAudio {

    private DesktopAudio() {
    }

    public static Speaker start(Mixer mixer) {
        String forced = System.getProperty("kit.audio", "");
        return switch (forced) {
            case "openal" -> Speaker.start(mixer, new OpenAlSink());
            case "javasound" -> Speaker.start(mixer, new JavaSoundSink());
            case "none" -> Speaker.start(mixer);
            default -> Speaker.start(mixer, new OpenAlSink(), new JavaSoundSink());
        };
    }
}
