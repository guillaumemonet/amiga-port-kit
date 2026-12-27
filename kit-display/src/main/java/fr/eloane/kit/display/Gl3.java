package fr.eloane.kit.display;

import java.nio.ByteBuffer;

/**
 * Ce qu'OpenGL 3.3 Core (desktop) et OpenGL ES 3.0 (Android) ajoutent à {@link Gl}, le même des
 * deux côtés : VAO, instanciation, textures à un ou deux canaux. Obtenu par {@link Gl#gl3()}
 * quand l'affichage a été ouvert avec {@link GlProfile#GL3} et que la machine l'a.
 *
 * <p>Les shaders écrits pour {@link Gl} tournent tels quels ({@link Gl#program} leur met l'en-tête
 * du profil) ; ils peuvent aussi utiliser directement {@code in}, {@code out} et {@code texture}.
 */
public interface Gl3 extends Gl {

    int GL_RED = 0x1903;
    int GL_RG = 0x8227;
    int GL_R8 = 0x8229;
    int GL_RG8 = 0x822B;
    int GL_VERTEX_ARRAY_BINDING = 0x85B5;

    int glGenVertexArray();

    void glDeleteVertexArray(int array);

    void glBindVertexArray(int array);

    /** L'attribut avance d'un cran toutes les {@code divisor} instances (0 : à chaque sommet). */
    void glVertexAttribDivisor(int index, int divisor);

    void glDrawArraysInstanced(int mode, int first, int count, int instances);

    /** Indices dans le buffer lié à {@link #GL_ELEMENT_ARRAY_BUFFER}, à {@code offset} octets. */
    void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances);

    /** Réserve {@code size} octets non initialisés (ou abandonne l'ancien contenu sans attendre le GPU). */
    void glBufferData(int target, long size, int usage);

    /** Les octets de {@code position} à {@code limit}, à {@code offset} octets dans le buffer. */
    void glBufferSubData(int target, long offset, ByteBuffer data);
}
