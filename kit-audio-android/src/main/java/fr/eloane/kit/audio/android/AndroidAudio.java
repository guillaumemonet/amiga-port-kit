package fr.eloane.kit.audio.android;

import android.util.Log;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

/**
 * Le son d'un portage Android : AudioTrack, à la fréquence native du téléphone. La pause suit
 * l'application quand le jeu la relaie ({@code Game.paused} du kit, appelé par l'écran de jeu).
 *
 * <pre>{@code
 * Speaker speaker = AndroidAudio.open();
 * Paula paula = speaker.mixer().paula();
 * // à chaque pas du jeu, après sa logique :
 * speaker.step();
 * }</pre>
 *
 * <p>Journal de la sortie chaque seconde (dans logcat, « System.out ») :
 * {@code adb shell setprop log.tag.kit-audio DEBUG}, puis relancer le jeu.
 */
public final class AndroidAudio {

    private AndroidAudio() {
    }

    /**
     * La fréquence native du téléphone (souvent 48 kHz) : un {@link Mixer} à cette fréquence garde la
     * voie rapide d'Android, sans conversion.
     */
    public static int rate() {
        int r = android.media.AudioTrack.getNativeOutputSampleRate(android.media.AudioManager.STREAM_MUSIC);
        return r >= 8000 ? r : 48000;
    }

    /** Sortie à la fréquence native, avec son mélangeur ; le jeu appelle {@link Speaker#step}. */
    public static Speaker open() {
        return logged(Speaker.open(new AudioTrackSink()));
    }

    /** Sortie à la fréquence de ce mélangeur ; le jeu appelle {@link Speaker#step}. */
    public static Speaker open(Mixer mixer) {
        return logged(Speaker.open(mixer, new AudioTrackSink()));
    }

    private static Speaker logged(Speaker s) {
        if (Log.isLoggable("kit-audio", Log.DEBUG)) {
            s.debug(true);
        }
        return s;
    }

    /** Sortie avec son propre fil, pour un jeu qui ne passe pas par des pas. */
    public static Speaker start(Mixer mixer) {
        return open(mixer).play();
    }
}
