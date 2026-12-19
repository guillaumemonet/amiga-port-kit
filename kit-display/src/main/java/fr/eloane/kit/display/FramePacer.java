package fr.eloane.kit.display;

import java.util.Locale;

/**
 * Combien de pas du jeu faire avant chaque image de l'écran.
 *
 * <p>Le jeu avance 50 fois par seconde (PAL). Un écran à 60 ou 144 Hz ne peut pas montrer 50
 * images par seconde régulièrement : certaines restent plus longtemps et le défilement tremble.
 * <ul>
 *   <li>Écran à 5 % près d'un multiple de 50 Hz (50, 100, 144, 150, 200…) : un pas toutes les k
 *       images de l'écran (48 pas par seconde à 144 Hz, 4 % plus lent mais fluide).</li>
 *   <li>Sinon : un motif fixe compté en images de l'écran, pas sur l'horloge (5 pas toutes les 6
 *       images à 60 Hz) : l'image montrée deux fois revient toujours au même endroit.</li>
 *   <li>Horloge 50 Hz stricte quand l'utilisateur le demande, ou quand le pilote n'attend pas
 *       l'écran (détecté : les images partent trop vite).</li>
 * </ul>
 * Les temps sont passés en paramètre (nanosecondes) pour pouvoir le tester.
 */
public final class FramePacer {

    /** Pas faits au plus entre deux images, quand l'ordinateur prend du retard. */
    public static final int MAX_STEPS = 3;

    private final int stepsPerSecond;
    private final boolean strict;
    private int lastRate = -1;
    /** Pas du jeu par image de l'écran, en fraction : numerator / denominator. */
    private int numerator;
    private int denominator;
    private int owed;
    private boolean locked;
    private boolean vsyncBroken;
    private long last = -1;
    private double due;
    private long measureStart;
    private int measured;

    public FramePacer(int stepsPerSecond, boolean strict) {
        this.stepsPerSecond = stepsPerSecond;
        this.strict = strict;
    }

    /** Vrai si cette fréquence est à 5 % près d'un multiple de 50 Hz. */
    public static boolean isPal(int rate) {
        int k = Math.max(1, Math.round(rate / 50f));
        return Math.abs((double) rate / k - 50) / 50 <= 0.05;
    }

    /** Vrai quand les pas suivent l'écran (et non l'horloge). */
    public boolean locked() {
        return locked;
    }

    /** Pas par seconde, réellement : moins de 50 quand le jeu suit un écran à 144 Hz (48). */
    public double stepsPerSecond() {
        if (locked && lastRate > 0 && numerator == 1) {
            return (double) lastRate / denominator;
        }
        return stepsPerSecond;
    }

    /** Repart de zéro (reprise après une pause : pas de rattrapage). */
    public void reset() {
        last = -1;
        due = 0;
        owed = 0;
    }

    /** Les pas à faire avant l'image de maintenant, l'écran étant à {@code rate} Hz. */
    public int stepsDue(int rate, long now) {
        if (rate <= 0) {
            rate = 60;
        }
        if (rate != lastRate) {
            lastRate = rate;
            boolean pal = isPal(rate);
            int every = Math.max(1, Math.round(rate / 50f));
            // Windows donne 59 Hz pour 59,94 Hz : compté comme 60, 5 pas toutes les 6 images
            int hz = rate % 10 == 9 ? rate + 1 : rate;
            int common = gcd(stepsPerSecond, hz);
            numerator = pal ? 1 : stepsPerSecond / common;
            denominator = pal ? every : hz / common;
            owed = 0;
            locked = !strict && !vsyncBroken;
            measured = 0;
            measureStart = now;
            System.out.printf(Locale.ROOT, "Screen at %d Hz: %s%n", rate, !locked
                    ? stepsPerSecond + " steps a second on the clock"
                    : pal ? String.format(Locale.ROOT, "one step every %d pictures (%.1f steps a second)", every,
                            (double) rate / every)
                    : String.format(Locale.ROOT, "%d steps every %d pictures, in step with the screen",
                            numerator, denominator));
        }
        if (last < 0) {
            last = now;
            // première image : un pas, pour avoir quelque chose à montrer
            return 1;
        }
        double elapsed = Math.min((now - last) / 1e9, 0.1);
        last = now;
        if (locked) {
            // images de l'écran depuis la dernière : 1, ou plus quand l'ordinateur en a manqué
            int refreshes = Math.max(1, (int) Math.round(elapsed * rate));
            owed += refreshes * numerator;
            int steps = owed / denominator;
            owed %= denominator;
            return Math.min(steps, MAX_STEPS);
        }
        due += elapsed * stepsPerSecond;
        int steps = (int) due;
        due -= steps;
        return Math.min(steps, MAX_STEPS);
    }

    /** Compte les images montrées ; abandonne le calage quand le pilote n'attend pas l'écran. */
    public void swapped(long now) {
        if (!locked) {
            return;
        }
        measured++;
        if (measured == 120) {
            double perSwap = (now - measureStart) / 1e9 / measured;
            if (perSwap < 0.6 / lastRate) {
                vsyncBroken = true;
                lastRate = -1;
                System.err.println("The screen synchronisation is not applied: " + stepsPerSecond
                        + " steps a second on the clock");
            }
            measured = 0;
            measureStart = now;
        }
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
