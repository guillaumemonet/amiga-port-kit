package fr.eloane.kit.audio;

import java.util.Arrays;

/**
 * Le mélangeur d'un jeu : additionne ses {@link Source}s (puces Paula, sons du jeu) en un seul flux
 * stéréo 16 bits, avec un volume général et un limiteur doux qui évite la saturation.
 *
 * <p>Un {@link Speaker} le joue sur la sortie de la machine ; {@link #render} sert aussi hors ligne
 * (tests, rendu en fichier). Le rendu n'alloue rien et ne prend aucun verrou du mélangeur.
 */
public final class Mixer {

    /** Fréquence par défaut : celle des portages (44,1 kHz). */
    public static final int RATE = 44100;

    /** Au-delà de ce niveau, le limiteur arrondit le son au lieu de l'écrêter. */
    private static final float KNEE = 0.8f;

    private final int rate;
    private volatile Source[] sources = new Source[0];
    private volatile float volume = 1f;
    private final double smoothLog;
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
        smoothLog = Math.log(1 - smoothing(rate));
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

    public synchronized void add(Source s) {
        Source[] now = sources;
        for (Source x : now) {
            if (x == s) {
                return;
            }
        }
        Source[] next = Arrays.copyOf(now, now.length + 1);
        next[now.length] = s;
        sources = next;
    }

    public synchronized void remove(Source s) {
        Source[] now = sources;
        for (int i = 0; i < now.length; i++) {
            if (now[i] == s) {
                Source[] next = new Source[now.length - 1];
                System.arraycopy(now, 0, next, 0, i);
                System.arraycopy(now, i + 1, next, i, now.length - i - 1);
                sources = next;
                return;
            }
        }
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
        Source[] all = sources;
        for (int i = 0; i < all.length; i++) {
            all[i].mix(m, frames);
        }
        // volume général lissé : rampes de 64 trames au plus, qui suivent la courbe du lissage
        float target = volume;
        double decay = Math.exp(smoothLog * 64);
        for (int start = 0; start < frames; start += 64) {
            int n = Math.min(64, frames - start);
            float g0 = gain, g1 = target;
            if (g0 != target) {
                g1 = (float) (target + (g0 - target) * (n == 64 ? decay : Math.exp(smoothLog * n)));
                if (Math.abs(g1 - target) < 1e-4f) {
                    g1 = target;
                }
            }
            gain = g1;
            float g = g0, dg = (g1 - g0) / n;
            for (int i = start, j = 2 * start; i < start + n; i++, j += 2) {
                g += dg;
                out[j] = toShort(m[j] * g);
                out[j + 1] = toShort(m[j + 1] * g);
            }
        }
    }

    /** Coefficient d'un lissage d'environ 5 ms à cette fréquence. */
    static float smoothing(int rate) {
        return (float) (1 - Math.exp(-1.0 / (rate * 0.005)));
    }

    /**
     * Limiteur doux : linéaire jusqu'à {@link #KNEE}, puis arrondi vers la pleine échelle (courbe
     * de tanh approchée par une fraction, bien moins chère, sans dépasser la pleine échelle).
     */
    static short toShort(float x) {
        if (x > KNEE) {
            x = KNEE + (1 - KNEE) * softClip((x - KNEE) / (1 - KNEE));
        } else if (x < -KNEE) {
            x = -KNEE - (1 - KNEE) * softClip((-x - KNEE) / (1 - KNEE));
        }
        float v = x * 32767f;
        return (short) (v >= 0 ? (int) (v + 0.5f) : (int) (v - 0.5f));
    }

    /** tanh(u) pour u ≥ 0, approché (Padé), qui atteint 1 à u = 3 et y reste. */
    private static float softClip(float u) {
        if (u >= 3f) {
            return 1f;
        }
        float u2 = u * u;
        return u * (27f + u2) / (27f + 9f * u2);
    }
}
