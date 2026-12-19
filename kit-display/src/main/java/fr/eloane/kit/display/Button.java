package fr.eloane.kit.display;

/**
 * Les boutons de la manette logique, communs au clavier, aux manettes et au pad tactile.
 *
 * <p>Les quatre directions et {@link #FIRE} sont le joystick Amiga ; les autres sont libres :
 * chaque jeu leur donne un sens (pause, menu, son…). Correspondance par défaut d'une manette :
 * A → FIRE, B → FIRE2, X, Y, Start → START, Back/Select → SELECT, gâchettes hautes → L et R.
 */
public enum Button {
    UP, DOWN, LEFT, RIGHT, FIRE, FIRE2, X, Y, START, SELECT, L, R;

    /** Bit du bouton dans un état de manette. */
    public int bit() {
        return 1 << ordinal();
    }

    /** Masque des quatre directions. */
    public static final int DIRECTIONS = UP.bit() | DOWN.bit() | LEFT.bit() | RIGHT.bit();

    /**
     * Huit directions d'un stick analogique ou tactile : un axe compte quand il dépasse
     * tan(22,5°) fois l'autre. {@code dy} positif vers le bas.
     *
     * @param dead zone morte, dans l'unité de dx et dy
     */
    public static int directions(float dx, float dy, float dead) {
        if (Math.hypot(dx, dy) < dead) {
            return 0;
        }
        float ax = Math.abs(dx);
        float ay = Math.abs(dy);
        int bits = 0;
        if (ax > ay * 0.414f) {
            bits |= dx < 0 ? LEFT.bit() : RIGHT.bit();
        }
        if (ay > ax * 0.414f) {
            bits |= dy < 0 ? UP.bit() : DOWN.bit();
        }
        return bits;
    }
}
