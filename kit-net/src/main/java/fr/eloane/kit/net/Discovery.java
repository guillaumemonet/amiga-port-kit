package fr.eloane.kit.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Le prélude : le client demande en multicast « qui attend une partie de ce jeu ? », chaque maître
 * lui répond directement avec son port TCP. Seul le maître écoute un port connu.
 *
 * <p>La demande part sur toutes les cartes réseau (une machine de bureau en a souvent plusieurs,
 * virtuelles comprises), et aussi en diffusion simple, pour les bornes Wi-Fi qui filtrent le multicast.
 */
final class Discovery {

    /** Groupe à portée locale (RFC 2365). */
    private static final InetSocketAddress GROUP = new InetSocketAddress(ipv4(239, 255, 64, 42), LanGame.PORT);
    private static final int MAGIC = 0x454B4C4E;            // « EKLN »
    private static final int VERSION = 1;
    private static final int QUERY = 1;
    private static final int REPLY = 2;
    private static final long REFRESH_NANOS = 5_000_000_000L;

    private Discovery() {
    }

    static InetAddress ipv4(int a, int b, int c, int d) {
        try {
            return InetAddress.getByAddress(new byte[] {(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Message(int type, long nonce, String game, int protocol, long host, int port, String name) {

        byte[] encode() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeByte(type);
            out.writeLong(nonce);
            out.writeUTF(game);
            out.writeInt(protocol);
            out.writeLong(host);
            out.writeShort(port);
            out.writeUTF(name);
            return bytes.toByteArray();
        }

        /** Le message, ou null si le paquet n'en est pas un. */
        static Message decode(DatagramPacket p) {
            try {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(p.getData(), p.getOffset(), p.getLength()));
                if (in.readInt() != MAGIC || in.readUnsignedByte() != VERSION) {
                    return null;
                }
                return new Message(in.readUnsignedByte(), in.readLong(), in.readUTF(), in.readInt(),
                        in.readLong(), in.readUnsignedShort(), LanGame.cleanName(in.readUTF()));
            } catch (IOException e) {
                return null;
            }
        }
    }

    private static List<NetworkInterface> interfaces() {
        List<NetworkInterface> r = new ArrayList<>();
        try {
            for (NetworkInterface i : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                try {
                    if (i.isUp() && Collections.list(i.getInetAddresses()).stream().anyMatch(Inet4Address.class::isInstance)) {
                        r.add(i);
                    }
                } catch (IOException e) {
                    // carte retirée entre-temps
                }
            }
        } catch (IOException e) {
            // aucun réseau
        }
        return r;
    }

    // --- maître ---

    /** Répond aux recherches jusqu'à la fin de l'attente. */
    static void answer(PendingLink pending, String game, int protocol, String name, int port) {
        MulticastSocket s;
        try {
            s = new MulticastSocket(null);
            try {
                s.setReuseAddress(true);                    // deux maîtres sur la même machine
                s.bind(new InetSocketAddress(ipv4(0, 0, 0, 0), LanGame.PORT));
                s.setSoTimeout(1000);
            } catch (IOException e) {
                s.close();
                throw e;
            }
        } catch (IOException e) {
            return;                                         // reste joignable par son adresse
        }
        pending.own(s);
        long id = LanGame.RANDOM.nextLong();
        Set<String> joined = new HashSet<>();
        join(s, joined);
        long refreshed = System.nanoTime();
        pending.setDiscoverable();
        byte[] buffer = new byte[1024];
        while (!pending.finished()) {
            if (System.nanoTime() - refreshed > REFRESH_NANOS) {
                join(s, joined);                            // Wi-Fi connecté après coup
                refreshed = System.nanoTime();
            }
            try {
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                s.receive(p);
                Message m = Message.decode(p);
                if (m != null && m.type() == QUERY && m.game().equals(game)) {
                    if (m.protocol() != protocol) {
                        pending.sawIncompatible();          // ce client nous écartera sans se connecter
                    }
                    byte[] reply = new Message(REPLY, m.nonce(), game, protocol, id, port, name).encode();
                    s.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
                }
            } catch (SocketTimeoutException e) {
                // personne ne cherche
            } catch (IOException e) {
                pending.pause(50);
            }
        }
    }

    private static void join(MulticastSocket s, Set<String> joined) {
        Set<String> present = new HashSet<>();
        for (NetworkInterface i : interfaces()) {
            present.add(i.getName());
            if (!joined.contains(i.getName())) {
                try {
                    s.joinGroup(GROUP, i);
                    joined.add(i.getName());
                } catch (IOException e) {
                    // carte sans multicast : reste la diffusion simple
                }
            }
        }
        joined.retainAll(present);
    }

    // --- client ---

    /** Un maître qui a répondu ; {@code id} le reconnaît s'il répond par plusieurs cartes. */
    record Found(long id, LanHost host) {
    }

    /** Une recherche : une demande, puis les réponses. Un seul fil à la fois. */
    static final class Search implements AutoCloseable {

        private final MulticastSocket socket;
        private final String game;
        private final int protocol;
        private final long nonce = LanGame.RANDOM.nextLong();
        private List<NetworkInterface> interfaces = List.of();
        private long refreshed;

        Search(String game, int protocol) throws IOException {
            this.game = game;
            this.protocol = protocol;
            socket = new MulticastSocket(new InetSocketAddress(ipv4(0, 0, 0, 0), 0));
            socket.setTimeToLive(1);
            socket.setBroadcast(true);
        }

        DatagramSocket socket() {
            return socket;
        }

        void ask() throws IOException {
            if (interfaces.isEmpty() || System.nanoTime() - refreshed > REFRESH_NANOS) {
                interfaces = interfaces();
                refreshed = System.nanoTime();
            }
            byte[] query = new Message(QUERY, nonce, game, protocol, 0, 0, "").encode();
            for (NetworkInterface i : interfaces) {
                try {
                    socket.setNetworkInterface(i);
                    socket.send(new DatagramPacket(query, query.length, GROUP));
                } catch (IOException e) {
                    // carte sans multicast
                }
                for (InterfaceAddress a : i.getInterfaceAddresses()) {
                    if (a.getBroadcast() != null) {
                        sendTo(query, a.getBroadcast());
                    }
                }
            }
            sendTo(query, ipv4(127, 0, 0, 1));              // même machine, sans réseau
        }

        private void sendTo(byte[] query, InetAddress to) {
            try {
                socket.send(new DatagramPacket(query, query.length, to, LanGame.PORT));
            } catch (IOException e) {
                // cette carte n'a pas de route
            }
        }

        /** La réponse suivante, ou null si rien n'arrive avant {@code end} (horloge nanoTime). */
        Found next(long end) throws IOException {
            byte[] buffer = new byte[1024];
            while (true) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) {
                    return null;
                }
                socket.setSoTimeout((int) left);
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(p);
                } catch (SocketTimeoutException e) {
                    return null;
                }
                Message m = Message.decode(p);
                if (m != null && m.type() == REPLY && m.nonce() == nonce && m.game().equals(game) && m.port() != 0) {
                    return new Found(m.host(), new LanHost(m.name(),
                            new InetSocketAddress(p.getAddress(), m.port()), m.protocol() == protocol));
                }
            }
        }

        @Override
        public void close() {
            socket.close();
        }
    }
}
