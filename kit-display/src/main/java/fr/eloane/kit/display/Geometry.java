package fr.eloane.kit.display;

/**
 * La surface que le jeu affiche, en pixels de ses images.
 *
 * <p>L'image du jeu peut changer de taille (écrans de titre plus petits, zone de jeu plus haute) :
 * chaque image garde l'échelle de cette surface et est centrée dedans, comme sur le moniteur de
 * l'Amiga.
 *
 * @param width     largeur de la surface
 * @param height    hauteur de la surface
 * @param subPixels pixels d'image par pixel Amiga : 1 en basse résolution, 2 quand le jeu dessine
 *                  en haute résolution ou double ses lignes. L'agrandissement entier et les
 *                  scanlines comptent en pixels Amiga.
 */
public record Geometry(int width, int height, int subPixels) {

    public Geometry {
        if (width <= 0 || height <= 0 || subPixels <= 0) {
            throw new IllegalArgumentException("géométrie " + width + "x" + height + "/" + subPixels);
        }
    }

    /** Surface en basse résolution. */
    public static Geometry of(int width, int height) {
        return new Geometry(width, height, 1);
    }

    /**
     * Place une image de {@code fw × fh} pixels sur une sortie de {@code ow × oh} pixels.
     *
     * @return {x, y, largeur, hauteur} dans la sortie, origine en haut à gauche
     */
    public int[] place(int fw, int fh, int ow, int oh, DisplaySettings s) {
        // proportions d'un écran 4:3 : la surface est étirée en largeur (ou en hauteur)
        double stretch = s.aspect() == DisplaySettings.Aspect.TV ? (4.0 / 3.0) / ((double) width / height) : 1.0;
        double fit = Math.min(ow / (width * stretch), (double) oh / height);
        double scale = fit;
        if (s.scaling() == DisplaySettings.Scaling.INTEGER && fit * subPixels >= 1) {
            scale = Math.floor(fit * subPixels) / subPixels;
        }
        int w = (int) Math.round(fw * scale * stretch);
        int h = (int) Math.round(fh * scale);
        return new int[] {(ow - w) / 2, (oh - h) / 2, w, h};
    }
}
