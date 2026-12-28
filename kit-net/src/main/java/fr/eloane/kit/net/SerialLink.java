package fr.eloane.kit.net;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Le câble série entre deux joueurs, sur TCP : rien de perdu, rien dans le désordre. S'obtient par
 * {@link LanGame}, chez le maître comme chez le client.
 *
 * <ul>
 *   <li>Comme le port série : {@link #send(int)} envoie un octet, {@link #receive()} en attend un,
 *       {@link #available()} dit combien sont arrivés.</li>
 *   <li>Un seul paquet par image : {@link #exchange(int...)} envoie tous les mots d'un coup et rend
 *       ceux de l'autre joueur. Chaque appel d'envoi part aussitôt, en un paquet : envoyer octet par
 *       octet en attendant chaque réponse coûte un aller-retour par octet.</li>
 *   <li>Une fin propre : {@link #close()} prévient l'autre joueur. S'il disparaît sans prévenir, un
 *       battement de cœur le voit ({@link #setSilenceTimeout}), même pendant un chargement où aucun
 *       des deux jeux ne parle. Toute attente se termine alors par une {@link LinkException}.</li>
 * </ul>
 *
 * <p>Un fil peut envoyer pendant qu'un autre reçoit, et {@code close} s'appelle de n'importe où.
 */
public final class SerialLink implements AutoCloseable {

    private static final int DATA = 1;
    private static final int PING = 2;
    private static final int PONG = 3;
    private static final int BYE = 4;

    private static final int MAX_FRAME = 0xFFFF;
    /** Octets reçus gardés en attente du jeu ; au-delà, l'autre côté attend. */
    static final int CAPACITY = 1 << 20;
    private static final long HEARTBEAT_MS = 500;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private final boolean master;
    private final String peerName;
    private final Thread reader;
    private final ReentrantLock writing = new ReentrantLock(true);

    // Sous le verrou « lock »
    private final Object lock = new Object();
    private byte[] ring = new byte[1024];
    private int head;
    private int size;
    private LinkException.Reason ended;
    private boolean closed;
    /** Réponse à un battement, à envoyer. */
    private byte[] pong;

    private volatile long lastHeard = System.nanoTime();
    private volatile long silenceNanos = TimeUnit.SECONDS.toNanos(5);
    private volatile long readNanos;
    private volatile long latencyNanos = -1;

    /** Liaison dont la poignée de main est faite. */
    SerialLink(Socket socket, boolean master, String peerName) throws IOException {
        this.socket = socket;
        this.master = master;
        this.peerName = peerName;
        socket.setSoTimeout(0);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();
        reader = daemon(this::readLoop, "kit-net-reader");
        reader.start();
        daemon(this::heartbeat, "kit-net-heartbeat").start();
        daemon(this::watch, "kit-net-watch").start();
    }

    static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    // --- état ---

    /** true chez le maître (joueur 1), false chez le client (joueur 2). */
    public boolean isMaster() {
        return master;
    }

    /** Nom donné par l'autre joueur, peut être vide. */
    public String peerName() {
        return peerName;
    }

    /** false dès que la liaison est finie, d'un côté ou de l'autre. */
    public boolean isOpen() {
        synchronized (lock) {
            return ended == null;
        }
    }

    /** Dernier aller-retour mesuré avec l'autre joueur ; zéro avant la première mesure. */
    public Duration latency() {
        return Duration.ofNanos(Math.max(0, latencyNanos));
    }

    /**
     * Délai de lecture : passé ce temps sans les octets demandés, la réception lance {@code TIMEOUT}
     * et ne consomme rien. Zéro (par défaut) : attendre tant que l'autre joueur est là, ce qui
     * supporte une pause ou un chargement de n'importe quelle durée.
     */
    public void setReadTimeout(Duration timeout) {
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("délai négatif");
        }
        readNanos = timeout.toNanos();
    }

    /** Silence du réseau au bout duquel l'autre joueur est déclaré perdu : 5 s par défaut, 2 s au moins. */
    public void setSilenceTimeout(Duration timeout) {
        if (timeout.compareTo(Duration.ofSeconds(2)) < 0) {
            throw new IllegalArgumentException("2 s au moins");
        }
        silenceNanos = timeout.toNanos();
    }

    // --- envoi ---

    /** Envoie un octet (les 8 bits de poids faible), aussitôt. */
    public void send(int b) {
        send(new byte[] {(byte) b});
    }

    /** Envoie ces octets d'un coup. */
    public void send(byte[] data) {
        try {
            for (int from = 0; from < data.length; from += MAX_FRAME) {
                int n = Math.min(MAX_FRAME, data.length - from);
                byte[] frame = frame(DATA, n);
                System.arraycopy(data, from, frame, 3, n);
                writing.lock();
                try {
                    check();
                    out.write(frame);
                } finally {
                    writing.unlock();
                }
            }
            check();
        } catch (IOException e) {
            // L'autre joueur est peut-être parti proprement : laisser le lecteur le dire
            synchronized (lock) {
                pauseUntilEnded(200);
            }
            end(LinkException.Reason.PEER_LOST);
            check();
        }
    }

    /** Envoie un mot de 32 bits, octet de poids fort en premier. */
    public void sendInt(int v) {
        send(ByteBuffer.allocate(4).putInt(v).array());
    }

    // --- réception ---

    /**
     * Octets arrivés, lisibles sans attendre.
     *
     * @throws LinkException plus rien à lire et liaison finie : une boucle qui guette un octet s'arrête
     */
    public int available() {
        synchronized (lock) {
            if (size == 0 || closed) {
                check();
            }
            return size;
        }
    }

    /** Attend un octet, de 0 à 255. */
    public int receive() {
        return receive(1)[0] & 0xFF;
    }

    /** Attend exactement {@code n} octets (1 Mo au plus) ; ceux envoyés avant un départ restent lisibles. */
    public byte[] receive(int n) {
        if (n < 0 || n > CAPACITY) {
            throw new IllegalArgumentException("nombre d'octets : " + n);
        }
        byte[] r = new byte[n];
        long timeout = readNanos;
        long end = System.nanoTime() + timeout;
        synchronized (lock) {
            while (size < n || closed) {
                check();
                long ms = 0;
                if (timeout > 0) {
                    long left = end - System.nanoTime();
                    if (left <= 0) {
                        throw new LinkException(LinkException.Reason.TIMEOUT, "rien reçu dans le délai de lecture");
                    }
                    ms = left / 1_000_000 + 1;
                }
                try {
                    lock.wait(ms);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new LinkException(LinkException.Reason.CANCELLED, "attente interrompue", e);
                }
            }
            int first = Math.min(n, ring.length - head);
            System.arraycopy(ring, head, r, 0, first);
            System.arraycopy(ring, 0, r, first, n - first);
            head = (head + n) % ring.length;
            size -= n;
            lock.notifyAll();
        }
        return r;
    }

    /** Attend un mot de 32 bits, octet de poids fort en premier. */
    public int receiveInt() {
        return ByteBuffer.wrap(receive(4)).getInt();
    }

    /**
     * Le rendez-vous d'une image : envoie ces mots en un paquet, attend ceux de l'autre joueur, qui
     * doit en échanger autant. Le même appel des deux côtés, maître ou client. Après un
     * {@code TIMEOUT}, les mots sont déjà partis : reprendre par {@link #receiveInt}, pas par un nouvel échange.
     */
    public int[] exchange(int... words) {
        ByteBuffer b = ByteBuffer.allocate(words.length * 4);
        b.asIntBuffer().put(words);
        send(b.array());
        int[] r = new int[words.length];
        ByteBuffer.wrap(receive(r.length * 4)).asIntBuffer().get(r);
        return r;
    }

    // --- fin ---

    /** Prévient l'autre joueur et ferme. Ce qui a été envoyé avant lui parvient. Sans effet la deuxième fois. */
    @Override
    public void close() {
        boolean goodbye;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            goodbye = ended == null;
            ended = LinkException.Reason.CLOSED;
            lock.notifyAll();
        }
        if (goodbye) {
            boolean interrupted = false;
            try {
                if (writing.tryLock(200, TimeUnit.MILLISECONDS)) {
                    try {
                        out.write(frame(BYE, 0));
                        socket.shutdownOutput();
                    } finally {
                        writing.unlock();
                    }
                    // L'autre côté ferme en recevant l'au revoir : fermer avant lui pourrait le détruire en route
                    reader.join(300);
                }
            } catch (IOException e) {
                // déjà rompue
            } catch (InterruptedException e) {
                interrupted = true;
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        PendingLink.closeQuietly(socket);
    }

    private void end(LinkException.Reason reason) {
        synchronized (lock) {
            if (ended == null) {
                ended = reason;
                lock.notifyAll();
            }
        }
        PendingLink.closeQuietly(socket);
    }

    private void check() {
        LinkException.Reason why;
        synchronized (lock) {
            why = ended;
        }
        if (why != null) {
            throw new LinkException(why, switch (why) {
                case PEER_LEFT -> "l'autre joueur a quitté la partie";
                case PEER_LOST -> "l'autre joueur ne répond plus";
                default -> "liaison fermée";
            });
        }
    }

    /** Verrou « lock » tenu. */
    private void pauseUntilEnded(long ms) {
        long end = System.nanoTime() + ms * 1_000_000;
        while (ended == null) {
            long left = (end - System.nanoTime()) / 1_000_000;
            if (left <= 0) {
                return;
            }
            try {
                lock.wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // --- fils ---

    /** Trame : type, longueur sur 16 bits, contenu. */
    private static byte[] frame(int type, int length) {
        byte[] f = new byte[3 + length];
        f[0] = (byte) type;
        f[1] = (byte) (length >> 8);
        f[2] = (byte) length;
        return f;
    }

    private void readLoop() {
        try {
            while (true) {
                int type = in.readUnsignedByte();
                byte[] body = new byte[in.readUnsignedShort()];
                lastHeard = System.nanoTime();
                in.readFully(body);
                lastHeard = System.nanoTime();
                if (type == DATA) {
                    store(body);
                } else if (type == PING && body.length == 8) {
                    byte[] f = frame(PONG, 8);
                    System.arraycopy(body, 0, f, 3, 8);
                    synchronized (lock) {
                        pong = f;
                        lock.notifyAll();
                    }
                } else if (type == PONG && body.length == 8) {
                    latencyNanos = System.nanoTime() - ByteBuffer.wrap(body).getLong();
                } else if (type == BYE) {
                    end(LinkException.Reason.PEER_LEFT);
                    return;
                } else {
                    throw new IOException("trame inconnue : " + type);
                }
            }
        } catch (IOException e) {
            end(LinkException.Reason.PEER_LOST);
        } catch (InterruptedException e) {
            end(LinkException.Reason.CLOSED);
        }
    }

    private void store(byte[] data) throws InterruptedException {
        synchronized (lock) {
            while (size + data.length > CAPACITY && !closed) {
                lock.wait(HEARTBEAT_MS);
                lastHeard = System.nanoTime();      // c'est ce côté qui ne lit pas
            }
            if (closed) {
                return;
            }
            if (size + data.length > ring.length) {
                byte[] bigger = new byte[Math.max(ring.length * 2, size + data.length)];
                int first = Math.min(size, ring.length - head);
                System.arraycopy(ring, head, bigger, 0, first);
                System.arraycopy(ring, 0, bigger, first, size - first);
                ring = bigger;
                head = 0;
            }
            int tail = (head + size) % ring.length;
            int first = Math.min(data.length, ring.length - tail);
            System.arraycopy(data, 0, ring, tail, first);
            System.arraycopy(data, first, ring, 0, data.length - first);
            size += data.length;
            lock.notifyAll();
        }
    }

    /** Envoie les battements et répond à ceux d'en face. Peut rester bloqué par un envoi en cours, sans gêner la lecture. */
    private void heartbeat() {
        long next = System.nanoTime();
        while (true) {
            byte[] f;
            synchronized (lock) {
                long left;
                while (ended == null && pong == null && (left = next - System.nanoTime()) > 0) {
                    try {
                        lock.wait(left / 1_000_000 + 1);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (ended != null) {
                    return;
                }
                f = pong;
                pong = null;
            }
            writing.lock();
            try {
                if (f == null) {
                    f = frame(PING, 8);
                    ByteBuffer.wrap(f, 3, 8).putLong(System.nanoTime());
                    next = System.nanoTime() + HEARTBEAT_MS * 1_000_000;
                }
                if (isOpen()) {
                    out.write(f);
                }
            } catch (IOException e) {
                return;                             // le lecteur ou le veilleur dira pourquoi
            } finally {
                writing.unlock();
            }
        }
    }

    /** Déclare l'autre joueur perdu après un trop long silence ; ne touche jamais au réseau, pour ne jamais bloquer. */
    private void watch() {
        long tick = System.nanoTime();
        while (isOpen()) {
            long now = System.nanoTime();
            if (now - tick > 4 * HEARTBEAT_MS * 1_000_000) {
                lastHeard = now;                    // c'est ce programme qui dormait : laisser le lecteur rattraper
            }
            tick = now;
            if (now - lastHeard > silenceNanos) {
                end(LinkException.Reason.PEER_LOST);
            }
            synchronized (lock) {
                pauseUntilEnded(HEARTBEAT_MS);
            }
        }
    }
}
