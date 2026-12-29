package fr.eloane.kit.net;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import fr.eloane.kit.net.LinkException.Reason;

@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SerialLinkTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    /** Un jeu par essai : rien ne se mélange, même avec un autre build sur le réseau. */
    private final String game = "test/" + UUID.randomUUID();
    private final LanGame lan = new LanGame(game, 1);
    private SerialLink master;
    private SerialLink client;

    @AfterEach
    void closeAll() {
        for (SerialLink l : new SerialLink[] {master, client}) {
            if (l != null) {
                l.close();
            }
        }
    }

    private void connect() {
        try (PendingLink h = lan.host("Alice", 0); PendingLink j = lan.join("Bob", "127.0.0.1", h.port())) {
            master = h.await(WAIT);
            client = j.await(WAIT);
        }
    }

    private static Reason reason(org.junit.jupiter.api.function.Executable e) {
        return assertThrows(LinkException.class, e).reason();
    }

    @Test
    void clientFindsMasterAlone() {
        try (PendingLink h = lan.host("Alice"); PendingLink j = lan.join("Bob")) {
            master = h.await(WAIT);
            client = j.await(WAIT);
        }
        assertTrue(master.isMaster());
        assertFalse(client.isMaster());
        assertEquals("Bob", master.peerName());
        assertEquals("Alice", client.peerName());
        client.sendInt(0xDEADBEEF);
        assertEquals(0xDEADBEEF, master.receiveInt());
    }

    @Test
    void clientMayStartFirst() throws Exception {
        try (PendingLink j = lan.join("Bob")) {
            Thread.sleep(700);
            assertNull(j.poll());
            try (PendingLink h = lan.host("Alice")) {
                master = h.await(WAIT);
                client = j.await(WAIT);
            }
        }
        assertTrue(client.isOpen());
    }

    @SuppressWarnings("try")
    @Test
    void searchListsEveryMasterOnce() {
        try (PendingLink a = lan.host("Alice"); PendingLink b = lan.host("Carl");
             PendingLink old = new LanGame(game, 2).host("Old"); PendingLink other = new LanGame(game + "x", 1).host("Other")) {
            List<LanHost> hosts = lan.search(Duration.ofSeconds(2));
            assertEquals(List.of("Alice", "Carl", "Old"), hosts.stream().map(LanHost::name).sorted().toList());
            assertEquals(2, hosts.stream().filter(LanHost::compatible).count());
            LanHost carl = hosts.stream().filter(h -> h.name().equals("Carl")).findFirst().orElseThrow();
            client = lan.join("Bob", carl).await(WAIT);
            master = b.await(WAIT);
            assertEquals("Carl", client.peerName());
        }
    }

    @Test
    void differentVersionsAreRefusedAndMasterKeepsWaiting() {
        try (PendingLink h = lan.host("Alice")) {
            LanGame old = new LanGame(game, 2);
            assertEquals(Reason.INCOMPATIBLE, reason(() -> old.join("Old").await(Duration.ofSeconds(2))));
            assertEquals(Reason.INCOMPATIBLE, reason(() -> old.join("Old", "127.0.0.1", h.port()).await(WAIT)));
            client = lan.join("Bob", "127.0.0.1", h.port()).await(WAIT);
            master = h.await(WAIT);
        }
    }

    private static void awaitIncompatible(PendingLink p) throws InterruptedException {
        long end = System.nanoTime() + WAIT.toNanos();
        while (!p.incompatible() && System.nanoTime() < end) {
            assertNull(p.poll());
            Thread.sleep(10);
        }
        assertTrue(p.incompatible());
        assertNull(p.poll());                   // la recherche continue
    }

    /** Le client d'une autre version écarte le maître sans s'y connecter : sa question suffit à le signaler. */
    @Test
    void masterSeesAnotherVersionAndKeepsWaiting() throws Exception {
        try (PendingLink h = lan.host("Alice")) {
            assertFalse(h.incompatible());
            try (PendingLink stranger = new LanGame(game + "x", 2).join("Other")) {
                Thread.sleep(700);
                assertNull(stranger.poll());
                assertFalse(h.incompatible());  // un autre jeu ne compte pas
            }
            try (PendingLink old = new LanGame(game, 2).join("Old")) {
                awaitIncompatible(h);
                assertNull(old.poll());
            }
            try (PendingLink j = lan.join("Bob")) {
                master = h.await(WAIT);
                client = j.await(WAIT);
            }
            assertEquals("Bob", master.peerName());
        }
    }

    /** Même chose quand il se connecte directement par l'adresse. */
    @Test
    void masterSeesAnotherVersionByAddress() throws Exception {
        try (PendingLink h = lan.host("Alice", 0);
             PendingLink old = new LanGame(game, 2).join("Old", "127.0.0.1", h.port())) {
            awaitIncompatible(h);
            assertEquals(Reason.INCOMPATIBLE, reason(() -> old.await(WAIT)));
            assertTrue(old.incompatible());
        }
    }

    @Test
    void clientSeesAnotherVersionAndKeepsSearching() throws Exception {
        try (PendingLink j = lan.join("Bob")) {
            assertFalse(j.incompatible());
            try (PendingLink old = new LanGame(game, 2).host("Old")) {
                awaitIncompatible(j);
                assertNull(old.poll());
            }
            try (PendingLink h = lan.host("Alice")) {
                client = j.await(WAIT);
                master = h.await(WAIT);
            }
            assertEquals("Alice", client.peerName());
        }
    }

    @Test
    void nobodyAndCancel() {
        assertEquals(Reason.NOT_FOUND, reason(() -> lan.join("Bob").await(Duration.ofMillis(700))));
        PendingLink h = lan.host("Alice", 0);
        h.close();
        assertEquals(Reason.CANCELLED, reason(h::poll));
        // Le port est rendu
        lan.host("Alice", h.port()).close();
    }

    @Test
    void strangersDoNotDisturbTheMaster() throws Exception {
        try (PendingLink h = lan.host("Alice", 0)) {
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), h.port());
                 Socket mute = new Socket(InetAddress.getLoopbackAddress(), h.port())) {
                s.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                assertEquals(-1, s.getInputStream().read());
                client = lan.join("Bob", "127.0.0.1", h.port()).await(Duration.ofSeconds(1));    // sans attendre le muet
                master = h.await(WAIT);
                assertTrue(mute.isConnected());
            }
        }
    }

    /** Le protocole de 1996 : un octet envoyé, un octet attendu, dans l'ordre du maître puis du client. */
    @Test
    void byteByByteLikeTheCable() throws Exception {
        connect();
        CompletableFuture<int[]> other = CompletableFuture.supplyAsync(() -> {
            int[] got = new int[256];
            for (int i = 0; i < 256; i++) {
                got[i] = client.receive();
                client.send(255 - i);
            }
            return got;
        });
        for (int i = 0; i < 256; i++) {
            master.send(i);
            assertEquals(255 - i, master.receive());
        }
        int[] got = other.get(10, TimeUnit.SECONDS);
        for (int i = 0; i < 256; i++) {
            assertEquals(i, got[i]);
        }
    }

    @Test
    void framesStayInStep() throws Exception {
        connect();
        CompletableFuture<Void> other = CompletableFuture.runAsync(() -> play(client, 2, 1));
        play(master, 1, 2);
        other.get(20, TimeUnit.SECONDS);
        assertEquals(0, master.available());
    }

    private static void play(SerialLink link, int me, int him) {
        Random mine = new Random(me);
        Random his = new Random(him);
        for (int frame = 0; frame < 5000; frame++) {
            assertArrayEquals(his.ints(11).toArray(), link.exchange(mine.ints(11).toArray()));
        }
    }

    /** Un joueur qui ne lit pas fait attendre l'autre, sans rien perdre ni passer pour absent. */
    @Test
    void slowReaderLosesNothing() throws Exception {
        connect();
        master.setSilenceTimeout(Duration.ofSeconds(2));
        client.setSilenceTimeout(Duration.ofSeconds(2));
        byte[] data = new byte[SerialLink.CAPACITY * 3];
        new Random(5).nextBytes(data);
        CompletableFuture<Void> sending = CompletableFuture.runAsync(() -> master.send(data));
        Thread.sleep(3500);
        assertTrue(master.isOpen() && client.isOpen());
        byte[] got = new byte[data.length];
        for (int i = 0; i < got.length; i += 4096) {
            System.arraycopy(client.receive(4096), 0, got, i, 4096);
        }
        assertArrayEquals(data, got);
        sending.get(5, TimeUnit.SECONDS);
    }

    @Test
    void leavingIsAnnouncedAfterTheLastBytes() {
        connect();
        master.send(new byte[] {1, 2, 3});
        master.close();
        assertArrayEquals(new byte[] {1, 2, 3}, client.receive(3));
        assertEquals(Reason.PEER_LEFT, reason(client::receive));
        assertEquals(Reason.PEER_LEFT, reason(client::available));
        assertEquals(Reason.PEER_LEFT, reason(() -> client.send(1)));
        assertEquals(Reason.CLOSED, reason(master::receive));
    }

    @Test
    void closeFreesABlockedRead() throws Exception {
        connect();
        CompletableFuture<Reason> blocked = CompletableFuture.supplyAsync(() -> reason(client::receive));
        Thread.sleep(100);
        client.close();
        assertEquals(Reason.CLOSED, blocked.get(2, TimeUnit.SECONDS));
        assertEquals(Reason.PEER_LEFT, reason(master::receive));
    }

    @Test
    void readTimeoutKeepsTheLink() {
        connect();
        client.setReadTimeout(Duration.ofMillis(200));
        master.send(7);
        assertEquals(Reason.TIMEOUT, reason(() -> client.receive(2)));
        master.send(8);
        assertArrayEquals(new byte[] {7, 8}, client.receive(2));
    }

    @Test
    void silentPeerIsLostButQuietGameIsNot() throws Exception {
        connect();
        master.setSilenceTimeout(Duration.ofSeconds(2));
        client.setSilenceTimeout(Duration.ofSeconds(2));
        Thread.sleep(3000);                     // un chargement : aucun des deux jeux ne parle
        assertTrue(master.isOpen() && client.isOpen());
        assertTrue(master.latency().toNanos() > 0);
        master.close();

        // Un joueur dont le câble est débranché : connecté, puis plus rien
        try (PendingLink h = lan.host("Alice", 0); Socket mute = mutePlayer(h.port())) {
            master = h.await(WAIT);
            master.setSilenceTimeout(Duration.ofSeconds(2));
            long t = System.nanoTime();
            assertEquals(Reason.PEER_LOST, reason(master::receive));
            long ms = (System.nanoTime() - t) / 1_000_000;
            assertTrue(ms > 1000 && ms < 4000, ms + " ms");
            assertTrue(mute.isConnected());
        }
    }

    @Test
    void crashedPeerIsLostAtOnce() throws Exception {
        try (PendingLink h = lan.host("Alice", 0)) {
            Socket s = mutePlayer(h.port());
            master = h.await(WAIT);
            s.setSoLinger(true, 0);
            s.close();
            assertEquals(Reason.PEER_LOST, reason(master::receive));
        }
    }

    private Socket mutePlayer(int port) throws IOException {
        Socket s = new Socket(InetAddress.getLoopbackAddress(), port);
        ByteArrayOutputStream hello = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(hello);
        out.writeInt(0x454B534C);
        out.writeByte(1);
        out.writeUTF(game);
        out.writeInt(1);
        out.writeUTF("Mute");
        s.getOutputStream().write(hello.toByteArray());
        return s;
    }
}
