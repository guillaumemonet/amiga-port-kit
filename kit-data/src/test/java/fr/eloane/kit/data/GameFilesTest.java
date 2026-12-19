package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import fr.eloane.kit.adf.LhaFixtures;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Format "files" : dossier de fichiers tiré d'archives LHA ou ZIP. */
class GameFilesTest {

    private static final PortConfig CONFIG = PortConfig.parse("""
            { "game": "Demo Files", "id": "demo-files",
              "data": { "format": "files",
                        "files": { "dir": "Game", "required": ["Game.Exe", "Levels/L1.map"],
                                   "extract": ["Game/", "Manual/"] } } }""");

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Deux archives LHA : le jeu est réparti entre elles, comme sur Aminet. */
    private static byte[] part1() {
        return LhaFixtures.archive(new String[] {"Game\\Game.Exe", "Tools\\Installer"},
                new byte[][] {bytes("exe"), bytes("outil")});
    }

    private static byte[] part2() {
        return LhaFixtures.archive(new String[] {"Game\\Levels\\L1.map", "Manual\\Read.Me"},
                new byte[][] {bytes("niveau"), bytes("manuel")});
    }

    private static DataDirs dirs(Path tmp) {
        return DataDirs.of(tmp.resolve("stock"));
    }

    @Test
    void configParses() {
        PortConfig.Data d = CONFIG.data();
        assertTrue(d.usesFiles());
        assertFalse(d.usesDisks());
        assertEquals("Game", d.files().get().dir());
        assertEquals(List.of("Game/", "Manual/"), d.files().get().extract());
        assertThrows(IllegalArgumentException.class,
                () -> PortConfig.parse("{ \"game\": \"X\", \"data\": { \"format\": \"files\" } }"));
    }

    @Test
    void importLhaArchivesThenScan(@TempDir Path tmp) throws IOException {
        Path a = Files.write(tmp.resolve("Part1.lha"), part1());
        Path b = Files.write(tmp.resolve("Part2.lha"), part2());
        DataDirs dirs = dirs(tmp);
        assertFalse(new DiskScanner(CONFIG, dirs).scan(Progress.NONE).complete());

        DiskImporter.Result r = new DiskImporter(dirs.storage(), CONFIG).importFiles(List.of(a, b), Progress.NONE);
        assertEquals(List.of(), r.problems());
        assertEquals(2, r.written().size());
        assertFalse(Files.exists(dirs.storage().resolve("Tools")), "seuls les chemins de data.files.extract");
        assertTrue(Files.exists(dirs.storage().resolve("Manual/Read.Me")));

        ScanResult s = new DiskScanner(CONFIG, dirs).scan(Progress.NONE);
        assertTrue(s.complete());
        DiskSet set = s.disks();
        assertEquals(Optional.of(dirs.storage().resolve("Game").toAbsolutePath().normalize()), set.root());
        assertArrayEquals(bytes("niveau"), set.read("Levels/L1.map"));
        assertArrayEquals(bytes("niveau"), set.read("Levels\\L1.map"));
        assertTrue(set.exists("Game.Exe"));
        assertFalse(set.exists("../Manual/Read.Me"), "pas de sortie du dossier des données");
        assertThrows(IOException.class, () -> set.read("../Manual/Read.Me"));
    }

    @Test
    void zipAndPathTraversal(@TempDir Path tmp) throws IOException {
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(zip)) {
            for (String[] e : new String[][] {{"Game/Game.Exe", "exe"}, {"Game/Levels/L1.map", "niveau"}}) {
                z.putNextEntry(new ZipEntry(e[0]));
                z.write(bytes(e[1]));
                z.closeEntry();
            }
        }
        DataDirs dirs = dirs(tmp);
        DiskImporter.Result r = new DiskImporter(dirs.storage(), CONFIG).importStream("jeu.zip",
                new ByteArrayInputStream(zip.toByteArray()));
        assertEquals(List.of(), r.problems());
        assertTrue(new DiskScanner(CONFIG, dirs).scan(Progress.NONE).complete());

        byte[] evil = LhaFixtures.archive(new String[] {"Game\\..\\..\\x.txt"}, new byte[][] {bytes("x")});
        DiskImporter.Result bad = new DiskImporter(tmp.resolve("autre"), CONFIG).importStream("evil.lha",
                new ByteArrayInputStream(evil));
        assertEquals(1, bad.problems().size());
        assertFalse(Files.exists(tmp.resolve("x.txt")));

        DiskImporter.Result notArchive = new DiskImporter(tmp.resolve("autre"), CONFIG).importStream("x.lha",
                new ByteArrayInputStream(bytes("pas une archive")));
        assertEquals(1, notArchive.problems().size());
    }

    /** Un dossier où le jeu est déjà installé est retenu sans copie, puis retrouvé. */
    @Test
    void linkInstalledFolder(@TempDir Path tmp) throws IOException {
        Path installed = tmp.resolve("Amiga/Jeux/Game");
        Files.createDirectories(installed.resolve("Levels"));
        Files.write(installed.resolve("Game.Exe"), bytes("exe"));
        Files.write(installed.resolve("Levels/L1.map"), bytes("niveau"));
        DataDirs dirs = dirs(tmp);
        Files.createDirectories(tmp.resolve("Vide"));
        DiskImporter.Result r = new DiskImporter(dirs.storage(), CONFIG)
                .importFiles(List.of(tmp.resolve("Amiga"), tmp.resolve("Vide")), Progress.NONE);
        assertEquals(1, r.written().size(), "jeu dans un sous-dossier de celui choisi : reconnu");
        assertEquals(1, r.problems().size(), "dossier sans le jeu : refusé");
        ScanResult s = new DiskScanner(CONFIG, dirs).scan(Progress.NONE);
        assertTrue(s.complete());
        assertEquals(installed.toAbsolutePath().normalize(), s.disks().root().get());
        assertFalse(Files.exists(dirs.storage().resolve("Game")), "aucune copie");
    }

    /** Archives déposées dans le dossier de stockage (« Ouvrir le dossier ») : décompressées au scan. */
    @Test
    void scanExtractsDroppedArchives(@TempDir Path tmp) throws IOException {
        DataDirs dirs = dirs(tmp);
        Files.createDirectories(dirs.storage());
        Files.write(dirs.storage().resolve("Part1.lha"), part1());
        Files.write(dirs.storage().resolve("Part2.LHA"), part2());
        ScanResult s = new DiskScanner(CONFIG, dirs).scan(Progress.NONE);
        assertTrue(s.complete(), s.problems().toString());
        assertEquals(List.of("Part1.lha", "Part2.LHA"), List.copyOf(GameFiles.extracted(dirs.storage())));
    }

    /** Téléchargement des archives ; une archive déjà décompressée n'est pas reprise. */
    @Test
    void downloadArchivesAndResume(@TempDir Path tmp) throws Exception {
        AtomicInteger hits = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            hits.incrementAndGet();
            byte[] b = x.getRequestURI().getPath().endsWith("Part1.lha") ? part1() : part2();
            x.sendResponseHeaders(200, b.length);
            try (OutputStream out = x.getResponseBody()) {
                out.write(b);
            }
        });
        server.start();
        try {
            String site = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            List<PortConfig.DownloadFile> files = List.of(
                    new PortConfig.DownloadFile(URI.create(site + "Part1.lha"), Optional.empty()),
                    new PortConfig.DownloadFile(URI.create(site + "Part2.lha"), Optional.empty()));
            DataDirs dirs = dirs(tmp);
            DiskImporter.Result r = new DiskDownloader(dirs.storage(), "test", CONFIG).download(files, Progress.NONE);
            assertEquals(List.of(), r.problems());
            assertEquals(2, r.written().size());
            assertTrue(new DiskScanner(CONFIG, dirs).scan(Progress.NONE).complete());

            DiskImporter.Result again = new DiskDownloader(dirs.storage(), "test", CONFIG).download(files, Progress.NONE);
            assertEquals(2, again.skipped());
            assertEquals(2, hits.get(), "rien de retéléchargé");
        } finally {
            server.stop(0);
        }
    }
}
