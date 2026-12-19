package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Speaker;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/** Sortie Java Sound (javax.sound), en secours d'OpenAL : environ 40 ms de tampon. */
public final class JavaSoundSink implements Speaker.Sink {

    private SourceDataLine line;
    private byte[] bytes = new byte[0];

    @Override
    public boolean open(int rate, int blockFrames) {
        AudioFormat f = new AudioFormat(rate, 16, 2, true, false);
        try {
            SourceDataLine l = AudioSystem.getSourceDataLine(f);
            l.open(f, blockFrames * 4 * 4);
            l.start();
            line = l;
            return true;
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            return false;
        }
    }

    @Override
    public void write(short[] stereo, int frames) {
        int n = frames * 4;
        if (bytes.length < n) {
            bytes = new byte[n];
        }
        for (int i = 0, j = 0; i < frames * 2; i++, j += 2) {
            bytes[j] = (byte) stereo[i];
            bytes[j + 1] = (byte) (stereo[i] >> 8);
        }
        line.write(bytes, 0, n);
    }

    @Override
    public void pause(boolean on) {
        if (on) {
            line.stop();
        } else {
            line.start();
        }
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
        return "Java Sound";
    }
}
