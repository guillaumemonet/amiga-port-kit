package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;

/**
 * Un objet qui garde sur le GPU ce qu'il sait refaire : il garde lui-même ses données (pixels,
 * sources des shaders) et ne voit les identifiants d'OpenGL que comme un cache, recréé au premier
 * usage. Sur Android, le contexte peut être perdu : {@link #forget()} puis le prochain usage
 * recrée tout.
 */
public interface GlResource {

    /** Le contexte a été perdu : oublier les identifiants sans appeler OpenGL (ils ne valent plus rien). */
    void forget();

    /** Libère ce que l'objet a sur le GPU ; il pourra le recréer s'il resert. */
    void dispose(Gl gl);
}
