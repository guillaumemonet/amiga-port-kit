package fr.eloane.kit.oracle;

/**
 * Le blitter, exécuté d'un bloc au démarrage (écriture de BLTSIZE ou BLTSIZH) : la mémoire est
 * modifiée tout de suite, et {@link #run} rend une durée plausible en cycles couleur pendant
 * laquelle {@link AgaChipset} garde BBUSY, avant de lever l'interruption BLIT.
 *
 * <p>Mode zone : canaux A/B/C/D, décalages ASH/BSH (le mot précédent de A et B est conservé d'une
 * ligne à l'autre, comme le matériel), masques premier/dernier mot sur A, minterms, mode
 * descendant (adresses et modulos décroissants, décalage vers la gauche), remplissage inclusif ou
 * exclusif avec FCI (bits traités du poids faible au poids fort, retenue remise à FCI à chaque
 * ligne). Mode ligne : octants SUD/SUL/AUL, accumulateur d'erreur dans BLTAPT (signe sur 16
 * bits), BLTAMOD/BLTBMOD, SING (un point par ligne horizontale), motif BLTBDAT (bit 15 en
 * premier après rotation de BSH — approximation), premier point écrit à BLTDPT puis au pointeur C
 * courant. Les pointeurs finaux sont réécrits dans les registres. BZERO suit le canal D.
 */
final class Blitter {

    int con0;
    int con1;
    int afwm = 0xFFFF;
    int alwm = 0xFFFF;
    int apt;
    int bpt;
    int cpt;
    int dpt;
    int amod;
    int bmod;
    int cmod;
    int dmod;
    int adat;
    int bdat;
    int cdat;
    /** Hauteur (lignes) et largeur (mots) de la prochaine opération. */
    int sizv = 1;
    int sizh = 1;
    boolean zero = true;

    private byte[] chip;
    private int mask;

    private int rd(int a) {
        int i = a & mask & ~1;
        return (chip[i] & 0xFF) << 8 | chip[i + 1] & 0xFF;
    }

    private void wr(int a, int v) {
        int i = a & mask & ~1;
        chip[i] = (byte) (v >> 8);
        chip[i + 1] = (byte) v;
    }

    static int minterm(int lf, int a, int b, int c) {
        int d = 0;
        if ((lf & 0x80) != 0) {
            d |= a & b & c;
        }
        if ((lf & 0x40) != 0) {
            d |= a & b & ~c;
        }
        if ((lf & 0x20) != 0) {
            d |= a & ~b & c;
        }
        if ((lf & 0x10) != 0) {
            d |= a & ~b & ~c;
        }
        if ((lf & 0x08) != 0) {
            d |= ~a & b & c;
        }
        if ((lf & 0x04) != 0) {
            d |= ~a & b & ~c;
        }
        if ((lf & 0x02) != 0) {
            d |= ~a & ~b & c;
        }
        if ((lf & 0x01) != 0) {
            d |= ~a & ~b & ~c;
        }
        return d & 0xFFFF;
    }

    /** Exécute l'opération et rend sa durée estimée en cycles couleur. */
    int run(byte[] chipRam, int chipMask) {
        this.chip = chipRam;
        this.mask = chipMask;
        zero = true;
        return (con1 & 1) != 0 ? line() : area();
    }

    private int area() {
        boolean useA = (con0 & 0x800) != 0;
        boolean useB = (con0 & 0x400) != 0;
        boolean useC = (con0 & 0x200) != 0;
        boolean useD = (con0 & 0x100) != 0;
        int ash = con0 >>> 12;
        int bsh = con1 >>> 12;
        int lf = con0 & 0xFF;
        boolean desc = (con1 & 2) != 0;
        int inc = desc ? -2 : 2;
        boolean fill = (con1 & 0x18) != 0;
        boolean efe = (con1 & 0x10) != 0;
        int fci = (con1 >> 2) & 1;
        int w = sizh;
        int h = sizv;
        int preva = 0;
        int prevb = 0;
        int sa = (short) amod & ~1;
        int sb = (short) bmod & ~1;
        int sc = (short) cmod & ~1;
        int sd = (short) dmod & ~1;
        for (int y = 0; y < h; y++) {
            int fc = fci;
            for (int x = 0; x < w; x++) {
                if (useA) {
                    adat = rd(apt);
                    apt += inc;
                }
                if (useB) {
                    bdat = rd(bpt);
                    bpt += inc;
                }
                if (useC) {
                    cdat = rd(cpt);
                    cpt += inc;
                }
                int a = adat;
                if (x == 0) {
                    a &= afwm;
                }
                if (x == w - 1) {
                    a &= alwm;
                }
                int as;
                int bs;
                if (!desc) {
                    as = ((preva << 16) | a) >>> ash & 0xFFFF;
                    bs = ((prevb << 16) | bdat) >>> bsh & 0xFFFF;
                } else {
                    as = ((a << 16) | preva) >>> (16 - ash) & 0xFFFF;
                    bs = ((bdat << 16) | prevb) >>> (16 - bsh) & 0xFFFF;
                }
                preva = a;
                prevb = bdat;
                int d = minterm(lf, as, bs, cdat);
                if (fill) {
                    int out = 0;
                    for (int bit = 0; bit < 16; bit++) {
                        int b = (d >> bit) & 1;
                        if (efe) {
                            fc ^= b;
                            out |= fc << bit;
                        } else {
                            out |= (b | fc) << bit;
                            fc ^= b;
                        }
                    }
                    d = out;
                }
                if (d != 0) {
                    zero = false;
                }
                if (useD) {
                    wr(dpt, d);
                    dpt += inc;
                }
            }
            if (useA) {
                apt += desc ? -sa : sa;
            }
            if (useB) {
                bpt += desc ? -sb : sb;
            }
            if (useC) {
                cpt += desc ? -sc : sc;
            }
            if (useD) {
                dpt += desc ? -sd : sd;
            }
        }
        apt &= 0x1FFFFE;
        bpt &= 0x1FFFFE;
        cpt &= 0x1FFFFE;
        dpt &= 0x1FFFFE;
        int ch = (useA ? 1 : 0) + (useB ? 1 : 0) + (useC ? 1 : 0) + (useD ? 1 : 0);
        return 2 + w * h * Math.max(2, ch);
    }

    private int line() {
        int lf = con0 & 0xFF;
        int shift = con0 >>> 12;
        int bsh = con1 >>> 12;
        boolean sing = (con1 & 2) != 0;
        boolean sign = (con1 & 0x40) != 0;
        boolean sud = (con1 & 0x10) != 0;
        boolean sul = (con1 & 0x08) != 0;
        boolean aul = (con1 & 0x04) != 0;
        int err = apt;
        int ptr = cpt;
        int am = (short) amod;
        int bm = (short) bmod;
        int cm = (short) cmod & ~1;
        int pattern = ((bdat >>> bsh) | (bdat << (16 - bsh))) & 0xFFFF;
        boolean oneDot = false;
        int h = sizv;
        for (int i = 0; i < h; i++) {
            int c = rd(ptr);
            int a = (adat & 0xFFFF) >>> shift;
            if (sing && oneDot) {
                a = 0;
            }
            oneDot = true;
            int b = (pattern & 0x8000) != 0 ? 0xFFFF : 0;
            int d = minterm(lf, a, b, c);
            if (d != 0) {
                zero = false;
            }
            wr(i == 0 ? dpt : ptr, d);
            // Pas mineur (si erreur positive), puis pas majeur.
            if (!sign) {
                if (sud) {
                    ptr += sul ? -cm : cm;
                    oneDot = false;
                } else if (sul) {
                    if (--shift < 0) {
                        shift = 15;
                        ptr -= 2;
                    }
                } else if (++shift == 16) {
                    shift = 0;
                    ptr += 2;
                }
            }
            if (sud) {
                if (aul) {
                    if (--shift < 0) {
                        shift = 15;
                        ptr -= 2;
                    }
                } else if (++shift == 16) {
                    shift = 0;
                    ptr += 2;
                }
            } else {
                ptr += aul ? -cm : cm;
                oneDot = false;
            }
            err += sign ? bm : am;
            sign = (short) err < 0;
            pattern = ((pattern << 1) | (pattern >>> 15)) & 0xFFFF;
        }
        con0 = (con0 & 0x0FFF) | shift << 12;
        con1 = (con1 & ~0x40) | (sign ? 0x40 : 0);
        apt = err & 0x1FFFFF;
        cpt = ptr & 0x1FFFFE;
        dpt = cpt;
        return 2 + h * 4;
    }
}
