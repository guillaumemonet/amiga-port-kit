package fr.eloane.kit.render2d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Plusieurs images rangées dans une seule texture, pour les dessiner sans changer de texture
 * (donc en un seul appel de dessin avec {@link SpriteBatch}). Rangement par étagères, des plus
 * hautes aux plus basses, avec un pixel transparent entre deux images.
 */
public final class TextureAtlas {

    private final Texture texture;
    private final List<Region> regions;

    private TextureAtlas(Texture texture, List<Region> regions) {
        this.texture = texture;
        this.regions = regions;
    }

    public Texture texture() {
        return texture;
    }

    /** La place de l'image ajoutée en {@code index}-ième position ({@link Builder#add}). */
    public Region region(int index) {
        return regions.get(index);
    }

    public int size() {
        return regions.size();
    }

    /** Rassemble les images avant de les ranger. */
    public static final class Builder {
        private static final int GAP = 1;

        private final int maxSize;
        private final List<int[]> images = new ArrayList<>();
        private final List<int[]> sizes = new ArrayList<>();

        /** @param maxSize plus grand côté permis pour la texture ({@code RenderTarget.MAX} est sûr partout) */
        public Builder(int maxSize) {
            this.maxSize = maxSize;
        }

        /** Ajoute une image ({@code 0xAARRGGBB}, ligne par ligne) ; renvoie son numéro. */
        public int add(int width, int height, int[] argb) {
            if (width <= 0 || height <= 0 || width > maxSize || height > maxSize) {
                throw new IllegalArgumentException("image of " + width + " x " + height);
            }
            images.add(argb);
            sizes.add(new int[] {width, height});
            return images.size() - 1;
        }

        /** Range les images et crée la texture. */
        public TextureAtlas build() {
            int n = images.size();
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            java.util.Arrays.sort(order, Comparator.comparingInt((Integer i) -> -sizes.get(i)[1]).thenComparingInt(i -> i));
            int[][] places = new int[n][];
            int width = 1;
            int x = 0;
            int y = 0;
            int shelf = 0;
            for (int i : order) {
                int w = sizes.get(i)[0];
                int h = sizes.get(i)[1];
                if (x + w > maxSize) {
                    x = 0;
                    y += shelf + GAP;
                    shelf = 0;
                }
                if (y + h > maxSize) {
                    throw new IllegalStateException("the images do not fit in " + maxSize + " x " + maxSize);
                }
                places[i] = new int[] {x, y};
                x += w + GAP;
                shelf = Math.max(shelf, h);
                width = Math.max(width, x - GAP);
            }
            int height = Math.max(1, y + shelf);
            int[] argb = new int[width * height];
            for (int i = 0; i < n; i++) {
                int w = sizes.get(i)[0];
                int h = sizes.get(i)[1];
                for (int row = 0; row < h; row++) {
                    System.arraycopy(images.get(i), row * w, argb, (places[i][1] + row) * width + places[i][0], w);
                }
            }
            Texture texture = Texture.ofArgb(width, height, argb);
            List<Region> regions = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                regions.add(new Region(texture, places[i][0], places[i][1], sizes.get(i)[0], sizes.get(i)[1]));
            }
            return new TextureAtlas(texture, List.copyOf(regions));
        }
    }
}
