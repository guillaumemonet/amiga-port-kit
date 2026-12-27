package fr.eloane.kit.render2d;

/**
 * Une caméra 2D : la partie du monde vue (coordonnées en pixels du jeu, y vers le bas), son
 * agrandissement, et la matrice qui en fait des coordonnées OpenGL. Une parallaxe s'obtient en
 * dessinant un calque avec un facteur de défilement différent de 1 ({@link #matrix(float[], float)}).
 */
public final class Camera2D {

    private float x;
    private float y;
    private float zoom = 1;
    private int viewWidth;
    private int viewHeight;
    private boolean snap = true;

    /** @param viewWidth largeur vue, en pixels du jeu à l'agrandissement 1 */
    public Camera2D(int viewWidth, int viewHeight) {
        view(viewWidth, viewHeight);
    }

    /** Change la taille de la vue (en pixels du jeu, à l'agrandissement 1). */
    public Camera2D view(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("view of " + width + " x " + height);
        }
        viewWidth = width;
        viewHeight = height;
        return this;
    }

    /** Place le coin haut gauche de la vue dans le monde. */
    public Camera2D moveTo(float x, float y) {
        this.x = x;
        this.y = y;
        return this;
    }

    /** Centre la vue sur un point du monde. */
    public Camera2D centreOn(float x, float y) {
        return moveTo(x - viewWidth / (2 * zoom), y - viewHeight / (2 * zoom));
    }

    /** Agrandissement : 2 montre deux fois moins de monde, deux fois plus gros. */
    public Camera2D zoom(float zoom) {
        if (!(zoom > 0)) {
            throw new IllegalArgumentException("zoom " + zoom);
        }
        this.zoom = zoom;
        return this;
    }

    /** Arrondit la position au pixel du jeu (par défaut), pour garder des pixels nets en défilant. */
    public Camera2D snap(boolean on) {
        snap = on;
        return this;
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public float zoom() {
        return zoom;
    }

    /** La matrice du monde vers OpenGL, colonne par colonne, dans {@code out} (16 valeurs). */
    public float[] matrix(float[] out) {
        return matrix(out, 1);
    }

    /**
     * La matrice d'un calque qui défile {@code scroll} fois moins vite que le monde (0 : fixe à
     * l'écran, 0.5 : fond lointain, 1 : le monde).
     */
    public float[] matrix(float[] out, float scroll) {
        float left = x * scroll;
        float top = y * scroll;
        if (snap) {
            left = Math.round(left * zoom) / zoom;
            top = Math.round(top * zoom) / zoom;
        }
        float sx = 2 * zoom / viewWidth;
        float sy = -2 * zoom / viewHeight;
        java.util.Arrays.fill(out, 0, 16, 0);
        out[0] = sx;
        out[5] = sy;
        out[10] = 1;
        out[12] = -1 - left * sx;
        out[13] = 1 - top * sy;
        out[15] = 1;
        return out;
    }

    /** La matrice qui fait correspondre des pixels d'écran ({@code width × height}, y vers le bas) à OpenGL. */
    public static float[] pixels(float[] out, int width, int height) {
        return new Camera2D(width, height).matrix(out);
    }
}
