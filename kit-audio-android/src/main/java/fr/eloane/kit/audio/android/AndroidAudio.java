package fr.eloane.kit.audio.android;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

/**
 * Le son d'un portage Android : AudioTrack. La pause suit l'application quand le jeu la relaie
 * ({@code Game.paused} du kit, appelé par l'écran de jeu).
 */
public final class AndroidAudio {

    private AndroidAudio() {
    }

    public static Speaker start(Mixer mixer) {
        return Speaker.start(mixer, new AudioTrackSink());
    }
}
