package fr.eloane.kit.display;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Pour un jeu qui tourne sur son propre fil : le jeu pose une image avec {@link #present} et
 * attend le pas suivant avec {@link #waitFrame}, que l'affichage lui donne au rythme de l'écran.
 *
 * <pre>{@code
 * ThreadedGame link = new ThreadedGame();
 * new Thread(() -> { while (link.waitFrame()) { jeu.avance(link.pad()); link.present(pixels, w, h); } }).start();
 * window.run(link);
 * }</pre>
 */
public final class ThreadedGame implements Game {

    /** Pas d'avance au plus, quand le jeu prend du retard. */
    private static final int MAX_TICKS = 3;

    private final Semaphore ticks = new Semaphore(0);
    private final Object lock = new Object();
    private int[] latest = new int[0];
    private int width;
    private int height;
    private long count;
    private volatile Pad pad = Pad.NONE;
    private volatile boolean closed;

    // côté affichage
    private int[] shown = new int[0];
    private long shownCount = -1;
    private boolean ticked;

    // ------------------------------------------------------------------ côté jeu

    /** Pose une image (copiée). */
    public void present(int[] rgb, int w, int h) {
        synchronized (lock) {
            if (latest.length < w * h) {
                latest = new int[w * h];
            }
            System.arraycopy(rgb, 0, latest, 0, w * h);
            width = w;
            height = h;
            count++;
            lock.notifyAll();
        }
    }

    /** Attend le pas suivant ; false quand l'affichage est fermé. */
    public boolean waitFrame() {
        try {
            while (!closed) {
                if (ticks.tryAcquire(100, TimeUnit.MILLISECONDS)) {
                    return !closed;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    /** Oublie les pas en attente (après un chargement long, pour ne pas rattraper). */
    public void reset() {
        ticks.drainPermits();
    }

    /** L'état de la manette au dernier pas donné par l'affichage. */
    public Pad pad() {
        return pad;
    }

    public boolean closed() {
        return closed;
    }

    /** Ferme le lien : {@link #waitFrame} renvoie false. Appelé par l'affichage quand il se ferme. */
    public void close() {
        closed = true;
        ticks.release(MAX_TICKS);
    }

    // ------------------------------------------------------------------ côté affichage

    @Override
    public void step(Pad p) {
        pad = p;
        if (ticks.availablePermits() < MAX_TICKS) {
            ticks.release();
        }
        ticked = true;
    }

    /**
     * La dernière image posée. Après un pas, attend un peu (au plus 12 ms) l'image de ce pas, pour
     * qu'elle parte sur cette image de l'écran.
     */
    @Override
    public Frame frame() {
        synchronized (lock) {
            if (ticked) {
                ticked = false;
                long until = System.nanoTime() + 12_000_000L;
                while (count == shownCount && !closed) {
                    long left = until - System.nanoTime();
                    if (left <= 0) {
                        break;
                    }
                    try {
                        lock.wait(Math.max(1, left / 1_000_000L));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (width == 0) {
                return null;
            }
            if (shown.length < width * height) {
                shown = new int[width * height];
            }
            System.arraycopy(latest, 0, shown, 0, width * height);
            shownCount = count;
            return new Frame(shown, width, height);
        }
    }
}
