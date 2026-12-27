package fr.eloane.kit.display;

/**
 * Les fonctions d'OpenGL qu'un portage demande à l'ouverture de l'affichage. Le kit donne le
 * profil demandé si la machine l'a, sinon {@link #GL2}, que toutes ont : le jeu regarde
 * {@link Gl#gl3()} pour savoir ce qu'il a obtenu.
 */
public enum GlProfile {
    /** OpenGL 2.1 (desktop) ou OpenGL ES 2.0 (Android), GLSL 1.20 / GLSL ES 1.00 : le profil par défaut. */
    GL2,
    /**
     * OpenGL 3.3 Core (desktop) ou OpenGL ES 3.0 (Android), GLSL 3.30 / GLSL ES 3.00 : VAO,
     * instanciation, textures à un canal ({@link Gl3}). En Core, plus de tableaux de sommets hors
     * buffer, de textures {@code GL_LUMINANCE} ni de dessin sans VAO lié.
     */
    GL3
}
