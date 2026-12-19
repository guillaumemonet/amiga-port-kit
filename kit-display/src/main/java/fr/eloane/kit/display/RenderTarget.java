package fr.eloane.kit.display;

/**
 * L'image hors écran où un {@link GlGame} dessine sa 3D : une texture de couleur et un tampon de
 * profondeur, recréés quand la taille change. Utilisée par les fenêtres du kit, sur le fil de
 * l'affichage.
 */
public final class RenderTarget {

    /** Plus grand côté accepté (limite sûre des textures en OpenGL ES 2.0). */
    public static final int MAX = 2048;

    private int framebuffer;
    private int texture;
    private int depth;
    private int width;
    private int height;

    /**
     * La taille de l'image pour une résolution choisie.
     *
     * @param areaWidth  largeur de l'image du jeu à l'écran, en pixels
     * @param areaHeight hauteur de l'image du jeu à l'écran, en pixels
     * @return {largeur, hauteur}
     */
    public static int[] size(DisplaySettings.Render3D mode, Geometry g, int areaWidth, int areaHeight) {
        int w;
        int h;
        switch (mode) {
            case HIRES -> {
                w = g.width() * 2 / g.subPixels();
                h = g.height() * 2 / g.subPixels();
            }
            case SCREEN -> {
                w = areaWidth;
                h = areaHeight;
            }
            case AMIGA -> {
                // la trame de l'Amiga : les colonnes du jeu (hires s'il l'est), ses lignes PAL
                w = g.width();
                h = g.height() / g.subPixels();
            }
            default -> {
                // LORES : la surface du jeu en pixels Amiga
                w = g.width() / g.subPixels();
                h = g.height() / g.subPixels();
            }
        }
        double k = Math.min(1.0, (double) MAX / Math.max(w, h));
        return new int[] {Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k))};
    }

    /** Lie l'image (créée ou agrandie au besoin), pose le viewport et l'efface. */
    public void bind(Gl gl, int w, int h) {
        if (framebuffer == 0 || w != width || h != height) {
            release(gl);
            create(gl, w, h);
        }
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glViewport(0, 0, w, h);
        gl.glDisable(Gl.GL_SCISSOR_TEST);
        gl.glDepthMask(true);
        gl.glColorMask(true, true, true, true);
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT | Gl.GL_DEPTH_BUFFER_BIT);
    }

    /** Revient à l'écran et remet l'état que les fenêtres du kit attendent. */
    public void unbind(Gl gl) {
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, 0);
        gl.glUseProgram(0);
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, 0);
        gl.glBindBuffer(Gl.GL_ELEMENT_ARRAY_BUFFER, 0);
        for (int i = 0; i < 8; i++) {
            gl.glDisableVertexAttribArray(i);
        }
        gl.glDisable(Gl.GL_DEPTH_TEST);
        gl.glDisable(Gl.GL_BLEND);
        gl.glDisable(Gl.GL_CULL_FACE);
        gl.glDisable(Gl.GL_SCISSOR_TEST);
        gl.glActiveTexture(Gl.GL_TEXTURE0);
    }

    public int texture() {
        return texture;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Oublie les identifiants sans les détruire (contexte perdu sur Android). */
    public void forget() {
        framebuffer = 0;
        texture = 0;
        depth = 0;
        width = 0;
        height = 0;
    }

    private void create(Gl gl, int w, int h) {
        texture = gl.glGenTexture();
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, Gl.GL_LINEAR);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MAG_FILTER, Gl.GL_LINEAR);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_S, Gl.GL_CLAMP_TO_EDGE);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_T, Gl.GL_CLAMP_TO_EDGE);
        gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, Gl.GL_RGBA, w, h, 0, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, null);
        depth = gl.glGenRenderbuffer();
        gl.glBindRenderbuffer(Gl.GL_RENDERBUFFER, depth);
        gl.glRenderbufferStorage(Gl.GL_RENDERBUFFER, Gl.GL_DEPTH_COMPONENT16, w, h);
        framebuffer = gl.glGenFramebuffer();
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glFramebufferTexture2D(Gl.GL_FRAMEBUFFER, Gl.GL_COLOR_ATTACHMENT0, Gl.GL_TEXTURE_2D, texture, 0);
        gl.glFramebufferRenderbuffer(Gl.GL_FRAMEBUFFER, Gl.GL_DEPTH_ATTACHMENT, Gl.GL_RENDERBUFFER, depth);
        int status = gl.glCheckFramebufferStatus(Gl.GL_FRAMEBUFFER);
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, 0);
        if (status != Gl.GL_FRAMEBUFFER_COMPLETE) {
            release(gl);
            throw new IllegalStateException("framebuffer " + w + "x" + h + " incomplete: 0x" + Integer.toHexString(status));
        }
        width = w;
        height = h;
    }

    private void release(Gl gl) {
        if (framebuffer != 0) {
            gl.glDeleteFramebuffer(framebuffer);
        }
        if (depth != 0) {
            gl.glDeleteRenderbuffer(depth);
        }
        if (texture != 0) {
            gl.glDeleteTexture(texture);
        }
        forget();
    }
}
