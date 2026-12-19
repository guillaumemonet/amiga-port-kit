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
 *       ({@link #crossfeed}, pour le casque) ;</li>
 *   <li>lecture « bloquée » comme le vrai circuit, ou lissée ({@link Resampling}) ;</li>
 *   <li>filtre « LED » de l'A500 ({@link #filter}) : passe-bas de Butterworth à 2 pôles à 3 275 Hz,
 *       toujours alimenté pour basculer sans claquement.</li>
 * </ul>
 *
 * <p>Des {@link Ticker}s (lecteur de module, routine de sons d'un jeu) sont appelés pendant le rendu,
 * à l'échantillon près : un lecteur à 50 Hz ou au tempo CIA reste juste quelle que soit la taille
 * des blocs du fil audio.
 *
 * <p>Fils : le jeu appelle les méthodes de son fil ; le fil audio appelle {@link #mix}. Tout passe
 * par le verrou de la puce, gardé le temps d'un bloc (quelques millisecondes).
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
    private final LowPass ledLeft, ledRight;
    private final float smooth;
    private float crossfeed = 0.25f;
    private boolean filter;
    private Resampling resampling = Resampling.NEAREST;

    public Paula(int rate) {
        this.rate = rate;
        for (int i = 0; i < 4; i++) {
            channels[i] = new Channel(i);
        }
        ledLeft = new LowPass(rate);
        ledRight = new LowPass(rate);
        smooth = Mixer.smoothing(rate);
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
        for (Timer x : timers) {
            if (x.ticker == t) {
                return;
            }
        }
        timers.add(new Timer(t));
    }

    public synchronized void remove(Ticker t) {
        timers.removeIf(x -> x.ticker == t);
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
            for (Timer t : timers) {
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
            for (Timer t : timers) {
                t.left -= n;
            }
            done += n;
        }
    }

    private void render(float[] out, int offset, int frames) {
        boolean linear = resampling == Resampling.LINEAR;
        float cf = crossfeed;
        for (int i = 0; i < frames; i++) {
            float l = 0, r = 0;
            for (int c = 0; c < 4; c++) {
                Channel ch = channels[c];
                ch.gainNow += (ch.gain - ch.gainNow) * smooth;
                if (!ch.dma || ch.idle || ch.period <= 0) {
                    continue;
                }
                float s = ch.sample(linear) * ch.volume * ch.gainNow;
                if (c == 0 || c == 3) {
                    l += s;
                } else {
                    r += s;
                }
                ch.advance(rate);
            }
            // une voie à fond (127 × 64) vaut environ 0,5 : deux voies d'un côté remplissent l'échelle
            l /= 16384f;
            r /= 16384f;
            float fl = ledLeft.next(l), fr = ledRight.next(r);
            if (filter) {
                l = fl;
                r = fr;
            }
            out[2 * (offset + i)] += l * (1 - cf) + r * cf;
            out[2 * (offset + i) + 1] += r * (1 - cf) + l * cf;
        }
    }

    private static final class Timer {
        final Ticker ticker;
        double left;

        Timer(Ticker t) {
            ticker = t;
        }
    }

    /** Passe-bas de Butterworth à 2 pôles (biquad), coupure du filtre LED de l'A500. */
    private static final class LowPass {
        private final float b0, b1, b2, a1, a2;
        private float x1, x2, y1, y2;

        LowPass(int rate) {
            double w = Math.tan(Math.PI * Math.min(3275.0, rate * 0.45) / rate), q = Math.sqrt(2);
            double n = 1 / (1 + q * w + w * w);
            b0 = (float) (w * w * n);
            b1 = 2 * b0;
            b2 = b0;
            a1 = (float) (2 * (w * w - 1) * n);
            a2 = (float) ((1 - q * w + w * w) * n);
        }

        float next(float x) {
            float y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = Math.abs(y) < 1e-20f ? 0 : y;
            return y;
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
        private int end;              // fin (exclue) du bloc en cours
        private byte[] loopData;      // registres de boucle mémorisés
        private int loopStart, loopLength;
        private int loopsLeft = -1;   // blocs de boucle encore à jouer, -1 : sans fin
        private int period = 428;
        private int volume;
        private float gain = 1f, gainNow = 1f;
        private int ended;

        Channel(int index) {
            this.index = index;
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
                this.period = period;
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
                    if (loopsLeft > 0) {
                        loopsLeft--;
                    }
                }
                return this;
            }
        }

        public Channel period(int p) {
            synchronized (Paula.this) {
                period = p;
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

        /** Nombre de sons arrivés à leur fin sur cette voie (l'interruption audio du jeu d'origine). */
        public int ended() {
            synchronized (Paula.this) {
                return ended;
            }
        }

        // ---- fil audio, verrou tenu

        private float sample(boolean linear) {
            int ip = (int) pos;
            int a = data[ip];
            if (!linear) {
                return a;
            }
            int nx = ip + 1;
            int b = nx < end ? data[nx]
                    : loopData != null && loopLength > 2 && loopsLeft != 0 ? loopData[loopStart] : 0;
            return a + (b - a) * (float) (pos - ip);
        }

        private void advance(int rate) {
            pos += PAL_CLOCK / Math.max(MIN_PERIOD, period) / rate;
            if (pos >= end) {
                wrap();
            }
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
