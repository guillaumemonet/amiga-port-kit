package fr.eloane.kit.audio.formats;

import fr.eloane.kit.audio.Module;

import java.io.IOException;

/**
 * NoisePacker 3 → module ProTracker « M.K. ».
 *
 * <p>Disposition : 4 mots (taille de l'en-tête des instruments + 12, taille de la liste des
 * positions, de la table des pistes, des données de pistes), 16 octets par instrument (finetune,
 * volume, adresse, longueur en mots, adresse de boucle, longueur de boucle, début de boucle), un
 * mot (nombre de positions × 2) et un mot inutilisé, les positions ({@code motif × 8}), la table
 * des pistes (4 mots par motif, voie 4 d'abord), les pistes puis les échantillons.
 *
 * <p>Pistes : un octet {@code ≥ 0x80} saute {@code 0x100 - octet} lignes ; sinon 3 octets (note
 * et instrument, instrument et commande, paramètre). Commandes : 8 → 0 (arpège), 7 → A (volume),
 * et les glissements 5, 6, 7 ont un paramètre signé.
 */
public final class NoisePacker {

    private NoisePacker() {
    }

    /** Le module joué par le lecteur du kit. */
    public static Module module(byte[] data) throws IOException {
        return Module.read(toMod(data, ""));
    }

    /** Le fichier MOD équivalent. */
    public static byte[] toMod(byte[] b, String title) throws IOException {
        try {
            return convert(b, title);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("NoisePacker : fichier tronqué ou illisible", e);
        }
    }

    private static int slide(int v) {
        return v >= 0x80 ? (0x100 - v) & 0x0f : (v << 4) & 0xf0;
    }

    private static byte[] convert(byte[] b, String title) {
        int h0 = ModWriter.u16(b, 0), h1 = ModWriter.u16(b, 2), h2 = ModWriter.u16(b, 4), h3 = ModWriter.u16(b, 6);
        int ns = (h0 - 12) / 16;
        int p = 8 + ns * 16 + 4;
        int[] pos = new int[h1 / 2];
        for (int i = 0; i < pos.length; i++) {
            pos[i] = ModWriter.u16(b, p + 2 * i) / 8;
        }
        p += h1;
        int[] tt = new int[h2 / 2];
        for (int i = 0; i < tt.length; i++) {
            tt[i] = ModWriter.u16(b, p + 2 * i);
        }
        p += h2;
        int td = p, tdEnd = Math.min(b.length, p + h3);
        int npat = h2 / 8;

        ModWriter out = new ModWriter(title);
        for (int i = 0; i < ns && i < 31; i++) {
            int s = 8 + 16 * i;
            out.sample(ModWriter.u16(b, s + 6), b[s] & 15, Math.min(b[s + 1] & 0xff, 64),
                    ModWriter.u16(b, s + 14), Math.max(ModWriter.u16(b, s + 12), 1));
        }
        out.order(pos);
        for (int pi = 0; pi < npat; pi++) {
            int[][][] ch = new int[4][][];
            for (int c = 0; c < 4; c++) {
                ch[c] = track(b, tdEnd, td + tt[pi * 4 + 3 - c]);
            }
            for (int r = 0; r < 64; r++) {
                for (int c = 0; c < 4; c++) {
                    int[] e = ch[c][r];
                    out.cell(e[0], e[1], e[2] << 8 | e[3]);
                }
            }
        }
        out.bytes(b, tdEnd, b.length - tdEnd);
        return out.toByteArray();
    }

    /** Une piste : 64 lignes de (période, instrument, commande, paramètre). */
    private static int[][] track(byte[] b, int end, int k) {
        int[][] rows = new int[64][4];
        int r = 0;
        while (r < 64 && k < end) {
            int c = b[k] & 0xff;
            if (c >= 0x80) {
                r += 0x100 - c;
                k++;
                continue;
            }
            int c2 = k + 1 < end ? b[k + 1] & 0xff : 0, c3 = k + 2 < end ? b[k + 2] & 0xff : 0;
            k += 3;
            int note = c >> 1, ins = ((c & 1) << 4) | (c2 >> 4), fx = c2 & 15, pr = c3;
            if (fx == 8) {
                fx = 0;
            } else if (fx == 7) {
                fx = 0xa;
                pr = slide(pr);
            } else if (fx == 5 || fx == 6) {
                pr = slide(pr);
            } else if (fx == 0) {
                pr = 0;
            }
            int per = note >= 1 && note <= 36 ? ModWriter.PERIODS[note - 1] : 0;
            rows[r] = new int[]{per, ins, fx, pr};
            r++;
        }
        return rows;
    }
}
