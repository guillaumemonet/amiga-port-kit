package fr.eloane.kit.amiga.pack;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Non-régression sur de VRAIS fichiers de jeux (jamais versionnés) : chaque cas du corpus a été
 * décodé par les anciens dépackers des portages, et sa sortie est connue par son SHA-256. Le kit
 * doit rendre exactement les mêmes octets. Un cas noté {@code ERREUR} (bloc illisible pour le jeu
 * lui-même, ou fausse signature) doit être refusé par une {@link DepackException}.
 *
 * <p>Lancement : {@code ./gradlew :kit-amiga:test -Dkit.depack.corpus=<dossier>} ; le dossier
 * contient {@code manifest.tsv} et les entrées {@code <sha>.bin}. Rapport détaillé dans
 * {@code kit-amiga/build/depack-corpus.txt}. Sans la propriété, le test est sauté. Les entrées
 * LHA sont vérifiées par {@code LhaCorpusTest} de kit-adf. Voir docs/depack.md.
 */
class CorpusTest {

    @Test
    void theKitGivesTheSameBytesAsTheOldPortDepackers() throws IOException {
        String dir = System.getProperty("kit.depack.corpus");
        assumeTrue(dir != null, "corpus absent : -Dkit.depack.corpus=<dossier>");
        Path root = Path.of(dir);
        Map<String, long[]> stats = new TreeMap<>();       // format -> {cas, échecs, nanos}
        List<String> failures = new ArrayList<>();
        for (String line : Files.readAllLines(root.resolve("manifest.tsv"))) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            String[] f = line.split("\t", -1);
            String format = f[0];
            if (format.equals("LHA")) {
                continue;
            }
            byte[] in = Files.readAllBytes(root.resolve(f[1]));
            long[] s = stats.computeIfAbsent(format, k -> new long[3]);
            s[0]++;
            long t = System.nanoTime();
            String got;
            try {
                got = sha(decode(format, param(f[2]), in));
            } catch (DepackException e) {
                got = f[3].equals("ERREUR") ? "ERREUR" : "ERREUR " + e;  // « ERREUR » attendu : bloc à refuser
            } catch (RuntimeException e) {
                got = "EXCEPTION NON PRÉVUE " + e;
            }
            s[2] += System.nanoTime() - t;
            if (!got.equals(f[3])) {
                s[1]++;
                failures.add(format + " " + f[5] + " " + f[6] + " : " + (got.startsWith("ERR") ? got : "octets différents"));
            }
        }
        StringBuilder report = new StringBuilder();
        stats.forEach((k, v) -> report.append(String.format("%-8s %5d cas  %3d échecs  %8.1f ms%n", k, v[0], v[1], v[2] / 1e6)));
        failures.forEach(x -> report.append("  ").append(x).append('\n'));
        Files.createDirectories(Path.of("build"));
        Files.writeString(Path.of("build", "depack-corpus.txt"), report);
        System.out.print(report);
        assertTrue(failures.isEmpty(), failures.size() + " écarts :\n" + report);
    }

    static byte[] decode(String format, Map<String, String> p, byte[] in) {
        return switch (format) {
            case "RNC1", "RNC2" -> Rnc.unpack(in, 0, Integer.parseInt(p.getOrDefault("key", "0")));
            case "PP20" -> PowerPacker.unpack(in);
            case "PPBLOCK" -> PowerPacker.unpackBlock(in, 0);
            case "IMP" -> Imploder.unpack(in);
            case "CRM", "CRM2" -> CrunchMania.unpack(in);
            // en-tête Crunch-Mania sous une autre signature
            case "CRM2ALT" -> CrunchMania.decode(in, CrunchMania.HEADER, in.length, Bytes.s32(in, 6), true);
            case "SB" -> SbPack.unpack(in);
            case "TPWM" -> Tpwm.unpack(in);
            case "BK" -> ByteKiller.unpack(in);
            case "BKT" -> ByteKiller.unpackTrailer(in);
            case "S4RAW" -> StoneCracker.decode(in, 0, in.length - 6, Integer.parseInt(p.get("size")), true);
            case "S404EXE" -> StoneCracker.unpackExeStream(in);
            case "S404IMG" -> {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                StoneCracker.unpackExe(in).hunks().forEach(o::writeBytes);
                yield o.toByteArray();
            }
            default -> throw new IllegalArgumentException("format de corpus inconnu : " + format);
        };
    }

    static Map<String, String> param(String s) {
        Map<String, String> m = new TreeMap<>();
        for (String kv : s.split(";")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                m.put(kv.substring(0, i), kv.substring(i + 1));
            }
        }
        return m;
    }

    static String sha(byte[] d) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
