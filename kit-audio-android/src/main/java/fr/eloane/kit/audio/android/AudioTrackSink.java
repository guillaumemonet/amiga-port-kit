package fr.eloane.kit.audio.android;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import fr.eloane.kit.audio.Speaker;

/**
 * Sortie AudioTrack en flux, écriture bloquante : le tampon (au moins 4 blocs, soit 40 ms, ou le
 * minimum de l'appareil) cale le rythme du fil audio.
 */
public final class AudioTrackSink implements Speaker.Sink {

    private AudioTrack track;

    @Override
    public boolean open(int rate, int blockFrames) {
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) {
            return false;
        }
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(Math.max(min, blockFrames * 4 * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            return false;
        }
        if (track.getState() != AudioTrack.STATE_INITIALIZED) {
            track.release();
            track = null;
            return false;
        }
        track.play();
        return true;
    }

    @Override
    public void write(short[] stereo, int frames) {
        int left = frames * 2, off = 0;
        while (left > 0) {
            int n = track.write(stereo, off, left, AudioTrack.WRITE_BLOCKING);
            if (n <= 0) {
                return; // erreur de la sortie : on perd ce bloc
            }
            off += n;
            left -= n;
        }
    }

    @Override
    public void pause(boolean on) {
        if (on) {
            track.pause();
        } else {
            track.play();
        }
    }

    @Override
    public void close() {
        if (track != null) {
            try {
                track.pause();
                track.flush();
                track.stop();
            } catch (IllegalStateException ignored) {
                // déjà arrêtée
            }
            track.release();
            track = null;
        }
    }

    @Override
    public String name() {
        return "AudioTrack";
    }
}
