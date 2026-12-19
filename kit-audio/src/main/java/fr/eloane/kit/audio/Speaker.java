package fr.eloane.kit.audio;

import java.util.List;

/**
 * Le fil audio : demande au {@link Mixer} des blocs de 10 ms et les donne à une sortie
 * ({@link Sink} : OpenAL ou Java Sound sur desktop, AudioTrack sur Android). La sortie, qui bloque
 * quand son tampon est plein, cale le rythme.
 *
 * <p>Les sorties sont essayées dans l'ordre, sur le fil audio (OpenAL veut tout faire du même fil) ;
 * si aucune ne s'ouvre, le son est rendu en silence au bon rythme, et le jeu ne voit pas la
 * différence.
 *
 * <p>{@link #pause} arrête le rendu et la sortie (application en arrière-plan, fenêtre réduite) ;
 * {@link #close} se fait de tout fil, même pendant une pause.
 */
public final class Speaker implements AutoCloseable {

    /** Une sortie son de la machine. Toutes ses méthodes sont appelées du fil audio. */
    public interface Sink {

        /** Ouvre la sortie en 16 bits stéréo ; false si elle n'est pas disponible. */
        boolean open(int rate, int blockFrames);

        /** Joue {@code frames} trames (gauche, droite entrelacées) ; bloque si le tampon est plein. */
        void write(short[] stereo, int frames);

        /** Met la sortie en pause, ou la relance. */
        void pause(boolean on);

        void close();

        /** Nom de la sortie (pour les journaux). */
        String name();
    }

    private final Mixer mixer;
    private final List<Sink> sinks;
    private final Thread thread;
    private final Object state = new Object();
    private volatile boolean paused, closed;
    private volatile String output = "…";

    private Speaker(Mixer mixer, List<Sink> sinks) {
        this.mixer = mixer;
        this.sinks = sinks;
        thread = new Thread(this::run, "kit-audio");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY);
    }

    /** Lance le fil audio sur la première de ces sorties qui s'ouvre. */
    public static Speaker start(Mixer mixer, Sink... sinks) {
        Speaker s = new Speaker(mixer, List.of(sinks));
        s.thread.start();
        return s;
    }

    /** La sortie en service (« silence » si aucune ne s'est ouverte). */
    public String output() {
        return output;
    }

    public Mixer mixer() {
        return mixer;
    }

    /** Pause : plus de rendu ni de son, jusqu'à {@code pause(false)}. */
    public void pause(boolean on) {
        synchronized (state) {
            paused = on;
            state.notifyAll();
        }
    }

    public boolean paused() {
        return paused;
    }

    /** Arrête le fil audio et ferme la sortie (attend au plus une seconde). */
    @Override
    public void close() {
        synchronized (state) {
            closed = true;
            state.notifyAll();
        }
        if (Thread.currentThread() != thread) {
            try {
                thread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void run() {
        int rate = mixer.rate();
        int block = Math.max(64, rate / 100);
        Sink sink = null;
        for (Sink s : sinks) {
            try {
                if (s.open(rate, block)) {
                    sink = s;
                    break;
                }
            } catch (RuntimeException | LinkageError e) {
                System.err.println("kit-audio: " + s.name() + " unavailable: " + e);
            }
        }
        if (sink == null) {
            sink = new Silence();
            sink.open(rate, block);
        }
        output = sink.name();
        short[] buf = new short[block * 2];
        boolean sinkPaused = false;
        try {
            while (!closed) {
                if (paused) {
                    if (!sinkPaused) {
                        sink.pause(true);
                        sinkPaused = true;
                    }
                    synchronized (state) {
                        while (paused && !closed) {
                            state.wait();
                        }
                    }
                    continue;
                }
                if (sinkPaused) {
                    sink.pause(false);
                    sinkPaused = false;
                }
                mixer.render(buf, block);
                sink.write(buf, block);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            System.err.println("kit-audio: " + sink.name() + " failed: " + e);
        } finally {
            try {
                sink.close();
            } catch (RuntimeException ignored) {
                // au mieux
            }
        }
    }

    /** Pas de sortie : le temps passe au rythme du son, en silence. */
    static final class Silence implements Sink {
        private long next;
        private long blockNanos;

        @Override
        public boolean open(int rate, int blockFrames) {
            blockNanos = blockFrames * 1_000_000_000L / rate;
            next = System.nanoTime();
            return true;
        }

        @Override
        public void write(short[] stereo, int frames) {
            next += blockNanos;
            long wait = next - System.nanoTime();
            if (wait > 0) {
                try {
                    Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } else if (wait < -blockNanos * 10) {
                next = System.nanoTime(); // longtemps en retard : on ne rattrape pas
            }
        }

        @Override
        public void pause(boolean on) {
            next = System.nanoTime();
        }

        @Override
        public void close() {
        }

        @Override
        public String name() {
            return "silence";
        }
    }
}
