package fr.eloane.kit.display;

/**
 * Un jeu qui dessine lui-même sa 3D avec OpenGL ({@link Gl}), sur desktop comme sur Android.
 *
 * <p>Quand {@link #scene()} est vrai, le kit lie une image hors écran (un framebuffer avec
 * profondeur) à la résolution choisie ({@link DisplaySettings.Render3D} : dans les Options, ou par
 * le jeu lui-même avec {@link DisplaySettings#render3d}), pose le viewport et appelle
 * {@link #render}. Cette image est ensuite montrée comme les autres : rendu choisi (pixels nets,
 * scanlines, CRT…), agrandissement, place laissée par le pad tactile. Sinon, {@link #frame()} est
 * montrée comme pour un jeu en 2D (écrans fixes, menus).
 *
 * <p>Tous les appels viennent du fil de l'affichage, celui qui a le contexte OpenGL.
 */
public interface GlGame extends Game {

    /**
     * Le contexte OpenGL est neuf (ouverture, ou contexte perdu puis recréé sur Android) : créer
     * ou recréer textures, buffers et shaders. Les anciens identifiants ne valent plus rien.
     */
    void glInit(Gl gl);

    /** La 3D est à l'écran : {@link #render} plutôt que {@link #frame()}. */
    boolean scene();

    /**
     * Dessine la scène dans le framebuffer lié, de {@code width × height} pixels (viewport posé,
     * couleur et profondeur effacées). Le jeu peut changer tout l'état OpenGL : le kit remet le
     * sien après.
     *
     * @param mode la résolution choisie : {@link DisplaySettings.Render3D#AMIGA} demande l'aspect
     *             de la machine d'origine (gros pixels, tramage…), à la charge du jeu
     */
    void render(Gl gl, int width, int height, DisplaySettings.Render3D mode);

    /**
     * Le jeu dessine en 3D : l'écran « Options » propose alors la résolution de la 3D. Un jeu 2D
     * qui passe par OpenGL pour sa mise en couleurs ou son éclairage répond false.
     */
    default boolean threeD() {
        return true;
    }

    /**
     * Le jeu sait dessiner sa 2D sur GPU : l'écran « Options » propose alors le rendu (processeur ou
     * carte graphique) et l'éclairage ({@link DisplaySettings#render2d()}, {@link DisplaySettings#lighting()}).
     */
    default boolean gpu2d() {
        return false;
    }

    /**
     * Les réglages de la fenêtre, donnés une fois avant le premier {@link #glInit} : ceux que
     * l'écran « Options » change pendant la partie, à relire à chaque image.
     */
    default void settings(DisplaySettings settings) {
    }
}
