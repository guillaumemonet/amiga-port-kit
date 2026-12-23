package fr.eloane.kit.adf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

class IpfImageTest {

    private static byte[] disk() {
        byte[] big = new byte[200_000];
        new Random(7).nextBytes(big);
        return AdfBuilder.ffs("IpfTest")
                .file("s/startup-sequence", "game\n".getBytes(StandardCharsets.ISO_8859_1))
                .file("game", big)
                .build();
    }

    @Test
    void decodesAmigaDosTracksToTheSameAdf() throws IOException {
        byte[] adf = disk();
        IpfImage ipf = IpfImage.of("game.ipf", IpfFixtures.fromAdf(adf));
        assertEquals(0, ipf.minCylinder());
        assertEquals(79, ipf.maxCylinder());
        assertArrayEquals(adf, ipf.toAdfImage());

        Adf read = ipf.toAdf();
        assertEquals("game.adf", read.name());
        assertEquals("IpfTest", read.volumeName().orElseThrow());
        assertTrue(read.exists("game"));
    }

    @Test
    void adfImagesReadsIpfFilesAndZips() throws IOException {
        byte[] adf = disk();
        byte[] ipf = IpfFixtures.fromAdf(adf);
        List<Adf> direct = AdfImages.read("Game.IPF", new ByteArrayInputStream(ipf));
        assertEquals(1, direct.size());
        assertEquals(Adf.of("x", adf).sha256(), direct.get(0).sha256());

        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(zip)) {
            z.putNextEntry(new ZipEntry("Game (1993).ipf"));
            z.write(ipf);
            z.closeEntry();
        }
        List<Adf> zipped = AdfImages.read("game.zip", new ByteArrayInputStream(zip.toByteArray()));
        assertEquals(1, zipped.size());
        assertEquals(direct.get(0).sha256(), zipped.get(0).sha256());
        assertTrue(AdfImages.isCandidateName("disk.ipf"));
    }

    @Test
    void rawTracksStayReadableForCustomLoaders() throws IOException {
        byte[] adf = disk();
        IpfImage ipf = IpfImage.of("game.ipf", IpfFixtures.fromAdf(adf, 5));
        IpfImage.MfmTrack t = ipf.track(2, 1);
        assertNotNull(t);
        // La synchro brute est retrouvée dans le flux, suivie des octets encodés.
        int sync = -1;
        for (int i = 0; i < t.bitLength(); i++) {
            if (t.bits(i, 32) == 0x44894489) {
                sync = i;
                break;
            }
        }
        assertTrue(sync >= 0);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            int v = 0;
            for (int k = 0; k < 8; k++) {
                v = (v << 1) | t.bit(sync + 32 + i * 16 + k * 2 + 1);
            }
            s.append((char) v);
        }
        assertEquals("custom", s.toString());
        // Piste maison : ses secteurs restent à zéro, les autres sont décodés.
        byte[] decoded = ipf.toAdfImage();
        for (int i = 5 * 11 * 512; i < 6 * 11 * 512; i++) {
            assertEquals(0, decoded[i]);
        }
        assertArrayEquals(java.util.Arrays.copyOf(adf, 5 * 11 * 512), java.util.Arrays.copyOf(decoded, 5 * 11 * 512));
        assertNull(ipf.track(80, 0));
        // L'ADF décodé garde l'IPF : le jeu retrouve ses pistes maison à partir de la disquette.
        Adf read = AdfImages.read("game.ipf", new ByteArrayInputStream(ipf.bytes())).get(0);
        assertEquals("custom", read.ipf().map(i -> i.track(2, 1) != null ? "custom" : "").orElse(""));
        assertTrue(Adf.of("x", adf).ipf().isEmpty());
    }

    @Test
    void rejectsDamagedFiles() {
        byte[] ipf = IpfFixtures.fromAdf(disk());
        ipf[20] ^= 1; // dans l'enregistrement INFO
        assertThrows(AdfFormatException.class, () -> IpfImage.of("bad.ipf", ipf));
        assertThrows(AdfFormatException.class, () -> IpfImage.of("bad.ipf", new byte[]{'C', 'A', 'P', 'S'}));
    }

    @Test
    void realImage() throws IOException {
        // -Dkit.ipf=<image.ipf> [-Dkit.ipf.sha256=<empreinte de l'ADF décodé>]
        String path = System.getProperty("kit.ipf");
        if (path == null) {
            return;
        }
        Adf adf = IpfImage.read(Path.of(path)).toAdf();
        System.out.println(adf + " sha256 " + adf.sha256());
        String expected = System.getProperty("kit.ipf.sha256");
        if (expected != null) {
            assertEquals(expected, adf.sha256());
        }
        assertTrue(Files.size(Path.of(path)) > 0);
    }
}
