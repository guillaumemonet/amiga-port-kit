package fr.eloane.kit.net;

import java.io.Closeable;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Une liaison qui attend l'autre joueur, en tâche de fond : le menu continue de s'afficher.
 *
 * <pre>{@code
 * // à chaque image du menu :
 * SerialLink link = pending.poll();       // null : personne encore
 * if (pending.incompatible()) …           // prévenir : l'autre joueur a une autre version du jeu
 * if (echap) pending.close();             // abandon
 * }</pre>
 */
public final class PendingLink implements AutoCloseable {

    private final int port;
    private final List<Closeable> resources = new ArrayList<>();
    private SerialLink link;
    private LinkException failure;
    private boolean delivered;
    private boolean finished;
    private boolean incompatible;
    private volatile boolean discoverable;

    PendingLink(int port) {
        this.port = port;
    }

    /** Port TCP d'écoute du maître, à donner à l'autre joueur s'il se connecte par adresse ; 0 chez un client. */
    public int port() {
        return port;
    }

    /** Maître : true s'il répond aux recherches du réseau ; sinon il faut le joindre par son adresse. */
    public boolean discoverable() {
        return discoverable;
    }

    /**
     * true dès qu'un joueur du même jeu a été vu avec une autre version, chez le maître comme chez le
     * client, et le reste ensuite. La recherche continue : un joueur compatible peut encore arriver, c'est
     * au jeu de prévenir le sien. Seule la connexion à une adresse précise s'arrête là, et {@link #poll}
     * lance alors {@code INCOMPATIBLE}.
     */
    public synchronized boolean incompatible() {
        return incompatible;
    }

    /**
     * La liaison, ou null tant que l'autre joueur n'est pas là.
     *
     * @throws LinkException recherche abandonnée ou impossible
     */
    public synchronized SerialLink poll() {
        if (link != null) {
            delivered = true;
            return link;
        }
        if (failure != null) {
            throw new LinkException(failure.reason(), failure.getMessage(), failure);
        }
        return null;
    }

    /**
     * Attend l'autre joueur ; passé ce délai, la recherche est abandonnée.
     *
     * @throws LinkException personne ({@code NOT_FOUND}), ou seulement une autre version du jeu ({@code INCOMPATIBLE})
     */
    public SerialLink await(Duration timeout) {
        long end = System.nanoTime() + timeout.toNanos();
        synchronized (this) {
            while (!finished) {
                long left = end - System.nanoTime();
                if (left <= 0) {
                    break;
                }
                try {
                    wait(left / 1_000_000 + 1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (Thread.currentThread().isInterrupted()) {
            fail(new LinkException(LinkException.Reason.CANCELLED, "recherche interrompue"));
        } else {
            fail(incompatible()
                    ? new LinkException(LinkException.Reason.INCOMPATIBLE, "l'autre joueur a une autre version du jeu")
                    : new LinkException(LinkException.Reason.NOT_FOUND, "aucun autre joueur trouvé"));
        }
        return poll();
    }

    /** Abandonne la recherche. Sans effet sur une liaison déjà rendue par {@link #poll} ou {@link #await}. */
    @Override
    public void close() {
        SerialLink unused;
        synchronized (this) {
            unused = delivered ? null : link;
            if (unused != null) {
                link = null;
                failure = new LinkException(LinkException.Reason.CANCELLED, "recherche abandonnée");
            }
        }
        if (unused != null) {
            unused.close();
        }
        fail(new LinkException(LinkException.Reason.CANCELLED, "recherche abandonnée"));
    }

    /** Chez un maître, la recherche est visible du réseau. */
    void setDiscoverable() {
        discoverable = true;
    }

    synchronized void sawIncompatible() {
        incompatible = true;
    }

    synchronized boolean finished() {
        return finished;
    }

    /** Pause d'un fil de recherche, écourtée par la fin de celle-ci. */
    synchronized void pause(long ms) {
        if (!finished) {
            try {
                wait(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Ressource fermée à la fin de la recherche, ce qui débloque le fil qui l'utilise. */
    void own(Closeable c) {
        synchronized (this) {
            if (!finished) {
                resources.add(c);
                return;
            }
        }
        closeQuietly(c);
    }

    synchronized void disown(Closeable c) {
        resources.remove(c);
    }

    void complete(SerialLink l) {
        synchronized (this) {
            if (!finished) {
                link = l;
                finish();
                return;
            }
        }
        l.close();
    }

    synchronized void fail(LinkException e) {
        if (!finished) {
            failure = e;
            finish();
        }
    }

    private void finish() {
        finished = true;
        resources.forEach(PendingLink::closeQuietly);
        resources.clear();
        notifyAll();
    }

    static void closeQuietly(Closeable c) {
        try {
            c.close();
        } catch (IOException e) {
            // déjà fermée
        }
    }
}
