package fr.eloane.kit.adf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.NoSuchFileException;
import org.junit.jupiter.api.Test;

/** Disquettes « Sensi disk » synthétiques ({@link AdfBuilder#sensi}) : aucune donnée de jeu. */
class SensiDiskTest {

    @Test
    void readsChainedFiles() throws Exception {
        byte[] big = new byte[3000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 7);
        }
        Adf adf = Adf.of("s.adf", AdfBuilder.sensi("BIG.BIN", big, "disk2", new byte[] {42}));
        assertTrue(SensiDisk.is(adf));
        assertFalse(adf.hasFileSystem());
        SensiDisk d = SensiDisk.of(adf).orElseThrow();
        assertEquals(2, d.entries().size());
        assertTrue(d.exists("big.bin"));
        assertTrue(d.exists("DISK2"));
        assertArrayEquals(big, d.read("Big.Bin"));
        assertArrayEquals(new byte[] {42}, d.readRaw("disk2"));
        assertThrows(NoSuchFileException.class, () -> d.read("disk3"));
    }

    @Test
    void otherDisksAreNotSensiDisks() throws Exception {
        assertFalse(SensiDisk.is(Adf.of("a.adf", AdfBuilder.ofs("X").file("a", new byte[] {1}).build())));
        assertTrue(SensiDisk.of(Adf.of("r.adf", AdfBuilder.raw("DOS", new byte[0]))).isEmpty());
    }

    @Test
    void brokenChainIsReported() throws Exception {
        byte[] img = AdfBuilder.sensi("A", new byte[1000]);
        img[(3 * 11) * 512 + 510] = (byte) 200; // le secteur suivant sort de la disquette
        SensiDisk d = SensiDisk.of(Adf.of("b.adf", img)).orElseThrow();
        assertThrows(AdfFormatException.class, () -> d.read("A"));
    }
}
