package fr.eloane.kit.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Le modèle 68020 sur ce que les vecteurs d'Unicorn ne couvrent pas (PACK, UNPK, TRAPcc : absents
 * du QEMU d'Unicorn 2.1 ; VBR, MOVEC, cadres de pile, RTE) et ce qu'un 68000 doit continuer de
 * refuser. Valeurs de référence : manuel Motorola M68000PRM et MC68020UM.
 */
class Cpu68020Test {

    private static final int CODE = 0x1000;
    private static final int SSP = 0x8000;

    private RamBus bus;
    private Cpu68000 cpu;

    private static int handler(int vector) {
        return 0x20000 + vector * 0x10;
    }

    @BeforeEach
    void setUp() {
        bus = new RamBus();
        bus.write32(0, SSP);
        bus.write32(4, CODE);
        for (int v = 2; v < 256; v++) {
            bus.write32(v * 4, handler(v));
            bus.write16(handler(v), 0x4E71);
        }
        cpu = new Cpu68000(bus, Cpu68000.Model.MC68020);
        cpu.reset();
    }

    private void code(int... words) {
        for (int i = 0; i < words.length; i++) {
            bus.write16(CODE + 2 * i, words[i]);
        }
        cpu.setPc(CODE);
    }

    @Test
    void packRegisters() {
        cpu.d[0] = 0x0304;
        cpu.d[1] = 0xAAAAAAAA;
        code(0x8340, 0x0000);                        // PACK D0,D1,#0
        cpu.step();
        assertEquals(0xAAAAAA34, cpu.d[1]);
        assertEquals(CODE + 4, cpu.pc());
    }

    @Test
    void packWithAdjustmentAndMemory() {
        bus.write8(0x5000, 0x33);                    // '3'
        bus.write8(0x5001, 0x34);                    // '4'
        cpu.a[0] = 0x5002;
        cpu.a[1] = 0x6001;
        code(0x8348, 0xCFD0);                        // PACK -(A0),-(A1),#$CFD0 : ASCII vers BCD
        cpu.step();
        assertEquals(0x34, bus.read8(0x6000));
        assertEquals(0x5000, cpu.a[0]);
        assertEquals(0x6000, cpu.a[1]);
    }

    @Test
    void unpackRegisters() {
        cpu.d[0] = 0x34;
        cpu.d[1] = 0xAAAAAAAA;
        code(0x8380, 0x3030);                        // UNPK D0,D1,#$3030 : BCD vers ASCII
        cpu.step();
        assertEquals(0xAAAA3334, cpu.d[1]);
    }

    @Test
    void unpackMemory() {
        bus.write8(0x5000, 0x34);
        cpu.a[0] = 0x5001;
        cpu.a[1] = 0x6002;
        code(0x8388, 0x3030);                        // UNPK -(A0),-(A1),#$3030
        cpu.step();
        assertEquals(0x33, bus.read8(0x6000));
        assertEquals(0x34, bus.read8(0x6001));
        assertEquals(0x6000, cpu.a[1]);
    }

    @Test
    void trapccTakenBuildsFormatTwoFrame() {
        cpu.setCcr(0x04);                            // Z
        code(0x57FA, 0x1234);                        // TRAPEQ.W #$1234
        cpu.step();
        assertEquals(handler(7), cpu.pc());
        assertEquals(SSP - 12, cpu.a[7]);
        assertEquals(CODE + 4, bus.read32(SSP - 10), "PC empilé : l'instruction suivante");
        assertEquals(0x2000 | 7 * 4, bus.read16(SSP - 6), "format 2, vecteur 7");
        assertEquals(CODE, bus.read32(SSP - 4), "adresse de l'instruction");
    }

    @Test
    void trapccNotTaken() {
        cpu.setCcr(0);
        code(0x57FB, 0x1234, 0x5678);                // TRAPEQ.L #$12345678
        cpu.step();
        assertEquals(CODE + 6, cpu.pc());
    }

    @Test
    void trapUsesFormatZeroFrameAndVbr() {
        int table = 0x40000;
        bus.write32(table + 33 * 4, 0x50000);
        cpu.setVbr(table);
        code(0x4E41);                                // TRAP #1
        cpu.step();
        assertEquals(0x50000, cpu.pc());
        assertEquals(SSP - 8, cpu.a[7]);
        assertEquals(33 * 4, bus.read16(SSP - 2), "format 0, vecteur 33");
        assertEquals(CODE + 2, bus.read32(SSP - 6));
    }

    @Test
    void rteUnwindsFormatZeroAndTwo() {
        code(0x4E41);                                // TRAP #1 : cadre de format 0
        cpu.step();
        bus.write16(handler(33), 0x4E73);            // RTE
        cpu.step();
        assertEquals(CODE + 2, cpu.pc());
        assertEquals(SSP, cpu.a[7]);

        cpu.setCcr(0x04);
        code(0x57FC);                                // TRAPEQ : cadre de format 2
        cpu.step();
        bus.write16(handler(7), 0x4E73);
        cpu.step();
        assertEquals(CODE + 2, cpu.pc());
        assertEquals(SSP, cpu.a[7]);
    }

    @Test
    void rteRejectsUnknownFormat() {
        cpu.a[7] = SSP - 8;
        bus.write16(SSP - 8, 0x2700);
        bus.write32(SSP - 6, 0x3000);
        bus.write16(SSP - 2, 0x7000);                // format 7 : inconnu du 68020
        code(0x4E73);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_FORMAT_ERROR), cpu.pc());
    }

    @Test
    void movecVbrAndCacr() {
        cpu.d[0] = 0x12340;
        cpu.d[1] = 0xFFFFFFFF;
        code(0x4E7B, 0x0801,                         // MOVEC D0,VBR
             0x4E7B, 0x1002,                         // MOVEC D1,CACR
             0x4E7A, 0x2002);                        // MOVEC CACR,D2
        cpu.step();
        cpu.step();
        cpu.step();
        assertEquals(0x12340, cpu.vbr());
        assertEquals(0x0F, cpu.d[2], "seuls les quatre bits du 68020 existent dans CACR");
    }

    @Test
    void movecIsPrivileged() {
        cpu.setSr(0x0000);
        code(0x4E7A, 0x0801);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_PRIVILEGE), cpu.pc());
    }

    @Test
    void moveFromSrIsPrivilegedOn020() {
        cpu.setSr(0x0000);
        code(0x40C0);                                // MOVE SR,D0
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_PRIVILEGE), cpu.pc());
    }

    @Test
    void misalignedDataIsAllowed() {
        bus.write32(0x5001, 0x11223344);
        cpu.a[0] = 0x5001;
        code(0x2010);                                // MOVE.L (A0),D0
        cpu.step();
        assertEquals(0x11223344, cpu.d[0]);
    }

    @Test
    void the68000StillRefuses020Instructions() {
        Cpu68000 old = new Cpu68000(bus);
        old.reset();
        for (int op : new int[] {0x49C0, 0x4C00, 0x4C40, 0xE8C0, 0x4E74, 0x4E7A, 0x8140, 0x4808, 0x0AD0}) {
            assertFalse(Cpu68000.isValidOpcode(op, Cpu68000.Model.MC68000), String.format("%04X", op));
            assertTrue(Cpu68000.isValidOpcode(op, Cpu68000.Model.MC68020), String.format("%04X", op));
        }
        bus.write16(CODE, 0x60FF);                   // sur 68000 : BRA de -1, vers une adresse impaire
        old.setPc(CODE);
        old.step();
        assertEquals(CODE + 1, old.pc());
        old.step();                                  // l'erreur vient au chargement suivant
        assertEquals(handler(Cpu68000.VEC_ADDRESS_ERROR), old.pc());
    }

    @Test
    void scaledIndexIsIgnoredBy68000() {
        bus.write32(0x5004, 0xCAFEBABE);
        bus.write32(0x5008, 0x01020304);
        Cpu68000 old = new Cpu68000(bus);
        old.reset();
        old.a[0] = 0x5000;
        old.d[1] = 4;
        bus.write16(CODE, 0x2030);                   // MOVE.L 0(A0,D1.W*2),D0
        bus.write16(CODE + 2, 0x1200);
        old.setPc(CODE);
        old.step();
        assertEquals(0xCAFEBABE, old.d[0], "le 68000 ignore le facteur d'échelle");
        cpu.a[0] = 0x5000;
        cpu.d[1] = 4;
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(0x01020304, cpu.d[0], "le 68020 multiplie l'index par deux");
    }
}
