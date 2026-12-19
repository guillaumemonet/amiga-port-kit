package fr.eloane.kit.audio;

import java.util.Arrays;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Le mélangeur d'un jeu : additionne ses {@link Source}s (puces Paula, sons du jeu) en un seul flux
 * stéréo 16 bits, avec un volume général et un limiteur doux qui évite la saturation.
 *
 * <p>Un {@link Speaker} le joue sur la sortie de la machine ; {@link #render} sert aussi hors ligne
 * (tests, rendu en fichier).
 */
public final class Mixer {

    /** Fréquence par défaut : celle des portages (44,1 kHz). */
    public static final int RATE = 44100;

    /** Au-delà de ce niveau, le limiteur arrondit le son au lieu de l'écrêter. */
    private static final float KNEE = 0.8f;

    private final int rate;
    private final CopyOnWriteArrayList<Source> sources = new CopyOnWriteArrayList<>();
    private volatile float volume = 1f;
    private float gain = 1f;
    private float[] mix = new float[0];

    public Mixer() {
        this(RATE);
    }

    public Mixer(int rate) {
        if (rate < 8000) {
            throw new IllegalArgumentException("rate " + rate);
        }
        this.rate = rate;
    }

    public int rate() {
        return rate;
    }

    /** Une puce Paula à la fréquence du mélangeur, déjà branchée. */
    public Paula paula() {
        Paula p = new Paula(rate);
        add(p);
        return p;
    }

    public void add(Source s) {
        sources.addIfAbsent(s);
    }

    public void remove(Source s) {
        sources.remove(s);
    }

    /** Volume général, 0 à 1 (lissé, sans claquement). */
    public void volume(float v) {
        volume = Float.isNaN(v) ? 0f : Math.max(0f, Math.min(1f, v));
    }

    public float volume() {
        return volume;
    }

    /** Produit {@code frames} trames stéréo 16 bits (gauche, droite entrelacées) dans {@code out}. */
    public void render(short[] out, int frames) {
        if (mix.length < frames * 2) {
            mix = new float[frames * 2];
        }
        float[] m = mix;
        Arrays.fill(m, 0, frames * 2, 0f);
        for (Source s : sources) {
            s.mix(m, frames);
        }
        float target = volume;
        float smooth = smoothing(rate);
        for (int i = 0; i < frames; i++) {
            gain += (target - gain) * smooth;
            out[2 * i] = toShort(m[2 * i] * gain);
            out[2 * i + 1] = toShort(m[2 * i + 1] * gain);
        }
    }

    /** Coefficient d'un lissage d'environ 5 ms à cette fréquence. */
    static float smoothing(int rate) {
        return (float) (1 - Math.exp(-1.0 / (rate * 0.005)));
    }

    /** Limiteur doux : linéaire jusqu'à {@link #KNEE}, puis arrondi vers la pleine échelle. */
    static short toShort(float x) {
        float a = Math.abs(x);
        if (a > KNEE) {
            float over = (a - KNEE) / (1 - KNEE);
            a = KNEE + (1 - KNEE) * (float) Math.tanh(over);
            x = Math.copySign(a, x);
        }
        int v = Math.round(x * 32767f);
        return (short) Math.max(-32768, Math.min(32767, v));
    }
}
