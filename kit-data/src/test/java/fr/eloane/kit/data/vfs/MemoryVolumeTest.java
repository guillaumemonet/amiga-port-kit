package fr.eloane.kit.data.vfs;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.ReadOnlyFileSystemException;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MemoryVolumeTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static Path sample() {
        return MemoryVolume.create("t")
                .put("Includes/test.lnk", b("lnk"))
                .put("levels/LEVEL_A/map.bin", b("niveau a"))
                .put("levels/level_b/map.bin", b("niveau b"))
                .put("includes/guff", b("guff"))
                .root();
    }

    @Test
    void readsLikeFilesWithAmigaCase() throws IOException {
        Path root = sample();
        assertArrayEquals(b("niveau a"), Files.readAllBytes(root.resolve("LEVELS/level_a/MAP.BIN")));
        assertArrayEquals(b("lnk"), Files.readAllBytes(root.resolve("includes").resolve("Test.lnk")));
        assertTrue(Files.isDirectory(root.resolve("levels")));
        assertTrue(Files.isRegularFile(root.resolve("includes/guff")));
        assertTrue(Files.exists(root.resolve("Includes")));
        assertFalse(Files.exists(root.resolve("nothing")));
        assertEquals(8, Files.size(root.resolve("levels/level_b/map.bin")));
        assertThrows(NoSuchFileException.class, () -> Files.readAllBytes(root.resolve("x")));
        // première orthographe gardée pour les listes : Includes, puis LEVEL_A
        try (Stream<Path> s = Files.list(root)) {
            assertEquals(List.of("Includes", "levels"),
                    s.map(p -> p.getFileName().toString()).collect(Collectors.toList()));
        }
        try (Stream<Path> s = Files.list(root.resolve("levels"))) {
            assertEquals(List.of("LEVEL_A", "level_b"),
                    s.map(p -> p.getFileName().toString()).collect(Collectors.toList()));
        }
        assertEquals("/levels/LEVEL_A/map.bin", root.resolve("LEVELS/level_a/MAP.BIN").toRealPath().toString());
    }

    @Test
    void walkStreamsAndChannels(@TempDir Path tmp) throws IOException {
        Path root = sample();
        try (Stream<Path> s = Files.walk(root)) {
            assertEquals(4, s.filter(Files::isRegularFile).count());
        }
        try (InputStream in = Files.newInputStream(root.resolve("includes/guff"))) {
            assertArrayEquals(b("guff"), in.readAllBytes());
        }
        try (SeekableByteChannel c = Files.newByteChannel(root.resolve("levels/level_a/map.bin"))) {
            c.position(7);
            ByteBuffer buf = ByteBuffer.allocate(4);
            assertEquals(1, c.read(buf));
            assertEquals('a', buf.get(0));
            assertEquals(-1, c.read(buf));
        }
        // copie vers le disque (sauvegarde copiée sur écriture, par exemple)
        Path out = tmp.resolve("lnk");
        Files.copy(root.resolve("Includes/test.lnk"), out);
        assertArrayEquals(b("lnk"), Files.readAllBytes(out));
        try (Stream<Path> s = Files.find(root, 9, (p, a) -> p.getFileName() != null
                && p.getFileName().toString().equalsIgnoreCase("map.bin"))) {
            assertEquals(2, s.count());
        }
        assertTrue(root.getFileSystem().getPathMatcher("glob:**/*.BIN").matches(root.resolve("levels/x/map.bin")));
    }

    @Test
    void pathsBehave() {
        Path root = sample();
        Path p = root.resolve("levels/level_a/../level_b/./map.bin").normalize();
        assertEquals("/levels/level_b/map.bin", p.toString());
        assertEquals("map.bin", p.getFileName().toString());
        assertEquals("/levels/level_b", p.getParent().toString());
        assertEquals("/", root.resolve("levels").getParent().toString());
        assertNull(root.getParent());
        assertEquals("level_b/map.bin", root.resolve("levels").relativize(p).toString());
        assertTrue(p.startsWith(root.resolve("LEVELS")));
        assertTrue(p.endsWith("MAP.bin"));
        assertEquals(root.resolve("Levels"), root.resolve("levels"));
        assertEquals("/levels/level_b/map.bin", root.resolve("levels\\level_b\\map.bin").toString());
        assertThrows(UnsupportedOperationException.class, () -> p.toFile());
        assertTrue(MemoryVolume.isMemory(p));
        assertFalse(MemoryVolume.isMemory(Path.of(".")));
    }

    @Test
    void readOnly() {
        Path root = sample();
        assertThrows(ReadOnlyFileSystemException.class, () -> Files.write(root.resolve("includes/guff"), b("x")));
        assertThrows(ReadOnlyFileSystemException.class, () -> Files.createDirectory(root.resolve("new")));
        assertThrows(ReadOnlyFileSystemException.class, () -> Files.delete(root.resolve("includes/guff")));
        assertThrows(ReadOnlyFileSystemException.class,
                () -> Files.newByteChannel(root.resolve("includes/guff"), StandardOpenOption.WRITE));
        assertTrue(root.getFileSystem().isReadOnly());
    }

    /** Disquettes montées dans l'ordre : la dernière l'emporte ; transformation appliquée à chaque fichier. */
    @Test
    void mountDisks() throws IOException {
        Adf d1 = Adf.of("d1", AdfBuilder.ffs("ONE").file("includes/a", b("vieux")).file("c", b("c")).build());
        Adf d2 = Adf.of("d2", AdfBuilder.ffs("TWO").file("Includes/A", b("neuf")).file("Includes/B", b("b")).build());
        Path root = MemoryVolume.mount("disks", List.of(d1, d2), (path, data) -> path.equalsIgnoreCase("c") ? b("C!") : data);
        assertArrayEquals(b("neuf"), Files.readAllBytes(root.resolve("includes/a")));
        assertArrayEquals(b("b"), Files.readAllBytes(root.resolve("INCLUDES/b")));
        assertArrayEquals(b("C!"), Files.readAllBytes(root.resolve("c")));
        try (Stream<Path> s = Files.list(root)) {
            assertEquals(java.util.Set.of("includes", "c"), s.map(x -> x.getFileName().toString()).collect(Collectors.toSet()));
        }
    }
}
