package fr.eloane.kit.adf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Images ISO 9660 ; avec -Dkit.iso=<image> et -Dkit.iso.data=<dossier extrait>, comparaison à un vrai CD. */
class IsoImageTest {

    private static Map<String, byte[]> files() {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("README", "lisez-moi".getBytes(StandardCharsets.ISO_8859_1));
        byte[] big = new byte[5000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) (i * 7);
        }
        m.put("I/LEVELS.DAT", big);
        m.put("I/GAME_1", "exe".getBytes(StandardCharsets.ISO_8859_1));
        return m;
    }

    private static void check(Path file) throws IOException {
        assertTrue(IsoImage.isIso(file));
        try (IsoImage iso = IsoImage.open(file)) {
            assertEquals("TEST_CD", iso.volume());
            assertEquals(List.of("I", "I/LEVELS.DAT", "I/GAME_1", "README"),
                    iso.entries().stream().map(IsoImage.Entry::path).collect(Collectors.toList()));
            for (IsoImage.Entry e : iso.entries()) {
                if (!e.directory()) {
                    assertArrayEquals(files().get(e.path()), iso.read(e), e.path());
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    iso.extract(e, out);
                    assertArrayEquals(files().get(e.path()), out.toByteArray(), e.path());
                }
            }
        }
    }

    @Test
    void readsCookedImage(@TempDir Path tmp) throws IOException {
        check(Files.write(tmp.resolve("cd.iso"), IsoFixtures.image("TEST_CD", files(), false)));
    }

    @Test
    void readsRawMode1Track(@TempDir Path tmp) throws IOException {
        byte[] raw = IsoFixtures.image("TEST_CD", files(), true);
        assertTrue(IsoImage.isRawSector(raw));
        check(Files.write(tmp.resolve("cd.bin"), raw));
    }

    @Test
    void rejectsOtherFiles(@TempDir Path tmp) throws IOException {
        Path f = Files.write(tmp.resolve("x.bin"), new byte[64 * 1024]);
        assertFalse(IsoImage.isIso(f));
        assertThrows(AdfFormatException.class, () -> IsoImage.open(f).close());
    }

    @Test
    void realImage() throws IOException {
        String img = System.getProperty("kit.iso");
        String data = System.getProperty("kit.iso.data");
        assumeTrue(img != null && data != null, "-Dkit.iso et -Dkit.iso.data non fournis");
        try (IsoImage iso = IsoImage.open(Path.of(img))) {
            for (IsoImage.Entry e : iso.entries()) {
                Path f = Path.of(data).resolve(e.path());
                if (e.directory()) {
                    assertTrue(Files.isDirectory(f), e.path());
                } else if (e.size() < (64 << 20)) {
                    assertArrayEquals(Files.readAllBytes(f), iso.read(e), e.path());
                } else {
                    assertEquals(Files.size(f), e.size(), e.path());
                }
            }
        }
    }
}
