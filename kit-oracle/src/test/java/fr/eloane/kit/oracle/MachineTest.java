package fr.eloane.kit.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Tests de la machine : plan mémoire, routage du chipset, CIA, crochets, conduite de l'exécution. */
class MachineTest {

    private static final int CODE = 0x1000;
    private static final int SSP = 0x8000;
    private static final int LEVEL1 = 0x5000;
    private static final int LEVEL2 = 0x5100;
    private static final int LEVEL6 = 0x5200;

    private StubChipset chipset;
    private Machine m;

    @BeforeEach
    void setUp() {
        chipset = new StubChipset();
        m = new Machine(chipset);
        m.write32(0, SSP);
        m.write32(4, CODE);
        m.write32(0x64, LEVEL1);
        m.write32(0x68, LEVEL2);
        m.write32(0x78, LEVEL6);
        for (int h : new int[] {LEVEL1, LEVEL2, LEVEL6}) {
            m.write16(h, 0x4E71);                             // nop
            m.write16(h + 2, 0x60FE);                         // bra.s *
        }
        m.write16(CODE, 0x60FE);                              // bra.s *
        m.reset();
    }

    private void code(int address, int... words) {
        for (int i = 0; i < words.length; i++) {
            m.write16(address + 2 * i, words[i]);
        }
    }

    // ---------------------------------------------------------------- mémoire

    @Test
    void chipRamIsMirroredBelow2MB() {
        Machine small = new Machine(512 * 1024, new StubChipset());
        small.write16(0x080010, 0x1234);
        assertEquals(0x1234, small.read16(0x000010));
        assertEquals(0x1234, small.read16(0x180010));
        assertEquals(0x12, small.chipRam()[0x10]);
        m.write32(0x1FFFFC, 0xDEADBEEF);
        assertEquals(0xDEADBEEF, m.read32(0x1FFFFC));
        assertEquals(0xDEADBEEF, m.read32(0xFF1FFFFC));         // adresses sur 24 bits
    }

    @Test
    void fastRamAndUnmappedAreas() {
        Machine f = new Machine(Machine.DEFAULT_CHIP_BYTES, 0x200000, 0x100000, new StubChipset());
        f.write32(0x2FFFFC, 0x11223344);
        assertEquals(0x11223344, f.read32(0x2FFFFC));
        assertEquals(0x44, f.fastRam()[0xFFFFF] & 0xFF);
        f.write32(0x300000, 0x55555555);
        assertEquals(0, f.read32(0x300000));
        assertEquals(0, f.read32(0xF80000));                    // pas de Kickstart
        assertThrows(IllegalArgumentException.class,
                () -> new Machine(Machine.DEFAULT_CHIP_BYTES, 0x100000, 0x1000, new StubChipset()));
    }

    // ---------------------------------------------------------------- chipset

    @Test
    void customRegistersRouting() {
        m.write16(0xDFF180, 0x0F00);
        assertEquals(0x0F00, chipset.regs[0x180 >> 1]);
        m.write8(0xDFF181, 0x12);                             // octet : dupliqué dans le mot
        assertEquals(0x1212, chipset.regs[0x180 >> 1]);
        m.write8(0xDFF180, 0x34);
        assertEquals(0x3434, chipset.regs[0x180 >> 1]);
        chipset.regs[0x182 >> 1] = 0xABCD;
        assertEquals(0xAB, m.read8(0xDFF182));
        assertEquals(0xCD, m.read8(0xDFF183));
        assertEquals(0xABCD, m.read16(0xDFF182));
        m.write32(0xDFF180, 0x01110222);                      // long : deux registres
        assertEquals(0x0111, chipset.regs[0x180 >> 1]);
        assertEquals(0x0222, chipset.regs[0x182 >> 1]);
        m.write16(0xDFF200, 0x9999);                          // hors de $DFF000-$DFF1FE
        assertEquals(0, m.read16(0xDFF200));
    }

    @Test
    void cpuCyclesBecomeColorClocks() {
        m.runCycles(1000);
        assertEquals(m.cycles() / 2, chipset.colorClocks);
    }

    // ---------------------------------------------------------------- CIA

    @Test
    void ciaAddressDecoding() {
        m.write8(0xBFE201, 0x03);                             // CIA-A DDRA
        assertEquals(0x03, m.ciaA().peek(2));
        m.write8(0xBFD300, 0xFF);                             // CIA-B DDRB
        assertEquals(0xFF, m.ciaB().peek(3));
        m.write8(0xBFE001, 0x02);                             // LED
        assertEquals(0x02, m.read8(0xBFE001) & 0x03);
        assertEquals(0xFF, m.read8(0xBFE000));                // CIA-B non choisi (A13 = 1)
    }

    @Test
    void fireButtonsAreActiveLow() {
        assertEquals(0xC0, m.read8(0xBFE001) & 0xC0);
        m.setFire(1, true);
        assertEquals(0x40, m.read8(0xBFE001) & 0xC0);
        m.setFire(0, true);
        assertEquals(0x00, m.read8(0xBFE001) & 0xC0);
        m.setFire(1, false);
        m.setFire(0, false);
        assertEquals(0xC0, m.read8(0xBFE001) & 0xC0);
        m.setJoystick(1, 0x0103);
        assertEquals(0x0103, chipset.joy[1]);
    }

    @Test
    void ciaATimerOneShotRaisesLevel2() {
        m.write16(0xDFF09A, 0xC008);                          // INTENA : maître + PORTS
        m.write8(0xBFED01, 0x81);                             // ICR : autorise TA
        m.write8(0xBFEE01, 0x08);                             // CRA : mono-coup, arrêté
        m.write8(0xBFE401, 100);                              // TALO
        m.write8(0xBFE501, 0);                                // TAHI : démarre (mono-coup)
        assertEquals(0x09, m.ciaA().peek(0xE));
        m.cpu().setSr(0x2000);
        assertTrue(m.runUntil(LEVEL2, 20_000));
        assertEquals(0x0008, chipset.intreq & 0x0008);
        assertEquals(0x08, m.ciaA().peek(0xE));               // arrêté après le débordement
        assertEquals(0x81, m.read8(0xBFED01));                // IR + TA, puis effacé
        assertEquals(0x00, m.read8(0xBFED01));
        // le temps passé : ~101 tops E = ~1010 cycles processeur
        assertTrue(m.cycles() >= 1000 && m.cycles() < 1200, "cycles " + m.cycles());
    }

    @Test
    void interruptComesBackUntilIcrIsRead() {
        m.write16(0xDFF09A, 0xC008);
        m.write8(0xBFED01, 0x81);
        m.write8(0xBFEE01, 0x08);
        m.write8(0xBFE401, 10);
        m.write8(0xBFE501, 0);
        m.runCycles(400);
        assertEquals(0x0008, chipset.intreq & 0x0008);
        m.write16(0xDFF09C, 0x0008);                          // efface INTREQ sans lire l'ICR
        m.step();
        assertEquals(0x0008, chipset.intreq & 0x0008);
        m.read8(0xBFED01);
        m.write16(0xDFF09C, 0x0008);
        m.step();
        assertEquals(0, chipset.intreq & 0x0008);
    }

    @Test
    void icrMaskSetAndClear() {
        m.write8(0xBFED01, 0x83);
        assertEquals(0x03, m.ciaA().interruptMask());
        m.write8(0xBFED01, 0x01);
        assertEquals(0x02, m.ciaA().interruptMask());
        m.write8(0xBFEE01, 0x01);                             // TA continu, ICR TA non autorisé
        m.write8(0xBFE401, 5);
        m.write8(0xBFE501, 0);
        m.write8(0xBFEE01, 0x11);                             // LOAD + START
        m.runCycles(200);
        assertEquals(0x01, m.read8(0xBFED01));                // événement sans bit IR
        assertEquals(0, chipset.intreq & 0x0008);
    }

    @Test
    void ciaBTimerContinuousRaisesLevel6() {
        m.write16(0xDFF09A, 0xE000);                          // maître + EXTER
        m.write8(0xBFDD00, 0x82);                             // ICR : TB
        m.write8(0xBFD600, 50);
        m.write8(0xBFD700, 0);
        m.write8(0xBFDF00, 0x11);                             // CRB : LOAD + START, continu
        m.cpu().setSr(0x2000);
        assertTrue(m.runUntil(LEVEL6, 20_000));
        assertEquals(0x2000, chipset.intreq & 0x2000);
        assertEquals(0x2600, m.cpu().sr() & 0x2700);
        assertEquals(0x01, m.ciaB().peek(0xF) & 0x01);        // toujours en marche
    }

    @Test
    void timerBCountsTimerAUnderflows() {
        m.write8(0xBFE401, 9);
        m.write8(0xBFE501, 0);
        m.write8(0xBFE601, 2);
        m.write8(0xBFE701, 0);
        m.write8(0xBFEF01, 0x51);                             // TB : compte TA, LOAD + START
        m.write8(0xBFEE01, 0x11);                             // TA continu
        m.runCycles(10 * 10 * 3 + 50);                        // 3 débordements de A
        assertEquals(Cia8520.ICR_TA | Cia8520.ICR_TB, m.ciaA().peek(0xD) & 0x03);
    }

    @Test
    void todCountsFramesAndLines() {
        m.runFrame();
        m.runFrame();
        assertEquals(2, m.ciaA().peek(8));
        int lines = m.ciaB().peek(8) | (m.ciaB().peek(9) << 8);
        assertTrue(Math.abs(lines - 2 * Chipset.LINES_PER_FRAME) <= 2, "lignes " + lines);
        // lecture verrouillée : l'octet haut fige la valeur jusqu'à l'octet bas
        int hi = m.read8(0xBFEA01);
        m.runFrame();
        assertEquals(0, hi);
        assertEquals(2, m.read8(0xBFE801));
        assertEquals(3, m.read8(0xBFE801));
    }

    @Test
    void keyboardSendsEncodedKeycodes() {
        m.key(0x45, true);
        m.key(0x45, false);
        m.step();
        int sdr = m.read8(0xBFEC01);
        assertEquals(0x75, sdr);                              // ~($45 << 1)
        int decoded = ~sdr & 0xFF;
        decoded = ((decoded >> 1) | (decoded << 7)) & 0xFF;   // not.b ; ror.b #1
        assertEquals(0x45, decoded);
        assertEquals(Cia8520.ICR_SP, m.ciaA().peek(0xD) & Cia8520.ICR_SP);
        m.read8(0xBFED01);
        m.step();
        assertEquals(0x75, m.read8(0xBFEC01));                // pas d'accusé : pas d'octet suivant
        m.write8(0xBFEE01, 0x40);                             // poignée de main
        m.write8(0xBFEE01, 0x00);
        m.step();
        assertEquals(0x74, m.read8(0xBFEC01));                // relâchée : bit 0 = 1, inversé
    }

    @Test
    void keyboardRaisesPortsInterrupt() {
        m.write16(0xDFF09A, 0xC008);
        m.write8(0xBFED01, 0x88);                             // SP
        m.cpu().setSr(0x2000);
        m.key(0x40, true);
        assertTrue(m.runUntil(LEVEL2, 1000));
    }

    // ---------------------------------------------------------------- crochets et conduite

    @Test
    void hookReturningTruePerformsRts() {
        code(CODE, 0x4EB9, 0x0000, 0x2000, 0x7201, 0x60FE);  // jsr $2000 ; moveq #1,d1 ; bra.s *
        m.write16(0x2000, 0x4AFC);                            // jamais exécuté
        m.hook(0x2000, mm -> {
            mm.cpu().d[0] = 42;
            return true;
        });
        assertTrue(m.runUntil(CODE + 8, 1000));
        assertEquals(42, m.cpu().d[0]);
        assertEquals(1, m.cpu().d[1]);
        assertEquals(SSP, m.cpu().a[7]);
    }

    @Test
    void hookReturningFalseLetsCpuRunAtCurrentPc() {
        code(CODE, 0x4EF9, 0x0000, 0x2000);                   // jmp $2000
        code(0x2000, 0x7005, 0x60FE);                         // moveq #5,d0 ; bra.s *
        code(0x3000, 0x7007, 0x60FE);                         // moveq #7,d0 ; bra.s *
        int[] calls = new int[1];
        m.hook(0x2000, mm -> {
            calls[0]++;
            return false;
        });
        assertTrue(m.runUntil(0x2002, 1000));
        assertEquals(5, m.cpu().d[0]);
        assertEquals(1, calls[0]);
        m.unhook(0x2000);
        m.hook(0x2000, mm -> {
            mm.cpu().setPc(0x3000);                           // détourne
            return false;
        });
        m.cpu().setPc(0x2000);
        assertTrue(m.runUntil(0x3002, 1000));
        assertEquals(7, m.cpu().d[0]);
    }

    @Test
    void hookOnInterruptHandlerEntry() {
        int[] calls = new int[1];
        m.hook(LEVEL1, mm -> {
            calls[0]++;
            return false;
        });
        m.cpu().setSr(0x2000);
        chipset.write(0x09A, 0xC001);
        chipset.write(0x09C, 0x8001);                         // comme la copper : INTREQ TBE
        assertTrue(m.runUntil(LEVEL1 + 2, 1000));
        assertEquals(1, calls[0]);
        assertEquals(0x2100, m.cpu().sr() & 0x2700);
    }

    @Test
    void runUntilExecutesAtLeastOneStepAndTimesOut() {
        code(CODE, 0x4E71, 0x60FC);                           // nop ; bra.s CODE
        assertTrue(m.runUntil(CODE, 1000));                   // déjà là : refait un tour
        assertEquals(CODE, m.cpu().pc());
        assertTrue(m.cycles() > 0);
        assertFalse(m.runUntil(0x7000, 500));
        assertTrue(m.cycles() >= 500);
    }

    @Test
    void runFrameAdvancesOneFrame() {
        m.runFrame();
        assertEquals(1, chipset.frameCount());
        long c = m.runFrame();
        assertEquals(2, chipset.frameCount());
        long expected = 2L * Chipset.CYCLES_PER_LINE * Chipset.LINES_PER_FRAME;
        assertTrue(Math.abs(c - expected) < 40, "cycles " + c);
    }

    @Test
    void resetInstructionResetsCias() {
        m.write8(0xBFED01, 0x83);
        code(CODE, 0x4E70, 0x60FE);                           // reset ; bra.s *
        m.step();
        assertEquals(0, m.ciaA().interruptMask());
    }
}
