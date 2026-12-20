package fr.eloane.kit.audio.formats;

import fr.eloane.kit.audio.Module;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Tracker Packer 3 (signature « CPLX_TP3 ») → module ProTracker « M.K. », écrit
 * d'après la disposition du format :
 *
 * <pre>
 * +0x00  "CPLX_TP3", +0x08 titre (20 octets)
 * +0x1C  WORD taille des fiches d'instruments (8 octets chacune)
 * +0x1E  fiches : BYTE finetune, BYTE volume, WORD longueur, WORD début de boucle,
 *        WORD longueur de boucle (en mots)
 *        WORD nombre de positions, puis un WORD par position = motif × 8
 *        table des pistes : 4 WORD par motif (depuis les données de notes)
 *        WORD taille des données de notes, les notes, puis les échantillons
 * </pre>
 *
 * <p>Une piste, une entrée par ligne : {@code 0xC0-0xFF} = {@code (0x100 - (b × 2 & 0xFF)) / 2}
 * lignes vides ; {@code 0x80-0xBF} = effet seul, commande {@code (b & 0x3F) / 2} et paramètre ;
 * {@code 0x00-0x7F} = note, puis instrument (4 bits hauts) et commande (4 bits bas), puis le
 * paramètre si la commande n'est pas nulle ; bit 6 de la note : note {@code 0x3F - (b & 0x3F)} et
 * instrument + 16.
 *
 * <p>Commandes : celles de ProTracker, sauf 8 = arpège, 5, 6, A = glissement de volume signé
 * (ajouté à chaque tick) et D = ligne en binaire.
 */
public final class TrackerPacker3 {

    public static final String MAGIC = "CPLX_TP3";

    private TrackerPacker3() {
    }

    public static boolean is(byte[] d) {
        return d.length >= 8 && MAGIC.equals(new String(d, 0, 8, StandardCharsets.ISO_8859_1));
    }

    /** Le module joué par le lecteur du kit. */
    public static Module module(byte[] data) throws IOException {
        return Module.read(toMod(data, null));
    }

    /** Le fichier MOD équivalent ; {@code title} null : celui du module. */
    public static byte[] toMod(byte[] d, String title) throws IOException {
        if (!is(d)) {
            throw new IOException("TP3 : signature CPLX_TP3 absente");
        }
        try {
            return convert(d, title);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("TP3 : fichier tronqué ou illisible", e);
        }
    }

    private static byte[] convert(byte[] d, String title) {
        if (title == null) {
            title = new String(d, 8, 20, StandardCharsets.ISO_8859_1).replace("\0", "");
        }
        int descBytes = ModWriter.u16(d, 0x1C), count = Math.min(31, descBytes / 8);
        int o = 0x1E + descBytes;
        int length = ModWriter.u16(d, o);
        o += 2;
        int[] order = new int[Math.min(128, length)];
        int maxPattern = 0;
        for (int i = 0; i < length; i++) {
            int p = ModWriter.u16(d, o + 2 * i);
            maxPattern = Math.max(maxPattern, p);
            if (i < order.length) {
                order[i] = p / 8;
            }
        }
        int tracks = o + 2 * length;
        int notesSize = ModWriter.u16(d, tracks + 8 + maxPattern);
        int notes = tracks + 8 + maxPattern + 2;
        int samples = notes + notesSize;

        ModWriter out = new ModWriter(title);
        int sampleBytes = 0;
        for (int i = 0; i < count; i++) {
            int a = 0x1E + 8 * i;
            int len = ModWriter.u16(d, a + 2), loopStart = ModWriter.u16(d, a + 4), loopLen = ModWriter.u16(d, a + 6);
            boolean loops = loopLen > 1;
            out.sample(len, ModWriter.u8(d, a) & 0xF, Math.min(64, ModWriter.u8(d, a + 1)),
                    loops ? loopStart : 0, loops ? loopLen : 1);
            sampleBytes += len * 2;
        }
        out.order(order);
        int[][] cells = new int[64 * 4][];
        for (int p = 0; p <= maxPattern / 8; p++) {
            for (int c = 0; c < 4; c++) {
                int ptr = notes + (short) ModWriter.u16(d, tracks + p * 8 + 2 * c);
                track(d, ptr, cells, c);
            }
            for (int[] cell : cells) {
                out.cell(cell[0], cell[1], cell[2]);
            }
        }
        out.bytes(d, samples, Math.min(sampleBytes, d.length - samples));
        return out.toByteArray();
    }

    private static void track(byte[] d, int ptr, int[][] cells, int c) {
        int row = 0;
        while (row < 64) {
            int b0 = ModWriter.u8(d, ptr++);
            if ((b0 & 0x80) != 0) {
                if ((b0 & 0x40) != 0) {
                    int empty = (0x100 - (b0 * 2 & 0xFF)) / 2;
                    for (int k = 0; k < empty && row < 64; k++) {
                        cells[row++ * 4 + c] = new int[3];
                    }
                } else {
                    cells[row++ * 4 + c] = new int[]{0, 0, effect((b0 & 0x3F) >> 1, ModWriter.u8(d, ptr++))};
                }
                continue;
            }
            int b1 = ModWriter.u8(d, ptr++);
            int cmd = b1 & 0xF;
            int param = cmd != 0 ? ModWriter.u8(d, ptr++) : 0;
            int note = b0, inst = b1 >> 4;
            if ((b0 & 0x40) != 0) {
                note = 0x3F - (b0 & 0x3F);
                inst += 16;
            }
            int period = note >= 1 && note <= 36 ? ModWriter.PERIODS[note - 1] : 0;
            cells[row++ * 4 + c] = new int[]{period, inst, effect(cmd, param)};
        }
    }

    /** Commande TP3 → effet ProTracker sur 12 bits. */
    private static int effect(int cmd, int param) {
        return switch (cmd) {
            case 0 -> 0;
            case 8 -> param;                                          // arpège 0xy
            case 5, 6, 0xA -> cmd << 8 | ModWriter.signedSlide(param);
            case 0xD -> 0xD00 | (param / 10) << 4 | (param % 10);    // ligne en décimal codé
            default -> cmd << 8 | param;
        };
    }
}
