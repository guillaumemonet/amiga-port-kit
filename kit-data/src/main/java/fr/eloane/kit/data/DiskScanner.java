package fr.eloane.kit.data;

import fr.eloane.kit.adf.Adf;
import fr.eloane.kit.adf.AdfImages;
import fr.eloane.kit.adf.IpfImage;
import fr.eloane.kit.adf.SensiDisk;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cherche les disquettes d'un portage dans ses dossiers et les identifie d'après
 * {@code config_adf.json}.
 *
 * <ul>
 *   <li>Avec une liste {@code data.disks}, chaque image est comparée aux critères (sha256, numéro
 *       SPS d'une image IPF, volume, amorce, fichiers présents sur le volume AmigaDOS ou dans le répertoire d'une disquette
 *       « Sensi disk », {@link SensiDisk}) ; la recherche s'arrête dès que toutes les disquettes sont
 *       trouvées.</li>
 *   <li>Sans liste, toutes les images valides du premier dossier qui en contient sont retenues,
 *       dans l'ordre des noms de fichiers.</li>
 * </ul>
 *
 * Les doublons (même image dans un .adf et un .zip, par exemple) ne comptent qu'une fois.
 */
public final class DiskScanner {

    private final PortConfig config;
    private final DataDirs dirs;

    public DiskScanner(PortConfig config, DataDirs dirs) {
        this.config = config;
        this.dirs = dirs;
    }

    /** Lance la recherche. Ne lève pas d'exception : les fichiers illisibles sont signalés dans le résultat. */
    public ScanResult scan(Progress progress) {
        PortConfig.Data data = config.data();
        if (data.usesFiles()) {
            return scanFiles(data, progress);
        }
        if (!data.usesDisks()) {
            progress.update(1, "");
            return new ScanResult(DiskSet.empty(), List.of(), true, List.of(), List.of());
        }

        progress.update(0, "");
        List<Path> searched = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Map<Path, List<Path>> byDir = new LinkedHashMap<>();
        long total = 0;
        for (Path dir : dirs.search()) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            searched.add(dir);
            List<Path> files = candidates(dir, problems);
            byDir.put(dir, files);
            for (Path f : files) {
                total += size(f);
            }
        }

        List<PortConfig.DiskSpec> specs = data.disks();
        boolean anyMode = specs.isEmpty();
        Map<PortConfig.DiskSpec, DiskSet.Disk> assigned = new LinkedHashMap<>();
        List<DiskSet.Disk> anyDisks = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        long done = 0;

        scan:
        for (Map.Entry<Path, List<Path>> e : byDir.entrySet()) {
            for (Path file : e.getValue()) {
                progress.update(fraction(done, total), file.getFileName().toString());
                List<Adf> images;
                try {
                    images = AdfImages.read(file, problems);
                } catch (IOException | RuntimeException ex) {
                    problems.add(file + " : " + ex.getMessage());
                    images = List.of();
                }
                done += size(file);
                for (Adf adf : images) {
                    boolean newImage = !seen.contains(adf.sha256());
                    if (!addNew(seen, adf) || (anyMode && !newImage)) {
                        continue;
                    }
                    if (anyMode) {
                        int n = anyDisks.size() + 1;
                        PortConfig.DiskSpec spec = new PortConfig.DiskSpec("disk" + n, "Disk " + n, List.of(),
                                Optional.empty(), Optional.empty(), List.of(), false);
                        anyDisks.add(new DiskSet.Disk(spec, adf, file));
                    } else {
                        // IPF d'une image déjà vue en ADF : elle n'apporte que son numéro SPS.
                        List<PortConfig.DiskSpec> candidates = newImage ? specs
                                : specs.stream().filter(PortConfig.DiskSpec::hasSpsCriteria).collect(Collectors.toList());
                        match(adf, candidates, assigned).ifPresent(spec -> assigned.put(spec, new DiskSet.Disk(spec, adf, file)));
                        if (assigned.size() == specs.size()) {
                            break scan;
                        }
                    }
                }
            }
            if (anyMode && !anyDisks.isEmpty()) {
                break;
            }
        }

        List<DiskSet.Disk> found = new ArrayList<>();
        List<PortConfig.DiskSpec> missing = new ArrayList<>();
        if (anyMode) {
            found.addAll(anyDisks);
        } else {
            for (PortConfig.DiskSpec spec : specs) {
                DiskSet.Disk d = assigned.get(spec);
                if (d != null) {
                    found.add(d);
                } else if (!spec.optional()) {
                    missing.add(spec);
                }
            }
        }
        boolean complete = !data.required() || (anyMode ? !found.isEmpty() : missing.isEmpty());
        progress.update(1, "");
        return new ScanResult(new DiskSet(found), missing, complete, searched, problems);
    }

    /**
     * Format {@code "files"} : cherche le dossier des données ; sinon décompresse dans le dossier
     * de stockage les archives pas encore traitées que l'utilisateur a déposées dans un dossier
     * de recherche, puis cherche à nouveau.
     */
    private ScanResult scanFiles(PortConfig.Data data, Progress progress) {
        PortConfig.FilesSpec spec = data.files().orElseThrow();
        progress.update(0, "");
        List<Path> searched = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (Path dir : GameFiles.searchDirs(dirs)) {
            if (Files.isDirectory(dir)) {
                searched.add(dir);
                Optional<Path> root = GameFiles.locate(dir, spec);
                if (root.isPresent()) {
                    progress.update(1, "");
                    return new ScanResult(DiskSet.files(root.get()), List.of(), true, searched, problems);
                }
            }
        }
        Set<String> done = GameFiles.extracted(dirs.storage());
        List<Path> archives = new ArrayList<>();
        for (Path dir : searched) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(Files::isRegularFile).filter(GameFiles::isArchive)
                        .filter(p -> !done.contains(p.getFileName().toString()))
                        .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT)))
                        .forEach(archives::add);
            } catch (IOException e) {
                problems.add(dir + " : " + e.getMessage());
            }
        }
        for (int i = 0; i < archives.size(); i++) {
            Path a = archives.get(i);
            progress.update((double) i / archives.size(), a.getFileName().toString());
            try {
                GameFiles.extract(a, dirs.storage(), spec);
            } catch (IOException | RuntimeException e) {
                problems.add(a.getFileName() + " : " + e.getMessage());
            }
        }
        progress.update(1, "");
        Optional<Path> root = archives.isEmpty() ? Optional.empty() : GameFiles.locate(dirs.storage(), spec);
        return root.map(r -> new ScanResult(DiskSet.files(r), List.of(), true, searched, problems))
                .orElseGet(() -> new ScanResult(DiskSet.empty(), List.of(), !data.required(), searched, problems));
    }

    /**
     * Note une image dans {@code seen} et dit si elle est nouvelle. L'identité est
     * {@link Adf#sha256()} ; une image IPF est aussi nouvelle si seul un ADF de même contenu, ou l'IPF
     * d'une autre disquette SPS, a été vu : son numéro SPS et ses pistes au format maison n'y sont pas.
     */
    static boolean addNew(Set<String> seen, Adf adf) {
        boolean added = seen.add(adf.sha256());
        if (adf.ipf().isPresent()) {
            IpfImage ipf = adf.ipf().get();
            added |= seen.add("ipf:" + ipf.release() + ":" + ipf.revision() + ":" + ipf.diskNumber() + ":" + adf.sha256());
        }
        return added;
    }

    /** La disquette attendue à laquelle une image correspond, parmi celles pas encore trouvées. */
    static Optional<PortConfig.DiskSpec> match(Adf adf, List<PortConfig.DiskSpec> specs,
                                               Map<PortConfig.DiskSpec, ?> assigned) {
        for (PortConfig.DiskSpec spec : specs) {
            if (!assigned.containsKey(spec) && spec.hasCriteria() && matches(adf, spec)) {
                return Optional.of(spec);
            }
        }
        // Image qui ne correspond à aucun critère : elle occupe la première place sans critère.
        for (PortConfig.DiskSpec spec : specs) {
            if (!assigned.containsKey(spec) && !spec.hasCriteria()) {
                boolean claimedElsewhere = specs.stream().anyMatch(s -> s.hasCriteria() && matches(adf, s));
                if (!claimedElsewhere) {
                    return Optional.of(spec);
                }
            }
        }
        return Optional.empty();
    }

    /** Vrai si l'image remplit tous les critères renseignés de la disquette attendue. */
    public static boolean matches(Adf adf, PortConfig.DiskSpec spec) {
        if (!spec.sha256().isEmpty() && !spec.sha256().contains(adf.sha256())) {
            return false;
        }
        if (spec.hasSpsCriteria()) { // un ADF ordinaire n'a pas de numéro SPS
            if (!adf.ipf().isPresent()) {
                return false;
            }
            IpfImage ipf = adf.ipf().get();
            if ((!spec.sps().isEmpty() && !spec.sps().contains(ipf.release()))
                    || (spec.spsDisk().isPresent() && spec.spsDisk().get() != ipf.diskNumber())) {
                return false;
            }
        }
        if (spec.volume().isPresent()
                && !adf.volumeName().map(v -> v.trim().equalsIgnoreCase(spec.volume().get().trim())).orElse(false)) {
            return false;
        }
        if (spec.bootId().isPresent() && !adf.bootId().startsWith(spec.bootId().get())) {
            return false;
        }
        if (!spec.files().isEmpty()) {
            Optional<SensiDisk> sensi = SensiDisk.of(adf);
            for (String f : spec.files()) {
                if (!exists(adf, sensi, f)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Fichier présent sur le volume AmigaDOS ou, à défaut, dans le répertoire « Sensi disk » ({@link SensiDisk}). */
    private static boolean exists(Adf adf, Optional<SensiDisk> sensi, String file) {
        try {
            if (adf.hasFileSystem() && adf.exists(file)) {
                return true;
            }
        } catch (IOException e) {
            // volume illisible : on regarde le répertoire « Sensi disk »
        }
        return sensi.map(d -> d.exists(file)).orElse(false);
    }

    private static List<Path> candidates(Path dir, List<String> problems) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile).filter(AdfImages::isCandidate)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(java.util.Locale.ROOT)))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            problems.add(dir + " : " + e.getMessage());
            return List.of();
        }
    }

    private static long size(Path f) {
        try {
            return Files.size(f);
        } catch (IOException e) {
            return 0;
        }
    }

    private static double fraction(long done, long total) {
        return total <= 0 ? 0 : Math.min(1, (double) done / total);
    }
}
