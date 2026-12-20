package fr.eloane.kit.display.image;

import java.util.Arrays;

/**
 * Une image en mémoire, en pixels ARGB, pour les portages qui dessinaient avec Java2D : même rôle que
 * {@code BufferedImage}, sans AWT, donc aussi sur Android.
 *
 * <p>Une image opaque ({@link #opaque()}, l'équivalent de {@code TYPE_INT_RGB}) ignore l'alpha de ses
 * pixels ; une image transparente ({@code TYPE_INT_ARGB}) commence entièrement transparente. Une
 * image lue d'un PNG à palette garde aussi ses indices ({@link #index}).
 */
public final class Picture {

    private final int width, height;
    private final int[] argb;
    private final boolean opaque;
    private byte[] indices;
    private int[] palette;

    /** Une image transparente (pixels à 0) de cette taille. */
    public Picture(int width, int height) {
        this(width, height, false);
    }

    /** Une image de cette taille, opaque (noire) ou transparente. */
    public Picture(int width, int height, boolean opaque) {
        this(width, height, new int[Math.max(0, width) * Math.max(0, height)], opaque);
        if (opaque) {
            Arrays.fill(argb, 0xff000000);
        }
    }

    /** Une image sur ces pixels (partagés, ligne après ligne). */
    public Picture(int width, int height, int[] argb, boolean opaque) {
        if (width < 0 || height < 0 || argb.length < width * height) {
            throw new IllegalArgumentException(width + "x" + height);
        }
        this.width = width;
        this.height = height;
        this.argb = argb;
        this.opaque = opaque;
    }

    /** Une image à palette : les pixels ARGB, et les indices et la palette d'origine. */
    public static Picture indexed(int width, int height, byte[] indices, int[] palette) {
        int[] px = new int[width * height];
        boolean opaque = true;
        for (int i = 0; i < px.length; i++) {
            int idx = indices[i] & 0xff;
            px[i] = idx < palette.length ? palette[idx] : 0;
        }
        for (int c : palette) {
            if ((c >>> 24) != 0xff) {
                opaque = false;
                break;
            }
        }
        Picture p = new Picture(width, height, px, opaque);
        p.indices = indices;
        p.palette = palette.clone();
        return p;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    /** Les pixels, ligne après ligne (partagés : les modifier modifie l'image). */
    public int[] pixels() {
        return argb;
    }

    public boolean opaque() {
        return opaque;
    }

    /** Le pixel en ARGB (alpha à 0xff pour une image opaque). */
    public int getRGB(int x, int y) {
        int v = argb[y * width + x];
        return opaque ? v | 0xff000000 : v;
    }

    public void setRGB(int x, int y, int v) {
        argb[y * width + x] = v;
        indices = null;
        palette = null;
    }

    /** Copie un bloc de pixels ARGB ({@code scan} pixels par ligne dans {@code rgb}), comme Java2D. */
    public void setRGB(int x, int y, int w, int h, int[] rgb, int offset, int scan) {
        for (int row = 0; row < h; row++) {
            System.arraycopy(rgb, offset + row * scan, argb, (y + row) * width + x, w);
        }
        indices = null;
        palette = null;
    }

    /** L'image vient d'un PNG à palette, dont elle garde les indices. */
    public boolean indexed() {
        return indices != null;
    }

    /** L'indice de palette du pixel, ou -1 si l'image n'en a pas. */
    public int index(int x, int y) {
        return indices == null ? -1 : indices[y * width + x] & 0xff;
    }

    /** Les indices de palette (partagés), ou null. */
    byte[] indexBytes() {
        return indices;
    }

    /** La palette d'origine (ARGB), ou null. */
    public int[] palette() {
        return palette == null ? null : palette.clone();
    }

    /** Un premier indice entièrement transparent de la palette, ou -1. */
    public int transparentIndex() {
        if (palette != null) {
            for (int i = 0; i < palette.length; i++) {
                if ((palette[i] >>> 24) == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Une copie d'une partie de l'image (indices compris). */
    public Picture getSubimage(int x, int y, int w, int h) {
        if (x < 0 || y < 0 || w < 0 || h < 0 || x + w > width || y + h > height) {
            throw new IllegalArgumentException("outside " + width + "x" + height + ": " + x + "," + y + " " + w + "x" + h);
        }
        int[] px = new int[w * h];
        byte[] idx = indices == null ? null : new byte[w * h];
        for (int row = 0; row < h; row++) {
            System.arraycopy(argb, (y + row) * width + x, px, row * w, w);
            if (idx != null) {
                System.arraycopy(indices, (y + row) * width + x, idx, row * w, w);
            }
        }
        Picture p = new Picture(w, h, px, opaque);
        p.indices = idx;
        p.palette = palette;
        return p;
    }

    /** Un peintre qui dessine sur cette image. */
    public Painter createGraphics() {
        return new Painter(this);
    }

    /** Les pixels en 0x00RRGGBB, ce que montre une {@code Frame} du kit. */
    public void copyRgb(int[] out) {
        int n = width * height;
        for (int i = 0; i < n; i++) {
            out[i] = argb[i] & 0xffffff;
        }
    }
}
