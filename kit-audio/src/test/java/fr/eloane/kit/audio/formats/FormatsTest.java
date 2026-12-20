package fr.eloane.kit.audio.formats;

import fr.eloane.kit.audio.Module;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Chaque format sur un petit module fait à la main : un motif, un instrument de 4 octets, une note
 * (do-2, instrument 1, un effet) à la première ligne de la voie 0, tout le reste vide. Le module
 * converti doit donner la même case ProTracker.
 */
class FormatsTest {

    private static final byte[] PCM = {0x10, 0x20, 0x30, 0x40};

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            o.writeBytes(p);
        }
        return o.toByteArray();
    }

    /** Période, instrument et effet de la case. */
    private static int[] cell(Module m, int row, int ch) {
        int v = m.cell(m.order[0], row, ch);
        return new int[]{(v >> 16) & 0xFFF, ((v >> 24) & 0xF0) | ((v >> 12) & 0xF), v & 0xFFF};
    }

    private static void check(Module m, int effect) {
        assertEquals(1, m.songLength);
        assertArrayEquals(new int[]{428, 1, effect}, cell(m, 0, 0));
        for (int r = 0; r < 64; r++) {
            for (int c = 0; c < 4; c++) {
                if (r != 0 || c != 0) {
                    assertArrayEquals(new int[]{0, 0, 0}, cell(m, r, c), "ligne " + r + " voie " + c);
                }
            }
        }
        Module.Sample one = m.samples[1];
        assertEquals(2, one.length);       // en mots
        assertEquals(64, one.volume);
        assertFalse(one.loops());
        assertArrayEquals(PCM, java.util.Arrays.copyOfRange(m.sampleData(), one.offset, one.offset + 4));
    }

    @Test
    void p61() throws IOException {
        byte[] head = bytes(0, 26, 1, 1,                    // échantillons à 26, 1 motif, 1 instrument
                0, 2, 0, 64, 0xFF, 0xFF,                     // 2 mots, finetune 0, volume 64, sans boucle
                0, 0, 0, 4, 0, 4, 0, 4,                      // pistes
                0, 0xFF);                                    // positions
        byte[] tracks = bytes(0x9A, 0x1C, 0x20, 0x3F,        // note 13, instrument 1, C20, puis 63 vides
                0xFF, 0x3F);                                 // case vide, puis 63 vides
        check(P61.module(cat(head, tracks, PCM)), 0xC20);
        check(P61.module(cat("P61A".getBytes(StandardCharsets.ISO_8859_1), head, tracks, PCM)), 0xC20);
    }

    @Test
    void p60() throws IOException {
        byte[] d = cat(bytes(0, 28, 1, 1,
                        0, 2, 0, 64, 0xFF, 0xFF,
                        0, 0, 0, 4, 0, 4, 0, 4,
                        0, 0xFF),
                bytes(0xE5, 0x1C, 0x20, 0x3F,                // note 13, instrument 1, C20, saute 63 lignes
                        0xFF, 0, 0, 0x3F),                   // case vide, saute 63 lignes
                PCM);
        check(P60.module(d), 0xC20);
    }

    @Test
    void noisePacker() throws IOException {
        byte[] d = cat(bytes(0, 28, 0, 2, 0, 8, 0, 5),        // en-têtes, positions, pistes, notes
                bytes(0, 64, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 1, 0, 0),
                bytes(0, 2, 0, 0),
                bytes(0, 0),                                 // position 0 : motif 0
                bytes(0, 4, 0, 4, 0, 4, 0, 0),               // voie 4 d'abord : la voie 0 est la dernière
                bytes(0x1A, 0x1C, 0x20, 0xC1, 0xC0),
                PCM);
        check(NoisePacker.module(d), 0xC20);
    }

    @Test
    void trackerPacker3() throws IOException {
        byte[] head = new byte[0x1C];
        System.arraycopy("CPLX_TP3Essai".getBytes(StandardCharsets.ISO_8859_1), 0, head, 0, 13);
        byte[] d = cat(head,
                bytes(0, 8, 0, 64, 0, 2, 0, 0, 0, 1),         // une fiche d'instrument
                bytes(0, 1, 0, 0),                           // une position : motif 0
                bytes(0, 0, 0, 4, 0, 4, 0, 4),               // pistes
                bytes(0, 5),                                 // taille des notes
                bytes(0x0D, 0x1A, 0xFE, 0xC1, 0xC0),         // note 13, instrument 1, A de -2 ; 63 puis 64 vides
                PCM);
        assertTrue(TrackerPacker3.is(d));
        Module m = TrackerPacker3.module(d);
        assertEquals("Essai", m.title.trim());
        check(m, 0xA02);                                    // descend de 2
    }

    @Test
    void truncatedFilesAreRefused() {
        assertThrows(IOException.class, () -> P61.module(bytes(0, 26, 1)));
        assertThrows(IOException.class, () -> P60.module(bytes(0, 28, 1, 1, 0)));
        assertThrows(IOException.class, () -> NoisePacker.module(bytes(0, 28, 0)));
        assertThrows(IOException.class, () -> TrackerPacker3.module(bytes(1, 2, 3)));
    }
}
