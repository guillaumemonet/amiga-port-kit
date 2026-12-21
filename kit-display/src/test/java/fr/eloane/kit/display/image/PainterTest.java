package fr.eloane.kit.display.image;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PainterTest {

    @Test
    void fillAndClip() {
        Picture p = new Picture(10, 10, true);
        Painter g = p.createGraphics();
        Painter.Clip all = g.getClip();
        g.clipRect(2, 2, 3, 3);
        g.setColor(0xffff0000);
        g.fillRect(0, 0, 10, 10);
        assertEquals(0xffff0000, p.getRGB(2, 2));
        assertEquals(0xffff0000, p.getRGB(4, 4));
        assertEquals(0xff000000, p.getRGB(5, 5));
        g.setClip(all);
        g.translate(5, 5);
        g.fillRect(0, 0, 1, 1);
        assertEquals(0xffff0000, p.getRGB(5, 5));
    }

    @Test
    void fillOval() {
        Picture p = new Picture(10, 10, true);
        Painter g = p.createGraphics();
        g.setColor(0xffffffff);
        g.fillOval(1, 1, 8, 8);
        assertEquals(0xffffffff, p.getRGB(5, 5), "centre");
        assertEquals(0xffffffff, p.getRGB(1, 5), "bord gauche");
        assertEquals(0xffffffff, p.getRGB(8, 4), "bord droit");
        assertEquals(0xff000000, p.getRGB(1, 1), "coin hors de l'ellipse");
        assertEquals(0xff000000, p.getRGB(0, 5), "hors du rectangle");
        int n = 0;
        for (int y = 0; y < 10; y++) for (int x = 0; x < 10; x++) if (p.getRGB(x, y) == 0xffffffff) n++;
        assertTrue(n > 44 && n < 56, "environ pi * 4 * 4 pixels : " + n);
        g.setColor(0x80ff0000);
        g.fillOval(0, 0, 2, 2);
        assertNotEquals(0xffff0000, p.getRGB(0, 0), "couleur mélangée selon son alpha");
    }

    @Test
    void transparentImagesAndAlpha() {
        Picture dst = new Picture(4, 1, true);
        Picture src = new Picture(4, 1);
        src.setRGB(1, 0, 0xff00ff00);
        src.setRGB(2, 0, 0x8000ff00);
        Painter g = dst.createGraphics();
        g.drawImage(src, 0, 0);
        assertEquals(0xff000000, dst.getRGB(0, 0));
        assertEquals(0xff00ff00, dst.getRGB(1, 0));
        assertEquals(128, dst.getRGB(2, 0) >> 8 & 0xff, 1);
        g.setAlpha(0.5f);
        g.setColor(0xffffffff);
        g.fillRect(3, 0, 1, 1);
        assertEquals(128, dst.getRGB(3, 0) & 0xff, 1);
    }

    @Test
    void scaledCopy() {
        Picture src = new Picture(2, 1, true);
        src.setRGB(0, 0, 0xff111111);
        src.setRGB(1, 0, 0xff222222);
        Picture dst = new Picture(4, 2, true);
        dst.createGraphics().drawImage(src, 0, 0, 4, 2);
        assertEquals(0xff111111, dst.getRGB(1, 1));
        assertEquals(0xff222222, dst.getRGB(2, 0));
    }

    @Test
    void rectOutline() {
        Picture p = new Picture(5, 5, true);
        Painter g = p.createGraphics();
        g.setColor(0xffffffff);
        g.drawRect(0, 0, 4, 4);
        assertEquals(0xffffffff, p.getRGB(4, 4));
        assertEquals(0xffffffff, p.getRGB(0, 2));
        assertEquals(0xff000000, p.getRGB(2, 2));
    }
}
