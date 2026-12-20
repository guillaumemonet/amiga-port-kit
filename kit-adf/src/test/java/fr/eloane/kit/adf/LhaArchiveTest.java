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

    /**
     * Corpus de vrais fichiers (docs/depack.md de kit-amiga) : chaque entrée LHA du manifeste a été
     * extraite par l'ancien décodeur -lh5- du kit ; le décodeur Lzh commun doit rendre les mêmes octets.
     */
    @Test
    void corpusIdentiqueALAncienDecodeur() throws Exception {
        String dir = System.getProperty("kit.depack.corpus");
        assumeTrue(dir != null, "-Dkit.depack.corpus non fourni");
        java.util.Map<String, java.util.Map<String, String>> byArchive = new java.util.TreeMap<>();
        for (String line : Files.readAllLines(Path.of(dir, "manifest.tsv"))) {
            String[] f = line.split("\t", -1);
            if (f[0].equals("LHA")) {
                String entry = f[2].substring("entry=".length(), f[2].indexOf(";method="));
                byArchive.computeIfAbsent(f[1], k -> new java.util.HashMap<>()).put(entry, f[3]);
            }
        }
        assumeTrue(!byArchive.isEmpty(), "aucune entrée LHA dans le corpus");
        int compared = 0;
        java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
        for (var a : byArchive.entrySet()) {
            try (LhaArchive lha = new LhaArchive(Path.of(dir, a.getKey()))) {
                for (LhaArchive.Entry e = lha.next(); e != null; e = lha.next()) {
                    String want = a.getValue().get(e.name());
                    if (want == null) {
                        continue;
                    }
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    lha.extract(out);
                    assertEquals(want, java.util.HexFormat.of().formatHex(sha.digest(out.toByteArray())), e.name());
                    compared++;
                }
            }
        }
        System.out.println(compared + " entrées LHA identiques");
        assertTrue(compared > 0);
    }
}
