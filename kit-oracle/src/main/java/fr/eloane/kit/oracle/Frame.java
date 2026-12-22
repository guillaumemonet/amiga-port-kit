package fr.eloane.kit.oracle;

/**
 * Une image composée par le chipset : pixels ARGB en basse résolution (un pixel = un cycle
 * couleur / 2… soit 1 pixel lores), de la ligne {@link #firstLine} du faisceau, colonne
 * {@link #firstHpos} (position horizontale en pixels lores, comme DIWSTRT : $81 = premier pixel
 * de l'écran standard).
 *
 * @param pixels    ARGB, {@code width × height}
 * @param width     largeur en pixels lores
 * @param height    hauteur en lignes
 * @param firstLine ligne du faisceau de la rangée 0
 * @param firstHpos position horizontale (pixels lores) de la colonne 0
 */
public record Frame(int[] pixels, int width, int height, int firstLine, int firstHpos) {

    /** Le pixel à la ligne {@code line} du faisceau et à la position horizontale {@code hpos}. */
    public int at(int line, int hpos) {
        int y = line - firstLine;
        int x = hpos - firstHpos;
        if (y < 0 || y >= height || x < 0 || x >= width) {
            return 0;
        }
        return pixels[y * width + x];
    }
}
