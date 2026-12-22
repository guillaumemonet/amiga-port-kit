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

    /** Toutes les disquettes contenues dans un fichier. */
    public static List<Adf> read(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return read(file.getFileName().toString(), in);
        }
    }

    /** Toutes les disquettes contenues dans un flux (fichier, ressource, document Android...). */
    public static List<Adf> read(String name, InputStream in) throws IOException {
        return decode(name, readLimited(in, 64L * 1024 * 1024, name), 0);
    }

    private static List<Adf> decode(String name, byte[] data, int depth) throws IOException {
        if (depth > 2) {
            throw new AdfFormatException(name + " : archives imbriquées trop profondément");
        }
        List<Adf> out = new ArrayList<>();
        if (data.length >= 2 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b) {
            try (InputStream gz = new GZIPInputStream(new ByteArrayInputStream(data))) {
                out.addAll(decode(stripGz(name), readLimited(gz, MAX_IMAGE, name), depth + 1));
            }
        } else if (data.length >= 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4) {
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
                ZipEntry e;
                int n = 0;
                while ((e = zip.getNextEntry()) != null) {
                    if (++n > MAX_ZIP_ENTRIES) {
                        throw new AdfFormatException(name + " : trop d'entrées dans l'archive");
                    }
                    String entryName = e.getName();
                    int slash = entryName.lastIndexOf('/');
                    String shortName = slash >= 0 ? entryName.substring(slash + 1) : entryName;
                    if (e.isDirectory() || shortName.isEmpty() || !isCandidateName(sanitize(shortName))) {
                        continue;
                    }
                    int max = shortName.toLowerCase(Locale.ROOT).endsWith(".ipf") ? MAX_IPF : MAX_IMAGE;
                    out.addAll(decode(shortName, readLimited(zip, max, entryName), depth + 1));
                }
            }
        } else if (IpfImage.isIpf(data)) {
            out.add(IpfImage.decodeToAdf(name, data));
        } else {
            out.add(Adf.of(name, data));
        }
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
