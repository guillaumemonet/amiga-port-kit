package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.GlProfile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.opengl.GL;

/**
 * Un contexte OpenGL sans fenêtre visible, qui dessine dans une image hors écran relue pixel par
 * pixel : pour vérifier dans les tests d'un portage que son rendu sur GPU donne l'image attendue,
 * sur la carte graphique de la machine. À utiliser sur un seul fil, puis à fermer.
 *
 * <pre>{@code
 * try (HeadlessGl h = HeadlessGl.open(GlProfile.GL3, 320, 200)) {
 *     if (h != null) { dessiner(h.gl()); int[] rgb = h.readRgb(); }
 * }
 * }</pre>
 */
public final class HeadlessGl implements AutoCloseable {

    private final long window;
    private final LwjglGl gl;
    private final GlProfile profile;
    private final int width;
    private final int height;
    private final int framebuffer;
    private final int texture;
    private final ByteBuffer pixels;

    private HeadlessGl(long window, GlProfile profile, int width, int height) {
        this.window = window;
        this.profile = profile;
        this.width = width;
        this.height = height;
        gl = new LwjglGl(GL.createCapabilities(), profile == GlProfile.GL3);
        if (!gl.framebuffers()) {
            throw new IllegalStateException("The graphics card's driver cannot draw off screen");
        }
        texture = gl.glGenTexture();
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, Gl.GL_RGBA, width, height, 0, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, null);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, Gl.GL_NEAREST);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
        framebuffer = gl.glGenFramebuffer();
        bind();
        gl.glFramebufferTexture2D(Gl.GL_FRAMEBUFFER, Gl.GL_COLOR_ATTACHMENT0, Gl.GL_TEXTURE_2D, texture, 0);
        if (gl.glCheckFramebufferStatus(Gl.GL_FRAMEBUFFER) != Gl.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Off-screen picture incomplete");
        }
        pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
    }

    /**
     * Ouvre un contexte du profil demandé, avec une image hors écran de {@code width × height}
     * liée (viewport posé) ; null si la machine n'a pas ce profil ou pas d'OpenGL.
     */
    public static HeadlessGl open(GlProfile profile, int width, int height) {
        if (!glfwInit()) {
            return null;
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        if (profile == GlProfile.GL3) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
        } else {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        }
        long window = glfwCreateWindow(16, 16, "headless", 0, 0);
        if (window == 0) {
            return null;
        }
        glfwMakeContextCurrent(window);
        return new HeadlessGl(window, profile, width, height);
    }

    public Gl gl() {
        return gl;
    }

    public GlProfile profile() {
        return profile;
    }

    /** Lie de nouveau l'image hors écran et pose le viewport (après un dessin qui en a lié une autre). */
    public void bind() {
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glViewport(0, 0, width, height);
    }

    /** Efface l'image en noir. */
    public void clear() {
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT);
    }

    /** Les pixels de l'image hors écran, {@code 0xRRGGBB}, ligne du haut d'abord. */
    public int[] readRgb() {
        return readRgb(new int[width * height]);
    }

    /** Comme {@link #readRgb()}, dans le tableau donné ({@code width × height} au moins), renvoyé. */
    public int[] readRgb(int[] rgb) {
        bind();
        pixels.clear();
        gl.glReadPixels(0, 0, width, height, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, pixels);
        for (int row = 0; row < height; row++) {
            for (int x = 0; x < width; x++) {
                int o = (row * width + x) * 4;
                rgb[(height - 1 - row) * width + x] =
                        (pixels.get(o) & 0xFF) << 16 | (pixels.get(o + 1) & 0xFF) << 8 | pixels.get(o + 2) & 0xFF;
            }
        }
        return rgb;
    }

    @Override
    public void close() {
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, 0);
        gl.glDeleteFramebuffer(framebuffer);
        gl.glDeleteTexture(texture);
        glfwDestroyWindow(window);
    }
}
