package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import java.util.Arrays;

/**
 * Des taches de lumière additives (étincelles, traînées, lumières d'un tampon de lumière),
 * dessinées en un appel de dessin : blanches au centre, éteintes en douceur au bord, teintes de la
 * couleur demandée. Autant qu'on veut par image, sans allocation une fois le tableau assez grand.
 */
public final class GlowSprites implements GlResource {

    private static final int SIZE = 64;

    private final Texture glow = Texture.ofArgb(SIZE, SIZE, pixels()).smooth(true);
    private final SpriteBatch batch = new SpriteBatch(4096);
    private float[] spots = new float[64 * 3];
    private int[] colors = new int[64];
    private int count;

    /** Une tache blanche, opaque au centre, qui s'éteint en douceur au bord. */
    private static int[] pixels() {
        int[] p = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                double dx = (x + 0.5) / SIZE * 2 - 1;
                double dy = (y + 0.5) / SIZE * 2 - 1;
                double d = Math.min(1, Math.sqrt(dx * dx + dy * dy));
                double a = (1 - d) * (1 - d);
                p[y * SIZE + x] = (int) Math.round(a * 255) << 24 | 0xFFFFFF;
            }
        }
        return p;
    }

    /** Enlève les taches de l'image précédente. */
    public void clear() {
        count = 0;
    }

    /**
     * Une tache, en coordonnées de la matrice du dessin.
     *
     * @param radius rayon, au-delà duquel elle ne donne plus rien
     * @param rgb    couleur et force ({@code 0xRRGGBB} : plus sombre, plus faible)
     */
    public void add(float x, float y, float radius, int rgb) {
        if (count == colors.length) {
            spots = Arrays.copyOf(spots, spots.length * 2);
            colors = Arrays.copyOf(colors, colors.length * 2);
        }
        spots[count * 3] = x;
        spots[count * 3 + 1] = y;
        spots[count * 3 + 2] = radius;
        colors[count++] = 0xFF000000 | rgb;
    }

    public int size() {
        return count;
    }

    /** Position et rayon de la tache {@code i} (de 0 à {@link #size()} − 1). */
    public float x(int i) {
        return spots[i * 3];
    }

    public float y(int i) {
        return spots[i * 3 + 1];
    }

    public float radius(int i) {
        return spots[i * 3 + 2];
    }

    /** Ajoute les taches à l'image liée (mélange additif), avec la matrice donnée ; rien sans tache. */
    public void draw(Gl gl, float[] matrix) {
        if (count == 0) {
            return;
        }
        batch.begin(gl, matrix);
        batch.blend(SpriteBatch.Blend.ADDITIVE);
        for (int i = 0; i < count; i++) {
            float r = spots[i * 3 + 2];
            batch.draw(glow, spots[i * 3] - r, spots[i * 3 + 1] - r, 2 * r, 2 * r, 0, 0, 1, 1, colors[i]);
        }
        batch.end();
    }

    @Override
    public void forget() {
        glow.forget();
        batch.forget();
    }

    @Override
    public void dispose(Gl gl) {
        glow.dispose(gl);
        batch.dispose(gl);
    }
}
