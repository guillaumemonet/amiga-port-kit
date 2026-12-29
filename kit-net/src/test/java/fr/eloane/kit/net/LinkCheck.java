package fr.eloane.kit.net;

import java.time.Duration;
import java.util.Arrays;

/** Relie deux machines et mesure la liaison ; voir la tâche {@code linkCheck}. */
public final class LinkCheck {

    private static final int FRAMES = 500;

    private LinkCheck() {
    }

    public static void main(String[] args) throws InterruptedException {
        LanGame lan = new LanGame("kit-link-check", Integer.getInteger("protocol", 1));
        boolean master = args[0].startsWith("m");
        PendingLink pending = master ? lan.host("maître")
                : args.length > 1 ? lan.join("client", args[1], LanGame.PORT) : lan.join("client");
        System.out.println(master ? "En attente d'un client, port " + pending.port() + "…" : "Recherche du maître…");
        try (SerialLink link = connect(pending)) {
            System.out.println("Relié à : " + link.peerName());
            int errors = 0;
            long worst = 0;
            long start = System.nanoTime();
            for (int f = 0; f < FRAMES; f++) {
                int[] words = new int[11];
                Arrays.fill(words, f * 0x01010101);
                long t = System.nanoTime();
                errors += Arrays.equals(words, link.exchange(words)) ? 0 : 1;
                worst = Math.max(worst, System.nanoTime() - t);
            }
            print("11 mots en un paquet", start, worst, errors);

            errors = 0;
            worst = 0;
            start = System.nanoTime();
            for (int f = 0; f < FRAMES; f++) {
                long t = System.nanoTime();
                for (int i = 0; i < 44; i++) {          // comme en 1996 : une réponse attendue à chaque octet
                    if (master) {
                        link.send(f + i);
                    }
                    errors += link.receive() == ((f + i) & 0xFF) ? 0 : 1;
                    if (!master) {
                        link.send(f + i);
                    }
                }
                worst = Math.max(worst, System.nanoTime() - t);
            }
            print("44 octets un par un ", start, worst, errors);
            System.out.printf("Aller-retour : %.2f ms%n", link.latency().toNanos() / 1e6);
            link.exchange(0);
        }
    }

    /** Comme dans le menu d'un jeu : interroger sans bloquer, et prévenir d'une autre version. */
    private static SerialLink connect(PendingLink pending) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofMinutes(2).toNanos();
        boolean told = false;
        while (System.nanoTime() < end) {
            SerialLink link = pending.poll();
            if (link != null) {
                return link;
            }
            if (pending.incompatible() && !told) {
                System.out.println("Un autre joueur a une autre version ; la recherche continue…");
                told = true;
            }
            Thread.sleep(20);
        }
        return pending.await(Duration.ZERO);        // personne : lance la raison
    }

    private static void print(String what, long start, long worst, int errors) {
        System.out.printf("%s : %.3f ms par image, pire %.2f ms, %d erreur(s)%n", what,
                (System.nanoTime() - start) / 1e6 / FRAMES, worst / 1e6, errors);
    }
}
