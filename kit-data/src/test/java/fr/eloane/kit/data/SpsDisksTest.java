package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfBuilder;
import fr.eloane.kit.adf.AdfImages;
import fr.eloane.kit.adf.IpfFixtures;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Disquettes IPF identifiées par leur numéro SPS, y compris entièrement au format maison. */
class SpsDisksTest {

    private static final byte[] ADF1 = AdfBuilder.ofs("DEMO1").file("game", new byte[] {1}).build();
    private static final byte[] IPF1 = IpfFixtures.fromAdf(ADF1, 9999, 1, 1);
    private static final byte[] IPF2 = IpfFixtures.custom(9999, 1, 2);

    private static PortConfig config(String disks) {
        return PortConfig.parse("{ \"game\": \"Demo Game\", \"id\": \"demo\", \"data\": { \"disks\": [" + disks + "] } }");
    }

    private static PortConfig two() {
        return config("""
                { "id": "disk1", "sps": [9998, 9999], "spsDisk": 1 },
                { "id": "disk2", "sps": 9999, "spsDisk": 2 }""");
    }

    private static PortConfig.DiskSpec spec(String json) {
        return config(json).data().disks().get(0);
    }

    private static Adf disk(byte[] data) throws IOException {
        return AdfImages.read("disk", new ByteArrayInputStream(data)).get(0);
    }

    private static ScanResult scan(PortConfig c, Path dir) {
        return new DiskScanner(c, new DataDirs(dir, List.of(dir))).scan(Progress.NONE);
    }

    @Test
    void parse() {
        List<PortConfig.DiskSpec> d = two().data().disks();
        assertEquals(List.of(9998, 9999), d.get(0).sps());
        assertEquals(List.of(9999), d.get(1).sps());
        assertEquals(Optional.of(2), d.get(1).spsDisk());
        assertTrue(d.get(1).hasCriteria());
        assertFalse(spec("{ \"id\": \"x\" }").hasCriteria());
        for (String bad : List.of("\"9999\"", "1.5", "-1", "[\"a\"]", "99999999999")) {
            assertThrows(IllegalArgumentException.class, () -> spec("{ \"sps\": " + bad + " }"), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> spec("{ \"spsDisk\": \"2\" }"));
    }

    /** Les numéros affichés par les lanceurs quand seules des images IPF conviennent. */
    @Test
    void requiredReleases() {
        assertEquals(List.of(9998, 9999), two().data().spsReleases());
        assertEquals("9998/9999", two().data().spsText());
        assertEquals("0042", config("{ \"sps\": 42 }").data().spsText());
        // Une disquette facultative ne compte pas ; une seule disquette acceptée en ADF suffit à ne rien exiger.
        assertEquals("0042", config("{ \"sps\": 42 }, { \"volume\": \"X\", \"optional\": true }").data().spsText());
        assertEquals("", config("{ \"sps\": 42 }, { \"volume\": \"X\" }").data().spsText());
        assertEquals("", config("").data().spsText());
    }

    @Test
    void criteria() throws IOException {
        Adf adf = disk(ADF1);
        Adf custom = disk(IPF2);
        assertFalse(DiskScanner.matches(adf, spec("{ \"sps\": 9999 }")), "un ADF n'a pas de numéro SPS");
        assertFalse(DiskScanner.matches(adf, spec("{ \"spsDisk\": 0 }")));
        assertTrue(DiskScanner.matches(custom, spec("{ \"sps\": 9999, \"spsDisk\": 2 }")));
        assertFalse(DiskScanner.matches(custom, spec("{ \"sps\": 9999, \"spsDisk\": 1 }")));
        assertFalse(DiskScanner.matches(custom, spec("{ \"sps\": 9998, \"spsDisk\": 2 }")));
        assertTrue(DiskScanner.matches(custom, spec("{ \"sps\": 9999, \"sha256\": \"" + custom.sha256() + "\" }")));
        // Tous les critères comptent, et une disquette sans volume ni amorce échoue sans exception.
        assertTrue(DiskScanner.matches(disk(IPF1), spec("{ \"sps\": 9999, \"volume\": \"DEMO1\" }")));
        for (String c : List.of("\"volume\": \"DEMO1\"", "\"bootId\": \"DOS\"", "\"files\": [\"game\"]")) {
            assertFalse(DiskScanner.matches(custom, spec("{ \"sps\": 9999, " + c + " }")), c);
        }
    }

    @Test
    void importedAndRecognized(@TempDir Path tmp) throws IOException {
        PortEditions editions = PortEditions.of(two());
        DiskImporter.Result r = editions.importStream(tmp, "Disk 1.ipf", () -> new ByteArrayInputStream(IPF1));
        assertEquals(List.of(), r.problems());
        assertFalse(scan(two(), tmp).complete());
        r = editions.importStream(tmp, "Disk 2.ipf", () -> new ByteArrayInputStream(IPF2));
        assertEquals(List.of(tmp.resolve("Disk 2.ipf")), r.written());
        assertArrayEquals(IPF2, Files.readAllBytes(r.written().get(0)), "rangé tel quel");
        assertEquals(1, editions.importStream(tmp, "copy.ipf", () -> new ByteArrayInputStream(IPF2)).skipped());

        ScanResult s = scan(two(), tmp);
        assertTrue(s.complete(), s.problems().toString());
        DiskSet.Disk second = s.disks().disks().get(1);
        assertEquals("disk2", second.id());
        assertTrue(second.adf().tracksOnly());
        assertEquals(2, second.adf().ipf().orElseThrow().diskNumber());
        // Les fichiers de la première disquette restent lisibles à côté d'une disquette sans fichiers.
        assertTrue(s.disks().exists("game"));
        assertFalse(s.disks().exists("disk2:game"));
        assertFalse(s.disks().exists("absent"));
    }

    @Test
    void ipfIsNotHiddenByItsAdf(@TempDir Path tmp) throws IOException {
        PortConfig c = config("{ \"sps\": 9999, \"spsDisk\": 1 }");
        Files.write(tmp.resolve("a.adf"), ADF1);
        assertFalse(scan(c, tmp).complete());
        DiskImporter.Result r = new DiskImporter(tmp, c).importStream("b.ipf", new ByteArrayInputStream(IPF1));
        assertEquals(1, r.written().size(), "l'ADF déjà rangé n'a pas le numéro SPS");
        assertTrue(scan(c, tmp).complete());
        // Sans critères, le même contenu ne compte toujours qu'une fois.
        assertEquals(1, scan(config(""), tmp).disks().disks().size());
        // Et il n'occupe pas une seconde place.
        assertFalse(scan(config("{ \"volume\": \"DEMO1\" }, { \"id\": \"other\" }"), tmp).complete());
    }

    @Test
    void refusedZipEntriesAreReported(@TempDir Path tmp) throws IOException {
        Path zip = tmp.resolve("disks.zip");
        try (var z = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            z.putNextEntry(new java.util.zip.ZipEntry("bad.adf"));
            z.write(new byte[100]);
            z.putNextEntry(new java.util.zip.ZipEntry("Disk1.ipf"));
            z.write(IPF1);
            z.putNextEntry(new java.util.zip.ZipEntry("Disk2.ipf"));
            z.write(IPF2);
        }
        ScanResult s = scan(two(), tmp);
        assertTrue(s.complete());
        assertEquals(1, s.problems().size(), s.problems().toString());
        Path storage = tmp.resolve("storage");
        DiskImporter.Result r = PortEditions.of(two()).importFiles(storage, List.of(zip), Progress.NONE);
        assertEquals(2, r.written().size());
        assertEquals(1, r.problems().size());
    }
}
