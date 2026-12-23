package fr.eloane.kit.adf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdfTest {

    private static byte[] bytes(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    @Test
    void ffsFilesDirectoriesAndPaths() throws IOException {
        byte[] big = bytes(150_000, 1); // > 72 blocs : blocs d'extension
        Adf adf = Adf.of("test.adf", AdfBuilder.ffs("Demo")
                .file("s/startup-sequence", "demo\n".getBytes(StandardCharsets.ISO_8859_1))
                .file("data/levels/level1.bin", big)
                .file("Readme", new byte[0])
                .build());

        assertTrue(adf.isDos());
        assertTrue(adf.isFfs());
        assertTrue(adf.isBootable());
        assertTrue(adf.hasFileSystem());
        assertEquals("Demo", adf.volumeName().orElseThrow());

        assertEquals(List.of("data", "Readme", "s"), adf.list().stream().map(AdfEntry::name).toList());
        assertEquals(List.of("data", "data/levels", "data/levels/level1.bin", "Readme", "s", "s/startup-sequence"),
                adf.walk().stream().map(AdfEntry::path).toList());

        assertArrayEquals(big, adf.read("data/levels/level1.bin"));
        assertArrayEquals(big, adf.read("Demo:DATA/Levels/LEVEL1.BIN"), "casse et volume ignorés");
        assertArrayEquals(big, adf.read("/data//levels/level1.bin/"));
        assertEquals("demo\n", new String(adf.read("s/startup-sequence"), StandardCharsets.ISO_8859_1));
        assertEquals(0, adf.read("readme").length);

        AdfEntry e = adf.find("data/levels/level1.bin").orElseThrow();
        assertEquals(150_000, e.size());
        assertTrue(e.isFile());
        assertArrayEquals(big, adf.read(e));
        assertTrue(adf.find("data").orElseThrow().isDirectory());
        assertTrue(adf.exists("s/startup-sequence"));
        assertFalse(adf.exists("data"));
        assertFalse(adf.exists("nope/rien"));

        assertThrows(NoSuchFileException.class, () -> adf.read("absent"));
        assertThrows(NoSuchFileException.class, () -> adf.read("data"));
        assertThrows(NoSuchFileException.class, () -> adf.list("s/startup-sequence"));
    }

    @Test
    void ofsLargeFile() throws IOException {
        byte[] big = bytes(300_000, 2);
        Adf adf = Adf.of("ofs.adf", AdfBuilder.ofs("Work").file("big", big).file("small", new byte[] {1, 2, 3}).build());
        assertFalse(adf.isFfs());
        assertArrayEquals(big, adf.read("big"));
        assertArrayEquals(new byte[] {1, 2, 3}, adf.read("small"));
    }

    @Test
    void internationalNames() throws IOException {
        String name = "\u00e9t\u00e9.txt"; // été.txt
        Adf intl = Adf.of("intl.adf", AdfBuilder.dos("Intl", 3).file(name, new byte[] {42}).build());
        assertTrue(intl.isInternational());
        assertArrayEquals(new byte[] {42}, intl.read("\u00c9T\u00c9.TXT"));

        Adf plain = Adf.of("plain.adf", AdfBuilder.ffs("Plain").file(name, new byte[] {7}).build());
        assertArrayEquals(new byte[] {7}, plain.read(name));
        assertFalse(plain.exists("\u00c9T\u00c9.TXT"), "hors mode international, les accents gardent leur casse");
    }

    @Test
    void trackLoadedDisk() throws IOException {
        byte[] payload = bytes(20_000, 3);
        Adf adf = Adf.of("game2.adf", AdfBuilder.raw("CYT2", payload));
        assertFalse(adf.isDos());
        assertFalse(adf.hasFileSystem());
        assertEquals("CYT2", adf.bootId());
        assertTrue(adf.volumeName().isEmpty());
        assertTrue(adf.find("x").isEmpty());
        assertThrows(AdfFormatException.class, adf::list);

        byte[] s = adf.sectors(2, 3);
        assertEquals(3 * 512, s.length);
        assertArrayEquals(java.util.Arrays.copyOf(payload, 1536), s);
        assertArrayEquals(adf.sectors(11 * 3, 11), adf.track(1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> adf.sectors(1759, 2));
    }

    @Test
    void rejectsWhatIsNotAFloppy() {
        assertThrows(AdfFormatException.class, () -> Adf.of("x", new byte[1000]));
        assertThrows(AdfFormatException.class, () -> Adf.of("x", new byte[10 * 1024 * 1024]));
        byte[] ext = new byte[Adf.DD_SIZE];
        System.arraycopy("UAE-1ADF".getBytes(StandardCharsets.ISO_8859_1), 0, ext, 0, 8);
        assertThrows(AdfFormatException.class, () -> Adf.of("x", ext));
    }

    @Test
    void sha256IsStableAndImageIsCopied() throws IOException {
        byte[] img = AdfBuilder.ffs("A").file("f", new byte[] {1}).build();
        Adf adf = Adf.of("a", img);
        String h = adf.sha256();
        assertEquals(64, h.length());
        img[100] ^= 1;
        assertEquals(h, adf.sha256(), "l'image source est copiée");
        adf.image()[100] ^= 1;
        assertEquals(h, adf.sha256(), "image() renvoie une copie");
    }

    @Test
    void readsAdzAndZip(@TempDir Path dir) throws IOException {
        byte[] a = AdfBuilder.ffs("DiskA").file("a", new byte[] {1}).build();
        byte[] b = AdfBuilder.ffs("DiskB").file("b", new byte[] {2}).build();

        Path adz = dir.resolve("game.adz");
        try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(adz))) {
            gz.write(a);
        }
        Adf fromAdz = Adf.read(adz);
        assertEquals("game.adf", fromAdz.name());
        assertEquals("DiskA", fromAdz.volumeName().orElseThrow());

        ByteArrayOutputStream zipBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(zipBytes)) {
            zip.putNextEntry(new ZipEntry("Game/Disk1.adf"));
            zip.write(a);
            zip.putNextEntry(new ZipEntry("Game/readme.txt"));
            zip.write("hello".getBytes(StandardCharsets.ISO_8859_1));
            zip.putNextEntry(new ZipEntry("Game/Disk2.adf"));
            zip.write(b);
        }
        Path zipFile = dir.resolve("game.zip");
        Files.write(zipFile, zipBytes.toByteArray());
        List<Adf> disks = AdfImages.read(zipFile);
        assertEquals(List.of("Disk1.adf", "Disk2.adf"), disks.stream().map(Adf::name).toList());
        assertEquals("DiskB", disks.get(1).volumeName().orElseThrow());
        assertThrows(AdfFormatException.class, () -> Adf.read(zipFile), "deux disquettes, une attendue");

        assertTrue(AdfImages.isCandidate(Path.of("X.ADF")));
        assertFalse(AdfImages.isCandidate(Path.of("readme.txt")));
    }

    @Test
    void unreadableZipEntryDoesNotHideTheOthers(@TempDir Path dir) throws IOException {
        byte[] good = AdfBuilder.ofs("DiskA").build();
        Path zipFile = dir.resolve("game.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            zip.putNextEntry(new ZipEntry("huge.adf"));
            zip.write(new byte[4 * 1024 * 1024]);
            zip.putNextEntry(new ZipEntry("short.adf"));
            zip.write(new byte[1000]);
            zip.putNextEntry(new ZipEntry("bad.ipf"));
            zip.write("CAPS????????".getBytes(StandardCharsets.ISO_8859_1));
            zip.putNextEntry(new ZipEntry("Disk1.adf"));
            zip.write(good);
        }
        List<String> problems = new java.util.ArrayList<>();
        List<Adf> disks = AdfImages.read(zipFile, problems);
        assertEquals(List.of("Disk1.adf"), disks.stream().map(Adf::name).toList());
        assertEquals(3, problems.size(), problems.toString());
        assertTrue(problems.get(0).startsWith("game.zip : huge.adf : "), problems.get(0));
        assertTrue(problems.get(1).startsWith("game.zip : short.adf : "), problems.get(1));
        assertTrue(problems.get(2).startsWith("game.zip : bad.ipf : "), problems.get(2));
        assertEquals("Disk1.adf", AdfImages.read(zipFile).get(0).name());

        // Archive coupée : les disquettes déjà lues restent.
        ByteArrayOutputStream two = new ByteArrayOutputStream();
        byte[] noise = new byte[Adf.DD_SIZE];
        new java.util.Random(3).nextBytes(noise);
        try (ZipOutputStream zip = new ZipOutputStream(two)) {
            zip.putNextEntry(new ZipEntry("Disk1.adf"));
            zip.write(good);
            zip.putNextEntry(new ZipEntry("Disk2.adf"));
            zip.write(noise);
        }
        byte[] cut = java.util.Arrays.copyOf(two.toByteArray(), two.size() - 100_000);
        problems.clear();
        assertEquals(1, AdfImages.read("cut.zip", new java.io.ByteArrayInputStream(cut), problems).size());
        assertEquals(1, problems.size(), problems.toString());

        // Aucune disquette lisible : erreur, comme avant.
        Path badZip = dir.resolve("bad.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(badZip))) {
            zip.putNextEntry(new ZipEntry("short.adf"));
            zip.write(new byte[1000]);
        }
        assertThrows(AdfFormatException.class, () -> AdfImages.read(badZip));
    }

    @Test
    void hashMatchesAmigaDos() {
        // Valeurs calculées avec l'algorithme de la ROM (h = len ; h = (h*13 + toupper(c)) & 0x7ff ; h % 72).
        assertEquals(Adf.hash("S", false), Adf.hash("s", false));
        int h = 1;
        h = (h * 13 + 'S') & 0x7ff;
        assertEquals(h % 72, Adf.hash("s", false));
    }
}
