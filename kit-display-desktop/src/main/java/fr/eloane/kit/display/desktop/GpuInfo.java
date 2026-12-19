package fr.eloane.kit.display.desktop;

import static org.lwjgl.opengl.GL11.*;

import java.util.Locale;
import org.lwjgl.opengl.GLCapabilities;

/**
 * La carte graphique vue par OpenGL.
 *
 * @param vendor   fabricant du pilote
 * @param renderer carte (ou rendu logiciel)
 * @param version  version d'OpenGL
 * @param shaders  OpenGL 2.0 au moins : les shaders du kit sont utilisables
 */
public record GpuInfo(String vendor, String renderer, String version, boolean shaders) {

    /** Lit la carte du contexte courant. */
    static GpuInfo current(GLCapabilities caps) {
        return new GpuInfo(nonNull(glGetString(GL_VENDOR)), nonNull(glGetString(GL_RENDERER)),
                nonNull(glGetString(GL_VERSION)), caps.OpenGL20);
    }

    private static String nonNull(String s) {
        return s == null ? "?" : s.trim();
    }

    /** Rendu logiciel (pilote générique de Windows, Mesa sans carte…) : lent, à signaler. */
    public boolean software() {
        String r = renderer.toLowerCase(Locale.ROOT);
        return r.contains("gdi generic") || r.contains("llvmpipe") || r.contains("softpipe")
                || r.contains("basic render") || r.contains("swiftshader");
    }

    /** Une ligne pour le journal et l'écran « Options ». */
    public String summary() {
        String v = version.split(" ")[0];
        return renderer + ", OpenGL " + v;
    }
}
