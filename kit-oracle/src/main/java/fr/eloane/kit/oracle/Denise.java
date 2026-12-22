package fr.eloane.kit.oracle;

/**
 * Denise/Lisa (AGA) : palette 256 couleurs 24 bits, registres à décalage des plans, défilement
 * BPLCON1, sprites, priorités et composition du pixel.
 *
 * <p><b>Temps.</b> Denise travaille en « ticks » super-haute résolution (SHRES) : 8 ticks par
 * cycle couleur, 4 par pixel basse résolution. Le tick global vaut {@code horloge × 8 + sous-tick}
 * ; dans une ligne, le tick {@code cycle × 8 + s} correspond à la position horizontale lores
 * {@code tick / 4} (coordonnées DIWSTRT). Toute écriture d'un registre de Denise (par le
 * processeur, la copper ou un DMA) arrive par {@link #schedule} avec son tick d'effet : la puce
 * applique les écritures exactement au pixel voulu, ce qui rend les changements en milieu de ligne.
 *
 * <p><b>Plans.</b> L'écriture de BPL1DAT recopie BPL1DAT-BPL8DAT dans les registres à décalage
 * (alignés à gauche dans un {@code long} : 16, 32 ou 64 bits selon FMODE). Ceux-ci avancent d'un
 * bit par pixel de la résolution courante. Le défilement BPLCON1 est une <i>ligne à retard</i> en
 * sortie (comme WinUAE) : la sortie des plans impairs est lue {@code PF1H} ticks SHRES plus tôt,
 * celle des plans pairs {@code PF2H} ticks plus tôt. Un changement de BPLCON1 en milieu de ligne
 * agit donc immédiatement (pixels répétés ou sautés), sans perte de données. Les bits fins
 * (quarts de pixel lores, PF1H1-0/PF2H1-0) sont honorés : la sortie lores échantillonne le premier
 * quart de chaque pixel.
 *
 * <p><b>Sprites.</b> Toujours en basse résolution (SPRES ignoré), bits fins SH1/SH0 ignorés ; le
 * premier pixel d'un sprite de position H (SH10-SH2, en pixels lores) est affiché en {@code H + 1}.
 * Ils ne sont visibles que dans la fenêtre d'affichage, sauf si BRDSPRT (BPLCON3 bit 1).
 */
final class Denise {

    /** Anneau de retard en ticks SHRES (≥ 2 × 256, le plus grand retard AGA). */
    private static final int RING = 1024;
    private static final int RING_MASK = RING - 1;

    // File des écritures en attente (triée par tick d'effet, car le retard est constant).
    private long[] qTick = new long[256];
    private int[] qReg = new int[256];
    private long[] qVal = new long[256];
    private int qHead;
    private int qSize;

    /** Palette : 256 entrées RGB 24 bits. */
    final int[] palette = new int[256];
    int bplcon0;
    int bplcon1;
    int bplcon2;
    int bplcon3 = 0x0C00;
    int bplcon4 = 0x0011;
    int fmode;
    int diwstrt;
    int diwstop;
    int diwhigh;
    boolean diwHighValid;

    final long[] bpldat = new long[8];
    private final long[] shifter = new long[8];
    private final byte[] ring = new byte[RING];
    private int current;
    private int phase;

    final int[] sprPos = new int[8];
    final int[] sprCtl = new int[8];
    final long[] sprDataA = new long[8];
    final long[] sprDataB = new long[8];
    final boolean[] sprArmed = new boolean[8];
    private final long[] sprShA = new long[8];
    private final long[] sprShB = new long[8];
    private final int[] sprLeft = new int[8];
    private final int[] sprBits = new int[8];

    private int hamRgb;

    // Valeurs dérivées, recalculées à chaque écriture de BPLCON0/1 ou FMODE.
    private int pixelTicks = 4;
    private int delay1;
    private int delay2;
    private int planeMask;
    private int bpu;

    /** Programme l'écriture {@code reg := value} au tick global {@code tick}. */
    void schedule(long tick, int reg, long value) {
        if (qSize == qTick.length) {
            grow();
        }
        int i = (qHead + qSize) & (qTick.length - 1);
        qTick[i] = tick;
        qReg[i] = reg;
        qVal[i] = value;
        qSize++;
    }

    private void grow() {
        int n = qTick.length;
        long[] t = new long[n * 2];
        int[] r = new int[n * 2];
        long[] v = new long[n * 2];
        for (int k = 0; k < qSize; k++) {
            int i = (qHead + k) & (n - 1);
            t[k] = qTick[i];
            r[k] = qReg[i];
            v[k] = qVal[i];
        }
        qTick = t;
        qReg = r;
        qVal = v;
        qHead = 0;
    }

    /** Début de ligne : la mémoire HAM repart de la couleur 0. */
    void startLine() {
        hamRgb = palette[0];
    }

    /**
     * Un cycle couleur : 8 ticks SHRES, 2 pixels lores écrits dans {@code out} (s'il n'est pas
     * nul) à partir de {@code offset}, colonne {@code hpos - AgaChipset.FIRST_HPOS}.
     */
    void clock(long clockAbs, int cycle, boolean vdiw, int[] out, int offset) {
        long base = clockAbs << 3;
        for (int sub = 0; sub < 8; sub++) {
            long t = base + sub;
            while (qSize > 0 && qTick[qHead] <= t) {
                int reg = qReg[qHead];
                long val = qVal[qHead];
                qHead = (qHead + 1) & (qTick.length - 1);
                qSize--;
                apply(reg, val);
            }
            if (phase >= pixelTicks) {
                shift();
                phase = 0;
            }
            ring[(int) t & RING_MASK] = (byte) current;
            phase++;
            if ((sub & 3) == 0) {
                int hpos = (cycle << 1) | (sub >> 2);
                int argb = pixel(t, hpos, vdiw);
                if (out != null) {
                    int x = hpos - AgaChipset.FIRST_HPOS;
                    if (x >= 0 && x < AgaChipset.WIDTH) {
                        out[offset + x] = argb;
                    }
                }
            }
        }
    }

    private void shift() {
        int c = 0;
        for (int i = 0; i < 8; i++) {
            long s = shifter[i] << 1;
            shifter[i] = s;
            c |= (int) (s >>> 63) << i;
        }
        current = c;
    }

    private void load() {
        int c = 0;
        for (int i = 0; i < 8; i++) {
            shifter[i] = bpldat[i];
            c |= (int) (bpldat[i] >>> 63) << i;
        }
        current = c;
        phase = 0;
    }

    /** Applique une écriture de registre (16 bits, ou 16/32/64 bits alignés à gauche pour les DAT). */
    void apply(int reg, long value) {
        int v = (int) value & 0xFFFF;
        if (reg >= 0x180 && reg < 0x1C0) {
            writeColor((reg - 0x180) >> 1, v);
            return;
        }
        if (reg >= 0x110 && reg < 0x120) {
            int p = (reg - 0x110) >> 1;
            bpldat[p] = value;
            if (p == 0) {
                load();
            }
            return;
        }
        if (reg >= 0x140 && reg < 0x180) {
            int n = (reg - 0x140) >> 3;
            switch ((reg >> 1) & 3) {
                case 0 -> sprPos[n] = v;
                case 1 -> {
                    sprCtl[n] = v;
                    sprArmed[n] = false;
                }
                case 2 -> {
                    sprDataA[n] = value;
                    sprArmed[n] = true;
                }
                default -> sprDataB[n] = value;
            }
            return;
        }
        switch (reg) {
            case 0x08E -> {
                diwstrt = v;
                diwHighValid = false;
            }
            case 0x090 -> {
                diwstop = v;
                diwHighValid = false;
            }
            case 0x1E4 -> {
                diwhigh = v;
                diwHighValid = true;
            }
            case 0x100 -> {
                bplcon0 = v;
                derive();
            }
            case 0x102 -> {
                bplcon1 = v;
                derive();
            }
            case 0x104 -> bplcon2 = v;
            case 0x106 -> bplcon3 = v;
            case 0x10C -> bplcon4 = v;
            case 0x1FC -> {
                fmode = v;
                derive();
            }
            default -> {
            }
        }
    }

    /**
     * COLORxx : banque BPLCON3 BANK2-0. LOCT=0 : chaque quartet est recopié dans les deux moitiés
     * de la composante 8 bits ; LOCT=1 : seuls les quartets bas changent.
     */
    private void writeColor(int n, int v) {
        int idx = ((bplcon3 >>> 13) << 5) | n;
        int r = (v >> 8) & 15;
        int g = (v >> 4) & 15;
        int b = v & 15;
        if ((bplcon3 & 0x200) == 0) {
            palette[idx] = (r * 0x11) << 16 | (g * 0x11) << 8 | b * 0x11;
        } else {
            palette[idx] = (palette[idx] & 0xF0F0F0) | r << 16 | g << 8 | b;
        }
    }

    private void derive() {
        int b = ((bplcon0 >> 12) & 7) | ((bplcon0 & 0x10) != 0 ? 8 : 0);
        bpu = Math.min(b, 8);
        planeMask = (1 << bpu) - 1;
        int res = (bplcon0 & 0x40) != 0 ? 2 : (bplcon0 & 0x8000) != 0 ? 1 : 0;
        pixelTicks = 4 >> res;
        int fm = fmode & 3;
        int mul = fm == 0 ? 1 : fm == 3 ? 4 : 2;
        int mask = 16 * mul * pixelTicks - 1;
        int d1 = ((bplcon1 >> 10) & 3) << 6 | (bplcon1 & 0xF) << 2 | (bplcon1 >> 8) & 3;
        int d2 = ((bplcon1 >> 14) & 3) << 6 | ((bplcon1 >> 4) & 0xF) << 2 | (bplcon1 >> 12) & 3;
        delay1 = d1 & mask;
        delay2 = d2 & mask;
    }

    private int spriteWidth() {
        int w = (fmode >> 2) & 3;
        return w == 0 ? 16 : w == 3 ? 64 : 32;
    }

    /** Position lores du premier pixel du sprite : H (SH10-SH2) + 1. */
    private int spriteStart(int n) {
        return (((sprPos[n] & 0xFF) << 1) | (sprCtl[n] & 1)) + 1;
    }

    private int pixel(long t, int hpos, boolean vdiw) {
        int v = ((ring[(int) (t - delay1) & RING_MASK] & 0x55)
                | (ring[(int) (t - delay2) & RING_MASK] & 0xAA)) & planeMask;

        // Sprites : les registres à décalage avancent même hors fenêtre.
        int width = spriteWidth();
        for (int n = 0; n < 8; n++) {
            if (sprArmed[n] && hpos == spriteStart(n)) {
                sprShA[n] = sprDataA[n];
                sprShB[n] = sprDataB[n];
                sprLeft[n] = width;
            }
            if (sprLeft[n] > 0) {
                sprBits[n] = (int) (sprShA[n] >>> 63) | (int) (sprShB[n] >>> 63) << 1;
                sprShA[n] <<= 1;
                sprShB[n] <<= 1;
                sprLeft[n]--;
            } else {
                sprBits[n] = 0;
            }
        }
        int sprIdx = -1;
        int sprPair = 0;
        int esprm = (bplcon4 >> 4) & 15;
        int osprm = bplcon4 & 15;
        for (int p = 0; p < 4; p++) {
            int e = sprBits[2 * p];
            int o = sprBits[2 * p + 1];
            if ((sprCtl[2 * p + 1] & 0x80) != 0) {
                int a = o << 2 | e;
                if (a != 0) {
                    sprIdx = osprm << 4 | a;
                    sprPair = p;
                    break;
                }
            } else if (e != 0) {
                sprIdx = esprm << 4 | p << 2 | e;
                sprPair = p;
                break;
            } else if (o != 0) {
                sprIdx = osprm << 4 | p << 2 | o;
                sprPair = p;
                break;
            }
        }

        int hstart = (diwstrt & 0xFF) | (diwHighValid ? (diwhigh & 0x20) << 3 : 0);
        int hstop = (diwstop & 0xFF) | (diwHighValid ? (diwhigh & 0x2000) >> 5 : 0x100);
        boolean inWin = vdiw && hpos >= hstart && hpos < hstop;
        if (!inWin) {
            hamRgb = palette[0];
            if (sprIdx >= 0 && (bplcon3 & 0x02) != 0) {
                return 0xFF000000 | palette[sprIdx];
            }
            return (bplcon3 & 0x20) != 0 ? 0xFF000000 : 0xFF000000 | palette[0];
        }

        int bplam = bplcon4 >>> 8;
        int rgb;
        boolean dpf = (bplcon0 & 0x400) != 0;
        boolean ham = (bplcon0 & 0x800) != 0 && !dpf;
        if (dpf) {
            int p1 = (v & 1) | ((v >> 1) & 2) | ((v >> 2) & 4) | ((v >> 3) & 8);
            int p2 = ((v >> 1) & 1) | ((v >> 2) & 2) | ((v >> 3) & 4) | ((v >> 4) & 8);
            int pf2of = (bplcon3 >> 10) & 7;
            int off = pf2of == 0 ? 0 : 1 << pf2of;
            int idx;
            if ((bplcon2 & 0x40) != 0) {
                idx = p2 != 0 ? p2 + off : p1;
            } else {
                idx = p1 != 0 ? p1 : p2 != 0 ? p2 + off : 0;
            }
            rgb = palette[(idx ^ bplam) & 0xFF];
        } else if (ham && (bpu == 6 || bpu == 8)) {
            int ctrl;
            int data;
            if (bpu == 6) {
                ctrl = (v >> 4) & 3;
                data = v & 15;
            } else {
                ctrl = v & 3;
                data = v >> 2;
            }
            int bits = bpu == 6 ? 4 : 6;
            int keep = (1 << (8 - bits)) - 1;
            int c = data << (8 - bits);
            hamRgb = switch (ctrl) {
                case 0 -> palette[data];
                case 1 -> (hamRgb & ~0xFF) | c | (hamRgb & keep);
                case 2 -> (hamRgb & ~0xFF0000) | (c | (hamRgb >> 16) & keep) << 16;
                default -> (hamRgb & ~0xFF00) | (c | (hamRgb >> 8) & keep) << 8;
            };
            rgb = hamRgb;
        } else {
            int idx = (v ^ bplam) & 0xFF;
            if (bpu == 6 && (bplcon2 & 0x200) == 0 && (v & 0x20) != 0) {
                rgb = (palette[idx & 0x1F] >> 1) & 0x7F7F7F;
            } else {
                rgb = palette[idx];
            }
        }

        // Priorité sprite/playfield : la paire p passe devant un playfield si p < PFxP. En simple
        // playfield, les plans impairs comptent pour PF1P et les pairs pour PF2P (comme Denise).
        if (sprIdx >= 0) {
            int pf1p = bplcon2 & 7;
            int pf2p = (bplcon2 >> 3) & 7;
            boolean hidden = ((v & 0x55) != 0 && sprPair >= pf1p) || ((v & 0xAA) != 0 && sprPair >= pf2p);
            if (!hidden) {
                rgb = palette[sprIdx];
            }
        }
        return 0xFF000000 | rgb;
    }
}
