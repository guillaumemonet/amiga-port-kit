package fr.eloane.kit.audio.desktop;

import fr.eloane.kit.audio.Speaker;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayDeque;

import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

/**
 * Sortie OpenAL (LWJGL, OpenAL Soft) : une source alimentée par une file de {@value #BUFFERS}
 * petits tampons, soit environ 40 ms d'avance à 10 ms par bloc. Quand la file se vide (machine
 * surchargée), la source repart dès le tampon suivant.
 */
public final class OpenAlSink implements Speaker.Sink {

    private static final int BUFFERS = 4;

    private long device, context;
    private int source;
    private final ArrayDeque<Integer> free = new ArrayDeque<>();
    private int[] buffers;
    private ShortBuffer pcm;
    private int rate;
    private boolean paused;

    @Override
    public boolean open(int rate, int blockFrames) {
        this.rate = rate;
        device = alcOpenDevice((ByteBuffer) null);
        if (device == 0) {
            return false;
        }
        ALCCapabilities caps = ALC.createCapabilities(device);
        context = alcCreateContext(device, (IntBuffer) null);
        if (context == 0 || !alcMakeContextCurrent(context)) {
            close();
            return false;
        }
        AL.createCapabilities(caps);
        source = alGenSources();
        buffers = new int[BUFFERS];
        alGenBuffers(buffers);
        for (int b : buffers) {
            free.add(b);
        }
        pcm = MemoryUtil.memAllocShort(blockFrames * 2);
        if (alGetError() != AL_NO_ERROR) {
            close();
            return false;
        }
        return true;
    }

    @Override
    public void write(short[] stereo, int frames) {
        while (free.isEmpty()) {
            int done = alGetSourcei(source, AL_BUFFERS_PROCESSED);
            for (int i = 0; i < done; i++) {
                free.add(alSourceUnqueueBuffers(source));
            }
            if (free.isEmpty()) {
                if (alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING && !paused) {
                    alSourcePlay(source); // tout est en file mais la source s'est arrêtée
                }
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        int b = free.poll();
        pcm.clear();
        pcm.put(stereo, 0, frames * 2).flip();
        alBufferData(b, AL_FORMAT_STEREO16, pcm, rate);
        alSourceQueueBuffers(source, b);
        if (!paused && alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING) {
            alSourcePlay(source);
        }
    }

    @Override
    public void pause(boolean on) {
        paused = on;
        if (source != 0) {
            if (on) {
                alSourcePause(source);
            } else {
                alSourcePlay(source);
            }
        }
    }

    @Override
    public void close() {
        if (source != 0) {
            alSourceStop(source);
            alSourcei(source, AL_BUFFER, 0);
            alDeleteSources(source);
            source = 0;
        }
        if (buffers != null) {
            alDeleteBuffers(buffers);
            buffers = null;
        }
        if (pcm != null) {
            MemoryUtil.memFree(pcm);
            pcm = null;
        }
        if (context != 0) {
            alcMakeContextCurrent(0);
            alcDestroyContext(context);
            context = 0;
        }
        if (device != 0) {
            alcCloseDevice(device);
            device = 0;
        }
    }

    @Override
    public String name() {
        return "OpenAL";
    }
}
