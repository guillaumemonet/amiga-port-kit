package fr.eloane.kit.display.image;

/**
 * Dessine sur une {@link Picture} : les opérations de Java2D dont ont besoin les jeux 2D (copie
 * d'images avec transparence, rectangles pleins ou vides, opacité, découpe rectangulaire,
 * translation, agrandissement au plus proche). Mêmes noms et même sens que {@code Graphics2D}, pour
 * passer d'un code à l'autre sans réécriture.
 *
 * <p>Une couleur est un entier ARGB ({@code 0xff000000} : noir) ; {@link #setColor(int, int, int)}
 * donne une couleur opaque.
 */
public final class Painter {

    /** Une zone de découpe gardée par {@link #getClip}, à rendre telle quelle à {@link #setClip}. */
    public record Clip(int x0, int y0, int x1, int y1) {
    }

    private final Picture target;
    private final int[] px;
    private final int width;
    private int color = 0xff000000;
    private float alpha = 1f;
    private int tx, ty;
    private int cx0, cy0, cx1, cy1;

    Painter(Picture target) {
        this.target = target;
        this.px = target.pixels();
        this.width = target.getWidth();
        cx1 = target.getWidth();
        cy1 = target.getHeight();
    }

    public Picture target() {
        return target;
    }

    /** Couleur ARGB des rectangles. */
    public void setColor(int argb) {
        color = argb;
    }

    public void setColor(int r, int g, int b) {
        color = 0xff000000 | (r & 0xff) << 16 | (g & 0xff) << 8 | (b & 0xff);
    }

    public int getColor() {
        return color;
    }

    /** Opacité de tout ce qui est dessiné ensuite, 0 à 1 (l'{@code AlphaComposite SRC_OVER} de Java2D). */
    public void setAlpha(float a) {
        alpha = Math.max(0f, Math.min(1f, a));
    }

    public float getAlpha() {
        return alpha;
    }

    public void translate(int dx, int dy) {
        tx += dx;
        ty += dy;
    }

    public Clip getClip() {
        return new Clip(cx0, cy0, cx1, cy1);
    }

    /** Rend une découpe gardée ; null : toute l'image. */
    public void setClip(Clip c) {
        if (c == null) {
            cx0 = 0;
            cy0 = 0;
            cx1 = target.getWidth();
            cy1 = target.getHeight();
        } else {
            cx0 = c.x0;
            cy0 = c.y0;
            cx1 = c.x1;
            cy1 = c.y1;
        }
    }

    /** Restreint la découpe à ce rectangle (coordonnées translatées). */
    public void clipRect(int x, int y, int w, int h) {
        cx0 = Math.max(cx0, x + tx);
        cy0 = Math.max(cy0, y + ty);
        cx1 = Math.min(cx1, x + tx + Math.max(0, w));
        cy1 = Math.min(cy1, y + ty + Math.max(0, h));
    }

    /** Remplit un rectangle de la couleur en cours. */
    public void fillRect(int x, int y, int w, int h) {
        int x0 = Math.max(cx0, x + tx), y0 = Math.max(cy0, y + ty);
        int x1 = Math.min(cx1, x + tx + w), y1 = Math.min(cy1, y + ty + h);
        if (x0 >= x1 || y0 >= y1) {
            return;
        }
        int a = Math.round((color >>> 24) * alpha);
        if (a == 0) {
            return;
        }
        for (int yy = y0; yy < y1; yy++) {
            int o = yy * width;
            if (a == 255) {
                java.util.Arrays.fill(px, o + x0, o + x1, color | 0xff000000);
            } else {
                for (int xx = x0; xx < x1; xx++) {
                    px[o + xx] = blend(px[o + xx], color, a);
                }
            }
        }
    }

    /**
     * Remplit l'ellipse inscrite dans le rectangle (x, y, w, h) de la couleur en cours : les pixels
     * dont le centre est dans l'ellipse, comme Java2D sans lissage.
     */
    public void fillOval(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        double rx = w / 2.0, ry = h / 2.0;
        for (int row = 0; row < h; row++) {
            double dy = (row + 0.5 - ry) / ry;
            double half = rx * Math.sqrt(Math.max(0, 1 - dy * dy));
            int from = (int) Math.ceil(rx - half - 0.5);
            int to = (int) Math.floor(rx + half - 0.5);
            if (to >= from) {
                fillRect(x + from, y + row, to - from + 1, 1);
            }
        }
    }

    /** Le contour d'un rectangle ({@code w + 1} × {@code h + 1} pixels, comme Java2D). */
    public void drawRect(int x, int y, int w, int h) {
        if (w < 0 || h < 0) {
            return;
        }
        fillRect(x, y, w + 1, 1);
        fillRect(x, y + h, w + 1, 1);
        fillRect(x, y + 1, 1, Math.max(0, h - 1));
        fillRect(x + w, y + 1, 1, Math.max(0, h - 1));
    }

    /** Copie une image en (x, y), avec sa transparence. */
    public void drawImage(Picture img, int x, int y) {
        drawImage(img, x, y, x + img.getWidth(), y + img.getHeight(), 0, 0, img.getWidth(), img.getHeight());
    }

    /** Copie une image agrandie ou réduite à w × h (au plus proche). */
    public void drawImage(Picture img, int x, int y, int w, int h) {
        drawImage(img, x, y, x + w, y + h, 0, 0, img.getWidth(), img.getHeight());
    }

    /**
     * Copie le rectangle source (sx1, sy1)-(sx2, sy2) de l'image dans le rectangle (dx1, dy1)-(dx2,
     * dy2), au plus proche, comme le {@code drawImage} à dix arguments de Java2D (sans miroir).
     */
    public void drawImage(Picture img, int dx1, int dy1, int dx2, int dy2, int sx1, int sy1, int sx2, int sy2) {
        int dw = dx2 - dx1, dh = dy2 - dy1, sw = sx2 - sx1, sh = sy2 - sy1;
        if (dw <= 0 || dh <= 0 || sw <= 0 || sh <= 0) {
            return;
        }
        int ox = dx1 + tx, oy = dy1 + ty;
        int x0 = Math.max(cx0, ox), y0 = Math.max(cy0, oy);
        int x1 = Math.min(cx1, ox + dw), y1 = Math.min(cy1, oy + dh);
        if (x0 >= x1 || y0 >= y1) {
            return;
        }
        int[] src = img.pixels();
        int iw = img.getWidth(), ih = img.getHeight();
        boolean opaque = img.opaque();
        int ga = Math.round(alpha * 255);
        boolean same = dw == sw && dh == sh;
        for (int yy = y0; yy < y1; yy++) {
            int sy = same ? sy1 + (yy - oy) : sy1 + (int) ((long) (yy - oy) * sh / dh);
            if (sy < 0 || sy >= ih) {
                continue;
            }
            int so = sy * iw, o = yy * width;
            for (int xx = x0; xx < x1; xx++) {
                int sx = same ? sx1 + (xx - ox) : sx1 + (int) ((long) (xx - ox) * sw / dw);
                if (sx < 0 || sx >= iw) {
                    continue;
                }
                int s = src[so + sx];
                int a = opaque ? 255 : s >>> 24;
                if (ga != 255) {
                    a = a * ga / 255;
                }
                if (a == 255) {
                    px[o + xx] = s | 0xff000000;
                } else if (a != 0) {
                    px[o + xx] = blend(px[o + xx], s, a);
                }
            }
        }
    }

    // ------------------------------------------------------------------ texte de mise au point

    /** Police 3 × 5 intégrée (majuscules, chiffres, ponctuation courante), pour les messages de mise au point. */
    private static final int[] GLYPHS = new int[128];

    static {
        GLYPHS['!'] = 0x2482;
        GLYPHS['"'] = 0x5a00;
        GLYPHS['%'] = 0x52a5;
        GLYPHS['\''] = 0x2400;
        GLYPHS['('] = 0x2922;
        GLYPHS[')'] = 0x224a;
        GLYPHS['+'] = 0x05d0;
        GLYPHS[','] = 0x0014;
        GLYPHS['-'] = 0x01c0;
        GLYPHS['.'] = 0x0002;
        GLYPHS['/'] = 0x12a4;
        GLYPHS['0'] = 0x7b6f;
        GLYPHS['1'] = 0x2c97;
        GLYPHS['2'] = 0x62a7;
        GLYPHS['3'] = 0x628e;
        GLYPHS['4'] = 0x5bc9;
        GLYPHS['5'] = 0x798e;
        GLYPHS['6'] = 0x39ef;
        GLYPHS['7'] = 0x7292;
        GLYPHS['8'] = 0x7bef;
        GLYPHS['9'] = 0x7bce;
        GLYPHS[':'] = 0x0410;
        GLYPHS['='] = 0x0e38;
        GLYPHS['?'] = 0x6282;
        GLYPHS['A'] = 0x2bed;
        GLYPHS['B'] = 0x6bae;
        GLYPHS['C'] = 0x3923;
        GLYPHS['D'] = 0x6b6e;
        GLYPHS['E'] = 0x79a7;
        GLYPHS['F'] = 0x79a4;
        GLYPHS['G'] = 0x396b;
        GLYPHS['H'] = 0x5bed;
        GLYPHS['I'] = 0x7497;
        GLYPHS['J'] = 0x126a;
        GLYPHS['K'] = 0x5bad;
        GLYPHS['L'] = 0x4927;
        GLYPHS['M'] = 0x5fed;
        GLYPHS['N'] = 0x6b6d;
        GLYPHS['O'] = 0x2b6a;
        GLYPHS['P'] = 0x6ba4;
        GLYPHS['Q'] = 0x2b73;
        GLYPHS['R'] = 0x6bad;
        GLYPHS['S'] = 0x388e;
        GLYPHS['T'] = 0x7492;
        GLYPHS['U'] = 0x5b6f;
        GLYPHS['V'] = 0x5b6a;
        GLYPHS['W'] = 0x5bfd;
        GLYPHS['X'] = 0x5aad;
        GLYPHS['Y'] = 0x5a92;
        GLYPHS['Z'] = 0x72a7;
        GLYPHS['_'] = 0x0007;
    }

    /**
     * Écrit un texte avec la petite police intégrée (3 × 5, minuscules en majuscules), dans la couleur
     * en cours ; {@code y} est la ligne de base, comme Java2D. Pour les messages de mise au point et
     * d'erreur : un jeu écrit ses textes avec sa propre police.
     */
    public void drawString(String text, int x, int y) {
        int top = y - 5;
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toUpperCase(text.charAt(i));
            int bits = c < 128 ? GLYPHS[c] : 0;
            if (c != ' ' && bits == 0) {
                bits = 0x7fff & ~0x0a8; // caractère inconnu : un pavé
            }
            for (int row = 0; row < 5; row++) {
                for (int col = 0; col < 3; col++) {
                    if ((bits >> (14 - row * 3 - col) & 1) != 0) {
                        fillRect(x + col, top + row, 1, 1);
                    }
                }
            }
            x += 4;
        }
    }

    public void dispose() {
    }

    private static int blend(int dst, int src, int a) {
        int na = 255 - a;
        int r = ((src >> 16 & 0xff) * a + (dst >> 16 & 0xff) * na) / 255;
        int g = ((src >> 8 & 0xff) * a + (dst >> 8 & 0xff) * na) / 255;
        int b = ((src & 0xff) * a + (dst & 0xff) * na) / 255;
        int da = dst >>> 24;
        int oa = a + da * na / 255;
        return oa << 24 | r << 16 | g << 8 | b;
    }
}
