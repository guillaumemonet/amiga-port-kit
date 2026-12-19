package fr.eloane.kit.data;

import fr.eloane.kit.adf.LhaArchive;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Données d'origine sous forme de dossier de fichiers (format {@code "files"} de
 * {@code config_adf.json}) : un jeu installé sur disque dur, publié en archives LHA ou ZIP.
 *
 * <p>Les archives sont décompressées dans le dossier de stockage, en ne gardant que les chemins
 * de {@code data.files.extract}. Un dossier déjà installé ailleurs (choisi par l'utilisateur)
 * est retenu tel quel dans {@value #LINKS}, sans copie.
 */
public final class GameFiles {

    /** Dossiers désignés par l'utilisateur, un par ligne, dans le dossier de stockage. */
    public static final String LINKS = "dossiers.txt";
    /** Archives déjà décompressées, une par ligne, dans le dossier de stockage. */
    public static final String EXTRACTED = "archives-extraites.txt";
    /** Extensions des archives acceptées. */
    public static final List<String> EXTENSIONS = List.of(".lha", ".lzh", ".zip");

    private GameFiles() {
    }

    public static boolean isArchive(Path p) {
        return isArchiveName(p.getFileName().toString());
    }

    public static boolean isArchiveName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(n::endsWith);
    }

    /** Vrai si tous les fichiers obligatoires sont dans {@code dir}. */
    public static boolean isData(Path dir, PortConfig.FilesSpec spec) {
        return Files.isDirectory(dir) && spec.required().stream().allMatch(f -> Files.isRegularFile(dir.resolve(f)));
    }

    /**
     * Dossier des données dans {@code dir} : lui-même, {@code dir/<data.files.dir>}, ou un
     * sous-dossier direct qui contient {@code <data.files.dir>}.
     */
    public static Optional<Path> locate(Path dir, PortConfig.FilesSpec spec) {
        List<Path> tries = new ArrayList<>();
        tries.add(dir);
        if (!spec.dir().isEmpty()) {
            tries.add(dir.resolve(spec.dir()));
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(Files::isDirectory).sorted().forEach(c -> tries.add(c.resolve(spec.dir())));
            } catch (IOException e) {
                // dossier illisible : seuls les deux premiers essais comptent
            }
        }
        return tries.stream().filter(p -> isData(p, spec)).findFirst();
    }

    /** Dossiers de recherche, plus ceux que l'utilisateur a désignés. */
    public static List<Path> searchDirs(DataDirs dirs) {
        Set<Path> out = new LinkedHashSet<>(dirs.search());
        out.addAll(links(dirs.storage()));
        return new ArrayList<>(out);
    }

    /** Dossiers désignés par l'utilisateur. */
    public static List<Path> links(Path storage) {
        Path f = storage.resolve(LINKS);
        try {
            return Files.readAllLines(f, StandardCharsets.UTF_8).stream().map(String::strip).filter(l -> !l.isEmpty())
                    .map(Path::of).collect(Collectors.toList());
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Retient un dossier où le jeu est déjà installé ; faux s'il ne contient pas les données. */
    public static boolean link(Path storage, Path dir, PortConfig.FilesSpec spec) throws IOException {
        Optional<Path> data = locate(dir, spec);
        if (!data.isPresent()) {
            return false;
        }
        Path abs = data.get().toAbsolutePath().normalize();
        if (!links(storage).contains(abs)) {
            Files.createDirectories(storage);
            append(storage.resolve(LINKS), abs.toString());
        }
        return true;
    }

    /** Archives déjà décompressées dans {@code storage}. */
    public static Set<String> extracted(Path storage) {
        try {
            return Files.readAllLines(storage.resolve(EXTRACTED), StandardCharsets.UTF_8).stream().map(String::strip)
                    .filter(l -> !l.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
        } catch (IOException | RuntimeException e) {
            return new LinkedHashSet<>();
        }
    }

    /**
     * Décompresse une archive LHA ou ZIP dans {@code storage} et la note comme faite.
     *
     * @param name nom de l'archive (son type vient de son contenu, le nom sert au suivi)
     * @return nombre de fichiers écrits
     */
    public static int extract(String name, InputStream in, Path storage, PortConfig.FilesSpec spec) throws IOException {
        Files.createDirectories(storage);
        Path base = storage.toAbsolutePath().normalize();
        BufferedInputStream b = new BufferedInputStream(in, 1 << 16);
        b.mark(8);
        byte[] head = new byte[7];
        int got = 0;
        for (int r; got < head.length && (r = b.read(head, got, head.length - got)) > 0; ) {
            got += r;
        }
        b.reset();
        if (got < head.length) {
            throw new IOException("archive trop courte");
        }
        int written = 0;
        if (LhaArchive.isLha(head)) {
            LhaArchive a = new LhaArchive(b);
            for (LhaArchive.Entry e = a.next(); e != null; e = a.next()) {
                Path target = target(base, e.name(), spec);
                if (target != null) {
                    try (OutputStream out = output(target)) {
                        a.extract(out);
                    }
                    written++;
                }
            }
        } else if (head.length >= 4 && head[0] == 'P' && head[1] == 'K') {
            ZipInputStream z = new ZipInputStream(b);
            for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
                Path target = e.isDirectory() ? null : target(base, e.getName(), spec);
                if (target != null) {
                    try (OutputStream out = output(target)) {
                        byte[] buf = new byte[1 << 16];
                        for (int r; (r = z.read(buf)) > 0; ) {
                            out.write(buf, 0, r);
                        }
                    }
                    written++;
                }
            }
        } else {
            throw new IOException("ni archive LHA ni archive ZIP");
        }
        append(base.resolve(EXTRACTED), name);
        return written;
    }

    /** Fichier de destination, ou null s'il n'est pas à extraire ; refuse de sortir du dossier. */
    static Path target(Path base, String name, PortConfig.FilesSpec spec) throws IOException {
        String n = name.replace('\\', '/');
        if (n.endsWith("/") || !spec.extract().isEmpty() && spec.extract().stream().noneMatch(n::startsWith)) {
            return null;
        }
        Path t;
        try {
            t = base.resolve(n).normalize();
        } catch (java.nio.file.InvalidPathException e) {
            return null;                                   // nom Amiga impossible ici
        }
        if (!t.startsWith(base) || t.equals(base)) {
            throw new IOException("nom de fichier refusé : " + name);
        }
        return t;
    }

    private static void append(Path file, String line) throws IOException {
        Files.write(file, (line + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static OutputStream output(Path target) throws IOException {
        Files.createDirectories(target.getParent());
        return new BufferedOutputStream(Files.newOutputStream(target), 1 << 16);
    }
}
