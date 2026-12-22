package fr.eloane.kit.oracle;

import java.util.Arrays;

/**
 * Le chipset AGA (Alice, Lisa, Paula) d'un A1200 PAL, pour l'oracle : faisceau, DMA des plans et
 * des sprites, copper, blitter, interruptions, et composition de l'image ligne par ligne au
 * passage du faisceau.
 *
 * <h2>Repères de temps</h2>
 * <ul>
 * <li>Une ligne compte {@value Chipset#CYCLES_PER_LINE} cycles couleur, une image
 *     {@value Chipset#LINES_PER_FRAME} lignes (PAL, longueur de ligne fixe). VERTB est levée au
 *     cycle 0 de la ligne 0, où la copper repart de COP1LC.</li>
 * <li>Toute écriture d'un registre (processeur, copper, DMA) est horodatée par le cycle courant
 *     {@code c}. Les registres d'Agnus (pointeurs, DDF, modulos, DMACON…) agissent tout de suite ;
 *     ceux de Denise (couleurs, BPLCON0-4, BPLxDAT, sprites, DIW horizontale, FMODE) agissent au
 *     pixel lores {@code 2c + 3} (constante {@link #DENISE_DELAY}, en ticks SHRES). Avec
 *     DDFSTRT = $38 en lores, le premier mot du plan 1 est lu au cycle $3F et paraît en $81, comme
 *     sur la machine (DIWSTRT = 2 × DDFSTRT + 17).</li>
 * </ul>
 *
 * <h2>DMA des plans</h2>
 * Séquence des créneaux du matériel, celle que suit aussi WinUAE (aucun code n'en est repris) : une
 * unité de {@code 8 >> résolution} cycles (×2 en
 * FMODE 2×, ×4 en 4×), les lectures des plans 8,4,6,2,7,3,5,1 (ou 4,2,3,1 / 2,1) dans ses premiers
 * cycles ; les unités partent de DDFSTRT (masqué $FC, au moins $18) et leur nombre vaut
 * {@code ⌈(DDFSTOP − DDFSTRT) / unité⌉ + 1} (DDFSTOP borné à $D8). Les modulos BPL1MOD (plans
 * impairs) et BPL2MOD (pairs) sont ajoutés après la lecture du plan dans la dernière unité. Le DMA
 * n'a lieu que sur les lignes de la fenêtre verticale (comparateurs DIWSTRT/DIWSTOP/DIWHIGH,
 * remis à zéro en ligne 0). Lecture de 16/32/64 bits alignée sur la largeur.
 *
 * <h2>Sprites</h2>
 * Le DMA du sprite n utilise les cycles $15+4n et $17+4n (traité d'un coup au second) ; si les
 * plans prennent l'un de ces cycles, le sprite perd sa lecture pour la ligne. Mots de contrôle lus
 * en ligne $19, puis à la ligne VSTOP ; données entre VSTART et VSTOP. En largeur 32/64, chaque
 * mot de contrôle occupe 32/64 bits ({@code POS,0,0,0,CTL,0,0,0}). Bits AGA SV8/SV9, EV8/EV9, SH2,
 * ATT reconnus.
 *
 * <h2>Image</h2>
 * {@link #frame()} couvre les positions horizontales lores {@code [$40, $1C0)} (384 pixels) et
 * les lignes {@code [$1A, $138]} (287 lignes) : tout l'overscan PAL utile. Un pixel lores par
 * colonne ; en haute résolution, un pixel sur deux est pris.
 *
 * <h2>Limites</h2>
 * Pas d'entrelacement réel (LOF bascule si LACE, mais toutes les images ont 313 lignes), pas de
 * collisions (CLXDAT = $8000), pas de disque ni de série (registres muets), blitter instantané
 * (BBUSY tenu pendant une durée estimée), Paula sans son, sprites toujours lores, pas de genlock.
 */
public final class AgaChipset implements Chipset {

    /** Première position horizontale lores de l'image rendue. */
    public static final int FIRST_HPOS = 0x40;
    /** Largeur de l'image rendue, en pixels lores. */
    public static final int WIDTH = 0x180;
    /** Première ligne du faisceau de l'image rendue. */
    public static final int FIRST_LINE = 0x1A;
    /** Hauteur de l'image rendue. */
    public static final int HEIGHT = LINES_PER_FRAME - FIRST_LINE;
    /** Retard des écritures vers Denise : 12 ticks SHRES = 3 pixels lores. */
    public static final int DENISE_DELAY = 12;
    /** Première ligne de DMA des sprites. */
    static final int FIRST_SPRITE_LINE = 0x19;
    /** Identifiant d'Alice PAL dans VPOSR (bits 14-8). */
    static final int ALICE_PAL_ID = 0x23;

    private static final int[][] SEQ = {{2, 1}, {4, 2, 3, 1}, {8, 4, 6, 2, 7, 3, 5, 1}};

    private byte[] chip = new byte[2];
    private int chipMask = 1;

    private int line;
    private int cycle;
    private long clock;
    private long frames;

    private int dmacon;
    private int intena;
    private int intreq;
    private int adkcon;

    // Côté Agnus
    private int bplcon0;
    private int fmode;
    private int ddfstrt;
    private int ddfstop;
    private int bpl1mod;
    private int bpl2mod;
    private final int[] bplpt = new int[8];
    private int diwstrt;
    private int diwstop;
    private int diwhigh;
    private boolean diwHigh;
    private boolean vdiw;
    private boolean lof = true;

    private final int[] sprpt = new int[8];
    private final int[] sprPos = new int[8];
    private final int[] sprCtl = new int[8];
    private final boolean[] sprActive = new boolean[8];
    private final boolean[] sprNeedCtl = new boolean[8];

    private int joy0;
    private int joy1;
    private int potgo;
    private int potPressed;

    private final Copper copper = new Copper();
    private final Blitter blitter = new Blitter();
    private final Denise denise = new Denise();
    private final Paula paula = new Paula();

    private boolean blitBusy;
    private boolean blitPending;
    private long blitEnd;

    private int[] pixels = new int[WIDTH * HEIGHT];
    private Frame last = new Frame(new int[WIDTH * HEIGHT], WIDTH, HEIGHT, FIRST_LINE, FIRST_HPOS);

    /** Constructeur sans argument (instancié par réflexion par les bancs d'essai). */
    public AgaChipset() {
    }

    @Override
    public void attach(byte[] chipRam) {
        if (Integer.bitCount(chipRam.length) != 1) {
            throw new IllegalArgumentException("chip RAM : taille non puissance de 2");
        }
        chip = chipRam;
        chipMask = chipRam.length - 1;
    }

    // ------------------------------------------------------------------ mémoire

    int chipWord(int a) {
        int i = a & chipMask & ~1;
        return (chip[i] & 0xFF) << 8 | chip[i + 1] & 0xFF;
    }

    /** Lit {@code bytes} octets (2, 4 ou 8) alignés à gauche dans un long. */
    private long chipRead(int a, int bytes) {
        int i = a & chipMask & -bytes;
        long v = 0;
        for (int k = 0; k < bytes; k++) {
            v = v << 8 | chip[(i + k) & chipMask] & 0xFF;
        }
        return v << (64 - 8 * bytes);
    }

    private static int hi(int old, int v) {
        return (v & 0x1F) << 16 | (old & 0xFFFF);
    }

    private static int lo(int old, int v) {
        return (old & 0x1F0000) | (v & 0xFFFE);
    }

    // ------------------------------------------------------------------ registres

    @Override
    public int read(int register) {
        return switch (register & 0x1FE) {
            case 0x002 -> (dmacon & 0x07FF) | (blitBusy ? 0x4000 : 0) | (blitter.zero ? 0x2000 : 0);
            case 0x004 -> (lof ? 0x8000 : 0) | ALICE_PAL_ID << 8 | (line >> 8) & 7;
            case 0x006 -> (line & 0xFF) << 8 | (cycle & 0xFF);
            case 0x00A -> joy0;
            case 0x00C -> joy1;
            case 0x00E -> 0x8000;
            case 0x010 -> adkcon;
            case 0x016 -> potgor();
            case 0x018 -> 0x3000;
            case 0x01C -> intena;
            case 0x01E -> intreq;
            case 0x07C -> 0xFFF8;
            default -> 0;
        };
    }

    private int potgor() {
        int v = 0;
        for (int pin = 0; pin < 4; pin++) {
            int dataBit = 8 + 2 * pin;
            boolean out = (potgo & (1 << (dataBit + 1))) != 0;
            boolean high = !out || (potgo & (1 << dataBit)) != 0;
            if ((potPressed & (1 << dataBit)) != 0) {
                high = false;
            }
            if (high) {
                v |= 1 << dataBit;
            }
        }
        return v;
    }

    @Override
    public void write(int register, int value) {
        int reg = register & 0x1FE;
        int v = value & 0xFFFF;
        if (reg >= 0x0A0 && reg < 0x0E0) {
            paula.write(reg, v, frames, line);
            return;
        }
        if (reg >= 0x0E0 && reg < 0x100) {
            int p = (reg - 0x0E0) >> 2;
            bplpt[p] = (reg & 2) == 0 ? hi(bplpt[p], v) : lo(bplpt[p], v);
            return;
        }
        if (reg >= 0x110 && reg < 0x120) {
            toDenise(reg, (long) v << 48);
            return;
        }
        if (reg >= 0x120 && reg < 0x140) {
            int n = (reg - 0x120) >> 2;
            sprpt[n] = (reg & 2) == 0 ? hi(sprpt[n], v) : lo(sprpt[n], v);
            return;
        }
        if (reg >= 0x140 && reg < 0x180) {
            int n = (reg - 0x140) >> 3;
            int k = (reg >> 1) & 3;
            if (k == 0) {
                sprPos[n] = v;
            } else if (k == 1) {
                sprCtl[n] = v;
            }
            toDenise(reg, k >= 2 ? (long) v << 48 : v);
            return;
        }
        if (reg >= 0x180 && reg < 0x1C0) {
            toDenise(reg, v);
            return;
        }
        switch (reg) {
            case 0x02A -> lof = (v & 0x8000) != 0;
            case 0x02E -> copper.cdang = (v & 2) != 0;
            case 0x034 -> potgo = v;
            case 0x040 -> blitter.con0 = v;
            case 0x042 -> blitter.con1 = v;
            case 0x044 -> blitter.afwm = v;
            case 0x046 -> blitter.alwm = v;
            case 0x048 -> blitter.cpt = hi(blitter.cpt, v);
            case 0x04A -> blitter.cpt = lo(blitter.cpt, v);
            case 0x04C -> blitter.bpt = hi(blitter.bpt, v);
            case 0x04E -> blitter.bpt = lo(blitter.bpt, v);
            case 0x050 -> blitter.apt = hi(blitter.apt, v);
            case 0x052 -> blitter.apt = (blitter.apt & 0x1F0000) | v; // bit 0 gardé : erreur du mode ligne
            case 0x054 -> blitter.dpt = hi(blitter.dpt, v);
            case 0x056 -> blitter.dpt = lo(blitter.dpt, v);
            case 0x058 -> {
                blitter.sizv = (v >>> 6) == 0 ? 1024 : v >>> 6;
                blitter.sizh = (v & 63) == 0 ? 64 : v & 63;
                startBlit();
            }
            case 0x05A -> blitter.con0 = (blitter.con0 & 0xFF00) | (v & 0xFF);
            case 0x05C -> blitter.sizv = (v & 0x7FFF) == 0 ? 0x8000 : v & 0x7FFF;
            case 0x05E -> {
                blitter.sizh = (v & 0x7FF) == 0 ? 0x800 : v & 0x7FF;
                startBlit();
            }
            case 0x060 -> blitter.cmod = v;
            case 0x062 -> blitter.bmod = v;
            case 0x064 -> blitter.amod = v;
            case 0x066 -> blitter.dmod = v;
            case 0x070 -> blitter.cdat = v;
            case 0x072 -> blitter.bdat = v;
            case 0x074 -> blitter.adat = v;
            case 0x080 -> copper.lc1 = hi(copper.lc1, v);
            case 0x082 -> copper.lc1 = lo(copper.lc1, v);
            case 0x084 -> copper.lc2 = hi(copper.lc2, v);
            case 0x086 -> copper.lc2 = lo(copper.lc2, v);
            case 0x088 -> copper.jump(copper.lc1);
            case 0x08A -> copper.jump(copper.lc2);
            case 0x08E -> {
                diwstrt = v;
                diwHigh = false;
                toDenise(reg, v);
            }
            case 0x090 -> {
                diwstop = v;
                diwHigh = false;
                toDenise(reg, v);
            }
            case 0x1E4 -> {
                diwhigh = v;
                diwHigh = true;
                toDenise(reg, v);
            }
            case 0x092 -> ddfstrt = v;
            case 0x094 -> ddfstop = v;
            case 0x096 -> {
                dmacon = (v & 0x8000) != 0 ? dmacon | (v & 0x7FF) : dmacon & ~(v & 0x7FF);
                paula.dmacon(dmacon, clock);
                if ((v & 0x20F) != 0) {
                    paula.log.record(frames, line, reg, v);
                }
            }
            case 0x09A -> intena = (v & 0x8000) != 0 ? intena | (v & 0x7FFF) : intena & ~(v & 0x7FFF);
            case 0x09C -> intreq = (v & 0x8000) != 0 ? intreq | (v & 0x3FFF) : intreq & ~(v & 0x3FFF);
            case 0x09E -> {
                adkcon = (v & 0x8000) != 0 ? adkcon | (v & 0x7FFF) : adkcon & ~(v & 0x7FFF);
                paula.log.record(frames, line, reg, v);
            }
            case 0x100 -> {
                bplcon0 = v;
                toDenise(reg, v);
            }
            case 0x102, 0x104, 0x106, 0x10C -> toDenise(reg, v);
            case 0x108 -> bpl1mod = v;
            case 0x10A -> bpl2mod = v;
            case 0x1FC -> {
                fmode = v;
                toDenise(reg, v);
            }
            default -> {
                // Disque, série, BEAMCON0, CLXCON… : sans effet ici.
            }
        }
    }

    private void toDenise(int reg, long value) {
        denise.schedule((clock << 3) + DENISE_DELAY, reg, value);
    }

    // ------------------------------------------------------------------ faisceau

    @Override
    public void advance(int colorClocks) {
        for (int i = 0; i < colorClocks; i++) {
            step();
        }
    }

    private void step() {
        if (cycle == 0) {
            startLine();
        }
        int slot = bitplaneSlot(cycle);
        if (slot != 0) {
            fetchPlane(slot);
        }
        if ((cycle & 3) == 3 && cycle >= 0x17 && cycle <= 0x33) {
            spriteDma((cycle - 0x17) >> 2);
        }
        if ((cycle & 1) == 0 && (dmacon & 0x280) == 0x280) {
            // le dernier cycle de la ligne ($E2, pair comme le cycle 0 qui suit : la ligne a 227
            // cycles) n'est pas pour la copper, comme dans WinUAE
            copper.cycle(this, line, cycle, slot == 0 && cycle != CYCLES_PER_LINE - 1);
        }
        if (blitBusy) {
            updateBlitter();
        }
        if (paula.active()) {
            intreq |= paula.tick(clock);
        }
        int[] out = line >= FIRST_LINE ? pixels : null;
        denise.clock(clock, cycle, vdiw, out, (line - FIRST_LINE) * WIDTH);
        clock++;
        if (++cycle == CYCLES_PER_LINE) {
            cycle = 0;
            if (++line == LINES_PER_FRAME) {
                line = 0;
                frames++;
                last = new Frame(pixels, WIDTH, HEIGHT, FIRST_LINE, FIRST_HPOS);
                pixels = new int[WIDTH * HEIGHT];
            }
        }
    }

    private void startLine() {
        if (line == 0) {
            intreq |= 0x0020;
            copper.jump(copper.lc1);
            vdiw = false;
            Arrays.fill(sprActive, false);
            Arrays.fill(sprNeedCtl, false);
            lof = (bplcon0 & 4) == 0 || !lof;
        }
        if (line == FIRST_SPRITE_LINE) {
            Arrays.fill(sprNeedCtl, true);
        }
        int vs = (diwstrt >>> 8) | (diwHigh ? (diwhigh & 7) << 8 : 0);
        int ve = (diwstop >>> 8) | (diwHigh ? ((diwhigh >> 8) & 7) << 8 : (diwstop & 0x8000) == 0 ? 0x100 : 0);
        if (line == vs) {
            vdiw = true;
        }
        if (line == ve) {
            vdiw = false;
        }
        denise.startLine();
    }

    /** Plan lu au cycle {@code c} (1-8, +$10 si dernière unité de la ligne), ou 0. */
    private int bitplaneSlot(int c) {
        if ((dmacon & 0x300) != 0x300 || !vdiw) {
            return 0;
        }
        int bpu = Math.min(8, ((bplcon0 >> 12) & 7) | ((bplcon0 & 0x10) != 0 ? 8 : 0));
        if (bpu == 0) {
            return 0;
        }
        int res = (bplcon0 & 0x40) != 0 ? 2 : (bplcon0 & 0x8000) != 0 ? 1 : 0;
        int fm = fmode & 3;
        int fmi = fm == 0 ? 0 : fm == 3 ? 2 : 1;
        int unit = (8 >> res) << fmi;
        int maxLog = Math.min(3, 3 - res + fmi);
        int[] seq = SEQ[maxLog - 1];
        int start = Math.max(ddfstrt & 0xFC, 0x18);
        int stop = Math.min(ddfstop & 0xFC, 0xD8);
        int units = stop <= start ? 1 : (stop - start + unit - 1) / unit + 1;
        int rel = c - start;
        if (rel < 0 || rel >= units * unit) {
            return 0;
        }
        int o = rel % unit;
        if (o >= seq.length) {
            return 0;
        }
        int plane = seq[o];
        if (plane > bpu) {
            return 0;
        }
        return plane | (rel / unit == units - 1 ? 0x10 : 0);
    }

    private void fetchPlane(int slot) {
        int i = (slot & 0xF) - 1;
        int fm = fmode & 3;
        int bytes = fm == 0 ? 2 : fm == 3 ? 8 : 4;
        long data = chipRead(bplpt[i], bytes);
        int p = bplpt[i] + bytes;
        if ((slot & 0x10) != 0) {
            p += (short) ((i & 1) == 0 ? bpl1mod : bpl2mod) & ~1;
        }
        bplpt[i] = p & 0x1FFFFE;
        toDenise(0x110 + 2 * i, data);
    }

    private int spriteBytes() {
        int w = (fmode >> 2) & 3;
        return w == 0 ? 2 : w == 3 ? 8 : 4;
    }

    private void spriteDma(int n) {
        if ((dmacon & 0x220) != 0x220 || line < FIRST_SPRITE_LINE) {
            return;
        }
        int c0 = 0x15 + 4 * n;
        if (bitplaneSlot(c0) != 0 || bitplaneSlot(c0 + 2) != 0) {
            return;
        }
        int bytes = spriteBytes();
        if (sprNeedCtl[n]) {
            sprNeedCtl[n] = false;
            spriteControl(n, bytes);
            return;
        }
        int vstart = (sprPos[n] >>> 8) | (sprCtl[n] & 4) << 6 | (sprCtl[n] & 0x40) << 3;
        int vstop = (sprCtl[n] >>> 8) | (sprCtl[n] & 2) << 7 | (sprCtl[n] & 0x20) << 4;
        if (!sprActive[n] && line == vstart) {
            sprActive[n] = true;
        }
        if (!sprActive[n]) {
            return;
        }
        if (line == vstop) {
            sprActive[n] = false;
            spriteControl(n, bytes);
        } else {
            long a = chipRead(sprpt[n], bytes);
            long b = chipRead(sprpt[n] + bytes, bytes);
            sprpt[n] = (sprpt[n] + 2 * bytes) & 0x1FFFFE;
            toDenise(0x146 + 8 * n, b);
            toDenise(0x144 + 8 * n, a);
        }
    }

    private void spriteControl(int n, int bytes) {
        int pos = (int) (chipRead(sprpt[n], bytes) >>> 48);
        int ctl = (int) (chipRead(sprpt[n] + bytes, bytes) >>> 48);
        sprpt[n] = (sprpt[n] + 2 * bytes) & 0x1FFFFE;
        sprPos[n] = pos;
        sprCtl[n] = ctl;
        toDenise(0x140 + 8 * n, pos);
        toDenise(0x142 + 8 * n, ctl);
    }

    // ------------------------------------------------------------------ blitter

    private void startBlit() {
        blitBusy = true;
        blitter.zero = true;
        blitPending = true;
        if ((dmacon & 0x240) == 0x240) {
            runBlit();
        }
    }

    private void runBlit() {
        blitPending = false;
        blitEnd = clock + blitter.run(chip, chipMask);
    }

    private void updateBlitter() {
        if (blitPending) {
            if ((dmacon & 0x240) == 0x240) {
                runBlit();
            }
        } else if (clock >= blitEnd) {
            blitBusy = false;
            intreq |= 0x0040;
        }
    }

    // ------------------------------------------------------------------ état

    @Override
    public int beamLine() {
        return line;
    }

    @Override
    public int beamCycle() {
        return cycle;
    }

    @Override
    public boolean blitterBusy() {
        return blitBusy;
    }

    @Override
    public int interruptLevel() {
        if ((intena & 0x4000) == 0) {
            return 0;
        }
        int act = intena & intreq & 0x3FFF;
        if ((act & 0x2000) != 0) {
            return 6;
        }
        if ((act & 0x1800) != 0) {
            return 5;
        }
        if ((act & 0x0780) != 0) {
            return 4;
        }
        if ((act & 0x0070) != 0) {
            return 3;
        }
        if ((act & 0x0008) != 0) {
            return 2;
        }
        return (act & 0x0007) != 0 ? 1 : 0;
    }

    @Override
    public long frameCount() {
        return frames;
    }

    @Override
    public Frame frame() {
        return last;
    }

    @Override
    public void setJoystick(int port, int joyDat) {
        if (port == 0) {
            joy0 = joyDat & 0xFFFF;
        } else {
            joy1 = joyDat & 0xFFFF;
        }
    }

    /**
     * Second bouton (broche 9) d'un port, lu dans POTGOR : port 0 = DATLY (bouton droit de la
     * souris), port 1 = DATRY. Propre à cette classe (hors contrat {@link Chipset}).
     */
    public void setSecondButton(int port, boolean pressed) {
        int bit = port == 0 ? 0x0400 : 0x4000;
        potPressed = pressed ? potPressed | bit : potPressed & ~bit;
    }

    @Override
    public PaulaLog paula() {
        return paula.log;
    }

    /** Couleur RGB 24 bits de l'entrée {@code index} de la palette (tests, diagnostics). */
    public int paletteRgb(int index) {
        return denise.palette[index & 0xFF];
    }
}
