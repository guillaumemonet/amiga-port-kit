package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfBuilder;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DataTest {

    private static final byte[] D1 = AdfBuilder.ofs("DEMO  (1/3)").file("c/demo", new byte[] {1}).build();
    private static final byte[] D2 = AdfBuilder.ofs("DEMO  (2/3)").file("data/lvl1", new byte[] {2, 2}).build();
    private static final byte[] D3 = AdfBuilder.raw("DEM3", new byte[] {3, 3, 3});

    @Test
    void templateConfigParses() throws IOException {
        // Le modèle de ports/template/config_adf.json, tel quel.
        PortConfig c = PortConfig.parse("""
                {
                    "game": "Demo Game",
                    "data": {
                        "required": true,
                        "format": "ADF",
                        "localImport": true,
                        "download": {
                            "enabled": true,
                            "url": "https://example.org/search?query=demo+game",
                            "type": "external",
                            "description": "Original Amiga game files"
                        }
                    }
                }
                """);
        assertEquals("Demo Game", c.game());
        assertEquals("demo-game", c.id());
        assertTrue(c.data().required());
        assertTrue(c.data().usesDisks());
        assertTrue(c.data().localImport());
        assertTrue(c.data().disks().isEmpty());
        PortConfig.Download d = c.data().download().orElseThrow();
        assertTrue(d.enabled());
        assertEquals("example.org", d.url().getHost());
        assertEquals("Original Amiga game files", d.description());
    }

    @Test
    void configErrors() {
        assertThrows(IllegalArgumentException.class, () -> PortConfig.parse("{ \"data\": {} }"));
        assertThrows(IllegalArgumentException.class, () -> PortConfig.parse("{ \"game\": \"X\", }"));
        assertThrows(IllegalArgumentException.class, () -> PortConfig.parse(
                "{ \"game\": \"X\", \"data\": { \"download\": { \"url\": \"file:///etc/passwd\" } } }"));
        assertEquals("name-of-the-game", PortConfig.slug("Name of the Game"));
        assertEquals("ete-86", PortConfig.slug("Été '86"));
    }

    @Test
    void noDiskGame() {
        PortConfig c = PortConfig.parse("{ \"game\": \"Demo\", \"data\": { \"required\": false, \"format\": \"none\" } }");
        ScanResult r = new DiskScanner(c, DataDirs.of(Path.of("nulle-part"))).scan(Progress.NONE);
        assertTrue(r.complete());
        assertTrue(r.disks().isEmpty());
    }

    @Test
    void anyModeTakesFirstDirectoryWithDisks(@TempDir Path tmp) throws IOException {
        Path empty = Files.createDirectories(tmp.resolve("storage"));
        Path dev = Files.createDirectories(tmp.resolve("dev"));
        Path other = Files.createDirectories(tmp.resolve("other"));
        Files.write(dev.resolve("b.adf"), D2);
        Files.write(dev.resolve("a.adf"), D1);
        Files.write(dev.resolve("a-copy.adf"), D1); // doublon
        Files.writeString(dev.resolve("notes.txt"), "pas une disquette");
        Files.write(other.resolve("c.adf"), D3);

        PortConfig c = PortConfig.parse("{ \"game\": \"Demo\" }");
        List<Double> steps = new ArrayList<>();
        ScanResult r = new DiskScanner(c, DataDirs.of(empty, dev, other)).scan((f, m) -> steps.add(f));

        assertTrue(r.complete());
        assertEquals(2, r.disks().size(), "doublon ignoré, dossier suivant pas examiné");
        assertEquals("DEMO  (1/3)", r.disks().disk(0).volumeName().orElseThrow());
        assertEquals("disk2", r.disks().disks().get(1).id());
        assertArrayEquals(new byte[] {2, 2}, r.disks().read("data/lvl1"));
        assertArrayEquals(new byte[] {2, 2}, r.disks().read("disk2:data/lvl1"));
        assertArrayEquals(new byte[] {1}, r.disks().read("DEMO  (1/3):c/demo"));
        assertFalse(r.disks().exists("disk1:data/lvl1"));
        assertTrue(steps.size() >= 3);
        assertEquals(1.0, steps.get(steps.size() - 1));
        for (int i = 1; i < steps.size(); i++) {
            assertTrue(steps.get(i) >= steps.get(i - 1), "progression croissante");
        }
    }

    @Test
    void specsMatchByCriteria(@TempDir Path tmp) throws IOException {
        Files.write(tmp.resolve("x.adf"), D3);
        Files.write(tmp.resolve("y.adf"), D2);
        Files.write(tmp.resolve("z.adf"), D1);
        String sha1 = Adf.of("d1", D1).sha256();
        PortConfig c = PortConfig.parse("""
                { "game": "Demo", "data": { "disks": [
                    { "id": "boot", "label": "Disque 1", "sha256": ["%s"] },
                    { "id": "levels", "label": "Disque 2", "volume": "demo  (2/3)", "files": ["data/lvl1"] },
                    { "id": "music", "label": "Disque 3", "bootId": "DEM3" },
                    { "id": "bonus", "label": "Bonus", "volume": "BONUS", "optional": true }
                ] } }
                """.formatted(sha1.toUpperCase()));
        ScanResult r = new DiskScanner(c, DataDirs.of(tmp)).scan(Progress.NONE);
        assertTrue(r.complete(), r.toString());
        assertTrue(r.missing().isEmpty());
        assertEquals(List.of("boot", "levels", "music"), r.disks().disks().stream().map(DiskSet.Disk::id).toList());
        assertEquals("DEM3", r.disks().disk("MUSIC").orElseThrow().bootId());
    }

    @Test
    void missingDisksAreReported(@TempDir Path tmp) throws IOException {
        Files.write(tmp.resolve("one.adf"), D1);
        Files.writeString(tmp.resolve("broken.adf"), "abîmé");
        PortConfig c = PortConfig.parse("""
                { "game": "Demo", "data": { "disks": [
                    { "label": "Disque 1", "volume": "DEMO  (1/3)" },
                    { "label": "Disque 2", "volume": "DEMO  (2/3)" }
                ] } }
                """);
        ScanResult r = new DiskScanner(c, DataDirs.of(tmp)).scan(Progress.NONE);
        assertFalse(r.complete());
        assertEquals(List.of("Disque 2"), r.missing().stream().map(PortConfig.DiskSpec::label).toList());
        assertEquals(1, r.problems().size());
        assertTrue(r.problems().get(0).contains("broken.adf"));
    }

    @Test
    void importCopiesValidatesAndDeduplicates(@TempDir Path tmp) throws IOException {
        Path storage = tmp.resolve("store");
        Path zip = tmp.resolve("Demo.zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("Demo/Disk1.adf"));
            z.write(D1);
            z.putNextEntry(new ZipEntry("Demo/Disk2.adf"));
            z.write(D2);
        }
        Path loose = tmp.resolve("Disk1 copy.adf");
        Files.write(loose, D1);
        Path junk = tmp.resolve("photo.adf");
        Files.write(junk, new byte[12345]);

        DiskImporter importer = new DiskImporter(storage);
        DiskImporter.Result r = importer.importFiles(List.of(zip, loose, junk), Progress.NONE);
        assertEquals(2, r.written().size());
        assertEquals(1, r.skipped());
        assertEquals(1, r.problems().size());
        assertTrue(Files.exists(storage.resolve("Disk1.adf")));
        assertTrue(Files.exists(storage.resolve("Disk2.adf")));

        DiskImporter.Result again = importer.importFiles(List.of(zip), Progress.NONE);
        assertEquals(0, again.written().size());
        assertEquals(2, again.skipped());

        ScanResult s = new DiskScanner(PortConfig.parse("{ \"game\": \"Demo\" }"), DataDirs.of(storage)).scan(Progress.NONE);
        assertEquals(2, s.disks().size());
    }
}
