package fr.eloane.kit.display;

import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Réunit les boutons tenus sur chaque source (clavier, manettes, pad tactile) : le jeu voit un
 * bouton tenu dès qu'une source le tient. Utilisable depuis plusieurs fils.
 */
public final class PadMixer {

    /** Sources prévues ; un portage peut en utiliser d'autres, jusqu'à {@link #SOURCES}. */
    public static final int KEYBOARD = 0;
    public static final int GAMEPAD = 1;
    public static final int TOUCH = 2;
    public static final int GAME = 3;
    public static final int SOURCES = 8;

    private final AtomicIntegerArray sources = new AtomicIntegerArray(SOURCES);
    private Pad pad = Pad.NONE;

    /** Remplace les boutons tenus d'une source. */
    public void set(int source, int bits) {
        sources.set(source, bits);
    }

    /** Tient ou relâche un bouton sur une source. */
    public void hold(int source, Button b, boolean down) {
        int bit = b.bit();
        int old;
        do {
            old = sources.get(source);
        } while (!sources.compareAndSet(source, old, down ? old | bit : old & ~bit));
    }

    /** Relâche tout (perte du focus, pause). */
    public void releaseAll() {
        for (int i = 0; i < SOURCES; i++) {
            sources.set(i, 0);
        }
    }

    /** Boutons tenus, toutes sources confondues. */
    public int bits() {
        int bits = 0;
        for (int i = 0; i < SOURCES; i++) {
            bits |= sources.get(i);
        }
        return bits;
    }

    /** L'état du pas suivant (à appeler une fois par pas, depuis le fil du jeu). */
    public synchronized Pad step() {
        pad = pad.next(bits());
        return pad;
    }
}
