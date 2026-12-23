package fr.eloane.kit.amiga.iff;

import java.util.ArrayList;
import java.util.List;

/**
 * Une animation IFF ANIM : une image ILBM complète (BODY brut ou ByteRun1), puis des différences « op 5 »
 * (DLTA, colonnes d'octets par plan), le format de Deluxe Paint et de la plupart des jeux Amiga.
 *
 * <p>Le décodage se fait en plans séparés, dans un tampon fourni : le plan {@code p} commence à
 * {@code p * planeBytes()} et chaque ligne fait {@link #rowBytes()} octets. Comme sur l'Amiga, une différence
 * s'applique à l'image d'il y a <em>deux</em> pas (le lecteur montre une image pendant qu'il calcule l'autre) :
 * l'appelant tient ses deux tampons et choisit quand recopier ou reboucler.
 *
 * <pre>{@code
 * IffAnim anim = IffAnim.parse(data, 0);
 * byte[][] pages = new byte[2][anim.planeBytes() * anim.depth()];
 * anim.body(pages[0], 0);
 * System.arraycopy(pages[0], 0, pages[1], 0, pages[0].length);
 * for (int i = 0; i < anim.deltaCount(); i++) anim.delta(i, pages[(i + 1) & 1], 0);
 * }</pre>
 */
public final class IffAnim {

    private static final int FORM = 0x464F524D, ANIM = 0x414E494D, ILBM = 0x494C424D, BMHD = 0x424D4844,
            CMAP = 0x434D4150, DPAN = 0x4450414E, BODY = 0x424F4459, DLTA = 0x444C5441;

    private final byte[] data;
    private final int width, height, depth, compression, rowBytes, pageHeight, frames;
    private final int[] cmap;
    private final int body, bodySize;
    private final int[] deltas;

    private IffAnim(byte[] data, int width, int height, int depth, int compression, int pageWidth, int pageHeight,
            int[] cmap, int dpanFrames, int body, int bodySize, int[] deltas) {
        this.data = data;
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.compression = compression;
        this.rowBytes = pageWidth >>> 3;
        this.pageHeight = pageHeight;
        this.cmap = cmap;
        this.frames = dpanFrames > 0 ? dpanFrames : deltas.length + 1;
        this.body = body;
        this.bodySize = bodySize;
        this.deltas = deltas;
    }

    /**
     * Lit l'animation qui commence en {@code offset} ({@code FORM....ANIM}).
     *
     * @throws IllegalArgumentException si ce n'est pas une animation IFF lisible
     */
    public static IffAnim parse(byte[] data, int offset) {
        if (offset < 0 || offset + 12 > data.length || u32(data, offset) != FORM || u32(data, offset + 8) != ANIM) {
            throw new IllegalArgumentException("pas une animation IFF (FORM ANIM)");
        }
        int end = (int) Math.min(data.length, offset + 8 + (u32(data, offset + 4) & 0xFFFFFFFFL));
        int bmhd = -1, cmapAt = -1, cmapSize = 0, dpan = -1, body = -1, bodySize = 0;
        List<Integer> deltas = new ArrayList<>();
        for (int form = offset + 12; form + 12 <= end; ) {
            int formSize = u32(data, form + 4);
            if (formSize < 0 || formSize > data.length) {
                throw new IllegalArgumentException("animation IFF abîmée (taille de FORM)");
            }
            int formEnd = Math.min(end, form + 8 + formSize);
            if (u32(data, form) == FORM && u32(data, form + 8) == ILBM) {
                for (int c = form + 12; c + 8 <= formEnd; ) {
                    int id = u32(data, c), size = u32(data, c + 4), at = c + 8;
                    if (size < 0 || size > data.length - at) {
                        throw new IllegalArgumentException("animation IFF abîmée ou tronquée (bloc)");
                    }
                    if (id == BMHD && bmhd < 0) {
                        bmhd = at;
                    } else if (id == CMAP && cmapAt < 0) {
                        cmapAt = at;
                        cmapSize = size;
                    } else if (id == DPAN && dpan < 0) {
                        dpan = at;
                    } else if (id == BODY && body < 0) {
                        body = at;
                        bodySize = size;
                    } else if (id == DLTA) {
                        deltas.add(at);
                    }
                    c = at + size + (size & 1);
                }
            }
            form = formEnd + (formSize & 1);
        }
        if (bmhd < 0 || bmhd + 20 > data.length || body < 0) {
            throw new IllegalArgumentException("animation IFF sans BMHD ou sans BODY");
        }
        int[] colors = new int[cmapAt < 0 ? 0 : cmapSize / 3];
        for (int i = 0; i < colors.length; i++) {
            int a = cmapAt + 3 * i;
            colors[i] = (data[a] & 0xFF) << 16 | (data[a + 1] & 0xFF) << 8 | data[a + 2] & 0xFF;
        }
        int[] d = new int[deltas.size()];
        for (int i = 0; i < d.length; i++) {
            d[i] = deltas.get(i);
        }
        return new IffAnim(data, u16(data, bmhd), u16(data, bmhd + 2), data[bmhd + 8] & 0xFF, data[bmhd + 10] & 0xFF,
                u16(data, bmhd + 16), u16(data, bmhd + 18), colors, dpan < 0 ? 0 : u16(data, dpan + 2), body, bodySize, d);
    }

    /** Largeur de l'image, en points. */
    public int width() {
        return width;
    }

    /** Hauteur de l'image, en lignes. */
    public int height() {
        return height;
    }

    /** Nombre de plans. */
    public int depth() {
        return depth;
    }

    /** Octets d'une ligne d'un plan (largeur de la page / 8). */
    public int rowBytes() {
        return rowBytes;
    }

    /** Octets d'un plan dans le tampon : une ligne par ligne de la page. */
    public int planeBytes() {
        return rowBytes * pageHeight;
    }

    /** Nombre d'images annoncé (DPAN), ou à défaut le BODY et ses différences. */
    public int frames() {
        return frames;
    }

    /** Nombre de différences (DLTA) : une par image après la première. */
    public int deltaCount() {
        return deltas.length;
    }

    /** Les couleurs de la palette (CMAP), en {@code 0xRRGGBB}. */
    public int[] palette() {
        return cmap.clone();
    }

    /**
     * La palette ramenée aux 4 bits par composante de l'Amiga OCS ({@code 0x0RGB}), complétée de noir jusqu'à
     * {@code count} couleurs.
     */
    public int[] palette12(int count) {
        int[] c = new int[count];
        for (int i = 0; i < Math.min(count, cmap.length); i++) {
            int rgb = cmap[i];
            c[i] = (rgb >>> 12 & 0xF00) | (rgb >>> 8 & 0xF0) | (rgb >>> 4 & 0xF);
        }
        return c;
    }

    /**
     * Décode la première image dans {@code dst} à partir de {@code off}. Une compression autre que brute (0) ou
     * ByteRun1 (1) laisse le tampon tel quel.
     */
    public void body(byte[] dst, int off) {
        if (compression > 1) {
            return;
        }
        int planeBytes = planeBytes();
        int src = body, end = Math.min(data.length, body + bodySize);
        for (int y = 0; y < height; y++) {
            for (int p = 0; p < depth; p++) {
                int d = off + p * planeBytes + y * rowBytes;
                if (compression == 0) {
                    System.arraycopy(data, src, dst, d, rowBytes);
                    src += rowBytes;
                    continue;
                }
                int left = rowBytes;
                while (left > 0 && src < end) {
                    int n = data[src++];
                    if (n >= 0) {                           // n+1 octets recopiés
                        int count = Math.min(n + 1, left);
                        System.arraycopy(data, src, dst, d, count);
                        src += n + 1;
                        d += count;
                        left -= n + 1;
                    } else if (n != -128) {                 // un octet répété 1-n fois ($80 : rien)
                        byte v = data[src++];
                        for (int i = 0; i <= -n && left > 0; i++, left--) {
                            dst[d++] = v;
                        }
                    }
                }
            }
        }
    }

    /**
     * Applique la différence {@code index} (0 : celle de la deuxième image) au tampon {@code dst} à partir de
     * {@code off}, qui doit contenir l'image d'il y a deux pas.
     */
    public void delta(int index, byte[] dst, int off) {
        int at = deltas[index];
        int planeBytes = planeBytes();
        for (int p = 0; p < depth && p < 8; p++) {
            int offset = u32(data, at + 4 * p);
            if (offset == 0) {
                continue;
            }
            int src = at + offset, plane = off + p * planeBytes;
            for (int x = 0; x < rowBytes; x++) {
                int d = plane + x, ops = data[src++] & 0xFF;
                for (int op = 0; op < ops; op++) {
                    int n = data[src++] & 0xFF;
                    if (n == 0) {                           // répétition : nombre (0 = 256), octet
                        int count = ((data[src++] & 0xFF) - 1 & 0xFF) + 1;
                        byte v = data[src++];
                        for (int i = 0; i < count; i++, d += rowBytes) {
                            dst[d] = v;
                        }
                    } else if (n < 0x80) {                  // saut de n lignes
                        d += n * rowBytes;
                    } else {                                // copie de n-$80 octets ($80 : 256)
                        int count = (n + 0x7F & 0xFF) + 1;
                        for (int i = 0; i < count; i++, d += rowBytes) {
                            dst[d] = data[src++];
                        }
                    }
                }
            }
        }
    }

    private static int u16(byte[] d, int o) {
        return (d[o] & 0xFF) << 8 | d[o + 1] & 0xFF;
    }

    private static int u32(byte[] d, int o) {
        return (d[o] & 0xFF) << 24 | (d[o + 1] & 0xFF) << 16 | (d[o + 2] & 0xFF) << 8 | d[o + 3] & 0xFF;
    }
}
