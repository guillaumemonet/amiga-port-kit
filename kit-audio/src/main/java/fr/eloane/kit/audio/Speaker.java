package fr.eloane.kit.audio;

import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * La sortie son d'un jeu. Deux façons de s'en servir :
 *
 * <ul>
 *   <li><b>le son suit le jeu</b> (à préférer) : après chaque pas de sa logique, le jeu appelle
 *       {@link #step()}, qui calcule le son de ce pas ({@link Mixer#render}) et le donne à la sortie
 *       sans jamais attendre. Musique, bruitages et image restent calés entre eux par construction :
 *       un bruitage lancé pendant un pas sonne au début du son de ce pas ;</li>
 *   <li><b>le son a son fil</b> ({@link #play()}) : pour un jeu qui ne passe pas par des pas, un fil
 *       remplit la sortie par blocs de 10 ms.</li>
 * </ul>
 *
 * <p>Dans les deux cas, ce qui attend dans la sortie est mesuré (pas seulement compté) et tenu près
 * d'une cible : assez pour ne jamais manquer entre deux pas (un écran à 60 Hz laisse 33 ms entre
 * deux pas une fois sur six), pas plus. Pour la tenir, le nombre de trames d'un pas varie un peu
 * autour de {@code fréquence / pas par seconde} ; Paula jouant à sa période, la hauteur ne bouge
 * pas. La cible monte si la sortie vient à manquer, et redescend doucement quand tout va bien. Après
 * une pause ou un arrêt du jeu (chargement), la sortie est vidée et repart de la cible, sans retard
 * accumulé.
 *
 * <p>Le rythme réel des pas est mesuré ; {@link #pace} en donne l'ordre de grandeur (50 par défaut).
 *
 * <p>{@code -Dkit.audio.debug=true} (ou {@link #debug}) écrit chaque seconde l'état de la sortie :
 * cible, tampon, retard du matériel, manques, correction, temps de calcul d'un pas.
 *
 * <p>Fils : {@link #step}, {@link #frames} et {@link #write} viennent du fil du jeu ;
 * {@link #pause} et {@link #close} de n'importe quel fil.
 */
public final class Speaker implements AutoCloseable {

    /**
     * Une sortie son de la machine, en 16 bits stéréo. Rien n'y attend : {@link #write} prend ce
     * qui tient dans le tampon et rend la main.
     */
    public interface Sink {

        /** Ouvre la sortie à cette fréquence, ou à celle de la machine si {@code rate <= 0}. */
        boolean open(int rate);

        /** La fréquence des trames données à la sortie. */
        int rate();

        /** Trames que la sortie peut garder d'avance (taille de son tampon). */
        int capacity();

        /** Le plus petit bloc que la sortie consomme d'un coup (une période du matériel), en trames. */
        int burst();

        /** Écrit sans attendre ; renvoie le nombre de trames prises. */
        int write(short[] stereo, int offset, int frames);

        /** Trames écrites et pas encore parties vers le matériel. */
        int buffered();

        /** Retard du matériel après le tampon (pilote, mélangeur du système), en trames ; 0 si inconnu. */
        default int deviceLatency() {
            return 0;
        }

        /** Nombre de fois où la sortie s'est vidée, si elle le sait ; -1 sinon. */
        default int underruns() {
            return -1;
        }

        /** Jette ce qui attend et repart à vide (après une pause ou un arrêt du jeu). */
        void reset();

        void close();

        /** Nom et réglages de la sortie (pour les journaux). */
        String name();
    }


    private final Mixer mixer;
    private final Sink sink;
    private final LongSupplier clock;
    private final int rate;
    private final int burst;
    private volatile double hint = 50;
    private volatile boolean paused, closed, resync = true;
    private volatile boolean debug = Boolean.getBoolean("kit.audio.debug");
    private Thread thread;

    // régulation
    private double stepRate = 50, carry, average;
    private int target, minTarget, maxTarget;
    private long lastStep, windowStart, calmSince;
    private int windowSteps, underrunsSeen;
    private short[] buffer = new short[0];

    // statistiques (journal)
    private long statsStart, renderNanos;
    private int statSteps, statUnderruns, statDropped, statResyncs;
    private double statCorrection;

    Speaker(Mixer mixer, Sink sink, LongSupplier clock) {
        this.mixer = mixer;
        this.sink = sink;
        this.clock = clock;
        this.rate = mixer.rate();
        this.burst = Math.max(1, Math.min(sink.burst(), rate / 10));
        retarget();
    }

    /**
     * Ouvre la première de ces sorties qui marche, à la fréquence de la machine, avec un
     * {@link Mixer} à cette fréquence ({@link #mixer()}) ; en silence si aucune ne s'ouvre.
     */
    public static Speaker open(Sink... sinks) {
        Sink sink = first(0, sinks);
        return new Speaker(new Mixer(sink.rate()), sink, System::nanoTime);
    }

    /** Pareil, à la fréquence de ce mélangeur (la sortie convertit si la machine en a une autre). */
    public static Speaker open(Mixer mixer, Sink... sinks) {
        return new Speaker(mixer, first(mixer.rate(), sinks), System::nanoTime);
    }

    private static Sink first(int rate, Sink... sinks) {
        for (Sink s : sinks) {
            try {
                if (s.open(rate)) {
                    return s;
                }
            } catch (RuntimeException | LinkageError e) {
                System.err.println("kit-audio: " + s.getClass().getSimpleName() + " unavailable: " + e);
            }
        }
        Sink s = new Silence();
        s.open(rate > 0 ? rate : Mixer.RATE);
        return s;
    }

    public Mixer mixer() {
        return mixer;
    }

    public int rate() {
        return rate;
    }

    /** La sortie en service. */
    public String output() {
        return sink.name();
    }

    /** Journal de l'état de la sortie, chaque seconde. */
    public Speaker debug(boolean on) {
        debug = on;
        return this;
    }

    /** Ordre de grandeur du rythme des pas (50 par défaut) ; le rythme réel est mesuré. */
    public void pace(double stepsPerSecond) {
        if (stepsPerSecond > 0) {
            hint = stepsPerSecond;
        }
    }

    // ------------------------------------------------------------------ le son suit le jeu

    /** Calcule et joue le son d'un pas du jeu. */
    public synchronized void step() {
        int n = frames();
        if (n <= 0) {
            return;
        }
        if (buffer.length < n * 2) {
            buffer = new short[n * 2];
        }
        long t = System.nanoTime();
        mixer.render(buffer, n);
        renderNanos += System.nanoTime() - t; // temps de calcul : horloge réelle
        write(buffer, n);
    }

    /**
     * Le nombre de trames du pas qui commence, pour un jeu qui fabrique son son lui-même (puce
     * émulée) et le donne ensuite à {@link #write}. Appelé une fois par pas ; 0 en pause.
     */
    public synchronized int frames() {
        if (closed || paused) {
            resync = true;
            return 0;
        }
        long now = clock.getAsLong();
        // le jeu s'est arrêté plus longtemps que l'avance tenue (chargement, à-coup) : la sortie
        // s'est vidée par sa faute, pas par celle de la sortie ; on repart de la cible
        boolean stalled = lastStep != 0
                && now - lastStep > (target + 2L * stepFrames()) * 1_000_000_000L / rate;
        lastStep = now;
        measureRate(now, stalled || resync);
        if (resync || stalled) {
            restart(now);
        } else {
            watchUnderruns(now);
        }
        int buffered = Math.max(0, sink.buffered());
        average += (buffered - average) * 0.1;
        // trames de ce pas au rythme mesuré, plus une correction vers la cible
        double exact = rate / stepRate + carry;
        int base = (int) exact;
        carry = exact - base;
        double error = target - average;
        double limit = (Math.abs(error) > rate / stepRate / 2 ? 0.10 : 0.01) * base;
        int correction = (int) Math.round(Math.max(-limit, Math.min(limit, error / 25)));
        statCorrection += (double) correction / base;
        report(now);
        return Math.max(1, base + correction);
    }

    /** Donne à la sortie des trames fabriquées par le jeu (voir {@link #frames}). */
    public synchronized void write(short[] stereo, int frames) {
        if (closed) {
            return;
        }
        int done = 0;
        while (done < frames) {
            int n = sink.write(stereo, done * 2, frames - done);
            if (n <= 0) {
                statDropped += frames - done; // tampon plein : n'arrive pas si la cible est tenue
                break;
            }
            done += n;
        }
        statSteps++;
    }

    // ------------------------------------------------------------------ le son a son fil

    /** Lance un fil qui remplit la sortie par blocs de 10 ms (jeu sans pas). Renvoie ce Speaker. */
    public synchronized Speaker play() {
        if (thread == null && !closed) {
            pace(100);
            thread = new Thread(this::run, "kit-audio");
            thread.setDaemon(true);
            thread.setPriority(Thread.MAX_PRIORITY);
            thread.start();
        }
        return this;
    }

    private void run() {
        while (!closed) {
            boolean wrote = false;
            synchronized (this) {
                if (!paused && !closed && (resync || sink.buffered() < target)) {
                    step();
                    wrote = true;
                }
            }
            if (!wrote) {
                try {
                    Thread.sleep(paused ? 10 : 2);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ pause, fin

    /**
     * Pause du jeu (fenêtre réduite, arrière-plan, Options) : plus de son à calculer ; ce qui
     * attendait se termine (quelques dizaines de ms), puis la sortie repart à vide à la reprise.
     */
    public void pause(boolean on) {
        paused = on;
        if (!on) {
            resync = true;
        }
    }

    public boolean paused() {
        return paused;
    }

    @Override
    public void close() {
        closed = true;
        Thread t = thread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this) {
            try {
                sink.close();
            } catch (RuntimeException ignored) {
                // au mieux
            }
        }
    }

    // ------------------------------------------------------------------ régulation

    private int stepFrames() {
        return (int) Math.round(rate / stepRate);
    }

    /** Bornes de la cible : au moins une période du matériel plus un pas, au plus un quart de seconde. */
    private void retarget() {
        int step = stepFrames();
        minTarget = burst + step;
        maxTarget = Math.max(minTarget, Math.min(rate / 4, sink.capacity() - 2 * step));
        target = Math.max(minTarget, Math.min(maxTarget, target == 0 ? minTarget + step / 2 : target));
    }

    private void measureRate(long now, boolean restart) {
        if (restart || windowStart == 0) {
            windowStart = now;
            windowSteps = 0;
            if (Math.abs(stepRate - hint) > hint * 0.5) {
                stepRate = hint;
                retarget();
            }
            return;
        }
        windowSteps++;
        long span = now - windowStart;
        if (span >= 500_000_000L) {
            double measured = windowSteps * 1e9 / span;
            measured = Math.max(hint * 0.5, Math.min(hint * 2, measured));
            stepRate += (measured - stepRate) * 0.5;
            windowStart = now;
            windowSteps = 0;
            retarget();
        }
    }

    /** Repart à vide, puis remplit de silence jusqu'à la cible. */
    private void restart(long now) {
        sink.reset();
        resync = false;
        statResyncs++;
        silence(target);
        average = target;
        underrunsSeen = sink.underruns();
        calmSince = now;
    }

    private void watchUnderruns(long now) {
        int u = sink.underruns();
        int buffered = sink.buffered();
        if (buffered <= 0 || (u >= 0 && u > underrunsSeen)) {
            underrunsSeen = u;
            statUnderruns++;
            target = Math.min(maxTarget, target + stepFrames() / 2);
            calmSince = now;
            silence(target - Math.max(0, buffered)); // le trou s'est entendu : retour à la cible
            average = target;
        } else if (now - calmSince > 10_000_000_000L && target > minTarget) {
            target = Math.max(minTarget, target - rate / 1000); // 1 ms de moins par seconde calme
            calmSince = now - 9_000_000_000L;
        }
    }

    private void silence(int frames) {
        if (frames <= 0) {
            return;
        }
        short[] zero = new short[Math.min(frames, rate / 10) * 2];
        while (frames > 0) {
            int n = sink.write(zero, 0, Math.min(frames, zero.length / 2));
            if (n <= 0) {
                return;
            }
            frames -= n;
        }
    }

    private void report(long now) {
        if (statsStart == 0) {
            statsStart = now;
            return;
        }
        if (now - statsStart < 1_000_000_000L) {
            return;
        }
        if (debug) {
            double ms = 1000.0 / rate;
            int steps = Math.max(1, statSteps);
            System.out.println(String.format(Locale.ROOT,
                    "kit-audio: %s | %.1f pas/s | cible %.0f ms, tampon %.0f ms, matériel +%.0f ms | "
                            + "manques %d, perdu %d, reprises %d | correction %+.2f %% | calcul %.3f ms/pas",
                    sink.name(), stepRate, target * ms, average * ms, sink.deviceLatency() * ms,
                    statUnderruns, statDropped, statResyncs, statCorrection * 100 / steps,
                    renderNanos / 1e6 / steps));
        }
        statsStart = now;
        statSteps = statUnderruns = statDropped = statResyncs = 0;
        statCorrection = 0;
        renderNanos = 0;
    }

    // ------------------------------------------------------------------ silence

    /** Pas de sortie : le temps passe au rythme de l'horloge, en silence. */
    static final class Silence implements Sink {
        private int rate;
        private long written, start;

        @Override
        public boolean open(int rate) {
            this.rate = rate > 0 ? rate : Mixer.RATE;
            reset();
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
            return rate / 100;
        }

        @Override
        public int write(short[] stereo, int offset, int frames) {
            int n = Math.max(0, Math.min(frames, capacity() - buffered()));
            written += n;
            return n;
        }

        @Override
        public int buffered() {
            long b = written - (System.nanoTime() - start) * rate / 1_000_000_000L;
            if (b < 0) { // vidé : l'horloge repart d'ici
                reset();
                return 0;
            }
            return (int) b;
        }

        @Override
        public void reset() {
            written = 0;
            start = System.nanoTime();
        }

        @Override
        public void close() {
        }

        @Override
        public String name() {
            return "silence " + rate + " Hz";
        }
    }
}
