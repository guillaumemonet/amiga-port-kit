package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;

/**
 * Une image hors écran en couleurs (une texture RGBA attachée à un framebuffer), où dessiner puis
 * lire comme une texture : passes de l'éclairage, flous. Recréée à la première utilisation après
 * une perte du contexte.
 */
public final class ColorTarget implements GlResource {

    private final int width;
    private final int height;
    private final boolean smooth;
    private int framebuffer;
    private int texture;

    /** @param smooth lecture filtrée (flous, lumière) ou au pixel près (l'image du jeu) */
    public ColorTarget(int width, int height, boolean smooth) {
        this.width = width;
        this.height = height;
        this.smooth = smooth;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Lie l'image (créée au besoin) et pose le viewport ; n'efface pas. */
    public void bind(Gl gl) {
        if (framebuffer == 0) {
            create(gl);
        }
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glViewport(0, 0, width, height);
    }

    /** Lie la texture de l'image à l'unité donnée, pour la lire. */
    public void bindTexture(Gl gl, int unit) {
        if (texture == 0) {
            create(gl);
        }
        gl.glActiveTexture(Gl.GL_TEXTURE0 + unit);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
    }

    private void create(Gl gl) {
        texture = gl.glGenTexture();
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, Gl.GL_RGBA, width, height, 0, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, null);
        int filter = smooth ? Gl.GL_LINEAR : Gl.GL_NEAREST;
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, filter);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MAG_FILTER, filter);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_S, Gl.GL_CLAMP_TO_EDGE);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_T, Gl.GL_CLAMP_TO_EDGE);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
        framebuffer = gl.glGenFramebuffer();
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glFramebufferTexture2D(Gl.GL_FRAMEBUFFER, Gl.GL_COLOR_ATTACHMENT0, Gl.GL_TEXTURE_2D, texture, 0);
        if (gl.glCheckFramebufferStatus(Gl.GL_FRAMEBUFFER) != Gl.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Off-screen picture " + width + "x" + height + " incomplete");
        }
    }

    @Override
    public void forget() {
        framebuffer = 0;
        texture = 0;
    }

    @Override
    public void dispose(Gl gl) {
        if (framebuffer != 0) {
            gl.glDeleteFramebuffer(framebuffer);
            gl.glDeleteTexture(texture);
        }
        forget();
    }
}
