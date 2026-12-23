package fr.eloane.kit.amiga.iff;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IffAnimTest {

    /** 16 × 2 points, 2 plans : 2 octets par ligne de plan, 4 octets par plan. */
    private static byte[] anim(boolean packed) {
        ByteArrayOutputStream bmhd = new ByteArrayOutputStream();
        word(bmhd, 16); word(bmhd, 2); word(bmhd, 0); word(bmhd, 0);
        bmhd.write(2); bmhd.write(0); bmhd.write(packed ? 1 : 0); bmhd.write(0);
        word(bmhd, 0); bmhd.write(1); bmhd.write(1); word(bmhd, 16); word(bmhd, 2);

        byte[] cmap = {(byte) 0xFF, 0x00, 0x00, 0x12, 0x34, 0x56, 0, 0, 0, 0, 0, 0};
        byte[] dpan = {0, 3, 0, 2, 0, 0, 0, 0};
        // lignes entrelacées : ligne 0 plan 0, ligne 0 plan 1, ligne 1 plan 0, ligne 1 plan 1
        byte[] raw = {0x11, 0x22, 0x33, 0x33, 0x55, 0x66, 0x77, (byte) 0x88};
        byte[] body = packed
                ? new byte[]{1, 0x11, 0x22, (byte) 0xFF, 0x33, (byte) 0x80, 1, 0x55, 0x66, 1, 0x77, (byte) 0x88}
                : raw;
        // la différence : plan 0 seulement ; colonne 0 : copie de 2 octets ; colonne 1 : saut d'1 ligne, répétition de 1
        ByteArrayOutputStream dlta = new ByteArrayOutputStream();
        dword(dlta, 64);
        for (int i = 1; i < 16; i++) dword(dlta, 0);
        dlta.write(1); dlta.write(0x82); dlta.write(0xA0); dlta.write(0xA1);
        dlta.write(2); dlta.write(1); dlta.write(0); dlta.write(1); dlta.write(0xB0);

        byte[] first = form("ILBM", chunk("BMHD", bmhd.toByteArray()), chunk("CMAP", cmap),
                chunk("DPAN", dpan), chunk("BODY", body));
        byte[] second = form("ILBM", chunk("ANHD", new byte[40]), chunk("DLTA", dlta.toByteArray()));
        return form("ANIM", first, second);
    }

    @Test
    void decodesTheFirstPictureAndItsHeader() {
        for (boolean packed : new boolean[]{false, true}) {
            IffAnim a = IffAnim.parse(anim(packed), 0);
            assertEquals(16, a.width());
            assertEquals(2, a.height());
            assertEquals(2, a.depth());
            assertEquals(2, a.rowBytes());
            assertEquals(4, a.planeBytes());
            assertEquals(2, a.frames());
            assertEquals(1, a.deltaCount());
            byte[] planes = new byte[8];
            a.body(planes, 0);
            assertArrayEquals(new byte[]{0x11, 0x22, 0x55, 0x66, 0x33, 0x33, 0x77, (byte) 0x88}, planes, "packed " + packed);
        }
    }

    @Test
    void appliesAnOp5DeltaInPlace() {
        IffAnim a = IffAnim.parse(anim(true), 0);
        byte[] planes = new byte[10];
        a.body(planes, 2);
        a.delta(0, planes, 2);
        assertArrayEquals(new byte[]{0, 0, (byte) 0xA0, 0x22, (byte) 0xA1, (byte) 0xB0, 0x33, 0x33, 0x77, (byte) 0x88}, planes);
    }

    @Test
    void readsThePalette() {
        IffAnim a = IffAnim.parse(anim(false), 0);
        assertArrayEquals(new int[]{0xFF0000, 0x123456, 0, 0}, a.palette());
        assertArrayEquals(new int[]{0xF00, 0x135, 0, 0, 0}, a.palette12(5));
    }

    @Test
    void refusesWhatIsNotAnAnimation() {
        assertThrows(IllegalArgumentException.class, () -> IffAnim.parse(form("ILBM"), 0));
    }

    @Test
    void refusesADamagedAnimation() {
        byte[] good = anim(true);
        for (int size : new int[]{-8, -20, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            for (int at : new int[]{16, 28}) {              // taille du premier FORM, puis de son BMHD
                byte[] bad = good.clone();
                for (int i = 0; i < 4; i++) bad[at + i] = (byte) (size >>> (24 - 8 * i));
                assertThrows(IllegalArgumentException.class, () -> IffAnim.parse(bad, 0), at + " : " + size);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> IffAnim.parse(java.util.Arrays.copyOf(good, 100), 0));
        assertThrows(IllegalArgumentException.class, () -> IffAnim.parse(new byte[4], 0));
    }

    private static byte[] form(String type, byte[]... parts) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(type.getBytes(StandardCharsets.US_ASCII));
        for (byte[] p : parts) body.writeBytes(p);
        return chunk("FORM", body.toByteArray());
    }

    private static byte[] chunk(String id, byte[] data) {
        ByteArrayOutputStream c = new ByteArrayOutputStream();
        c.writeBytes(id.getBytes(StandardCharsets.US_ASCII));
        dword(c, data.length);
        c.writeBytes(data);
        if ((data.length & 1) != 0) c.write(0);
        return c.toByteArray();
    }

    private static void word(ByteArrayOutputStream o, int v) {
        o.write(v >>> 8);
        o.write(v);
    }

    private static void dword(ByteArrayOutputStream o, int v) {
        word(o, v >>> 16);
        word(o, v);
    }
}
