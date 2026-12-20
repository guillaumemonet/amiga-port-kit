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
import static org.lwjgl.openal.AL11.AL_SAMPLE_OFFSET;
import static org.lwjgl.openal.ALC10.*;
import static org.lwjgl.openal.SOFTSourceLatency.AL_SEC_OFFSET_LATENCY_SOFT;
import static org.lwjgl.openal.SOFTSourceLatency.alGetSourcedvSOFT;

/**
 * Sortie OpenAL (LWJGL, OpenAL Soft) : une source alimentée par une file de tampons, un par
 * écriture. Par défaut à la fréquence du périphérique (pas de conversion). Ce qui attend est mesuré
 * à l'échantillon près (position de lecture dans la file), et le retard du mélangeur d'OpenAL Soft
 * est lu quand l'extension {@code AL_SOFT_source_latency} est là.
 */
public final class OpenAlSink implements Speaker.Sink {

    private static final int BUFFERS = 32;

    private long device, context;
    private int source;
    private final ArrayDeque<Integer> free = new ArrayDeque<>();
    private final ArrayDeque<int[]> queued = new ArrayDeque<>(); // {tampon, trames}
    private int queuedFrames;
    private int[] buffers;
    private ShortBuffer pcm;
    private int rate, refresh, chunk, underruns;
    private boolean latencyExt, started;
    private final double[] secLatency = new double[2];

    @Override
    public boolean open(int wanted) {
        device = alcOpenDevice((ByteBuffer) null);
        if (device == 0) {
            return false;
        }
        ALCCapabilities caps = ALC.createCapabilities(device);
        context = alcCreateContext(device, wanted > 0 ? new int[]{ALC_FREQUENCY, wanted, 0} : null);
        if (context == 0 || !alcMakeContextCurrent(context)) {
            close();
            return false;
        }
        AL.createCapabilities(caps);
        int deviceRate = alcGetInteger(device, ALC_FREQUENCY);
        rate = wanted > 0 ? wanted : deviceRate > 0 ? deviceRate : 48000;
        refresh = Math.max(1, alcGetInteger(device, ALC_REFRESH));
        source = alGenSources();
        buffers = new int[BUFFERS];
        alGenBuffers(buffers);
        for (int b : buffers) {
            free.add(b);
        }
        chunk = rate / 5;
        pcm = MemoryUtil.memAllocShort(chunk * 2);
        latencyExt = alIsExtensionPresent("AL_SOFT_source_latency");
        if (alGetError() != AL_NO_ERROR) {
            close();
            return false;
        }
        return true;
    }

    @Override
    public int rate() {
        return rate;
    }

    @Override
    public int capacity() {
        return rate / 2;
    }

    @Override
    public int burst() {
        return rate / refresh; // OpenAL Soft mélange par tranches de 1/ALC_REFRESH s
    }

    private void reclaim() {
        int done = alGetSourcei(source, AL_BUFFERS_PROCESSED);
        for (int i = 0; i < done; i++) {
            int b = alSourceUnqueueBuffers(source);
            free.add(b);
            int[] q = queued.poll();
            if (q != null) {
                queuedFrames -= q[1];
            }
        }
    }

    @Override
    public int write(short[] stereo, int offset, int frames) {
        reclaim();
        boolean stopped = alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING;
        if (stopped && started && queuedFrames == 0) {
            underruns++; // la file s'est vidée
        }
        int done = 0;
        while (done < frames && !free.isEmpty() && queuedFrames < capacity()) {
            int n = Math.min(frames - done, chunk);
            int b = free.poll();
            pcm.clear();
            pcm.put(stereo, offset + done * 2, n * 2).flip();
            alBufferData(b, AL_FORMAT_STEREO16, pcm, rate);
            alSourceQueueBuffers(source, b);
            queued.add(new int[]{b, n});
            queuedFrames += n;
            done += n;
        }
        if (done > 0 && alGetSourcei(source, AL_SOURCE_STATE) != AL_PLAYING) {
            alSourcePlay(source);
            started = true;
        }
        return done;
    }

    @Override
    public int buffered() {
        reclaim();
        if (queuedFrames == 0) {
            return 0;
        }
        int offset = alGetSourcei(source, AL_SAMPLE_OFFSET); // dans le premier tampon de la file
        return Math.max(0, queuedFrames - offset);
    }

    @Override
    public int deviceLatency() {
        if (!latencyExt) {
            return 0;
        }
        alGetSourcedvSOFT(source, AL_SEC_OFFSET_LATENCY_SOFT, secLatency);
        return (int) Math.round(secLatency[1] * rate);
    }

    @Override
    public int underruns() {
        return underruns;
    }

    @Override
    public void reset() {
        alSourceStop(source);
        reclaim();
        alSourcei(source, AL_BUFFER, 0); // détache ce qui reste
        while (!queued.isEmpty()) {
            free.add(queued.poll()[0]);
        }
        queuedFrames = 0;
        started = false;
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
        return "OpenAL " + rate + " Hz, tranches " + (1000 / refresh) + " ms";
    }
}
