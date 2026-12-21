package fr.eloane.kit.adf;

import fr.eloane.kit.amiga.pack.Rnc;

import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Disquettes sans AmigaDOS dont le répertoire porte la signature {@code "Sensi disk"}.
 *
 * <ul>
 *   <li>Répertoire au bloc 22 (octet {@code $2C00}) : en-tête {@code "Sensi disk"} (32 octets),
 *       puis des entrées de 32 octets jusqu'à la fin de la piste 2, la première au nom vide
 *       terminant la liste.</li>
 *   <li>Entrée : {@code +0} nom (16 octets, terminé par 0), {@code +16} u32 et {@code +20} six
 *       octets sans usage établi, {@code +26} piste (cylindre × 2 + tête), {@code +27} secteur
 *       (11 par piste), {@code +28} u32 taille sur la disquette.</li>
 *   <li>Fichier : chaîne de secteurs, chacun portant 510 octets de données puis la piste et le
 *       secteur du suivant.</li>
 * </ul>
 *
 * <p>Les noms sont comparés sans tenir compte de la casse. {@link #read(String)} décompresse les
 * fichiers RNC ({@link Rnc}), qui sont la majorité ; {@link #readRaw(String)} rend les octets tels
 * qu'ils sont sur la disquette.
 */
public final class SensiDisk {

    /** En-tête du répertoire. */
    public static final String MAGIC = "Sensi disk";
    /** Position du répertoire dans l'image. */
    public static final int DIRECTORY = 0x2C00;
    private static final int SECTOR = 512;
    private static final int PER_TRACK = 11;
    private static final int DATA = SECTOR - 2;

    /**
     * Fichier du répertoire.
     *
     * @param name   nom tel qu'il est écrit sur la disquette
     * @param track  piste du premier secteur (cylindre × 2 + tête)
     * @param sector secteur du premier secteur dans sa piste
     * @param size   taille sur la disquette, en octets
     */
    public record Entry(String name, int track, int sector, int size) {
    }

    private final Adf adf;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    private SensiDisk(Adf adf) {
        this.adf = adf;
        byte[] dir = adf.sectors(DIRECTORY / SECTOR, PER_TRACK);
        for (int o = 32; o + 32 <= dir.length; o += 32) {
            int end = o;
            while (end < o + 16 && dir[end] != 0) {
                end++;
            }
            if (end == o) {
                break;
            }
            String name = new String(dir, o, end - o, StandardCharsets.ISO_8859_1);
            entries.putIfAbsent(key(name), new Entry(name, dir[o + 26] & 0xFF, dir[o + 27] & 0xFF, u32(dir, o + 28)));
        }
    }

    /** Vrai si l'image porte le répertoire {@code "Sensi disk"}. */
    public static boolean is(Adf adf) {
        if (adf.blockCount() <= DIRECTORY / SECTOR) {
            return false;
        }
        byte[] b = adf.block(DIRECTORY / SECTOR);
        return new String(b, 0, MAGIC.length(), StandardCharsets.ISO_8859_1).equals(MAGIC);
    }

    /** Le répertoire de l'image, s'il porte cette signature. */
    public static Optional<SensiDisk> of(Adf adf) {
        return is(adf) ? Optional.of(new SensiDisk(adf)) : Optional.empty();
    }

    /** Les fichiers, dans l'ordre du répertoire. */
    public List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(entries.values()));
    }

    /** Le fichier de ce nom. */
    public Optional<Entry> find(String name) {
        return Optional.ofNullable(entries.get(key(name)));
    }

    /** Vrai si le répertoire contient ce fichier. */
    public boolean exists(String name) {
        return entries.containsKey(key(name));
    }

    /**
     * Octets du fichier tels qu'ils sont sur la disquette.
     *
     * @throws NoSuchFileException si le fichier n'existe pas
     * @throws AdfFormatException  si la chaîne de secteurs sort de l'image
     */
    public byte[] readRaw(String name) throws NoSuchFileException, AdfFormatException {
        return read(find(name).orElseThrow(() -> new NoSuchFileException(name)));
    }

    /**
     * Contenu du fichier, décompressé s'il est au format RNC.
     *
     * @throws NoSuchFileException si le fichier n'existe pas
     * @throws AdfFormatException  si la chaîne de secteurs sort de l'image
     */
    public byte[] read(String name) throws NoSuchFileException, AdfFormatException {
        byte[] d = readRaw(name);
        return Rnc.is(d) ? Rnc.unpack(d) : d;
    }

    /** Octets d'un fichier tels qu'ils sont sur la disquette. */
    public byte[] read(Entry e) throws AdfFormatException {
        byte[] out = new byte[e.size()];
        int track = e.track();
        int sector = e.sector();
        for (int done = 0; done < out.length; ) {
            int block = track * PER_TRACK + sector;
            if (sector >= PER_TRACK || block >= adf.blockCount()) {
                throw new AdfFormatException(e.name() + " : chaîne de secteurs rompue (piste " + track + ", secteur " + sector + ")");
            }
            byte[] b = adf.block(block);
            int n = Math.min(DATA, out.length - done);
            System.arraycopy(b, 0, out, done, n);
            done += n;
            track = b[DATA] & 0xFF;
            sector = b[DATA + 1] & 0xFF;
        }
        return out;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static int u32(byte[] b, int o) {
        return (b[o] & 0xFF) << 24 | (b[o + 1] & 0xFF) << 16 | (b[o + 2] & 0xFF) << 8 | (b[o + 3] & 0xFF);
    }
}
