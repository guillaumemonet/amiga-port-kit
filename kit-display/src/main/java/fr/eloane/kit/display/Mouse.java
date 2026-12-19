package fr.eloane.kit.display;

/**
 * La souris, vue par le jeu : boutons tenus, position du pointeur sur l'image du jeu et
 * déplacement relatif accumulé (visée des jeux en 3D). Remplie par la fenêtre, lue par le jeu,
 * depuis n'importe quel fil.
 *
 * <pre>{@code
 * Mouse m = window.mouse();
 * double[] d = m.takeMotion();          // depuis le dernier appel, en pixels de l'écran
 * if (m.inside()) aim(m.x(), m.y());    // en pixels de l'image du jeu
 * if (m.held(Mouse.LEFT)) fire();
 * }</pre>
 *
 * <p>Pour un bouton qui doit simplement tenir un bouton de la manette, voir
 * {@code KitWindow.bindMouse}.
 */
public final class Mouse {

    public static final int LEFT = 0;
    public static final int RIGHT = 1;
    public static final int MIDDLE = 2;

    private int buttons;
    private double x = -1;
    private double y = -1;
    private double dx;
    private double dy;
    private double wheel;
    private boolean captured;

    /** Bouton tenu ({@link #LEFT}, {@link #RIGHT}, {@link #MIDDLE}, puis 3, 4…). */
    public synchronized boolean held(int button) {
        return (buttons & (1 << button)) != 0;
    }

    /** Boutons tenus, un bit par bouton. */
    public synchronized int buttons() {
        return buttons;
    }

    /** Le pointeur est sur l'image du jeu (jamais quand la souris est capturée). */
    public synchronized boolean inside() {
        return x >= 0;
    }

    /** Colonne du pointeur dans l'image du jeu, -1 hors de l'image. */
    public synchronized int x() {
        return (int) x;
    }

    /** Ligne du pointeur dans l'image du jeu, -1 hors de l'image. */
    public synchronized int y() {
        return (int) y;
    }

    /** La souris est capturée : pointeur caché, seuls les déplacements relatifs comptent. */
    public synchronized boolean captured() {
        return captured;
    }

    /** Déplacement {dx, dy} depuis le dernier appel (pixels de l'écran, y vers le bas), remis à zéro. */
    public synchronized double[] takeMotion() {
        double[] d = {dx, dy};
        dx = 0;
        dy = 0;
        return d;
    }

    /** Crans de molette depuis le dernier appel (positif vers le haut), remis à zéro. */
    public synchronized double takeWheel() {
        double w = wheel;
        wheel = 0;
        return w;
    }

    // ------------------------------------------------------------------ côté fenêtre

    public synchronized void button(int button, boolean down) {
        buttons = down ? buttons | (1 << button) : buttons & ~(1 << button);
    }

    public synchronized void moved(double ddx, double ddy) {
        dx += ddx;
        dy += ddy;
    }

    public synchronized void position(double fx, double fy) {
        x = fx;
        y = fy;
    }

    public synchronized void wheel(double notches) {
        wheel += notches;
    }

    public synchronized void captured(boolean on) {
        captured = on;
        if (on) {
            x = -1;
            y = -1;
        }
    }

    /** Tout relâcher (perte du focus). */
    public synchronized void release() {
        buttons = 0;
        dx = 0;
        dy = 0;
    }
}
