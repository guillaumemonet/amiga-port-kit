package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.adf.AdfBuilder;
import fr.eloane.kit.adf.IsoFixtures;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Plusieurs éditions d'un jeu : disquettes ou CD32, la première trouvée est retenue. */
class PortEditionsTest {

    private static final String MAIN = """
            { "game": "Demo", "id": "demo", "edition": "Floppy disks", "editions": ["config_cd.json"],
              "data": { "format": "ADF", "disks": [ { "id": "disk1", "volume": "DEMO1", "files": ["game"] } ] } }""";
    private static final String CD = """
            { "game": "Demo", "id": "demo", "edition": "CD32",
              "data": { "format": "files", "files": { "required": ["game", "cd32.tm"] } } }""";

    private static PortEditions editions() throws IOException {
        return PortEditions.load(PortConfig.parse(MAIN), name -> {
            assertEquals("config_cd.json", name);
            return new ByteArrayInputStream(CD.getBytes(StandardCharsets.UTF_8));
        });
    }

    private static byte[] adf() {
        return AdfBuilder.ffs("DEMO1").file("game", bytes("exe")).build();
    }

    private static byte[] cd() {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("GAME", bytes("exe"));
        m.put("CD32.TM", bytes("tm"));
        return IsoFixtures.image("DEMO_CD", m, true);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    void parse() throws IOException {
        PortEditions e = editions();
        assertEquals("Floppy disks", e.main().edition());
        assertEquals(List.of("config_cd.json"), e.main().editions());
        assertEquals("CD32", e.others().get(0).edition());
        assertEquals("Solo", PortConfig.parse("{ \"game\": \"Solo\" }").edition(), "par défaut : game");
        assertEquals(1, PortEditions.of(PortConfig.parse("{ \"game\": \"Solo\" }")).all().size());
    }

    @Test
    void sameIdRequired() {
        PortConfig a = PortConfig.parse("{ \"game\": \"A\" }");
        PortConfig b = PortConfig.parse("{ \"game\": \"B\" }");
        assertThrows(IllegalArgumentException.class, () -> new PortEditions(List.of(a, b)));
        assertThrows(IOException.class, () -> PortEditions.load(PortConfig.parse(MAIN), name -> null));
    }

    @Test
    void nothingFoundReportsTheMainEdition(@TempDir Path tmp) throws IOException {
        PortEditions.Found f = editions().scan(DataDirs.of(tmp.resolve("stock")), Progress.NONE);
        assertFalse(f.complete());
        assertEquals("Floppy disks", f.edition().edition());
        assertEquals(1, f.result().missing().size(), "la disquette manquante de l'édition principale");
    }

    @Test
    void onlyTheCd32(@TempDir Path tmp) throws IOException {
        PortEditions e = editions();
        DataDirs dirs = DataDirs.of(tmp.resolve("stock"));
        DiskImporter.Result r = e.importStream(dirs.storage(), "Demo (CD32).bin", () -> new ByteArrayInputStream(cd()));
        assertEquals(List.of(), r.problems());
        assertFalse(r.written().isEmpty());
        assertEquals(List.of(), e.importStream(dirs.storage(), "Demo (CD32).cue",
                () -> { throw new AssertionError("le .cue n'est pas lu"); }).problems());

        double[] last = {-1};
        PortEditions.Found f = e.scan(dirs, (fraction, name) -> {
            assertTrue(fraction >= last[0] && fraction <= 1, "avancement croissant sur toutes les éditions");
            last[0] = fraction;
        });
        assertTrue(f.complete());
        assertEquals("CD32", f.edition().edition());
        assertTrue(Files.isRegularFile(f.result().disks().root().orElseThrow().resolve("CD32.TM")));
        assertEquals(1.0, last[0]);
    }

    @Test
    void floppiesWinWhenBothArePresent(@TempDir Path tmp) throws IOException {
        PortEditions e = editions();
        DataDirs dirs = DataDirs.of(tmp.resolve("stock"));
        assertFalse(e.importStream(dirs.storage(), "cd.bin", () -> new ByteArrayInputStream(cd())).written().isEmpty());
        DiskImporter.Result r = e.importStream(dirs.storage(), "Demo.adf", () -> new ByteArrayInputStream(adf()));
        assertEquals(1, r.written().size());
        PortEditions.Found f = e.scan(dirs, Progress.NONE);
        assertTrue(f.complete());
        assertEquals("Floppy disks", f.edition().edition());
        assertEquals(1, f.result().disks().disks().size());
    }

    @Test
    void importFilesFromDisk(@TempDir Path tmp) throws IOException {
        PortEditions e = editions();
        DataDirs dirs = DataDirs.of(tmp.resolve("stock"));
        // un CD monté (ou copié) : un dossier, pris par l'édition CD32 sans copie
        Path mounted = Files.createDirectories(tmp.resolve("cd"));
        Files.write(mounted.resolve("game"), bytes("exe"));
        Files.write(mounted.resolve("cd32.tm"), bytes("tm"));
        Path adf = Files.write(tmp.resolve("Demo.adf"), adf());
        Path cue = Files.write(tmp.resolve("Demo.cue"), bytes("FILE \"Demo.bin\" BINARY"));
        DiskImporter.Result r = e.importFiles(dirs.storage(), List.of(mounted, adf, cue), Progress.NONE);
        assertEquals(List.of(), r.problems());
        assertEquals(2, r.written().size(), "le dossier et la disquette ; le .cue est ignoré");
        assertEquals("Floppy disks", e.scan(dirs, Progress.NONE).edition().edition());

        DataDirs only = DataDirs.of(tmp.resolve("stock2"));
        e.importFiles(only.storage(), List.of(mounted), Progress.NONE);
        PortEditions.Found f = e.scan(only, Progress.NONE);
        assertEquals("CD32", f.edition().edition());
        assertEquals(mounted.toRealPath(), f.result().disks().root().orElseThrow().toRealPath());
    }

    @Test
    void unknownFile(@TempDir Path tmp) throws IOException {
        DiskImporter.Result r = editions().importStream(tmp, "notes.txt", () -> new ByteArrayInputStream(new byte[1]));
        assertTrue(r.written().isEmpty());
        assertTrue(r.problems().get(0).contains("image de CD"), r.problems().toString());
    }
}
