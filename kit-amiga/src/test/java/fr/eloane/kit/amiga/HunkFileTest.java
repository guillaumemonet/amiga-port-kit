package fr.eloane.kit.amiga;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Exécutables à hunks fabriqués à la main. */
class HunkFileTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private HunkFileTest l(int... v) {
        for (int x : v) {
            out.write(x >>> 24);
            out.write(x >>> 16);
            out.write(x >>> 8);
            out.write(x);
        }
        return this;
    }

    private HunkFileTest w(int... v) {
        for (int x : v) {
            out.write(x >>> 8);
            out.write(x);
        }
        return this;
    }

    /** En-tête : deux hunks, le premier en CHIP (bit 30), le second en FAST de 3 longs dont 1 de BSS. */
    private HunkFileTest header() {
        return l(HunkFile.HUNK_HEADER, 0, 2, 0, 1, 2 | 1 << 30, 3);
    }

    @Test
    void relocationEtBss() {
        header();
        l(HunkFile.HUNK_CODE, 2, 0x11111111, 4);                      // 4 : à reloger vers le hunk 1
        l(HunkFile.HUNK_RELOC32, 1, 1, 4, 0);
        l(HunkFile.HUNK_END);
        l(HunkFile.HUNK_DATA, 2, 0xCAFE0000, 0);
        l(HunkFile.HUNK_RELOC32SHORT);
        w(1, 0, 4, 0);                                                 // 1 offset vers le hunk 0, à 4, fin
        l(HunkFile.HUNK_END);
        byte[] exe = out.toByteArray();
        assertTrue(HunkFile.is(exe));
        HunkFile f = HunkFile.read(exe);
        assertEquals(2, f.count());
        assertTrue(f.hunk(0).chip());
        assertFalse(f.hunk(1).chip());
        assertEquals(12, f.hunk(1).allocSize());
        assertEquals(List.of(new HunkFile.Reloc(4, 1)), f.hunk(0).relocs());
        List<byte[]> img = f.image(new int[] {0x1000, 0x2000});
        assertEquals(0x2004, f.hunk(0).s32(4) + 0x2000);               // donnée d'origine non modifiée
        assertEquals(0x2004, java.nio.ByteBuffer.wrap(img.get(0)).getInt(4));
        assertEquals(0x1000, java.nio.ByteBuffer.wrap(img.get(1)).getInt(4));
        assertEquals(12, img.get(1).length);                           // taille d'allocation, BSS à zéro
    }

    /** Pas de HUNK_END entre deux blocs, ni à la fin : cas des exécutables packés par StoneCracker. */
    @Test
    void hunkEndManquantToleree() {
        header();
        l(HunkFile.HUNK_CODE, 1, 0x4E754E75);
        l(HunkFile.HUNK_CODE, 1, 0x12345678);
        HunkFile f = HunkFile.read(out.toByteArray());
        assertEquals(2, f.count());
        assertArrayEquals(new byte[] {0x12, 0x34, 0x56, 0x78}, f.hunk(1).data());
    }

    @Test
    void refus() {
        assertFalse(HunkFile.is(new byte[] {0, 0, 3, (byte) 0xF3}));
        header();
        l(HunkFile.HUNK_CODE, 100, 1);                                  // plus court qu'annoncé
        assertThrows(IllegalArgumentException.class, () -> HunkFile.read(out.toByteArray()));
    }
}
