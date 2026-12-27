package fr.eloane.kit.render2d;

import java.util.Arrays;

/**
 * Des calques de sprites : on les remplit dans n'importe quel ordre pendant l'image, puis
 * {@link #draw} les dessine du fond (calque 0) vers l'avant. Dans un calque, l'ordre d'ajout est
 * gardé (le dernier ajouté passe devant) ; les sprites qui se suivent avec la même texture
 * partent dans le même appel de dessin. Les tableaux grandissent au besoin puis resservent :
 * pas d'allocation une fois la taille atteinte.
 */
public final class SpriteLayers {

    private static final int FLOATS = 8;

    private final Layer[] layers;

    /** Un calque : sprites en attente et défilement. */
    private static final class Layer {
        Texture[] textures = new Texture[64];
        float[] values = new float[64 * FLOATS];
        int[] colors = new int[64];
        int count;
        float scroll = 1;

        void add(Texture t, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int argb) {
            if (count == textures.length) {
                textures = Arrays.copyOf(textures, count * 2);
                values = Arrays.copyOf(values, count * 2 * FLOATS);
                colors = Arrays.copyOf(colors, count * 2);
            }
            textures[count] = t;
            int o = count * FLOATS;
            values[o] = x;
            values[o + 1] = y;
            values[o + 2] = w;
            values[o + 3] = h;
            values[o + 4] = u0;
            values[o + 5] = v0;
            values[o + 6] = u1;
            values[o + 7] = v1;
            colors[count] = argb;
            count++;
        }
    }

    public SpriteLayers(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("layers: " + count);
        }
        layers = new Layer[count];
        for (int i = 0; i < count; i++) {
            layers[i] = new Layer();
        }
    }

    public int count() {
        return layers.length;
    }

    /** Le défilement d'un calque par rapport au monde : 1 (par défaut) le suit, 0 reste fixe, 0.5 parallaxe. */
    public SpriteLayers scroll(int layer, float scroll) {
        layers[layer].scroll = scroll;
        return this;
    }

    /** Une région entière à sa taille, dans un calque. */
    public void add(int layer, Region r, float x, float y) {
        add(layer, r, x, y, r.width(), r.height(), SpriteBatch.WHITE);
    }

    /** Une région étirée et teintée ({@code 0xAARRGGBB}), dans un calque. */
    public void add(int layer, Region r, float x, float y, float width, float height, int argb) {
        layers[layer].add(r.texture(), x, y, width, height, r.u0(), r.v0(), r.u1(), r.v1(), argb);
    }

    /** Sprites en attente dans un calque. */
    public int size(int layer) {
        return layers[layer].count;
    }

    /**
     * Dessine les calques du fond vers l'avant, chacun avec la matrice de la caméra pour son
     * défilement, puis les vide. La matrice reçue (16 valeurs) sert de place de travail.
     */
    public void draw(SpriteBatch batch, Camera2D camera, float[] matrix) {
        for (Layer layer : layers) {
            if (layer.count == 0) {
                continue;
            }
            batch.matrix(camera.matrix(matrix, layer.scroll));
            for (int i = 0; i < layer.count; i++) {
                int o = i * FLOATS;
                float[] v = layer.values;
                batch.draw(layer.textures[i], v[o], v[o + 1], v[o + 2], v[o + 3], v[o + 4], v[o + 5], v[o + 6], v[o + 7],
                        layer.colors[i]);
            }
            Arrays.fill(layer.textures, 0, layer.count, null);
            layer.count = 0;
        }
    }
}
