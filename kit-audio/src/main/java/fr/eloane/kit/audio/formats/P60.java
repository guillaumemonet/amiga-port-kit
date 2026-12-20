package fr.eloane.kit.audio.formats;

import fr.eloane.kit.audio.Module;

import java.io.IOException;
import java.util.Arrays;

/**
 * The Player 6.0A (Jarno Paananen) → module ProTracker « M.K. ». D'après le convertisseur de
 * Pro-Wizard repris par libxmp ({@code theplayer.c}, licence MIT, voir {@code THIRD-PARTY.md}).
 *
 * <p>Disposition : mot = début des échantillons, octet = nombre de motifs, octet = nombre
 * d'instruments (bit 7 : échantillons en delta ; bit 6 : échantillons empaquetés, non pris en
 * charge), 6 octets par instrument (longueur en mots, ou {@code 0xffff - k} = même échantillon que
 * l'instrument k ; finetune ; volume ; début de boucle en mots ou {@code 0xffff}), 4 mots par motif
 * (début de chaque piste), positions terminées par {@code 0xff}, puis les pistes : événements de 3
 * octets ; {@code c1 & 0x80} = événement suivi d'un octet de répétition ou de saut ;
 * {@code c1 == 0x80} = reprise de {@code c2 + 1} lignes lues {@code (c3 << 8) + c4} octets plus tôt.
 */
public final class P60 {

    private P60() {
    }

    /** Le module joué par le lecteur du kit. */
    public static Module module(byte[] data) throws IOException {
        return Module.read(toMod(data, ""));
    }

    /** Le fichier MOD équivalent. */
    public static byte[] toMod(byte[] d, String title) throws IOException {
        try {
            return convert(d, title);
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("P60A : fichier tronqué ou illisible", e);
        }
    }

    /** Range l'événement converti ; renvoie sa commande d'effet. */
    private static int put(byte[][][] pat, int k, int ch, int c1, int c2, int c3) {
        int n = c1 / 2;
        int p = n >= 1 && n <= 36 ? ModWriter.PERIODS[n - 1] : 0;
        int b = c2 & 15;
        if (b == 8) {
            c2 -= 8;
        }
        if ((b == 5 || b == 6 || b == 10) && c3 > 0x7f) {
            c3 = ((0x100 - c3) << 4) & 0xff;
        }
        pat[k][ch] = new byte[]{(byte) (((c1 << 4) & 0x10) | (p >> 8)), (byte) p, (byte) c2, (byte) c3};
        return b;
    }

    private static byte[] convert(byte[] d, String title) throws IOException {
        int sd = ModWriter.u16(d, 0), npat = ModWriter.u8(d, 2), nins = ModWriter.u8(d, 3);
        int p = 4;
        boolean delta = (nins & 0x80) != 0;
        if ((nins & 0x40) != 0) {
            throw new IOException("P60A : échantillons empaquetés, non pris en charge");
        }
        nins &= 0x3f;
        ModWriter out = new ModWriter(title);
        int[] isz = new int[31], ssz = new int[31], sad = new int[31];
        for (int i = 0; i < nins; i++) {
            int j = ModWriter.u16(d, p), ft = ModWriter.u8(d, p + 2), vol = ModWriter.u8(d, p + 3);
            int lp = ModWriter.u16(d, p + 4);
            p += 6;
            if (j > 0xff00) {
                int k = 0xffff - j;
                ssz[i] = ssz[k];
                isz[i] = isz[k];
                sad[i] = sad[k];
            } else {
                if (i > 0) {
                    sad[i] = sad[i - 1] + ssz[i - 1];
                }
                ssz[i] = j * 2;
                isz[i] = j;
            }
            int len = ssz[i] / 2;
            if (lp == 0xffff) {
                out.sample(isz[i], ft & 0x3f, vol, 0, 1);
            } else {
                if (len - lp < 0) {
                    throw new IOException("P60A : boucle au-delà de l'échantillon " + (i + 1));
                }
                out.sample(isz[i], ft & 0x3f, vol, lp, len - lp);
            }
        }
        int[][] taddr = new int[npat][4];
        for (int i = 0; i < npat; i++) {
            for (int ch = 0; ch < 4; ch++) {
                taddr[i][ch] = ModWriter.u16(d, p + 2 * ch);
            }
            p += 8;
        }
        int[] order = new int[128];
        int npt = 0;
        while (npt < 128 && (d[p] & 0xff) != 0xff) {
            order[npt++] = d[p++] & 0xff;
        }
        p++;
        int base = p;
        out.order(Arrays.copyOf(order, npt));

        for (int i = 0; i < npat; i++) {
            byte[][][] pat = new byte[64][4][];
            for (byte[][] row : pat) {
                for (int c = 0; c < 4; c++) {
                    row[c] = new byte[4];
                }
            }
            for (int ch = 0; ch < 4; ch++) {
                track(d, base + taddr[i][ch], pat, ch);
            }
            for (byte[][] row : pat) {
                for (byte[] e : row) {
                    out.bytes(e);
                }
            }
        }
        for (int i = 0; i < nins; i++) {
            int a = Math.min(d.length, sd + sad[i]), e = Math.min(d.length, sd + sad[i] + ssz[i]);
            byte[] s = Arrays.copyOfRange(d, a, Math.max(a, e));
            if (delta) {
                for (int j = 1; j < s.length; j++) {
                    s[j] = (byte) (s[j - 1] - s[j]);
                }
            }
            out.bytes(s);
        }
        return out.toByteArray();
    }

    private static void track(byte[] d, int q, byte[][][] pat, int ch) {
        int k = 0;
        while (k <= 63) {
            int c1 = d[q] & 0xff, c2 = d[q + 1] & 0xff, c3 = d[q + 2] & 0xff;
            q += 3;
            if ((c1 & 0x80) != 0 && c1 != 0x80) {
                int c4 = d[q++] & 0xff;
                c1 = 0xff - c1;
                int b = put(pat, k, ch, c1, c2, c3);
                if (b == 0xb || b == 0xd) {
                    return;
                }
                if (c4 < 0x80) {
                    k += c4 + 1;
                    continue;
                }
                for (int r = 0; r < 0x100 - c4; r++) {
                    k++;
                    if (k >= 64) {
                        break;
                    }
                    put(pat, k, ch, c1, c2, c3);
                }
                k++;
                continue;
            }
            if (c1 == 0x80) {
                int c4 = d[q++] & 0xff;
                int save = q, lines = c2;
                q -= (c3 << 8) + c4;
                int l = 0;
                boolean stop = false;
                while (l <= lines && k < 64) {
                    int a1 = d[q] & 0xff, a2 = d[q + 1] & 0xff, a3 = d[q + 2] & 0xff;
                    q += 3;
                    if ((a1 & 0x80) != 0 && a1 != 0x80) {
                        int a4 = d[q++] & 0xff;
                        a1 = 0xff - a1;
                        int b = put(pat, k, ch, a1, a2, a3);
                        if (b == 0xb || b == 0xd) {
                            stop = true;
                            break;
                        }
                        if (a4 < 0x80) {
                            k += a4 + 1;
                            l++;
                            continue;
                        }
                        for (int r = 0; r < 0x100 - a4; r++) {
                            k++;
                            if (k >= 64) {
                                break;
                            }
                            put(pat, k, ch, a1, a2, a3);
                        }
                    }
                    if (k >= 64) {
                        break;
                    }
                    put(pat, k, ch, a1, a2, a3);
                    l++;
                    k++;
                }
                q = save;
                if (stop) {
                    return;
                }
                continue;
            }
            int b = put(pat, k, ch, c1, c2, c3);
            if (b == 0xb || b == 0xd) {
                return;
            }
            k++;
        }
    }
}
