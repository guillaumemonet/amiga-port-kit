package fr.eloane.kit.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Tests du chipset AGA piloté directement (registres, chip RAM synthétique, images). */
class AgaChipsetTest {

    private static final int FRAME = Chipset.CYCLES_PER_LINE * Chipset.LINES_PER_FRAME;
    private static final int BLACK = 0xFF000000;
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int WHITE = 0xFFFFFFFF;

    private final byte[] chip = new byte[512 * 1024];
    private final AgaChipset cs = new AgaChipset();

    AgaChipsetTest() {
        cs.attach(chip);
    }

    // ------------------------------------------------------------------ utilitaires

    private void poke16(int a, int v) {
        chip[a] = (byte) (v >> 8);
        chip[a + 1] = (byte) v;
    }

    private int peek16(int a) {
        return (chip[a] & 0xFF) << 8 | chip[a + 1] & 0xFF;
    }

    private void words(int a, int... ws) {
        for (int w : ws) {
            poke16(a, w);
            a += 2;
        }
    }

    private void w(int reg, int v) {
        cs.write(reg, v);
    }

    private void ptr(int regHi, int addr) {
        w(regHi, addr >>> 16);
        w(regHi + 2, addr & 0xFFFF);
    }

    private void copper(int addr, int... list) {
        words(addr, list);
        ptr(0x080, addr);
    }

    /** Écran lores standard : DIW $2C81-$2CC1, DDF $38-$D0, un plan à $20000. */
    private void screen(int bplcon0) {
        w(0x08E, 0x2C81);
        w(0x090, 0x2CC1);
        w(0x092, 0x38);
        w(0x094, 0xD0);
        w(0x100, bplcon0);
        for (int p = 0; p < 8; p++) {
            ptr(0x0E0 + 4 * p, 0x20000);
        }
    }

    private Frame run() {
        cs.advance(FRAME);
        return cs.frame();
    }

    // ------------------------------------------------------------------ copper

    @Test
    void copperMoveAppliesAtExactPixel() {
        copper(0x1000, 0x4041, 0xFFFE, 0x0180, 0x0F00, 0xFFFF, 0xFFFE);
        w(0x096, 0x8000 | 0x0200 | 0x0080);
        Frame f = run();
        // WAIT vrai au cycle $40, MOVE lu en $42/$44, écriture au cycle $44 → pixel 2×$44+3 = $8B.
        assertEquals(BLACK, f.at(0x40, 0x8A));
        assertEquals(RED, f.at(0x40, 0x8B));
        assertEquals(BLACK, f.at(0x3F, 0x100));
        assertEquals(RED, f.at(0x41, 0x50));
    }

    @Test
    void copperSkip() {
        copper(0x1000,
                0x2001, 0xFFFE,       // WAIT ligne $20
                0x1001, 0xFFFF,       // SKIP si ≥ ligne $10 : vrai
                0x0180, 0x0F00,       // sauté
                0x8001, 0xFFFF,       // SKIP si ≥ ligne $80 : faux
                0x0180, 0x00F0,       // exécuté
                0xFFFF, 0xFFFE);
        w(0x096, 0x8000 | 0x0200 | 0x0080);
        Frame f = run();
        assertEquals(GREEN, f.at(0x30, 0x100));
    }

    @Test
    void copperGetsOneMoveEveryEightCyclesUnderSixPlanes() {
        screen(0x6200);
        w(0x096, 0x8000 | 0x0200 | 0x0100 | 0x0080);
        copper(0x1000, 0x5041, 0xFFFE, 0x0180, 0x0F00, 0x0180, 0x000F, 0xFFFF, 0xFFFE);
        Frame f = run();
        // Créneaux pairs libres : offsets 0 et 4 de chaque unité de 8 → écritures en $48 et $50.
        assertEquals(BLACK, f.at(0x50, 0x92));
        assertEquals(RED, f.at(0x50, 0x93));
        assertEquals(RED, f.at(0x50, 0xA2));
        assertEquals(BLUE, f.at(0x50, 0xA3));
    }

    @Test
    void copperWritesIntreqForLevelOne() {
        copper(0x1000, 0xEC01, 0xFFFE, 0x009C, 0x8001, 0xFFFF, 0xFFFE);
        w(0x09A, 0xC001);
        w(0x096, 0x8000 | 0x0200 | 0x0080);
        assertEquals(0, cs.interruptLevel());
        run();
        assertEquals(1, cs.interruptLevel());
    }

    // ------------------------------------------------------------------ plans

    @Test
    void lores1xWithModuloAndScroll() {
        screen(0x1200);
        w(0x108, 8);
        w(0x102, 0x0003);
        w(0x182, 0x0FFF);
        for (int k = 0; k < 16; k++) {
            poke16(0x20000 + k * 48, 0x8000 >>> k);
        }
        w(0x096, 0x8000 | 0x0200 | 0x0100);
        Frame f = run();
        for (int k = 0; k < 16; k++) {
            int line = 0x2C + k;
            assertEquals(WHITE, f.at(line, 0x84 + k), "ligne " + k);
            assertEquals(BLACK, f.at(line, 0x83 + k), "ligne " + k);
            assertEquals(BLACK, f.at(line, 0x85 + k), "ligne " + k);
        }
    }

    @Test
    void lores4xFetchWithHighScrollBits() {
        screen(0x1200);
        w(0x094, 0xA0);
        w(0x1FC, 0x0003);
        w(0x108, 8);
        w(0x182, 0x0FFF);
        int base = 0x20000;
        words(base, 0x8000, 0, 0, 1, 0x8000);
        words(base + 32, 0x8000);
        w(0x096, 0x8000 | 0x0200 | 0x0100);
        Frame f = run();
        int l = 0x2C;
        assertEquals(WHITE, f.at(l, 0x81));
        assertEquals(BLACK, f.at(l, 0x82));
        assertEquals(WHITE, f.at(l, 0xC0));
        assertEquals(WHITE, f.at(l, 0xC1));
        assertEquals(WHITE, f.at(l, 0x181), "cinquième unité de 64 pixels");
        // Ligne suivante : 40 octets + modulo 8 → elle commence en base + 48 (vide).
        assertEquals(BLACK, f.at(l + 1, 0x81));

        // PF1H6 (bit 10) : 16 pixels de plus.
        AgaChipsetTest t = new AgaChipsetTest();
        t.screen(0x1200);
        t.w(0x094, 0xA0);
        t.w(0x1FC, 0x0003);
        t.w(0x108, 8);
        t.w(0x182, 0x0FFF);
        t.w(0x102, 0x0400);
        t.words(base, 0x8000, 0, 0, 1);
        t.w(0x096, 0x8000 | 0x0200 | 0x0100);
        Frame g = t.run();
        assertEquals(WHITE, g.at(l, 0x91));
        assertEquals(BLACK, g.at(l, 0x81));
        assertEquals(WHITE, g.at(l, 0xD0));
    }

    @Test
    void midLineBplcon1ChangeShiftsRestOfLine() {
        screen(0x1200);
        w(0x182, 0x0FFF);
        for (int k = 0; k < 40; k += 2) {
            poke16(0x20000 + k, 0x8000);
        }
        w(0x108, -40);
        w(0x096, 0x8000 | 0x0200 | 0x0100 | 0x0080);
        // En ligne $30, cycle $70 : BPLCON1 = 4 → pixel 2×$74+3 = $EB.
        copper(0x1000, 0x3071, 0xFFFE, 0x0102, 0x0004, 0xFFFF, 0xFFFE);
        Frame f = run();
        assertEquals(WHITE, f.at(0x30, 0xD1));
        assertEquals(WHITE, f.at(0x30, 0xF5), "mot $F1 décalé de 4");
        assertEquals(BLACK, f.at(0x30, 0xF1));
        assertEquals(WHITE, f.at(0x2F, 0xF1));
    }

    @Test
    void dualPlayfieldWithPf2ofAndPriority() {
        for (int pri = 0; pri < 2; pri++) {
            AgaChipsetTest t = new AgaChipsetTest();
            t.screen(0x2600);
            t.ptr(0x0E4, 0x21000);
            t.w(0x106, 0x1000);      // PF2OF = 4 → +16
            t.w(0x104, pri == 0 ? 0 : 0x40);
            t.w(0x182, 0x0F00);      // PF1 couleur 1
            t.w(0x1A2, 0x00F0);      // couleur 17 = PF2 couleur 1
            t.poke16(0x20000, 0xFF00);
            t.poke16(0x21000, 0x0FF0);
            t.w(0x108, -40);
            t.w(0x10A, -40);
            t.w(0x096, 0x8000 | 0x0200 | 0x0100);
            Frame f = t.run();
            assertEquals(RED, f.at(0x40, 0x81));
            assertEquals(pri == 0 ? RED : GREEN, f.at(0x40, 0x86));
            assertEquals(GREEN, f.at(0x40, 0x8A));
            assertEquals(BLACK, f.at(0x40, 0x92));
        }
    }

    @Test
    void bplcon3BanksLoctAndBplcon4Xor() {
        w(0x106, 0x4000);            // banque 2
        w(0x182, 0x0123);
        w(0x180, 0x000F);            // couleur 64
        w(0x106, 0x4200);            // LOCT
        w(0x182, 0x0456);
        w(0x106, 0x0C00);
        w(0x182, 0x0FFF);            // couleur 1, banque 0
        cs.advance(4);
        assertEquals(0x142536, cs.paletteRgb(65));
        assertEquals(0xFFFFFF, cs.paletteRgb(1));

        screen(0x1200);
        w(0x10C, 0x4011);            // BPLAM = $40
        poke16(0x20000, 0x8000);
        w(0x108, -40);
        w(0x096, 0x8000 | 0x0200 | 0x0100);
        Frame f = run();
        assertEquals(0xFF142536, f.at(0x40, 0x81));
        assertEquals(BLUE, f.at(0x40, 0x82), "couleur 0 ^ $40 dans la fenêtre");
        assertEquals(BLACK, f.at(0x40, 0x50), "bordure : couleur 0 sans XOR");
    }

    // ------------------------------------------------------------------ sprites

    @Test
    void attachedSixtyFourPixelSpriteByDma() {
        w(0x106, 0x4C00);            // banque 2 : couleur 64+25 = 89 = $59
        w(0x1B2, 0x0F0F);
        w(0x106, 0x0C00);
        w(0x10C, 0x0025);            // OSPRM = 5
        w(0x1FC, 0x000C);            // sprites 64 pixels
        screen(0x0200);
        int s0 = 0x30000;
        int s1 = 0x30100;
        words(s0, 0x4048, 0, 0, 0, 0x4200, 0, 0, 0);
        words(s1, 0x4048, 0, 0, 0, 0x4280, 0, 0, 0);
        for (int l = 0; l < 2; l++) {
            words(s0 + 16 + l * 16, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF, 0, 0, 0, 0);
            words(s1 + 16 + l * 16, 0, 0, 0, 0, 0xFFFF, 0xFFFF, 0xFFFF, 0xFFFF);
        }
        ptr(0x120, s0);
        ptr(0x124, s1);
        for (int n = 2; n < 8; n++) {
            ptr(0x120 + 4 * n, 0x31000);
        }
        w(0x096, 0x8000 | 0x0200 | 0x0020);
        Frame f = run();
        int mag = 0xFFFF00FF;
        assertEquals(BLACK, f.at(0x40, 0x90));
        assertEquals(mag, f.at(0x40, 0x91));
        assertEquals(mag, f.at(0x40, 0xD0));
        assertEquals(BLACK, f.at(0x40, 0xD1));
        assertEquals(mag, f.at(0x41, 0xA0));
        assertEquals(BLACK, f.at(0x42, 0xA0));
        assertEquals(BLACK, f.at(0x3F, 0xA0));
    }

    @Test
    void unattachedSpritesUseEsprmAndOsprm() {
        w(0x10C, 0x0037);            // ESPRM 3, OSPRM 7
        w(0x106, 0x2C00);            // banque 1 : 53 = $35
        w(0x1AA, 0x0F00);
        w(0x106, 0x6C00);            // banque 3 : 118 = $76
        w(0x1AC, 0x00F0);
        w(0x106, 0x0C00);
        screen(0x0200);
        // Sprite 2 (pair) : valeur 1 → $30|4|1 ; sprite 3 (impair) : valeur 2 → $70|4|2.
        w(0x150, 0x0050);
        w(0x152, 0x0000);
        w(0x156, 0x0000);
        w(0x154, 0xFFFF);
        w(0x158, 0x0060);
        w(0x15A, 0x0000);
        w(0x15E, 0xFFFF);
        w(0x15C, 0x0000);
        Frame f = run();
        assertEquals(BLACK, f.at(0x50, 0xA0));
        assertEquals(RED, f.at(0x50, 0xA1));
        assertEquals(RED, f.at(0x50, 0xB0));
        assertEquals(BLACK, f.at(0x50, 0xB1));
        assertEquals(GREEN, f.at(0x50, 0xC1));
        assertEquals(BLACK, f.at(0x20, 0xA1), "hors fenêtre");
    }

    @Test
    void spriteBehindPlayfieldWithPriority() {
        screen(0x1200);
        w(0x182, 0x0FFF);
        w(0x1A2, 0x0F00);            // sprite 0 couleur 17
        poke16(0x20000, 0xFFFF);
        w(0x108, -40);
        w(0x104, 0x0000);            // playfield devant tous les sprites
        w(0x140, 0x0040);            // H = $80 → $81
        w(0x142, 0);
        w(0x146, 0);
        w(0x144, 0xFFFF);
        w(0x096, 0x8000 | 0x0200 | 0x0100);
        Frame f = run();
        assertEquals(WHITE, f.at(0x40, 0x85));

        AgaChipsetTest t = new AgaChipsetTest();
        t.screen(0x1200);
        t.w(0x182, 0x0FFF);
        t.w(0x1A2, 0x0F00);
        t.poke16(0x20000, 0xFFFF);
        t.w(0x108, -40);
        t.w(0x104, 0x0001);          // PF1P = 1 : paire 0 devant les plans impairs
        t.w(0x140, 0x0040);
        t.w(0x142, 0);
        t.w(0x146, 0);
        t.w(0x144, 0xFFFF);
        t.w(0x096, 0x8000 | 0x0200 | 0x0100);
        assertEquals(RED, t.run().at(0x40, 0x85));
    }

    // ------------------------------------------------------------------ blitter

    private void blitOn() {
        w(0x096, 0x8000 | 0x0200 | 0x0040);
    }

    @Test
    void blitterAreaCopyShiftMasks() {
        blitOn();
        words(0x1000, 0x1234, 0x5678, 0x9ABC, 0x0000, 0xFFFF, 0x0000, 0x0000);
        ptr(0x050, 0x1000);
        ptr(0x054, 0x2000);
        w(0x064, 2);
        w(0x066, 4);
        w(0x044, 0x0FFF);
        w(0x046, 0xFFFF);
        w(0x040, 0x49F0);            // ASH 4, A→D
        w(0x042, 0);
        w(0x058, 2 << 6 | 3);
        assertTrue(cs.blitterBusy());
        assertEquals(0x0023, peek16(0x2000));
        assertEquals(0x4567, peek16(0x2002));
        assertEquals(0x89AB, peek16(0x2004));
        // Le mot A précédent (0x9ABC) passe d'une ligne à l'autre.
        assertEquals(0xC0FF, peek16(0x200A));
        assertEquals(0xF000, peek16(0x200C));
        assertEquals(0x0000, peek16(0x200E));
        assertEquals(0, cs.read(0x002) & 0x2000, "BZERO");
        assertEquals(0x4000, cs.read(0x002) & 0x4000, "BBUSY");
    }

    @Test
    void blitterMintermAndB() {
        blitOn();
        poke16(0x1000, 0xFF00);
        poke16(0x1100, 0x0FF0);
        ptr(0x050, 0x1000);
        ptr(0x04C, 0x1100);
        ptr(0x054, 0x1200);
        w(0x044, 0xFFFF);
        w(0x046, 0xFFFF);
        w(0x040, 0x0DC0);
        w(0x042, 0);
        w(0x058, 1 << 6 | 1);
        assertEquals(0x0F00, peek16(0x1200));
    }

    @Test
    void blitterDescendingShiftsLeft() {
        blitOn();
        words(0x1000, 0x1234, 0x5678);
        ptr(0x050, 0x1002);
        ptr(0x054, 0x2002);
        w(0x044, 0xFFFF);
        w(0x046, 0xFFFF);
        w(0x040, 0x49F0);
        w(0x042, 0x0002);
        w(0x058, 1 << 6 | 2);
        assertEquals(0x2345, peek16(0x2000));
        assertEquals(0x6780, peek16(0x2002));
    }

    @Test
    void blitterFillInclusiveAndExclusive() {
        blitOn();
        poke16(0x1000, 0x0810);
        for (int mode = 0; mode < 2; mode++) {
            ptr(0x050, 0x1000);
            ptr(0x054, 0x2000);
            w(0x044, 0xFFFF);
            w(0x046, 0xFFFF);
            w(0x040, 0x09F0);
            w(0x042, mode == 0 ? 0x000A : 0x0012);
            w(0x058, 1 << 6 | 1);
            assertEquals(mode == 0 ? 0x0FF0 : 0x07F0, peek16(0x2000));
        }
    }

    @Test
    void blitterLineDrawing() {
        blitOn();
        int base = 0x8000;
        ptr(0x048, base);
        ptr(0x054, base);
        w(0x050, 0);
        w(0x052, 0xFFFE);            // 4dy − 2dx = −2
        w(0x064, 0xFFE0);            // 4(dy − dx) = −32
        w(0x062, 28);                // 4dy
        w(0x060, 40);
        w(0x066, 40);
        w(0x074, 0x8000);
        w(0x072, 0xFFFF);
        w(0x044, 0xFFFF);
        w(0x046, 0xFFFF);
        w(0x040, 0x0BCA);
        w(0x042, 0x0051);            // SUD, SIGN, LINE
        w(0x058, 16 << 6 | 2);
        int count = 0;
        for (int x = 0; x < 16; x++) {
            int inColumn = 0;
            for (int y = 0; y < 10; y++) {
                if ((peek16(base + y * 40) & (0x8000 >>> x)) != 0) {
                    inColumn++;
                    count++;
                }
            }
            assertEquals(1, inColumn, "colonne " + x);
        }
        assertEquals(16, count);
        assertTrue((peek16(base) & 0x8000) != 0);
        assertTrue((peek16(base + 7 * 40) & 0x0001) != 0);
    }

    @Test
    void blitterInterruptAfterBusyPeriod() {
        blitOn();
        w(0x09A, 0xC040);
        ptr(0x054, 0x2000);
        w(0x040, 0x01FF);
        w(0x042, 0);
        w(0x058, 4 << 6 | 4);
        assertTrue(cs.blitterBusy());
        assertEquals(0, cs.interruptLevel());
        int n = 0;
        while (cs.blitterBusy() && n++ < 1000) {
            cs.advance(1);
        }
        assertFalse(cs.blitterBusy());
        assertTrue(n > 10);
        assertEquals(3, cs.interruptLevel());
        assertEquals(0xFFFF, peek16(0x2000));
    }

    // ------------------------------------------------------------------ interruptions, faisceau, Paula

    @Test
    void interruptLevels() {
        w(0x09A, 0xC020);
        run();
        assertEquals(3, cs.interruptLevel());
        w(0x09C, 0x0020);
        assertEquals(0, cs.interruptLevel());
        w(0x09A, 0x8000 | 0x2001);
        w(0x09C, 0x8001);
        assertEquals(1, cs.interruptLevel());
        w(0x09C, 0x8008);
        w(0x09A, 0x8008);
        assertEquals(2, cs.interruptLevel());
        w(0x09C, 0x8000 | 0x2000);
        assertEquals(6, cs.interruptLevel());
        w(0x09A, 0x4000);
        assertEquals(0, cs.interruptLevel());
        assertEquals(0x2009, cs.read(0x01E));
    }

    @Test
    void beamRegisters() {
        assertEquals(0x2300, cs.read(0x004) & 0x7F00);
        cs.advance(0x105 * Chipset.CYCLES_PER_LINE + 0x40);
        assertEquals(0x105, cs.beamLine());
        assertEquals(0x40, cs.beamCycle());
        assertEquals(1, cs.read(0x004) & 7);
        assertEquals(0x0540, cs.read(0x006));
    }

    @Test
    void paulaLogAndAudioInterrupt() {
        cs.paula().enable(true);
        w(0x09A, 0xC080);
        w(0x0A4, 2);
        w(0x0A6, 200);
        w(0x0A8, 64);
        w(0x096, 0x8201);
        assertEquals(4, cs.paula().drain().size());
        cs.advance(199);
        assertEquals(0, cs.interruptLevel());
        cs.advance(2);
        assertEquals(4, cs.interruptLevel());
        w(0x09C, 0x0080);
        cs.advance(800);
        assertEquals(4, cs.interruptLevel(), "bloc suivant : 2 mots × 2 × 200 cycles");
    }
}
