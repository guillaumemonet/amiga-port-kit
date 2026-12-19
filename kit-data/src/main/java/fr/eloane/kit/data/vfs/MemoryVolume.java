package fr.eloane.kit.data.vfs;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfEntry;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;

/**
 * Données d'origine montées en mémoire, en lecture seule, sous forme de {@link Path} : le jeu
 * lit ses fichiers avec {@code java.nio.file} ({@code Files.readAllBytes}, {@code Files.list},
 * {@code Files.walk}…) directement depuis les disquettes, sans rien extraire sur le disque.
 *
 * <p>Comme sous AmigaDOS, les noms ne tiennent pas compte de la casse : {@code levels/LEVEL_A}
 * et {@code LEVELS/level_a} désignent le même fichier, sur toutes les plateformes. La première
 * orthographe ajoutée est celle que rendent les listes.
 *
 * <pre>{@code
 * Path root = MemoryVolume.mount("demo", List.of(disk3, disk2, disk5),
 *         (path, data) -> Depack.unpack(data));
 * byte[] level = Files.readAllBytes(root.resolve("levels/level_a/map.bin"));
 * }</pre>
 *
 * <p>Un {@code Path} du volume ne se convertit pas en {@link java.io.File} : lire avec
 * {@code Files.newByteChannel} plutôt que {@code RandomAccessFile}.
 */
public final class MemoryVolume {

    private final MemFileSystem fs;

    private MemoryVolume(String name) {
        this.fs = new MemFileSystem(new MemFileSystemProvider(), name);
    }

    /** Un volume vide, à remplir avec {@link #put} puis à lire par {@link #root}. */
    public static MemoryVolume create(String name) {
        return new MemoryVolume(name);
    }

    /**
     * Monte des disquettes l'une après l'autre : un fichier d'une disquette montée plus tard
     * remplace celui de même chemin.
     *
     * @param transform appliqué au contenu de chaque fichier (dépaquetage…), ou null
     * @return la racine du volume
     */
    public static Path mount(String name, List<Adf> disks, BiFunction<String, byte[], byte[]> transform)
            throws IOException {
        MemoryVolume v = create(name);
        for (Adf adf : disks) {
            v.add(adf, transform);
        }
        return v.root();
    }

    /** Ajoute tous les fichiers d'une disquette. */
    public MemoryVolume add(Adf adf, BiFunction<String, byte[], byte[]> transform) throws IOException {
        for (AdfEntry e : adf.walk()) {
            if (e.isFile()) {
                byte[] data = adf.read(e);
                put(e.path(), transform != null ? transform.apply(e.path(), data) : data);
            }
        }
        return this;
    }

    /** Ajoute ou remplace un fichier ; les dossiers sont créés au besoin. */
    public MemoryVolume put(String path, byte[] data) {
        fs.tree().put(MemPath.split(path), data);
        return this;
    }

    /** La racine du volume. */
    public Path root() {
        return fs.getPath("/");
    }

    /** Nombre de fichiers du volume. */
    public int fileCount() {
        return fs.tree().fileCount();
    }

    /** Vrai si {@code p} appartient à un volume en mémoire. */
    public static boolean isMemory(Path p) {
        return p.getFileSystem() instanceof MemFileSystem;
    }

    static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
