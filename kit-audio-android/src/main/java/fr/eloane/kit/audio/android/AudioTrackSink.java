package fr.eloane.kit.audio.android;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Build;

import fr.eloane.kit.audio.Speaker;

/**
 * Sortie AudioTrack en flux, écriture sans attente. Par défaut à la fréquence native du téléphone
 * (souvent 48 kHz : pas de conversion par le système), en mode faible latence (vérifié et indiqué
 * dans {@link #name()}), avec un seuil de démarrage bas (Android 12+) : le son part dès les
 * premières trames au lieu d'attendre un tampon plein.
 */
public final class AudioTrackSink implements Speaker.Sink {

    private AudioTrack track;
    private int rate, capacity, burst;
    private long written;
    private final AudioTimestamp stamp = new AudioTimestamp();

    @Override
    public boolean open(int wanted) {
        rate = wanted > 0 ? wanted : AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC);
        if (rate <= 0) {
            rate = 48000;
        }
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
                    .setBufferSizeInBytes(Math.max(min, rate / 4 * 4)) // 250 ms au plus
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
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
        capacity = track.getBufferCapacityInFrames();
        burst = Math.max(rate / 200, min / 4 / 2);
        if (Build.VERSION.SDK_INT >= 31) {
            track.setStartThresholdInFrames(Math.min(capacity, 2 * burst));
        } else {
            // avant Android 12, le son part quand le tampon utile est plein : on le garde court
            track.setBufferSizeInFrames(Math.min(capacity, rate / 8));
            capacity = track.getBufferSizeInFrames();
        }
        track.play();
        return true;
    }

    @Override
    public int rate() {
        return rate;
    }

    @Override
    public int capacity() {
        return capacity;
    }

    @Override
    public int burst() {
        return burst;
    }

    @Override
    public int write(short[] stereo, int offset, int frames) {
        int n = track.write(stereo, offset, frames * 2, AudioTrack.WRITE_NON_BLOCKING);
        if (n <= 0) {
            return 0;
        }
        written += n / 2;
        return n / 2;
    }

    @Override
    public int buffered() {
        long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
        return (int) Math.max(0, written - head);
    }

    @Override
    public int deviceLatency() {
        if (!track.getTimestamp(stamp)) {
            return 0;
        }
        // trame entendue maintenant, d'après l'horodatage, contre la trame partie du tampon
        long heard = stamp.framePosition + (System.nanoTime() - stamp.nanoTime) * rate / 1_000_000_000L;
        long head = track.getPlaybackHeadPosition() & 0xFFFFFFFFL;
        return (int) Math.max(0, head - heard);
    }

    @Override
    public int underruns() {
        return track.getUnderrunCount();
    }

    @Override
    public void reset() {
        track.pause();
        track.flush();
        written = 0; // flush remet la position de lecture à zéro
        track.play();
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
        boolean fast = track != null && track.getPerformanceMode() == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY;
        return "AudioTrack " + rate + " Hz" + (fast ? ", faible latence" : ", latence normale");
    }
}
