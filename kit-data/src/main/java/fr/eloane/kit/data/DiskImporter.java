package fr.eloane.kit.data;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfImages;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Copie dans le dossier de stockage les disquettes choisies par l'utilisateur. Chaque fichier
 * est d'abord lu et validé ; les archives ({@code .zip}, {@code .adz}) sont décompressées et
 * rangées en {@code .adf}. Une image IPF est rangée telle quelle en {@code .ipf}, pour garder les
 * pistes au format maison que l'ADF décodé n'a pas, y compris si aucune piste n'est au format
 * AmigaDOS ({@link Adf#tracksOnly()}). Une image déjà présente (même {@link Adf#sha256()}) n'est pas
 * recopiée, sauf un IPF dont seul l'ADF était là : il apporte son numéro SPS et ses pistes.
 */
public final class DiskImporter {

    /**
     * Bilan d'un import.
     *
     * @param written  fichiers créés dans le dossier de stockage
     * @param skipped  images ignorées car déjà présentes
     * @param problems fichiers refusés, avec la raison
     */
    public record Result(List<Path> written, int skipped, List<String> problems) {

        public Result {
            written = List.copyOf(written);
            problems = List.copyOf(problems);
        }
    }

    private final Path storage;
    /** Format {@code "files"} : archives et dossiers plutôt que disquettes ; null sinon. */
    private final PortConfig.FilesSpec files;

    public DiskImporter(Path storage) {
        this.storage = storage;
        this.files = null;
    }

    /**
     * Import selon le format du portage : pour le format {@code "files"}, les archives LHA ou ZIP
     * sont décompressées et un dossier déjà installé est retenu tel quel (voir {@link GameFiles}).
     */
    public DiskImporter(Path storage, PortConfig config) {
        this.storage = storage;
        this.files = config.data().usesFiles() ? config.data().files().orElse(null) : null;
    }

    /** Importe des fichiers du disque. */
    public Result importFiles(Collection<Path> files, Progress progress) {
        if (this.files != null) {
            return importGameFiles(files, progress);
        }
        List<Path> written = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int skipped = 0;
        Set<String> present;
        try {
            Files.createDirectories(storage);
            present = existingHashes();
        } catch (IOException e) {
            return new Result(List.of(), 0, List.of(storage + " : " + e.getMessage()));
        }
        int i = 0;
        for (Path f : files) {
            progress.update((double) i++ / Math.max(1, files.size()), f.getFileName().toString());
            try {
                List<Adf> images = AdfImages.read(f, problems);
                if (images.isEmpty()) {
                    problems.add(f.getFileName() + " : aucune disquette dans ce fichier");
                }
                for (Adf adf : images) {
                    if (DiskScanner.addNew(present, adf)) {
                        written.add(write(adf));
                    } else {
                        skipped++;
                    }
                }
            } catch (IOException | RuntimeException e) {
                problems.add(f.getFileName() + " : " + e.getMessage());
            }
        }
        progress.update(1, "");
        return new Result(written, skipped, problems);
    }

    /** Importe un flux (document choisi sur Android, par exemple). */
    public Result importStream(String name, InputStream in) {
        if (files != null) {
            try {
                GameFiles.extract(name, in, storage, files);
                return new Result(List.of(storage.resolve(name)), 0, List.of());
            } catch (IOException | RuntimeException e) {
                return new Result(List.of(), 0, List.of(name + " : " + e.getMessage()));
            }
        }
        List<Path> written = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int skipped = 0;
        try {
            Files.createDirectories(storage);
            Set<String> present = existingHashes();
            for (Adf adf : AdfImages.read(name, in, problems)) {
                if (DiskScanner.addNew(present, adf)) {
                    written.add(write(adf));
                } else {
                    skipped++;
                }
            }
        } catch (IOException | RuntimeException e) {
            problems.add(name + " : " + e.getMessage());
        }
        return new Result(written, skipped, problems);
    }

    /** Format {@code "files"} : archives décompressées, dossiers retenus. */
    private Result importGameFiles(Collection<Path> paths, Progress progress) {
        List<Path> written = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int i = 0;
        for (Path p : paths) {
            progress.update((double) i++ / Math.max(1, paths.size()), p.getFileName().toString());
            try {
                if (Files.isDirectory(p)) {
                    if (GameFiles.link(storage, p, files)) {
                        written.add(p);
                    } else {
                        problems.add(p.getFileName() + " : les fichiers du jeu n'y sont pas");
                    }
                } else if (GameFiles.isArchive(p)) {
                    GameFiles.extract(p, storage, files);
                    written.add(p);
                } else {
                    problems.add(p.getFileName() + " : ni archive (.lha, .zip), ni image de CD (.iso, .bin), ni dossier");
                }
            } catch (IOException | RuntimeException e) {
                problems.add(p.getFileName() + " : " + e.getMessage());
            }
        }
        progress.update(1, "");
        return new Result(written, 0, problems);
    }

    private Path write(Adf adf) throws IOException {
        String base = adf.name().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        String lower = base.toLowerCase(Locale.ROOT);
        for (String ext : AdfImages.EXTENSIONS) {
            if (lower.endsWith(ext)) {
                base = base.substring(0, base.length() - ext.length());
                break;
            }
        }
        if (base.isEmpty()) {
            base = "disk";
        }
        // une image IPF garde ses pistes au format maison : rangée telle quelle
        String ext = adf.ipf().isPresent() ? ".ipf" : ".adf";
        Path target = storage.resolve(base + ext);
        for (int n = 2; Files.exists(target); n++) {
            target = storage.resolve(base + " (" + n + ")" + ext);
        }
        Path tmp = Files.createTempFile(storage, ".import-", ".tmp");
        try {
            Files.write(tmp, adf.ipf().isPresent() ? adf.ipf().get().bytes() : adf.image());
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return target;
    }

    private Set<String> existingHashes() throws IOException {
        Set<String> out = new HashSet<>();
        try (Stream<Path> s = Files.list(storage)) {
            for (Path p : s.filter(Files::isRegularFile).filter(AdfImages::isCandidate).collect(Collectors.toList())) {
                try {
                    for (Adf adf : AdfImages.read(p)) {
                        DiskScanner.addNew(out, adf);
                    }
                } catch (IOException | RuntimeException e) {
                    // fichier illisible déjà présent : sans importance pour l'import
                }
            }
        }
        return out;
    }
}
