package fr.eloane.kit.adf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lecture des fichiers qui contiennent des disquettes : {@code .adf}, {@code .adz} / {@code .adf.gz}
 * (ADF compressé gzip), {@code .ipf} (image SPS, décodée en ADF par {@link IpfImage}) et
 * {@code .zip} (une ou plusieurs disquettes). Le format est reconnu au contenu, pas à l'extension.
 *
 * <p>Un {@code .ipf} entièrement au format maison est accepté : il donne une disquette « pistes
 * seulement » ({@link Adf#tracksOnly()}). Dans un {@code .zip}, une entrée illisible n'empêche pas de
 * lire les autres ; la lecture n'échoue que si l'archive ne donne aucune disquette.
 */
public final class AdfImages {

    /** Extensions examinées lors d'une recherche de disquettes. */
    public static final List<String> EXTENSIONS = List.of(".adf", ".adz", ".gz", ".zip", ".ipf");

    /** Garde-fou contre les archives piégées : aucune disquette ne dépasse 2 Mo décompressée. */
    private static final int MAX_IMAGE = Adf.HD_SIZE + 64 * 1024;
    /** Une image IPF garde le flux MFM et ses blancs : plus grosse qu'un ADF (environ 1 Mo en DD). */
    private static final int MAX_IPF = 8 * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 256;

    private AdfImages() {
    }

    /** Vrai si le nom de fichier a une extension de disquette. */
    public static boolean isCandidate(Path file) {
        return isCandidateName(file.getFileName().toString());
    }

    /** Vrai si le nom a une extension de disquette. */
    public static boolean isCandidateName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return EXTENSIONS.stream().anyMatch(n::endsWith);
    }

    /**
     * Toutes les disquettes contenues dans un fichier. Les entrées illisibles d'un {@code .zip} sont
     * ignorées ; {@link #read(Path, List)} les signale.
     */
    public static List<Adf> read(Path file) throws IOException {
        return read(file, new ArrayList<>());
    }

    /**
     * Toutes les disquettes contenues dans un fichier.
     *
     * @param problems reçoit un message par entrée illisible d'un {@code .zip} dont d'autres entrées
     *                 ont été lues
     * @throws IOException si le fichier est illisible, ou si aucune entrée de l'archive ne l'est
     */
    public static List<Adf> read(Path file, List<String> problems) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return read(file.getFileName().toString(), in, problems);
        }
    }

    /**
     * Toutes les disquettes contenues dans un flux (fichier, ressource, document Android...). Les
     * entrées illisibles d'un {@code .zip} sont ignorées ; {@link #read(String, InputStream, List)}
     * les signale.
     */
    public static List<Adf> read(String name, InputStream in) throws IOException {
        return read(name, in, new ArrayList<>());
    }

    /** Comme {@link #read(Path, List)}, pour un flux. */
    public static List<Adf> read(String name, InputStream in, List<String> problems) throws IOException {
        return decode(name, readLimited(in, 64L * 1024 * 1024, name), 0, problems);
    }

    private static List<Adf> decode(String name, byte[] data, int depth, List<String> problems) throws IOException {
        if (depth > 2) {
            throw new AdfFormatException(name + " : archives imbriquées trop profondément");
        }
        List<Adf> out = new ArrayList<>();
        if (data.length >= 2 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b) {
            try (InputStream gz = new GZIPInputStream(new ByteArrayInputStream(data))) {
                out.addAll(decode(stripGz(name), readLimited(gz, MAX_IMAGE, name), depth + 1, problems));
            }
        } else if (data.length >= 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4) {
            out.addAll(decodeZip(name, data, depth, problems));
        } else if (IpfImage.isIpf(data)) {
            out.add(IpfImage.decodeToAdf(name, data));
        } else {
            out.add(Adf.of(name, data));
        }
        return out;
    }

    /** Les disquettes d'un {@code .zip} ; les entrées refusées vont dans {@code problems}. */
    private static List<Adf> decodeZip(String name, byte[] data, int depth, List<String> problems) throws IOException {
        List<Adf> out = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        int n = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (++n > MAX_ZIP_ENTRIES) {
                    refused.add(name + " : trop d'entrées dans l'archive, la suite n'est pas lue");
                    break;
                }
                String entryName = e.getName();
                int slash = entryName.lastIndexOf('/');
                String shortName = slash >= 0 ? entryName.substring(slash + 1) : entryName;
                if (e.isDirectory() || shortName.isEmpty() || !isCandidateName(sanitize(shortName))) {
                    continue;
                }
                int max = shortName.toLowerCase(Locale.ROOT).endsWith(".ipf") ? MAX_IPF : MAX_IMAGE;
                byte[] content;
                try {
                    content = readLimited(zip, max, entryName);
                } catch (AdfFormatException ex) { // trop volumineuse : l'entrée suivante reste lisible
                    refused.add(name + " : " + ex.getMessage());
                    continue;
                }
                try {
                    out.addAll(decode(shortName, content, depth + 1, refused));
                } catch (IOException | RuntimeException ex) {
                    refused.add(name + " : " + ex.getMessage());
                }
            }
        } catch (IOException | RuntimeException ex) {
            // Flux compressé abîmé : on ne sait plus où commence l'entrée suivante.
            refused.add(name + " : archive abîmée, la suite n'est pas lue (" + ex.getMessage() + ")");
        }
        if (out.isEmpty() && !refused.isEmpty()) {
            throw new AdfFormatException(String.join(" ; ", refused));
        }
        problems.addAll(refused);
        return out;
    }

    private static String sanitize(String n) {
        return n.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private static String stripGz(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".adz")) {
            return name.substring(0, name.length() - 4) + ".adf";
        }
        if (lower.endsWith(".gz")) {
            return name.substring(0, name.length() - 3);
        }
        return name;
    }

    private static byte[] readLimited(InputStream in, long max, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Adf.DD_SIZE);
        byte[] buf = new byte[64 * 1024];
        long total = 0;
        for (int r; (r = in.read(buf)) > 0; ) {
            total += r;
            if (total > max) {
                throw new AdfFormatException(name + " : trop volumineux pour une disquette");
            }
            out.write(buf, 0, r);
        }
        return out.toByteArray();
    }
}
