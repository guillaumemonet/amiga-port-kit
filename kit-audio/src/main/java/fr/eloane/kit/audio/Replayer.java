package fr.eloane.kit.audio;

/**
 * Ce qu'ont en commun les lecteurs de musique du kit ({@link ProTracker}, {@link OctaMed}) : départ
 * et arrêt, volume, fondu, détection de boucle, filtre LED, et le partage des quatre voies de la
 * {@link Paula} avec les bruitages du jeu, comme sur l'Amiga : {@link #effect} prête une voie le
 * temps d'un son, la musique la reprend ensuite à sa note suivante.
 *
 * <p>Fils : les méthodes publiques viennent du fil du jeu ; le lecteur avance pendant le rendu de la
 * puce, à l'échantillon près. Tout se fait sous le verrou de la puce.
 */
public abstract class Replayer implements Paula.Ticker {

    protected final Paula paula;
    /** voies prêtées au jeu : la musique n'y écrit plus */
    private final boolean[] lent = new boolean[4];
    /** voies prêtées jusqu'à la fin du son du jeu */
    private final boolean[] lentUntilSilent = new boolean[4];

    private boolean started;
    private boolean ledFilter = true;
    private float volume = 1f;
    private double fadeTotal, fadeLeft; // en secondes ; fadeTotal 0 : pas de fondu
    /** passages par une ligne déjà jouée : à tenir par le lecteur */
    protected int loopCount;

    Replayer(Paula paula) {
        this.paula = paula;
    }

    /** Remet le morceau à son début (verrou tenu). */
    abstract void reset();

    /** Durée du pas en cours, en secondes. */
    abstract double tickLength();

    /** Un pas du lecteur (verrou tenu, fil audio). */
    abstract void step();

    /** Les commandes de filtre du morceau allument ou éteignent celui de la puce (vrai par défaut). */
    public Replayer ledFilter(boolean follow) {
        synchronized (paula) {
            ledFilter = follow;
            return this;
        }
    }

    /** Joue le morceau depuis le début (le reprend s'il jouait déjà). */
    public void start() {
        synchronized (paula) {
            paula.remove(this);
            reset();
            loopCount = 0;
            fadeTotal = 0;
            started = true;
            for (int c = 0; c < 4; c++) {
                if (!lent[c]) {
                    paula.channel(c).stop();
                    paula.channel(c).gain(volume);
                }
            }
            paula.add(this);
        }
    }

    /** Arrête la musique et coupe ses voies (pas celles prêtées au jeu). */
    public void stop() {
        synchronized (paula) {
            paula.remove(this);
            halt();
        }
    }

    private void halt() {
        started = false;
        fadeTotal = 0;
        for (int c = 0; c < 4; c++) {
            if (!lent[c]) {
                paula.channel(c).stop();
            }
            lent[c] = false;
            lentUntilSilent[c] = false;
        }
    }

    /** La musique joue (et n'a pas fini son fondu). */
    public boolean playing() {
        synchronized (paula) {
            return started;
        }
    }

    /** Volume de la musique, 0 à 1 (lissé). */
    public void volume(float v) {
        synchronized (paula) {
            volume = Float.isNaN(v) ? 0f : Math.max(0f, Math.min(1f, v));
        }
    }

    /** Fondu jusqu'au silence en {@code millis} ms, puis arrêt. */
    public void fadeOut(int millis) {
        synchronized (paula) {
            if (!started) {
                return;
            }
            if (millis <= 0) {
                stop();
                return;
            }
            fadeTotal = millis / 1000.0;
            fadeLeft = fadeTotal;
        }
    }

    /** Nombre de fois où le morceau est revenu sur une ligne déjà jouée (fin d'un passage). */
    public int loops() {
        synchronized (paula) {
            return loopCount;
        }
    }

    /** Prête la voie au jeu : la musique n'y écrit plus jusqu'à {@link #giveBack}. */
    public void lend(int c) {
        synchronized (paula) {
            lent[c] = true;
            lentUntilSilent[c] = false;
        }
    }

    /** Rend la voie à la musique, qui y reprend à sa note suivante. */
    public void giveBack(int c) {
        synchronized (paula) {
            if (lent[c]) {
                lent[c] = false;
                lentUntilSilent[c] = false;
                paula.channel(c).gain(gain());
            }
        }
    }

    /** La voie est prêtée au jeu. */
    public boolean lent(int c) {
        synchronized (paula) {
            return lent[c];
        }
    }

    /**
     * Un bruitage du jeu sur la voie {@code c}, une fois : la voie est prêtée par la musique le temps
     * du son, puis rendue d'elle-même. Sans musique en cours, le son est joué tout de même.
     */
    public void effect(int c, byte[] data, int offset, int length, int period, int volume) {
        synchronized (paula) {
            if (started) {
                lent[c] = true;
                lentUntilSilent[c] = true;
            }
            paula.channel(c).gain(1f).play(data, offset, length, period, volume);
        }
    }

    // ------------------------------------------------------------------ pas (fil audio)

    @Override
    public final double tick() {
        for (int c = 0; c < 4; c++) {
            if (lentUntilSilent[c] && !paula.channel(c).playing()) {
                lent[c] = false;
                lentUntilSilent[c] = false;
            }
        }
        double length = tickLength();
        step();
        if (fadeTotal > 0) {
            fadeLeft -= length;
            if (fadeLeft <= 0) {
                halt();
                return 0;
            }
        }
        if (!started) { // le morceau s'est arrêté de lui-même
            halt();
            return 0;
        }
        float g = gain();
        for (int c = 0; c < 4; c++) {
            if (!lent[c]) {
                paula.channel(c).gain(g);
            }
        }
        return tickLength();
    }

    private float gain() {
        return fadeTotal > 0 ? (float) (volume * Math.max(0, fadeLeft) / fadeTotal) : volume;
    }

    // ------------------------------------------------------------------ voies (verrou tenu)

    /** Le morceau s'arrête de lui-même à la fin du pas. */
    final void end() {
        started = false;
    }

    final void filter(boolean on) {
        if (ledFilter) {
            paula.filter(on);
        }
    }

    final boolean lentNow(int c) {
        return lent[c];
    }

    final void period(int c, int p) {
        if (!lent[c]) {
            paula.channel(c).period(p);
        }
    }

    final void volume(int c, int v) {
        if (!lent[c]) {
            paula.channel(c).volume(v);
        }
    }

    final void trigger(int c, byte[] data, int start, int bytes) {
        if (!lent[c]) {
            paula.channel(c).trigger(data, start, bytes);
        }
    }

    final void loop(int c, byte[] data, int start, int bytes) {
        if (!lent[c]) {
            paula.channel(c).loop(data, start, bytes);
        }
    }

    final void silence(int c) {
        if (!lent[c]) {
            paula.channel(c).stop();
        }
    }
}
