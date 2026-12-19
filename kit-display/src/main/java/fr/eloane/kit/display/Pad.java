package fr.eloane.kit.display;

/**
 * État de la manette logique pendant un pas du jeu : boutons tenus, et ceux qui viennent d'être
 * enfoncés ou relâchés depuis le pas précédent.
 *
 * @param held     boutons tenus (bits de {@link Button#bit})
 * @param previous boutons tenus au pas précédent
 */
public record Pad(int held, int previous) {

    public static final Pad NONE = new Pad(0, 0);

    public boolean held(Button b) {
        return (held & b.bit()) != 0;
    }

    /** Enfoncé depuis le pas précédent. */
    public boolean pressed(Button b) {
        return (held & ~previous & b.bit()) != 0;
    }

    /** Relâché depuis le pas précédent. */
    public boolean released(Button b) {
        return (~held & previous & b.bit()) != 0;
    }

    public boolean left() {
        return held(Button.LEFT);
    }

    public boolean right() {
        return held(Button.RIGHT);
    }

    public boolean up() {
        return held(Button.UP);
    }

    public boolean down() {
        return held(Button.DOWN);
    }

    public boolean fire() {
        return held(Button.FIRE);
    }

    /** Le pas suivant, avec ces boutons tenus. */
    public Pad next(int nowHeld) {
        return new Pad(nowHeld, held);
    }
}
