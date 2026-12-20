package fr.eloane.kit.display.image;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Comparaison avec ImageIO (desktop), la référence que remplace Png. */
class PngTest {

    static byte[] imageIo(BufferedImage img) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, "png", o));
        return o.toByteArray();
    }

    static BufferedImage noise(int type, IndexColorModel cm) {
        BufferedImage img = cm == null ? new BufferedImage(37, 23, type) : new BufferedImage(37, 23, type, cm);
        Random r = new Random(type);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                img.setRGB(x, y, r.nextInt());
            }
        }
        return img;
    }

    static void same(BufferedImage ref, Picture p) {
        assertEquals(ref.getWidth(), p.getWidth());
        assertEquals(ref.getHeight(), p.getHeight());
        for (int y = 0; y < ref.getHeight(); y++) {
            for (int x = 0; x < ref.getWidth(); x++) {
                int a = ref.getRGB(x, y), b = p.getRGB(x, y);
                if (ref.getType() == BufferedImage.TYPE_BYTE_GRAY || ref.getType() == BufferedImage.TYPE_USHORT_GRAY) {
                    // getRGB convertit le gris linéaire ; le PNG garde le niveau brut
                    int v = ref.getRaster().getSample(x, y, 0) >> (ref.getType() == BufferedImage.TYPE_USHORT_GRAY ? 8 : 0);
                    a = 0xff000000 | v << 16 | v << 8 | v;
                }
                if ((a >>> 24) == 0 && (b >>> 24) == 0) {
                    continue; // transparent : la couleur ne compte pas
                }
                assertEquals(Integer.toHexString(a), Integer.toHexString(b), "pixel " + x + "," + y);
            }
        }
    }

    @Test
    void readsWhatImageIoWrites() throws IOException {
        int[] types = {BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_INT_ARGB, BufferedImage.TYPE_BYTE_GRAY,
            BufferedImage.TYPE_USHORT_GRAY, BufferedImage.TYPE_3BYTE_BGR, BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_BYTE_BINARY};
        for (int t : types) {
            BufferedImage img = noise(t, null);
            same(ImageIO.read(new ByteArrayInputStream(imageIo(img))), Png.read(imageIo(img)));
        }
    }

    @Test
    void readsPalettesWithTheirIndices() throws IOException {
        byte[] r = new byte[256], g = new byte[256], b = new byte[256];
        for (int i = 0; i < 256; i++) {
            r[i] = (byte) i;
            g[i] = (byte) (255 - i);
            b[i] = (byte) (i * 7);
        }
        IndexColorModel cm = new IndexColorModel(8, 256, r, g, b, 0);
        BufferedImage img = new BufferedImage(19, 11, BufferedImage.TYPE_BYTE_INDEXED, cm);
        for (int y = 0; y < 11; y++) {
            for (int x = 0; x < 19; x++) {
                img.getRaster().setSample(x, y, 0, (x * 13 + y * 5) & 0xff);
            }
        }
        Picture p = Png.read(imageIo(img));
        assertTrue(p.indexed());
        for (int y = 0; y < 11; y++) {
            for (int x = 0; x < 19; x++) {
                assertEquals(img.getRaster().getSample(x, y, 0), p.index(x, y));
            }
        }
        assertEquals(0, p.transparentIndex());
        same(img, p);
        // 2 et 4 bits par pixel
        for (int bits : new int[] {1, 2, 4}) {
            int n = 1 << bits;
            IndexColorModel small = new IndexColorModel(bits, n, r, g, b);
            BufferedImage s = new BufferedImage(13, 7, BufferedImage.TYPE_BYTE_BINARY, small);
            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 13; x++) {
                    s.getRaster().setSample(x, y, 0, (x + y) % n);
                }
            }
            Picture q = Png.read(imageIo(s));
            same(s, q);
            assertEquals((3 + 2) % n, q.index(3, 2));
        }
    }

    @Test
    void imageIoReadsWhatPngWrites() throws IOException {
        Random r = new Random(1);
        for (boolean opaque : new boolean[] {true, false}) {
            Picture p = new Picture(29, 17, opaque);
            for (int i = 0; i < p.pixels().length; i++) {
                p.pixels()[i] = opaque ? 0xff000000 | r.nextInt() : r.nextInt();
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            Png.write(p, o);
            BufferedImage back = ImageIO.read(new ByteArrayInputStream(o.toByteArray()));
            same(back, p);
            same(back, Png.read(o.toByteArray()));
        }
        byte[] idx = new byte[10 * 4];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = (byte) (i % 3);
        }
        int[] pal = {0x00000000, 0xffff0000, 0x8000ff00};
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        Png.writeIndexed(10, 4, idx, pal, o);
        Picture q = Png.read(o.toByteArray());
        assertEquals(2, q.index(2, 0));
        assertEquals(0x8000ff00, q.getRGB(2, 0));
        same(ImageIO.read(new ByteArrayInputStream(o.toByteArray())), q);
        o.reset();
        Png.writeGray(10, 4, idx, o);
        same(ImageIO.read(new ByteArrayInputStream(o.toByteArray())), Png.read(o.toByteArray()));
    }

    @Test
    void rejectsGarbage() {
        assertThrows(IOException.class, () -> Png.read(new byte[] {1, 2, 3}));
    }
}
