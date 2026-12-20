package fr.eloane.kit.audio;

import java.util.ArrayList;
import java.util.List;

/**
 * La puce son de l'Amiga : 4 voies qui lisent des échantillons 8 bits signés, à la période donnée
 * (horloge PAL 3 546 895 Hz / période), volume 0 à 64.
 *
 * <p>Comportement du circuit reproduit :
 * <ul>
 *   <li>une voie joue un bloc ({@link Channel#play}), puis enchaîne sur les registres de boucle
 *       mémorisés ({@link Channel#loop}) ; sans boucle, elle se tait mais reste « en marche » : une
 *       boucle donnée ensuite part aussitôt (le changement d'instrument des lecteurs de modules) ;</li>
 *   <li>la fin d'un son incrémente {@link Channel#ended()}, comme l'interruption audio qu'attend le
 *       jeu d'origine ;</li>
 *   <li>voies 0 et 3 à gauche, 1 et 2 à droite, avec un peu de chaque côté dans l'autre
 *       ({@link #crossfeed}, pour le casque) ; une voie peut aussi être placée où l'on veut
 *       ({@link Channel#pan}, pour les jeux qui placent leurs sons) ;</li>
 *   <li>lecture « bloquée » comme le vrai circuit, ou lissée ({@link Resampling}) ;</li>
 *   <li>filtre « LED » de l'A500 ({@link #filter}) : passe-bas de Butterworth à 2 pôles à 3 275 Hz,
 *       calculé seulement quand il est allumé, et repris sans claquement.</li>
 * </ul>
 *
 * <p>Des {@link Ticker}s (lecteur de module, routine de sons d'un jeu) sont appelés pendant le rendu,
 * à l'échantillon près : un lecteur à 50 Hz ou au tempo CIA reste juste quelle que soit la taille
 * des blocs du fil audio.
 *
 * <p>Fils : en général le jeu appelle {@link #mix} lui-même, après chaque pas ({@link Speaker#step}),
 * et rien n'attend. Si le son a son propre fil ({@link Speaker#play}), tout passe par le verrou de
 * la puce, gardé le temps d'un bloc.
 *
 * <p>Rendu : chaque voie est calculée d'un trait sur le bloc (pas d'avancée calculé au changement
 * de période, voies muettes sautées, gain en rampe sur le bloc), sans aucune allocation.
 */
public final class Paula implements Source {

    /** Horloge de la puce sur un Amiga PAL. */
    public static final double PAL_CLOCK = 3546895.0;

    /** Plus petite période jouée (la plus aiguë de ProTracker). */
    public static final int MIN_PERIOD = 113;

    /** Lecture des échantillons entre deux points. */
    public enum Resampling {
        /** Le point en cours, tenu jusqu'au suivant, comme le vrai circuit. */
        NEAREST,
        /** Interpolation linéaire entre deux points : plus doux, moins « Amiga ». */
        LINEAR
    }

    /**
     * Un code appelé à intervalles réguliers pendant le rendu (lecteur de module à 50 Hz ou au
     * tempo CIA, routine de sons d'un jeu). Il agit sur les voies de la puce.
     */
    public interface Ticker {
        /**
         * Un pas. Renvoie le délai jusqu'au pas suivant, en secondes ; zéro ou moins pour s'arrêter
         * (le ticker est alors retiré).
         */
        double tick();
    }

    private final int rate;
    private final Channel[] channels = new Channel[4];
    private final List<Timer> timers = new ArrayList<>();
    private final LedFilter ledLeft, ledRight;
    private final double smoothLog;     // ln(1 - lissage) : décroissance du gain par trame
    private float crossfeed = 0.25f;
    private boolean filter, filtering;
    private Resampling resampling = Resampling.NEAREST;
    private float[] left = new float[0], right = new float[0], mono = new float[0];
    private float lastLeft, lastRight;

    public Paula(int rate) {
        this.rate = rate;
        for (int i = 0; i < 4; i++) {
            channels[i] = new Channel(i);
        }
        ledLeft = new LedFilter(rate);
        ledRight = new LedFilter(rate);
        smoothLog = Math.log(1 - Mixer.smoothing(rate));
    }

    public int rate() {
        return rate;
    }

    /** La voie 0 à 3. */
    public Channel channel(int i) {
        return channels[i];
    }

    /** Part de chaque côté envoyée dans l'autre, 0 (stéréo dure de l'Amiga) à 0,5 (mono). */
    public synchronized Paula crossfeed(float c) {
        crossfeed = Math.max(0f, Math.min(0.5f, c));
        return this;
    }

    /** Filtre « LED » allumé (son assourdi, comme l'A500 quand le voyant baisse). */
    public synchronized Paula filter(boolean on) {
        filter = on;
        return this;
    }

    public synchronized boolean filter() {
        return filter;
    }

    public synchronized Paula resampling(Resampling r) {
        resampling = r;
        return this;
    }

    /** Ajoute un ticker, appelé une première fois au début du prochain rendu. */
    public synchronized void add(Ticker t) {
        for (int i = 0; i < timers.size(); i++) {
            if (timers.get(i).ticker == t) {
                return;
            }
        }
        timers.add(new Timer(t));
    }

    public synchronized void remove(Ticker t) {
        for (int i = timers.size() - 1; i >= 0; i--) {
            if (timers.get(i).ticker == t) {
                timers.remove(i);
            }
        }
    }

    /** Coupe les 4 voies. */
    public synchronized void stopAll() {
        for (Channel c : channels) {
            c.stop();
        }
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public synchronized void mix(float[] out, int frames) {
        int done = 0;
        while (done < frames) {
            int n = frames - done;
            Timer due = null;
            for (int i = 0; i < timers.size(); i++) {
                Timer t = timers.get(i);
                if (t.left <= 0) {
                    due = t;
                    break;
                }
                n = Math.min(n, (int) Math.ceil(t.left));
            }
            if (due != null) {
                double next = due.ticker.tick();
                if (next > 0) {
                    due.left += next * rate;
                    if (due.left <= 0) {
                        due.left = 1; // jamais deux pas sur le même échantillon
                    }
                } else {
                    timers.remove(due);
                }
                continue;
            }
            render(out, done, n);
            for (int i = 0; i < timers.size(); i++) {
                timers.get(i).left -= n;
            }
            done += n;
        }
    }

    private void render(float[] out, int offset, int frames) {
        if (left.length < frames) {
            left = new float[frames];
            right = new float[frames];
            mono = new float[frames];
        }
        float[] l = left, r = right;
        java.util.Arrays.fill(l, 0, frames, 0f);
        java.util.Arrays.fill(r, 0, frames, 0f);
        boolean linear = resampling == Resampling.LINEAR;
        double decay = Math.exp(smoothLog * frames);
        boolean sound = false;
        for (int c = 0; c < 4; c++) {
            Channel ch = channels[c];
            if (Float.isNaN(ch.pan)) {
                sound |= ch.render(c == 0 || c == 3 ? l : r, frames, linear, decay);
            } else {
                float[] m = mono;
                java.util.Arrays.fill(m, 0, frames, 0f);
                if (ch.render(m, frames, linear, decay)) {
                    float gl = ch.panLeft, gr = ch.panRight;
                    for (int i = 0; i < frames; i++) {
                        l[i] += m[i] * gl;
                        r[i] += m[i] * gr;
                    }
                    sound = true;
                }
            }
        }
        if (filter != filtering) {
            if (filter) { // reprise sans claquement : le filtre part de la dernière valeur sortie
                ledLeft.reset(lastLeft);
                ledRight.reset(lastRight);
            }
            filtering = filter;
        }
        if (filtering) {
            ledLeft.run(l, frames);
            ledRight.run(r, frames);
            sound = true;
        } else if (!sound) {
            lastLeft = 0;
            lastRight = 0;
            return; // rien à ajouter
        }
        lastLeft = l[frames - 1];
        lastRight = r[frames - 1];
        float cf = crossfeed, keep = 1 - cf;
        if (cf == 0f) {
            for (int i = 0, j = 2 * offset; i < frames; i++, j += 2) {
                out[j] += l[i];
                out[j + 1] += r[i];
            }
        } else {
            for (int i = 0, j = 2 * offset; i < frames; i++, j += 2) {
                float a = l[i], b = r[i];
                out[j] += a * keep + b * cf;
                out[j + 1] += b * keep + a * cf;
            }
        }
    }

    private static final class Timer {
        final Ticker ticker;
        double left;

        Timer(Ticker t) {
            ticker = t;
        }
    }

    // ------------------------------------------------------------------ voies

    /** Une voie de la puce. Les longueurs sont en octets (paires, comme les registres en mots). */
    public final class Channel {

        private final int index;
        private boolean dma;          // voie en marche (suit les boucles)
        private boolean idle;         // en marche mais muette : bloc fini sans boucle
        private byte[] data;
        private double pos;
        private double step;          // avancée par trame, calculée au changement de période
        private int end;              // fin (exclue) du bloc en cours
        private byte[] loopData;      // registres de boucle mémorisés
        private int loopStart, loopLength;
        private int loopsLeft = -1;   // blocs de boucle encore à jouer, -1 : sans fin
        private int period = 428;
        private int volume;
        private float gain = 1f, gainNow = 1f;
        private float pan = Float.NaN, panLeft, panRight; // NaN : le côté du circuit
        private int ended, blocks;

        Channel(int index) {
            this.index = index;
            setPeriod(period);
        }

        public int index() {
            return index;
        }

        /**
         * Joue {@code length} octets de {@code data} depuis {@code offset}, une fois : la boucle
         * mémorisée est effacée (la voie se tait à la fin, sauf {@link #loop} donné ensuite).
         */
        public Channel play(byte[] data, int offset, int length, int period, int volume) {
            synchronized (Paula.this) {
                loopData = null;
                loopLength = 0;
                loopsLeft = -1;
                trigger(data, offset, length);
                setPeriod(period);
                this.volume = clampVolume(volume);
                return this;
            }
        }

        /**
         * Lance le bloc sans toucher à la boucle mémorisée (le DMA du circuit : les lecteurs de
         * modules donnent la boucle juste après). Une longueur nulle laisse la voie en marche, muette.
         */
        public Channel trigger(byte[] data, int offset, int length) {
            synchronized (Paula.this) {
                dma = true;
                this.data = data;
                int e = data == null ? 0 : Math.min(data.length, offset + Math.max(0, length));
                if (e <= offset) {
                    idle = true;
                    return this;
                }
                idle = false;
                pos = offset;
                end = e;
                blocks++;
                return this;
            }
        }

        /** Boucle sans fin sur ce bloc à la fin du bloc en cours ; 2 octets ou moins : pas de boucle. */
        public Channel loop(byte[] data, int offset, int length) {
            return loop(data, offset, length, -1);
        }

        /**
         * Boucle sur ce bloc à la fin du bloc en cours, {@code times} fois (-1 : sans fin), puis
         * silence. Si la voie est en marche mais muette, la boucle part aussitôt.
         */
        public Channel loop(byte[] data, int offset, int length, int times) {
            synchronized (Paula.this) {
                loopData = data;
                loopStart = offset;
                loopLength = data == null ? 0 : Math.max(0, Math.min(length, data.length - offset));
                loopsLeft = times;
                if (dma && idle && loopLength > 2 && times != 0) {
                    idle = false;
                    this.data = data;
                    pos = offset;
                    end = offset + loopLength;
                    blocks++;
                    if (loopsLeft > 0) {
                        loopsLeft--;
                    }
                }
                return this;
            }
        }

        public Channel period(int p) {
            synchronized (Paula.this) {
                setPeriod(p);
                return this;
            }
        }

        public Channel volume(int v) {
            synchronized (Paula.this) {
                volume = clampVolume(v);
                return this;
            }
        }

        /** Gain de la voie, 0 à 1, lissé (volume de la musique, fondu) ; 1 par défaut. */
        public Channel gain(float g) {
            synchronized (Paula.this) {
                gain = Float.isNaN(g) ? 0f : Math.max(0f, Math.min(1f, g));
                return this;
            }
        }

        /**
         * Place la voie de -1 (à gauche) à 1 (à droite), à puissance constante ; NaN la remet de son
         * côté sur l'Amiga (voies 0 et 3 à gauche, 1 et 2 à droite).
         */
        public Channel pan(float p) {
            synchronized (Paula.this) {
                if (Float.isNaN(p)) {
                    pan = Float.NaN;
                } else {
                    pan = Math.max(-1f, Math.min(1f, p));
                    double a = (pan + 1) * Math.PI / 4;
                    panLeft = (float) Math.cos(a);
                    panRight = (float) Math.sin(a);
                }
                return this;
            }
        }

        public int period() {
            synchronized (Paula.this) {
                return period;
            }
        }

        public int volume() {
            synchronized (Paula.this) {
                return volume;
            }
        }

        /** Coupe la voie (DMA arrêté). */
        public void stop() {
            synchronized (Paula.this) {
                dma = false;
                idle = false;
                data = null;
                loopData = null;
            }
        }

        /** Un son est en cours (bloc ou boucle). */
        public boolean playing() {
            synchronized (Paula.this) {
                return dma && !idle;
            }
        }

        /**
         * Nombre de blocs lancés sur cette voie, début de son ou reprise de boucle : l'interruption
         * audio du circuit, qui tombe quand il relit l'adresse et la longueur.
         */
        public int blocks() {
            synchronized (Paula.this) {
                return blocks;
            }
        }

        /** Nombre de sons arrivés à leur fin sur cette voie (l'interruption audio du jeu d'origine). */
        public int ended() {
            synchronized (Paula.this) {
                return ended;
            }
        }

        // ---- fil du rendu, verrou tenu

        private void setPeriod(int p) {
            period = p;
            step = PAL_CLOCK / Math.max(MIN_PERIOD, p) / rate;
        }

        /**
         * Ajoute {@code frames} trames de la voie à {@code buf} ; le gain va de sa valeur actuelle
         * vers la cible en rampe sur le bloc. Renvoie false si la voie n'a rien joué.
         */
        private boolean render(float[] buf, int frames, boolean linear, double decay) {
            float g0 = gainNow, g1 = (float) (gain + (g0 - gain) * decay);
            if (Math.abs(g1 - gain) < 1e-4f) {
                g1 = gain;
            }
            gainNow = g1;
            if (!dma || idle || period <= 0) {
                return false;
            }
            float scale = volume / 16384f; // une voie à fond (127 × 64) vaut environ 0,5
            float m = g0 * scale, dm = (g1 - g0) * scale / frames;
            byte[] d = data;
            double p = pos, st = step;
            int e = end;
            for (int i = 0; i < frames; i++) {
                int ip = (int) p;
                if (linear) {
                    int a = d[ip], nx = ip + 1;
                    int b = nx < e ? d[nx]
                            : loopData != null && loopLength > 2 && loopsLeft != 0 ? loopData[loopStart] : 0;
                    buf[i] += (a + (b - a) * (float) (p - ip)) * m;
                } else {
                    buf[i] += d[ip] * m;
                }
                m += dm;
                p += st;
                if (p >= e) {
                    pos = p;
                    wrap();
                    if (idle) {
                        return true;
                    }
                    d = data;
                    p = pos;
                    e = end;
                }
            }
            pos = p;
            return true;
        }

        private void wrap() {
            if (loopData != null && loopLength > 2 && loopsLeft != 0) {
                double over = pos - end;
                if (over >= loopLength) {
                    over %= loopLength;
                }
                data = loopData;
                pos = loopStart + over;
                end = loopStart + loopLength;
                blocks++;
                if (loopsLeft > 0) {
                    loopsLeft--;
                }
            } else {
                idle = true;
                ended++;
            }
        }
    }

    private static int clampVolume(int v) {
        return Math.max(0, Math.min(64, v));
    }
}
