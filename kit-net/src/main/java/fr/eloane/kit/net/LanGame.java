package fr.eloane.kit.net;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le jeu à deux sur le réseau local, à la place du câble série : un joueur est le maître et attend,
 * l'autre est le client et le trouve tout seul.
 *
 * <pre>{@code
 * LanGame lan = new LanGame("ab3d2-tkg", 1);
 *
 * PendingLink pending = lan.host("Alice");           // maître
 * PendingLink pending = lan.join("Bob");             // client : le premier maître qui répond
 *
 * SerialLink link = pending.await(Duration.ofMinutes(2));   // ou poll() à chaque image du menu
 * int[] his = link.exchange(mine);                          // à chaque image du jeu
 * link.close();
 * }</pre>
 *
 * <p>Sur un réseau qui bloque la recherche (VPN, Wi-Fi invité), le client donne l'adresse du maître :
 * {@link #join(String, String, int)}. La liaison n'est ni chiffrée ni protégée par un mot de passe :
 * elle est faite pour un réseau de confiance.
 */
public final class LanGame {

    /** Port du prélude (UDP), et port TCP du maître tant qu'il est libre : « AMIGA » sur un clavier de téléphone. */
    public static final int PORT = 26442;

    static final SecureRandom RANDOM = new SecureRandom();

    private static final int MAGIC = 0x454B534C;            // « EKSL »
    private static final int WIRE_VERSION = 1;
    private static final int HANDSHAKE_MS = 2000;
    private static final int CONNECT_MS = 2000;
    private static final int RETRY_MS = 500;
    private static final int MAX_NAME = 32;

    private final String game;
    private final int protocol;

    /**
     * @param game     le jeu, de 1 à 64 caractères : seuls deux jeux identiques se trouvent. Un mode
     *                 qui ne peut pas jouer avec les autres a le sien ({@code "ab3d2-tkg/coop"})
     * @param protocol version de ce que le jeu échange, à augmenter quand elle change : deux versions
     *                 différentes sont refusées au lieu de se désynchroniser en pleine partie
     */
    public LanGame(String game, int protocol) {
        if (game.isBlank() || game.length() > 64) {
            throw new IllegalArgumentException("nom du jeu : 1 à 64 caractères");
        }
        this.game = game;
        this.protocol = protocol;
    }

    /** Maître : attend un client sur le port habituel, ou sur un port libre s'il est pris. */
    public PendingLink host(String name) {
        ServerSocket server;
        try {
            server = listen(PORT);
        } catch (IOException e) {
            try {
                server = listen(0);
            } catch (IOException e2) {
                throw new LinkException(LinkException.Reason.FAILED, "impossible d'attendre un joueur : " + e2.getMessage(), e2);
            }
        }
        return host(name, server);
    }

    /**
     * Maître, sur ce port TCP précis (redirection de port, pare-feu).
     *
     * @throws LinkException port pris ({@code FAILED})
     */
    public PendingLink host(String name, int port) {
        try {
            return host(name, listen(port));
        } catch (IOException e) {
            throw new LinkException(LinkException.Reason.FAILED, "port " + port + " indisponible : " + e.getMessage(), e);
        }
    }

    private static ServerSocket listen(int port) throws IOException {
        ServerSocket s = new ServerSocket();
        try {
            s.bind(new InetSocketAddress(port));
            return s;
        } catch (IOException e) {
            s.close();
            throw e;
        }
    }

    private PendingLink host(String name, ServerSocket server) {
        String me = cleanName(name);
        int port = server.getLocalPort();
        PendingLink pending = new PendingLink(port);
        pending.own(server);
        SerialLink.daemon(() -> accept(pending, server, me), "kit-net-host").start();
        SerialLink.daemon(() -> Discovery.answer(pending, game, protocol, me, port), "kit-net-discovery").start();
        return pending;
    }

    /** Client : cherche un maître sur le réseau et s'y relie, le premier compatible qui répond. */
    public PendingLink join(String name) {
        String me = cleanName(name);
        Discovery.Search search;
        try {
            search = new Discovery.Search(game, protocol);
        } catch (IOException e) {
            throw new LinkException(LinkException.Reason.FAILED, "recherche impossible : " + e.getMessage(), e);
        }
        PendingLink pending = new PendingLink(0);
        pending.own(search.socket());
        SerialLink.daemon(() -> searchAndConnect(pending, search, me), "kit-net-join").start();
        return pending;
    }

    /** Client : se relie à ce maître, trouvé par {@link #search}. */
    public PendingLink join(String name, LanHost host) {
        return join(name, host.address().getAddress().getHostAddress(), host.address().getPort());
    }

    /** Client : se relie au maître de cette adresse ({@link #PORT} d'ordinaire), et réessaie tant qu'il n'attend pas encore. */
    public PendingLink join(String name, String address, int port) {
        String me = cleanName(name);
        PendingLink pending = new PendingLink(0);
        SerialLink.daemon(() -> {
            while (!pending.finished()) {
                if (connect(pending, new InetSocketAddress(address, port), me) == Outcome.INCOMPATIBLE) {
                    pending.fail(new LinkException(LinkException.Reason.INCOMPATIBLE, "le maître a une autre version du jeu"));
                }
                pending.pause(RETRY_MS);
            }
        }, "kit-net-join").start();
        return pending;
    }

    /** Les maîtres qui répondent pendant cette durée (une seconde suffit), pour laisser choisir le joueur. Bloquant. */
    public List<LanHost> search(Duration duration) {
        long end = System.nanoTime() + duration.toNanos();
        Map<Long, LanHost> found = new LinkedHashMap<>();
        try (Discovery.Search search = new Discovery.Search(game, protocol)) {
            while (System.nanoTime() < end) {
                search.ask();
                long slot = Math.min(end, System.nanoTime() + RETRY_MS * 1_000_000L);
                for (Discovery.Found f = search.next(slot); f != null; f = search.next(slot)) {
                    found.putIfAbsent(f.id(), f.host());
                }
            }
        } catch (IOException e) {
            throw new LinkException(LinkException.Reason.FAILED, "recherche impossible : " + e.getMessage(), e);
        }
        return new ArrayList<>(found.values());
    }

    private void searchAndConnect(PendingLink pending, Discovery.Search search, String me) {
        while (!pending.finished()) {
            try {
                search.ask();
                long slot = System.nanoTime() + RETRY_MS * 1_000_000L;
                for (Discovery.Found f = search.next(slot); f != null && !pending.finished(); f = search.next(slot)) {
                    if (f.host().compatible()) {
                        connect(pending, f.host().address(), me);
                    } else {
                        pending.sawIncompatible();
                    }
                }
            } catch (IOException e) {
                pending.pause(50);
            }
        }
    }

    // --- poignée de main ---

    private enum Outcome { CONNECTED, INCOMPATIBLE, UNREACHABLE }

    private Outcome connect(PendingLink pending, InetSocketAddress to, String me) {
        Socket s = new Socket();
        pending.own(s);
        try {
            s.connect(to, CONNECT_MS);
            s.setTcpNoDelay(true);
            s.getOutputStream().write(hello(me));
            Hello his = Hello.read(s);
            if (!accepts(his)) {
                if (his.game().equals(game)) {
                    pending.sawIncompatible();
                }
                s.close();
                return Outcome.INCOMPATIBLE;
            }
            pending.disown(s);
            pending.complete(new SerialLink(s, false, his.name()));
            return Outcome.CONNECTED;
        } catch (IOException e) {
            PendingLink.closeQuietly(s);
            return Outcome.UNREACHABLE;
        } finally {
            pending.disown(s);
        }
    }

    /** Chaque connexion est lue dans son fil : un inconnu muet ne fait pas attendre le vrai joueur. */
    private void accept(PendingLink pending, ServerSocket server, String me) {
        while (!pending.finished()) {
            try {
                Socket s = server.accept();
                pending.own(s);
                SerialLink.daemon(() -> welcome(pending, s, me), "kit-net-welcome").start();
            } catch (IOException e) {
                pending.pause(50);
            }
        }
    }

    private void welcome(PendingLink pending, Socket s, String me) {
        try {
            s.setTcpNoDelay(true);
            Hello his = Hello.read(s);
            boolean accepted = accepts(his);
            if (!accepted && his.game().equals(game)) {
                pending.sawIncompatible();
            }
            // Un seul à la fois : le deuxième client ne doit pas recevoir de réponse et se croire relié
            synchronized (pending) {
                if (!pending.finished()) {
                    s.getOutputStream().write(hello(me));   // même refusé, le client apprend la version d'en face
                    if (accepted) {
                        pending.disown(s);
                        pending.complete(new SerialLink(s, true, his.name()));
                        return;
                    }
                }
            }
            s.close();
        } catch (IOException e) {
            PendingLink.closeQuietly(s);                    // pas un joueur : continuer d'attendre
        } finally {
            pending.disown(s);
        }
    }

    private boolean accepts(Hello his) {
        return his.game().equals(game) && his.protocol() == protocol;
    }

    private byte[] hello(String name) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(MAGIC);
        out.writeByte(WIRE_VERSION);
        out.writeUTF(game);
        out.writeInt(protocol);
        out.writeUTF(name);
        return bytes.toByteArray();
    }

    private record Hello(String game, int protocol, String name) {

        /** Lu sans tampon, pour ne rien prendre des trames qui suivent, et en un temps borné. */
        static Hello read(Socket s) throws IOException {
            long end = System.nanoTime() + HANDSHAKE_MS * 1_000_000L;
            InputStream raw = s.getInputStream();
            DataInputStream in = new DataInputStream(new InputStream() {
                @Override
                public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    long left = (end - System.nanoTime()) / 1_000_000;
                    if (left <= 0) {
                        throw new SocketTimeoutException("poignée de main trop longue");
                    }
                    s.setSoTimeout((int) left);
                    return raw.read(b, off, len);
                }
            });
            if (in.readInt() != MAGIC || in.readUnsignedByte() != WIRE_VERSION) {
                throw new IOException("ce n'est pas un jeu du kit");
            }
            return new Hello(in.readUTF(), in.readInt(), cleanName(in.readUTF()));
        }
    }

    /** Nom affichable : sans caractères de contrôle, 32 caractères au plus. */
    static String cleanName(String name) {
        String s = name.replaceAll("\\p{Cntrl}", "").strip();
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
    }
}
