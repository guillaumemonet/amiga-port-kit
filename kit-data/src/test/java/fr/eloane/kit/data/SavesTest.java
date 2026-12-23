package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Serializable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SavesTest {

    enum Item { KEY, LAMP }

    static final class Game implements Serializable {
        private static final long serialVersionUID = 1;
        final int level = 3;
        final int[][] map = {{1, 2}, {3}};
        final String[] names = {"a", "b"};
        final List<String> log = new ArrayList<>(List.of("été", "x"));
        final List<Integer> fixed = List.of(1, 2, 3);
        final Map<Item, Integer> bag = new EnumMap<>(Map.of(Item.KEY, 2));
        final EnumSet<Item> seen = EnumSet.of(Item.LAMP);
        final Instant date = Instant.ofEpochSecond(42);
        Object extra;
    }

    @Test
    void binaryAndText(@TempDir Path tmp) throws IOException {
        Saves s = Saves.of(tmp.resolve("demo/saves"));
        assertEquals(List.of(), s.list());
        assertEquals(Optional.empty(), s.readBytes("slot1.sav"));
        assertEquals(Optional.empty(), s.readText("p.txt"));
        assertEquals(Optional.empty(), s.modified("p.txt"));
        assertFalse(s.delete("p.txt"));
        assertFalse(Files.exists(s.dir()), "rien n'est créé avant la première écriture");

        byte[] data = {0, -1, 13, 10, 127};
        s.writeBytes("slot1.sav", new byte[100]);
        s.writeBytes("slot1.sav", data);
        s.writeText("slot2/p.txt", "niveau 3\r\nété\n");
        assertArrayEquals(data, s.readBytes("slot1.sav").orElseThrow());
        assertArrayEquals(data, Files.readAllBytes(s.path("slot1.sav")), "tel quel");
        assertEquals("niveau 3\r\nété\n", s.readText("slot2/p.txt").orElseThrow());
        assertEquals(List.of("slot1.sav", "slot2/p.txt"), s.list());
        assertTrue(s.exists("slot1.sav"));
        assertFalse(s.exists("slot2"));
        assertTrue(s.modified("slot1.sav").isPresent());
        try (Stream<Path> files = Files.walk(s.dir())) {
            assertEquals(2, files.filter(Files::isRegularFile).count(), "pas de fichier temporaire oublié");
        }
        assertTrue(s.delete("slot1.sav"));
        assertFalse(s.exists("slot1.sav"));
    }

    @Test
    void objects(@TempDir Path tmp) throws IOException {
        Saves s = Saves.of(tmp);
        assertEquals(Optional.empty(), s.readObject("game.obj", Game.class));
        Game g = new Game();
        g.extra = Item.KEY;
        s.writeObject("game.obj", g);
        Game r = s.readObject("game.obj", Game.class).orElseThrow();
        assertEquals(3, r.level);
        assertArrayEquals(g.map, r.map);
        assertArrayEquals(g.names, r.names);
        assertEquals(g.log, r.log);
        assertEquals(g.fixed, r.fixed);
        assertEquals(g.bag, r.bag);
        assertEquals(g.seen, r.seen);
        assertEquals(g.date, r.date);
        assertEquals(Item.KEY, r.extra);

        s.writeObject("scores", new int[] {5, 6});
        assertArrayEquals(new int[] {5, 6}, s.readObject("scores", int[].class).orElseThrow());
        s.writeObject("list", new ArrayList<>(List.of("a")));
        assertEquals(List.of("a"), s.readObject("list", ArrayList.class).orElseThrow());
        assertThrows(IOException.class, () -> s.readObject("list", Game.class), "autre type");
    }

    @Test
    void refusedObjects(@TempDir Path tmp) throws IOException {
        Saves s = Saves.of(tmp);
        Game g = new Game();
        s.writeObject("game.obj", g);
        byte[] before = s.readBytes("game.obj").orElseThrow();
        g.extra = new Object();
        assertThrows(IOException.class, () -> s.writeObject("game.obj", g), "champ non sérialisable");
        assertArrayEquals(before, s.readBytes("game.obj").orElseThrow(), "l'ancienne sauvegarde reste");

        // Classe étrangère au jeu cachée dans la sauvegarde.
        g.extra = new java.io.File("x");
        s.writeObject("foreign", g);
        assertThrows(IOException.class, () -> s.readObject("foreign", Game.class));
        g.extra = new java.io.File[0];
        s.writeObject("foreign", g);
        assertThrows(IOException.class, () -> s.readObject("foreign", Game.class));
        // Autre paquet : accepté seulement s'il est annoncé.
        g.extra = org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS;
        s.writeObject("other", g);
        assertThrows(IOException.class, () -> s.readObject("other", Game.class));
        assertEquals(g.extra, s.readObject("other", Game.class, Test.class).orElseThrow().extra);

        s.writeBytes("cut", java.util.Arrays.copyOf(before, before.length / 2));
        assertThrows(IOException.class, () -> s.readObject("cut", Game.class));
        s.writeText("text", "pas un objet");
        assertThrows(IOException.class, () -> s.readObject("text", Game.class));
        s.writeBytes("empty", new byte[0]);
        assertThrows(IOException.class, () -> s.readObject("empty", Game.class));
    }

    @Test
    void invalidNames(@TempDir Path tmp) {
        Saves s = Saves.of(tmp);
        for (String bad : List.of("", "..", "../x", "a/../../x", "/x", "a//b", "a/", "C:x", "a\\b", "a?", ".x",
                "x.", " x", "x ", "NUL", "con.txt", "a\nb")) {
            assertThrows(IllegalArgumentException.class, () -> s.writeText(bad, ""), "« " + bad + " »");
        }
        assertEquals(tmp.toAbsolutePath().resolve("Partie d'été 1.sav"), s.path("Partie d'été 1.sav"));
    }

    @Test
    void commonPlaceNamedAfterTheProject(@TempDir Path tmp) {
        PortConfig c = PortConfig.parse("{ \"game\": \"Demo Game\" }");
        assertEquals(DataDirs.userDataDir("demo-game").resolve("saves").toAbsolutePath(), Saves.desktop(c).dir());
        assertEquals(Saves.desktop(c).dir(), Saves.desktop("demo-game").dir());
        System.setProperty(Saves.PROPERTY, tmp.toString());
        try {
            assertEquals(tmp.toAbsolutePath(), Saves.desktop(c).dir());
        } finally {
            System.clearProperty(Saves.PROPERTY);
        }
    }
}
