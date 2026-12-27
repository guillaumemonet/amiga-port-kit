package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Une texture qui garde ses pixels : envoyée au GPU au premier {@link #bind}, renvoyée après un
 * changement ({@link #set}) ou une perte du contexte ({@link #forget}).
 *
 * <p>Deux formats : {@link Format#RGBA}, et {@link Format#SINGLE}, un octet par pixel (numéros de
 * couleur, masques, lumière), lu dans le canal {@code .r} des shaders dans les deux profils
 * ({@code GL_R8} en OpenGL 3, {@code GL_LUMINANCE} en OpenGL 2).
 */
public final class Texture implements GlResource {

    /** Le format des pixels. */
    public enum Format {
        /** Quatre octets par pixel : rouge, vert, bleu, opacité. */
        RGBA(4),
        /** Un octet par pixel. */
        SINGLE(1);

        final int bytes;

        Format(int bytes) {
            this.bytes = bytes;
        }
    }

    private final int width;
    private final int height;
    private final Format format;
    private final ByteBuffer pixels;
    private boolean smooth;
    private int id;
    private boolean dirty;

    private Texture(int width, int height, Format format) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("texture of " + width + " x " + height);
        }
        this.width = width;
        this.height = height;
        this.format = format;
        this.pixels = ByteBuffer.allocateDirect(width * height * format.bytes).order(ByteOrder.nativeOrder());
    }

    /** Une texture RGBA vide (noire et transparente). */
    public static Texture rgba(int width, int height) {
        return new Texture(width, height, Format.RGBA);
    }

    /** Une texture RGBA à partir de pixels {@code 0xAARRGGBB}, ligne par ligne. */
    public static Texture ofArgb(int width, int height, int[] argb) {
        Texture t = rgba(width, height);
        t.setArgb(argb);
        return t;
    }

    /** Une texture à un octet par pixel, vide. */
    public static Texture single(int width, int height) {
        return new Texture(width, height, Format.SINGLE);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Format format() {
        return format;
    }

    /** Filtrage linéaire plutôt que pixels nets (par défaut). */
    public Texture smooth(boolean on) {
        if (smooth != on) {
            smooth = on;
            dirty = true;
        }
        return this;
    }

    /** Remplace les pixels ({@code 0xAARRGGBB}, ligne par ligne) d'une texture RGBA. */
    public void setArgb(int[] argb) {
        if (format != Format.RGBA) {
            throw new IllegalStateException("not an RGBA texture");
        }
        for (int i = 0; i < width * height; i++) {
            int c = argb[i];
            int o = i * 4;
            pixels.put(o, (byte) (c >> 16)).put(o + 1, (byte) (c >> 8)).put(o + 2, (byte) c).put(o + 3, (byte) (c >>> 24));
        }
        dirty = true;
    }

    /** Remplace les octets d'une texture {@link Format#SINGLE}, ligne par ligne, depuis {@code offset}. */
    public void set(byte[] values, int offset) {
        if (format != Format.SINGLE) {
            throw new IllegalStateException("not a single-channel texture");
        }
        pixels.position(0);
        pixels.put(values, offset, width * height);
        pixels.position(0);
        dirty = true;
    }

    /** Lie la texture à l'unité donnée (0, 1…), en l'envoyant au GPU si besoin. */
    public void bind(Gl gl, int unit) {
        gl.glActiveTexture(Gl.GL_TEXTURE0 + unit);
        if (id == 0) {
            id = gl.glGenTexture();
            gl.glBindTexture(Gl.GL_TEXTURE_2D, id);
            gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_S, Gl.GL_CLAMP_TO_EDGE);
            gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_WRAP_T, Gl.GL_CLAMP_TO_EDGE);
            filter(gl);
            gl.glPixelStorei(Gl.GL_UNPACK_ALIGNMENT, 1);
            gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, internalFormat(gl), width, height, 0, pixelFormat(gl),
                    Gl.GL_UNSIGNED_BYTE, pixels);
            gl.glPixelStorei(Gl.GL_UNPACK_ALIGNMENT, 4);
            dirty = false;
            return;
        }
        gl.glBindTexture(Gl.GL_TEXTURE_2D, id);
        if (dirty) {
            filter(gl);
            gl.glPixelStorei(Gl.GL_UNPACK_ALIGNMENT, 1);
            gl.glTexSubImage2D(Gl.GL_TEXTURE_2D, 0, 0, 0, width, height, pixelFormat(gl), Gl.GL_UNSIGNED_BYTE, pixels);
            gl.glPixelStorei(Gl.GL_UNPACK_ALIGNMENT, 4);
            dirty = false;
        }
    }

    private void filter(Gl gl) {
        int f = smooth ? Gl.GL_LINEAR : Gl.GL_NEAREST;
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, f);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MAG_FILTER, f);
    }

    private int internalFormat(Gl gl) {
        return format == Format.RGBA ? Gl.GL_RGBA : gl.gl3() != null ? Gl3.GL_R8 : Gl.GL_LUMINANCE;
    }

    private int pixelFormat(Gl gl) {
        return format == Format.RGBA ? Gl.GL_RGBA : gl.gl3() != null ? Gl3.GL_RED : Gl.GL_LUMINANCE;
    }

    @Override
    public void forget() {
        id = 0;
    }

    @Override
    public void dispose(Gl gl) {
        if (id != 0) {
            gl.glDeleteTexture(id);
            id = 0;
        }
    }
}
