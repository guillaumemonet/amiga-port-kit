package fr.eloane.kit.adf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Lecture LHA ; avec -Dkit.lha=<archive.lha> et -Dkit.lha.data=<dossier extrait>, comparaison à une vraie archive. */
class LhaArchiveTest {

    @Test
    void copieEtCrc() throws IOException {
        byte[] text = "123456789".getBytes();              // CRC-16/ARC connu : BB3D
        try (LhaArchive a = new LhaArchive(new ByteArrayInputStream(LhaFixtures.stored("A\\b.txt", text, 0xBB3D)))) {
            assertEquals("A/b.txt", a.next().name());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            a.extract(out);
            assertEquals("123456789", out.toString());
            assertEquals(null, a.next());
        }
        try (LhaArchive a = new LhaArchive(new ByteArrayInputStream(LhaFixtures.stored("b", text, 0xBB3C)))) {
            a.next();
            assertThrows(IOException.class, () -> a.extract(new ByteArrayOutputStream()));
        }
    }

    @Test
    void detection() {
        assertTrue(LhaArchive.isLha(LhaFixtures.stored("x", new byte[] {1}, 0)));
        assertTrue(!LhaArchive.isLha(new byte[] {'P', 'K', 3, 4, 0, 0, 0}));
    }

    /** Vraie archive Aminet (-lh5-) : chaque fichier extrait est identique à sa copie de référence. */
    @Test
    void vraieArchive() throws IOException {
        String lha = System.getProperty("kit.lha");
        String data = System.getProperty("kit.lha.data");
        assumeTrue(lha != null && data != null, "-Dkit.lha et -Dkit.lha.data non fournis");
        int compared = 0;
        try (LhaArchive a = new LhaArchive(Path.of(lha))) {
            for (LhaArchive.Entry e = a.next(); e != null; e = a.next()) {
                Path ref;
                try {
                    ref = Path.of(data).resolve(e.name());
                } catch (java.nio.file.InvalidPathException x) {
                    continue;   // nom Amiga impossible ici (espace finale...)
                }
                if (e.name().endsWith("/") || !Files.isRegularFile(ref)) {
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                a.extract(out);
                assertEquals(-1, java.util.Arrays.mismatch(out.toByteArray(), Files.readAllBytes(ref)), e.name());
                compared++;
            }
        }
        System.out.println(compared + " fichiers identiques");
        assertTrue(compared > 0);
    }
}
