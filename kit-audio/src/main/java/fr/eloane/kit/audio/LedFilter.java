package fr.eloane.kit.audio;

/** Le filtre « LED » de l'A500 : passe-bas de Butterworth à 2 pôles (biquad) à 3 275 Hz. */
final class LedFilter {
    private final float b0, b1, b2, a1, a2;
    private float x1, x2, y1, y2;

    LedFilter(int rate) {
        double w = Math.tan(Math.PI * Math.min(3275.0, rate * 0.45) / rate), q = Math.sqrt(2);
        double n = 1 / (1 + q * w + w * w);
        b0 = (float) (w * w * n);
        b1 = 2 * b0;
        b2 = b0;
        a1 = (float) (2 * (w * w - 1) * n);
        a2 = (float) ((1 - q * w + w * w) * n);
    }

    /** Filtre {@code frames} valeurs de {@code buf} sur place. */
    void run(float[] buf, int frames) {
        float px1 = x1, px2 = x2, py1 = y1, py2 = y2;
        for (int i = 0; i < frames; i++) {
            float x = buf[i];
            float y = b0 * x + b1 * px1 + b2 * px2 - a1 * py1 - a2 * py2;
            px2 = px1;
            px1 = x;
            py2 = py1;
            py1 = y;
            buf[i] = y;
        }
        // pas de nombres dénormaux (très lents) quand le son s'éteint
        x1 = Math.abs(px1) < 1e-20f ? 0 : px1;
        x2 = Math.abs(px2) < 1e-20f ? 0 : px2;
        y1 = Math.abs(py1) < 1e-20f ? 0 : py1;
        y2 = Math.abs(py2) < 1e-20f ? 0 : py2;
    }

    /** État d'un signal constant {@code v} : le filtre repart de là sans saut. */
    void reset(float v) {
        x1 = x2 = y1 = y2 = v;
    }
}
