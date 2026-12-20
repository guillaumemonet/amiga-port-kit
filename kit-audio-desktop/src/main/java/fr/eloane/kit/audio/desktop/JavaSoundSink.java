package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Mixer;
import fr.eloane.kit.audio.Speaker;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Sortie Java Sound (javax.sound), en secours d'OpenAL : une ligne de 250 ms, remplie sans attendre
 * ({@code available}), ce qui attend lu dans la ligne elle-même.
 */
public final class JavaSoundSink implements Speaker.Sink {

    private SourceDataLine line;
    private int rate, capacity;
    private byte[] bytes = new byte[0];

    @Override
    public boolean open(int wanted) {
        rate = wanted > 0 ? wanted : Mixer.RATE;
        AudioFormat f = new AudioFormat(rate, 16, 2, true, false);
        try {
            SourceDataLine l = AudioSystem.getSourceDataLine(f);
            l.open(f, rate / 4 * 4);
            l.start();
            line = l;
            capacity = l.getBufferSize() / 4;
            return true;
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            return false;
        }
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
        return rate / 50; // DirectSound / ALSA par Java Sound : tranches d'environ 20 ms
    }

    @Override
    public int write(short[] stereo, int offset, int frames) {
        int n = Math.min(frames, line.available() / 4);
        if (n <= 0) {
            return 0;
        }
        if (bytes.length < n * 4) {
            bytes = new byte[n * 4];
        }
        for (int i = 0, j = 0; i < n * 2; i++, j += 2) {
            short v = stereo[offset + i];
            bytes[j] = (byte) v;
            bytes[j + 1] = (byte) (v >> 8);
        }
        line.write(bytes, 0, n * 4);
        return n;
    }

    @Override
    public int buffered() {
        return Math.max(0, capacity - line.available() / 4);
    }

    @Override
    public void reset() {
        line.flush();
        line.start();
    }

    @Override
    public void close() {
        if (line != null) {
            line.stop();
            line.flush();
            line.close();
            line = null;
        }
    }

    @Override
    public String name() {
        return "Java Sound " + rate + " Hz";
    }
}
