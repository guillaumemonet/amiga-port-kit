package fr.eloane.kit.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests du 68000 sur de petits programmes assemblés à la main (mots d'instruction). Valeurs de
 * référence : manuel Motorola M68000PRM (indicateurs, cadres d'exception).
 */
class Cpu68000Test {

    private static final int CODE = 0x1000;
    private static final int SSP = 0x8000;
    private static final int X = 0x10, N = 8, Z = 4, V = 2, C = 1;

    private RamBus bus;
    private Cpu68000 cpu;

    /** Chaque vecteur v pointe vers un gestionnaire distinct en $20000 + v × $10. */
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
            bus.write16(handler(v), 0x4E71);                 // nop
        }
        cpu = new Cpu68000(bus);
        cpu.reset();
    }

    private void code(int... words) {
        for (int i = 0; i < words.length; i++) {
            bus.write16(CODE + 2 * i, words[i]);
        }
    }

    /** Assemble à CODE et exécute jusqu'à la fin du programme. */
    private void exec(int... words) {
        code(words);
        cpu.setPc(CODE);
        int end = CODE + 2 * words.length;
        for (int i = 0; i < 10_000 && cpu.pc() != end; i++) {
            cpu.step();
        }
        assertEquals(end, cpu.pc(), "fin du programme");
    }

    private void assertCcr(int expected) {
        assertEquals(expected, cpu.ccr(), () -> String.format("CCR attendu %02X, obtenu %02X", expected, cpu.ccr()));
    }

    // ---------------------------------------------------------------- arithmétique

    @Test
    void addByteOverflowAndCarry() {
        cpu.d[0] = 0x7F;
        cpu.d[1] = 1;
        exec(0xD001);                                         // add.b d1,d0
        assertEquals(0x80, cpu.d[0]);
        assertCcr(N | V);
        cpu.d[0] = 0x123456FF;
        exec(0xD001);
        assertEquals(0x12345600, cpu.d[0]);
        assertCcr(X | Z | C);
    }

    @Test
    void addWordAndLong() {
        cpu.d[0] = 0x7FFF;
        cpu.d[1] = 1;
        exec(0xD041);                                         // add.w d1,d0
        assertEquals(0x8000, cpu.d[0]);
        assertCcr(N | V);
        cpu.d[0] = 0xFFFFFFFF;
        exec(0xD081);                                         // add.l d1,d0
        assertEquals(0, cpu.d[0]);
        assertCcr(X | Z | C);
    }

    @Test
    void subAndCmp() {
        cpu.d[0] = 0;
        cpu.d[1] = 1;
        exec(0x9001);                                         // sub.b d1,d0
        assertEquals(0xFF, cpu.d[0]);
        assertCcr(X | N | C);
        cpu.d[0] = 0xFFFFFF80;
        cpu.setCcr(0);
        exec(0x9001);
        assertEquals(0xFFFFFF7F, cpu.d[0]);
        assertCcr(V);
        cpu.setCcr(X);
        cpu.d[0] = 0;
        exec(0xB001);                                         // cmp.b d1,d0 : X intact
        assertEquals(0, cpu.d[0]);
        assertCcr(X | N | C);
        cpu.setCcr(0);
        cpu.d[0] = 5;
        cpu.d[1] = 5;
        exec(0xB081);                                         // cmp.l d1,d0
        assertCcr(Z);
    }

    @Test
    void addxSubxKeepZeroFlagSticky() {
        cpu.d[0] = 0;
        cpu.d[1] = 0;
        cpu.setCcr(Z);
        exec(0xD101);                                         // addx.b d1,d0
        assertCcr(Z);
        cpu.d[1] = 1;
        exec(0xD101);
        assertCcr(0);
        cpu.d[0] = 0xFF;
        cpu.d[1] = 0;
        cpu.setCcr(X | Z);
        exec(0xD101);                                         // $FF + 0 + X
        assertEquals(0, cpu.d[0] & 0xFF);
        assertCcr(X | Z | C);
        cpu.d[0] = 0;
        cpu.d[1] = 0;
        cpu.setCcr(X | Z);
        exec(0x9181);                                         // subx.l d1,d0 : 0 - 0 - 1
        assertEquals(0xFFFFFFFF, cpu.d[0]);
        assertCcr(X | N | C);
    }

    @Test
    void addxLongMemory() {
        cpu.a[0] = 0x3004;
        cpu.a[1] = 0x3014;
        bus.write32(0x3000, 0x00000001);
        bus.write32(0x3010, 0xFFFFFFFF);
        cpu.setCcr(Z);
        exec(0xD189);                                         // addx.l -(a1),-(a0)
        assertEquals(0x3000, cpu.a[0]);
        assertEquals(0x3010, cpu.a[1]);
        assertEquals(0, bus.read32(0x3000));
        assertCcr(X | Z | C);
    }

    @Test
    void negNegxNot() {
        cpu.d[0] = 0x80;
        exec(0x4400);                                         // neg.b d0
        assertEquals(0x80, cpu.d[0]);
        assertCcr(X | N | V | C);
        cpu.d[0] = 0;
        exec(0x4400);
        assertCcr(Z);
        cpu.d[0] = 0;
        cpu.setCcr(X | Z);
        exec(0x4000);                                         // negx.b d0
        assertEquals(0xFF, cpu.d[0]);
        assertCcr(X | N | C);
        cpu.d[0] = 0x0F;
        cpu.setCcr(X | C | V);
        exec(0x4600);                                         // not.b d0
        assertEquals(0xF0, cpu.d[0]);
        assertCcr(X | N);
    }

    @Test
    void logicOpsClearVcKeepX() {
        cpu.setCcr(0x1F);
        cpu.d[0] = 0xF0;
        cpu.d[1] = 0x0F;
        exec(0xC001);                                         // and.b d1,d0
        assertEquals(0, cpu.d[0]);
        assertCcr(X | Z);
        cpu.d[0] = 0xF0;
        exec(0x8001);                                         // or.b d1,d0
        assertEquals(0xFF, cpu.d[0]);
        assertCcr(X | N);
        exec(0xB300);                                         // eor.b d1,d0
        assertEquals(0xF0, cpu.d[0]);
        assertCcr(X | N);
    }

    @Test
    void immediates() {
        cpu.d[0] = 0x10;
        exec(0x0680, 0x0001, 0x0000);                         // addi.l #$10000,d0
        assertEquals(0x10010, cpu.d[0]);
        exec(0x0C00, 0x0010);                                 // cmpi.b #$10,d0
        assertCcr(Z);
        exec(0x0440, 0x0011);                                 // subi.w #$11,d0
        assertEquals(0x1FFFF, cpu.d[0]);
        assertCcr(X | N | C);
        exec(0x0A00, 0x00FF);                                 // eori.b #$FF,d0
        assertEquals(0x1FF00, cpu.d[0]);
        exec(0x0000, 0x0001);                                 // ori.b #1,d0
        exec(0x0240, 0x00FF);                                 // andi.w #$FF,d0
        assertEquals(0x10001, cpu.d[0]);
    }

    @Test
    void ccrAndSrMoves() {
        exec(0x44FC, 0x001F);                                 // move #$1F,ccr
        assertCcr(0x1F);
        exec(0x40C0);                                         // move sr,d0
        assertEquals(0x271F, cpu.d[0] & 0xFFFF);
        exec(0x023C, 0x00FE);                                 // andi #$FE,ccr
        assertCcr(0x1E);
        exec(0x0A3C, 0x0011);                                 // eori #$11,ccr
        assertCcr(0x0F);
        exec(0x027C, 0xF8FF);                                 // andi #$F8FF,sr
        assertEquals(0x200F, cpu.sr());
        exec(0x007C, 0x0300);                                 // ori #$300,sr
        assertEquals(0x230F, cpu.sr());
    }

    // ---------------------------------------------------------------- décalages

    private int shift(int op, int d0, int d1, int ccr) {
        cpu.d[0] = d0;
        cpu.d[1] = d1;
        cpu.setCcr(ccr);
        exec(op);
        return cpu.d[0];
    }

    @Test
    void aslSetsOverflowWhenSignChanges() {
        assertEquals(0x80, shift(0xE300, 0x40, 0, 0));       // asl.b #1,d0
        assertCcr(N | V);
        assertEquals(0x00, shift(0xE500, 0x40, 0, 0));       // asl.b #2,d0
        assertCcr(X | Z | V | C);
        assertEquals(0x80, shift(0xE300, 0xC0, 0, 0));
        assertCcr(X | N | C);
        assertEquals(0x80000000, shift(0xE3A0, 0x20000000, 2, 0));   // asl.l d1,d0
        assertCcr(N | V);
        assertEquals(0, shift(0xE3A0, 0x60000000, 3, 0));   // V reste levé
        assertCcr(X | Z | V | C);
    }

    @Test
    void arithmeticAndLogicalRightShifts() {
        assertEquals(0xC0, shift(0xE200, 0x81, 0, 0));       // asr.b #1,d0
        assertCcr(X | N | C);
        assertEquals(0x00, shift(0xE208, 0x01, 0, 0));       // lsr.b #1,d0
        assertCcr(X | Z | C);
        assertEquals(0x12347800, shift(0xE148, 0x12345678, 0, 0));   // lsl.w #8,d0
        assertCcr(0);
    }

    @Test
    void rotates() {
        assertEquals(0x01, shift(0xE318, 0x80, 0, 0));       // rol.b #1 : X intact
        assertCcr(C);
        assertEquals(0x80, shift(0xE218, 0x01, 0, X));       // ror.b #1
        assertCcr(X | N | C);
        assertEquals(0x01, shift(0xE310, 0x80, 0, X));       // roxl.b #1 avec X
        assertCcr(X | C);
        assertEquals(0x00, shift(0xE210, 0x01, 0, 0));       // roxr.b #1
        assertCcr(X | Z | C);
    }

    @Test
    void registerCountsZeroAndLarge() {
        assertEquals(0, shift(0xE3A8, 1, 32, 0));            // lsl.l d1,d0 par 32
        assertCcr(X | Z | C);
        assertEquals(0x80000000, shift(0xE3A8, 0x80000000, 64, X));  // 64 & 63 = 0
        assertCcr(X | N);
        assertEquals(0x05, shift(0xE230, 0x05, 0, X));       // roxr.b d1,d0 par 0 : C = X
        assertCcr(X | C);
    }

    @Test
    void memoryShift() {
        cpu.a[0] = 0x3000;
        bus.write16(0x3000, 0x4000);
        exec(0xE1D0);                                         // asl.w (a0)
        assertEquals(0x8000, bus.read16(0x3000));
        assertCcr(N | V);
    }

    // ---------------------------------------------------------------- BCD

    @Test
    void abcd() {
        cpu.d[0] = 0x45;
        cpu.d[1] = 0x38;
        cpu.setCcr(Z);
        exec(0xC101);                                         // abcd d1,d0
        assertEquals(0x83, cpu.d[0]);
        assertEquals(0, cpu.ccr() & (X | Z | C));
        cpu.d[0] = 0x99;
        cpu.d[1] = 0x01;
        cpu.setCcr(Z);
        exec(0xC101);
        assertEquals(0x00, cpu.d[0]);
        assertEquals(X | Z | C, cpu.ccr() & (X | Z | C));
        cpu.d[0] = 0x99;
        cpu.d[1] = 0x99;
        cpu.setCcr(X);
        exec(0xC101);                                         // 99 + 99 + 1 = 199
        assertEquals(0x99, cpu.d[0]);
        assertEquals(X | C, cpu.ccr() & (X | Z | C));
    }

    @Test
    void sbcdAndNbcd() {
        cpu.d[0] = 0x00;
        cpu.d[1] = 0x01;
        cpu.setCcr(0);
        exec(0x8101);                                         // sbcd d1,d0
        assertEquals(0x99, cpu.d[0]);
        assertEquals(X | C, cpu.ccr() & (X | Z | C));
        cpu.d[0] = 0x45;
        cpu.d[1] = 0x38;
        cpu.setCcr(X);
        exec(0x8101);                                         // 45 - 38 - 1
        assertEquals(0x06, cpu.d[0]);
        assertEquals(0, cpu.ccr() & (X | C));
        cpu.d[0] = 0x01;
        cpu.setCcr(0);
        exec(0x4800);                                         // nbcd d0
        assertEquals(0x99, cpu.d[0]);
        assertEquals(X | C, cpu.ccr() & (X | Z | C));
        cpu.d[0] = 0;
        cpu.setCcr(Z);
        exec(0x4800);
        assertEquals(0, cpu.d[0]);
        assertEquals(Z, cpu.ccr() & (X | Z | C));
    }

    @Test
    void abcdMemory() {
        cpu.a[0] = 0x3002;
        cpu.a[1] = 0x3012;
        bus.write8(0x3001, 0x12);
        bus.write8(0x3011, 0x34);
        cpu.setCcr(0);
        exec(0xC109);                                         // abcd -(a1),-(a0)
        assertEquals(0x46, bus.read8(0x3001));
        assertEquals(0x3001, cpu.a[0]);
        assertEquals(0x3011, cpu.a[1]);
    }

    // ---------------------------------------------------------------- MUL / DIV

    @Test
    void multiply() {
        cpu.d[0] = 0xFFFF;
        cpu.d[1] = 0xFFFF;
        exec(0xC0C1);                                         // mulu d1,d0
        assertEquals(0xFFFE0001, cpu.d[0]);
        assertCcr(N);
        cpu.d[0] = 0x1234FFFF;
        cpu.d[1] = 0xFFFF;
        exec(0xC1C1);                                         // muls d1,d0 : -1 × -1
        assertEquals(1, cpu.d[0]);
        assertCcr(0);
        cpu.d[0] = 0x8000;
        cpu.d[1] = 0x8000;
        exec(0xC1C1);
        assertEquals(0x40000000, cpu.d[0]);
        cpu.d[0] = 5;
        cpu.d[1] = 0;
        exec(0xC0C1);
        assertCcr(Z);
    }

    @Test
    void divideUnsigned() {
        cpu.d[0] = 100003;
        cpu.d[1] = 10;
        exec(0x80C1);                                         // divu d1,d0
        assertEquals(0x00032710, cpu.d[0]);
        assertCcr(0);
        cpu.d[0] = 0x10000;
        cpu.d[1] = 2;
        exec(0x80C1);
        assertEquals(0x00008000, cpu.d[0]);
        assertCcr(N);
        cpu.d[0] = 0x00100000;
        cpu.d[1] = 1;
        exec(0x80C1);                                         // dépassement
        assertEquals(0x00100000, cpu.d[0]);
        assertEquals(V, cpu.ccr() & (V | C));
    }

    @Test
    void divideSigned() {
        cpu.d[0] = -7;
        cpu.d[1] = 2;
        exec(0x81C1);                                         // divs d1,d0
        assertEquals(0xFFFFFFFD, cpu.d[0]);                    // reste -1, quotient -3
        assertCcr(N);
        cpu.d[0] = 7;
        cpu.d[1] = 0xFFFE;
        exec(0x81C1);                                         // 7 / -2
        assertEquals(0x0001FFFD, cpu.d[0]);
        cpu.d[0] = 0x80000000;
        cpu.d[1] = 0xFFFF;
        exec(0x81C1);                                         // dépassement
        assertEquals(0x80000000, cpu.d[0]);
        assertEquals(V, cpu.ccr() & (V | C));
    }

    @Test
    void divideByZeroTraps() {
        cpu.d[0] = 1;
        cpu.d[1] = 0;
        code(0x80C1);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_ZERO_DIVIDE), cpu.pc());
        assertEquals(SSP - 6, cpu.a[7]);
        assertEquals(0x2700, bus.read16(SSP - 6));
        assertEquals(CODE + 2, bus.read32(SSP - 4));
    }

    // ---------------------------------------------------------------- adressage

    @Test
    void postincrementAndPredecrement() {
        cpu.a[0] = 0x3000;
        bus.write8(0x3000, 0x5A);
        exec(0x1018);                                         // move.b (a0)+,d0
        assertEquals(0x5A, cpu.d[0]);
        assertEquals(0x3001, cpu.a[0]);
        cpu.d[0] = 0x77;
        exec(0x1F00);                                         // move.b d0,-(a7) : A7 pas de 2
        assertEquals(SSP - 2, cpu.a[7]);
        assertEquals(0x77, bus.read8(SSP - 2));
        exec(0x101F);                                         // move.b (a7)+,d0
        assertEquals(SSP, cpu.a[7]);
        cpu.a[0] = 0x3008;
        cpu.d[0] = 0xCAFEBABE;
        exec(0x2100);                                         // move.l d0,-(a0)
        assertEquals(0x3004, cpu.a[0]);
        assertEquals(0xCAFEBABE, bus.read32(0x3004));
    }

    @Test
    void displacementAndIndex() {
        cpu.a[0] = 0x3000;
        bus.write16(0x3006, 0x1234);
        exec(0x3028, 0x0006);                                 // move.w 6(a0),d0
        assertEquals(0x1234, cpu.d[0]);
        bus.write32(0x3000, 0x11223344);
        cpu.d[1] = 0x0001FFFC;                                // .W = -4
        exec(0x2030, 0x1004);                                 // move.l 4(a0,d1.w),d0
        assertEquals(0x11223344, cpu.d[0]);
        cpu.a[1] = 0x102;
        bus.write32(0x3100, 0x55667788);
        exec(0x2030, 0x98FE);                                 // move.l -2(a0,a1.l),d0
        assertEquals(0x55667788, cpu.d[0]);
    }

    @Test
    void absoluteAddressing() {
        bus.write16(0xFF8000, 0xBEEF);
        exec(0x3038, 0x8000);                                 // move.w $8000.w,d0 → $FF8000
        assertEquals(0xBEEF, cpu.d[0]);
        bus.write32(0x123456, 0x0BADF00D);
        exec(0x2039, 0x0012, 0x3456);                         // move.l $123456,d0
        assertEquals(0x0BADF00D, cpu.d[0]);
        cpu.d[0] = 0x42;
        exec(0x13C0, 0x0000, 0x3333);                         // move.b d0,$3333
        assertEquals(0x42, bus.read8(0x3333));
    }

    @Test
    void pcRelativeAndImmediate() {
        code(0x303A, 0x0006, 0x4E71, 0x4E71, 0xABCD);         // move.w 6(pc),d0 → CODE+8
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(0xABCD, cpu.d[0]);
        cpu.d[1] = 4;
        code(0x103B, 0x1002, 0x4E71, 0x4E71, 0x7700);         // move.b 2(pc,d1.w),d0 → CODE+8
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(0x77, cpu.d[0] & 0xFF);
        exec(0x103C, 0x0012);                                 // move.b #$12,d0
        assertEquals(0x12, cpu.d[0] & 0xFF);
        exec(0x203C, 0x8765, 0x4321);                         // move.l #$87654321,d0
        assertEquals(0x87654321, cpu.d[0]);
        assertCcr(N);
    }

    @Test
    void addressRegisterArithmetic() {
        cpu.d[0] = 0x8000;
        exec(0x3040);                                         // movea.w d0,a0
        assertEquals(0xFFFF8000, cpu.a[0]);
        cpu.a[0] = 0x1000;
        cpu.d[0] = 0xFFFF;
        cpu.setCcr(0x1F);
        exec(0xD0C0);                                         // adda.w d0,a0
        assertEquals(0x0FFF, cpu.a[0]);
        assertCcr(0x1F);
        cpu.a[0] = 0x10000;
        exec(0x5348);                                         // subq.w #1,a0 : sur 32 bits
        assertEquals(0xFFFF, cpu.a[0]);
        assertCcr(0x1F);
        cpu.a[0] = 0x3000;
        exec(0x43E8, 0x0008);                                 // lea 8(a0),a1
        assertEquals(0x3008, cpu.a[1]);
        exec(0x4850);                                         // pea (a0)
        assertEquals(0x3000, bus.read32(SSP - 4));
        cpu.a[0] = 5;
        cpu.d[0] = 5;
        exec(0xB1C0);                                         // cmpa.l d0,a0
        assertEquals(Z, cpu.ccr() & Z);
    }

    @Test
    void movem() {
        cpu.d[0] = 1;
        cpu.d[1] = 2;
        cpu.a[0] = 3;
        exec(0x48E7, 0xC080);                                 // movem.l d0-d1/a0,-(a7)
        assertEquals(SSP - 12, cpu.a[7]);
        assertEquals(1, bus.read32(SSP - 12));
        assertEquals(2, bus.read32(SSP - 8));
        assertEquals(3, bus.read32(SSP - 4));
        cpu.d[0] = 0;
        cpu.d[1] = 0;
        cpu.a[0] = 0;
        exec(0x4CDF, 0x0103);                                 // movem.l (a7)+,d0-d1/a0
        assertEquals(1, cpu.d[0]);
        assertEquals(2, cpu.d[1]);
        assertEquals(3, cpu.a[0]);
        assertEquals(SSP, cpu.a[7]);
    }

    @Test
    void movemWordSignExtendsAndPredecrementStoresInitialRegister() {
        cpu.a[0] = 0x3000;
        bus.write16(0x3000, 0x8001);
        bus.write16(0x3002, 0xFFFE);
        exec(0x4C98, 0x0201);                                 // movem.w (a0)+,d0/a1
        assertEquals(0xFFFF8001, cpu.d[0]);
        assertEquals(0xFFFFFFFE, cpu.a[1]);
        assertEquals(0x3004, cpu.a[0]);
        exec(0x48E7, 0x0001);                                 // movem.l a7,-(a7)
        assertEquals(SSP, bus.read32(SSP - 4));
        cpu.a[1] = 0x3100;
        cpu.d[0] = 0xAAAA5555;
        cpu.a[0] = 0x12345678;
        exec(0x48D1, 0x0101);                                 // movem.l d0/a0,(a1)
        assertEquals(0xAAAA5555, bus.read32(0x3100));
        assertEquals(0x12345678, bus.read32(0x3104));
    }

    // ---------------------------------------------------------------- divers

    @Test
    void branchesAndSubroutines() {
        code(0x6104, 0x4E71, 0x4E71, 0x4E75);                 // bsr.s +4 ; nop ; nop ; rts
        cpu.step();
        assertEquals(CODE + 6, cpu.pc());
        assertEquals(CODE + 2, bus.read32(SSP - 4));
        cpu.step();
        assertEquals(CODE + 2, cpu.pc());
        assertEquals(SSP, cpu.a[7]);

        cpu.setCcr(Z);
        code(0x6700, 0x0010);                                 // beq.w +$10
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(CODE + 2 + 0x10, cpu.pc());
        cpu.setCcr(0);
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(CODE + 4, cpu.pc());

        cpu.a[0] = 0x2000;
        code(0x4E90);                                         // jsr (a0)
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(0x2000, cpu.pc());
        assertEquals(CODE + 2, bus.read32(SSP - 4));
    }

    @Test
    void dbraLoop() {
        cpu.d[0] = 2;
        cpu.d[1] = 0;
        exec(0x5281, 0x51C8, 0xFFFC);                         // addq.l #1,d1 ; dbf d0,*-2
        assertEquals(3, cpu.d[1]);
        assertEquals(0xFFFF, cpu.d[0]);
    }

    @Test
    void sccAndTas() {
        cpu.d[0] = 0x12345600;
        cpu.setCcr(Z);
        exec(0x57C0);                                         // seq d0
        assertEquals(0x123456FF, cpu.d[0]);
        exec(0x56C0);                                         // sne d0
        assertEquals(0x12345600, cpu.d[0]);
        cpu.a[0] = 0x3000;
        bus.write8(0x3000, 0);
        exec(0x4AD0);                                         // tas (a0)
        assertEquals(0x80, bus.read8(0x3000));
        assertCcr(Z);
    }

    @Test
    void linkUnlk() {
        cpu.a[6] = 0xA6A6A6A6;
        exec(0x4E56, 0xFFF8);                                 // link a6,#-8
        assertEquals(SSP - 4, cpu.a[6]);
        assertEquals(SSP - 12, cpu.a[7]);
        assertEquals(0xA6A6A6A6, bus.read32(SSP - 4));
        exec(0x4E5E);                                         // unlk a6
        assertEquals(0xA6A6A6A6, cpu.a[6]);
        assertEquals(SSP, cpu.a[7]);
    }

    @Test
    void rtrRestoresCcrOnly() {
        cpu.a[7] = SSP - 6;
        bus.write16(SSP - 6, 0xFF1F);
        bus.write32(SSP - 4, 0x2000);
        code(0x4E77);                                         // rtr
        cpu.step();
        assertEquals(0x2000, cpu.pc());
        assertEquals(0x271F, cpu.sr());
    }

    @Test
    void movepExgSwapExt() {
        cpu.a[0] = 0x3000;
        cpu.d[0] = 0x11223344;
        exec(0x01C8, 0x0000);                                 // movep.l d0,0(a0)
        assertEquals(0x11, bus.read8(0x3000));
        assertEquals(0x22, bus.read8(0x3002));
        assertEquals(0x33, bus.read8(0x3004));
        assertEquals(0x44, bus.read8(0x3006));
        assertEquals(0, bus.read8(0x3001));
        cpu.d[1] = 0xFFFF0000;
        exec(0x0308, 0x0000);                                 // movep.w 0(a0),d1
        assertEquals(0xFFFF1122, cpu.d[1]);
        cpu.d[0] = 1;
        cpu.d[1] = 2;
        exec(0xC141);                                         // exg d0,d1
        assertEquals(2, cpu.d[0]);
        assertEquals(1, cpu.d[1]);
        cpu.a[0] = 10;
        cpu.a[1] = 20;
        exec(0xC149);                                         // exg a0,a1
        assertEquals(20, cpu.a[0]);
        exec(0xC189);                                         // exg d0,a1
        assertEquals(10, cpu.d[0]);
        assertEquals(2, cpu.a[1]);
        cpu.d[0] = 0x12345678;
        exec(0x4840);                                         // swap d0
        assertEquals(0x56781234, cpu.d[0]);
        cpu.d[0] = 0x12345680;
        exec(0x4880);                                         // ext.w d0
        assertEquals(0x1234FF80, cpu.d[0]);
        exec(0x48C0);                                         // ext.l d0
        assertEquals(0xFFFFFF80, cpu.d[0]);
        assertCcr(N);
    }

    @Test
    void clrTst() {
        cpu.d[0] = 0x12345678;
        exec(0x4240);                                         // clr.w d0
        assertEquals(0x12340000, cpu.d[0]);
        assertCcr(Z);
        exec(0x4A80);                                         // tst.l d0
        assertCcr(0);
    }

    @Test
    void bitOperations() {
        cpu.d[0] = 0x08;
        exec(0x0800, 0x0003);                                 // btst #3,d0
        assertEquals(0, cpu.ccr() & Z);
        cpu.d[1] = 33;
        exec(0x03C0);                                         // bset d1,d0 : bit 33 & 31 = 1
        assertEquals(0x0A, cpu.d[0]);
        cpu.a[0] = 0x3000;
        bus.write8(0x3000, 0x01);
        exec(0x0890, 0x0000);                                 // bclr #0,(a0)
        assertEquals(0, bus.read8(0x3000));
        assertEquals(0, cpu.ccr() & Z);
        exec(0x0850, 0x0009);                                 // bchg #9,(a0) : 9 & 7 = 1
        assertEquals(0x02, bus.read8(0x3000));
        assertEquals(Z, cpu.ccr() & Z);
    }

    @Test
    void cmpm() {
        cpu.a[0] = 0x3000;
        cpu.a[1] = 0x3010;
        bus.write8(0x3000, 5);
        bus.write8(0x3010, 5);
        exec(0xB308);                                         // cmpm.b (a0)+,(a1)+
        assertEquals(Z, cpu.ccr() & Z);
        assertEquals(0x3001, cpu.a[0]);
        assertEquals(0x3011, cpu.a[1]);
    }

    @Test
    void moveUspAndReset() {
        cpu.a[0] = 0x6000;
        exec(0x4E60);                                         // move a0,usp
        assertEquals(0x6000, cpu.usp());
        exec(0x4E69);                                         // move usp,a1
        assertEquals(0x6000, cpu.a[1]);
        boolean[] reset = new boolean[1];
        cpu.setResetListener(() -> reset[0] = true);
        exec(0x4E70);                                         // reset
        assertTrue(reset[0]);
    }

    // ---------------------------------------------------------------- exceptions

    @Test
    void trapStacksPcAfterInstruction() {
        code(0x4E43);                                         // trap #3
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_TRAP_0 + 3), cpu.pc());
        assertEquals(SSP - 6, cpu.a[7]);
        assertEquals(0x2700, bus.read16(SSP - 6));
        assertEquals(CODE + 2, bus.read32(SSP - 4));
    }

    @Test
    void userModeTrapSwitchesStacksAndRteReturns() {
        cpu.setUsp(0x6000);
        cpu.setSr(0x0000);
        assertEquals(0x6000, cpu.a[7]);
        assertFalse(cpu.isSupervisor());
        bus.write16(handler(Cpu68000.VEC_TRAP_0), 0x4E73);  // rte
        code(0x4E40);                                         // trap #0
        cpu.step();
        assertTrue(cpu.isSupervisor());
        assertEquals(SSP - 6, cpu.a[7]);
        assertEquals(0x6000, cpu.usp());
        assertEquals(0x0000, bus.read16(SSP - 6));
        cpu.step();                                           // rte
        assertFalse(cpu.isSupervisor());
        assertEquals(CODE + 2, cpu.pc());
        assertEquals(0x6000, cpu.a[7]);
        assertEquals(SSP, cpu.ssp());
    }

    @Test
    void privilegeViolation() {
        cpu.setUsp(0x6000);
        cpu.setSr(0x0000);
        code(0x46FC, 0x2700);                                 // move #$2700,sr en mode utilisateur
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_PRIVILEGE), cpu.pc());
        assertEquals(CODE, bus.read32(SSP - 4));
        cpu.setSr(0x0000);
        code(0x4E73);                                         // rte en mode utilisateur
        cpu.setPc(CODE);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_PRIVILEGE), cpu.pc());
    }

    @Test
    void illegalAndLineEmulators() {
        int[][] cases = {
            {0x4AFC, Cpu68000.VEC_ILLEGAL},                   // ILLEGAL
            {0x4E7A, Cpu68000.VEC_ILLEGAL},                   // MOVEC (68010+)
            {0x4E74, Cpu68000.VEC_ILLEGAL},                   // RTD (68010+)
            {0x1040, Cpu68000.VEC_ILLEGAL},                   // move.b d0,a0 : interdit
            {0xA123, Cpu68000.VEC_LINE_A},
            {0xF200, Cpu68000.VEC_LINE_F},
        };
        for (int[] c : cases) {
            cpu.reset();
            code(c[0]);
            cpu.step();
            assertEquals(handler(c[1]), cpu.pc(), String.format("opcode %04X", c[0]));
            assertEquals(CODE, bus.read32(SSP - 4), "PC empilé = instruction fautive");
        }
    }

    @Test
    void decoderValidity() {
        assertTrue(Cpu68000.isValidOpcode(0x4E71));
        assertTrue(Cpu68000.isValidOpcode(0x13C0));           // move.b d0,abs.l
        assertTrue(Cpu68000.isValidOpcode(0x203A));           // move.l d16(pc),d0
        assertFalse(Cpu68000.isValidOpcode(0x25C0));          // move.l d0,d16(pc)
        assertFalse(Cpu68000.isValidOpcode(0x0E00));          // MOVES
        assertFalse(Cpu68000.isValidOpcode(0x4AFC));
        assertFalse(Cpu68000.isValidOpcode(0x0C3A));          // cmpi.b #,d16(pc) : 68020
        assertTrue(Cpu68000.isValidOpcode(0x083A));           // btst #n,d16(pc)
    }

    @Test
    void addressErrorOnOddDataAccess() {
        cpu.a[0] = 0x3001;
        code(0x3010);                                         // move.w (a0),d0
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_ADDRESS_ERROR), cpu.pc());
        int sp = SSP - 14;
        assertEquals(sp, cpu.a[7]);
        assertEquals(0x10 | 0x08 | 0x05, bus.read16(sp));    // lecture, donnée, superviseur
        assertEquals(0x3001, bus.read32(sp + 2));
        assertEquals(0x3010, bus.read16(sp + 6));
        assertEquals(0x2700, bus.read16(sp + 8));
    }

    @Test
    void addressErrorOnOddInstructionFetch() {
        cpu.a[0] = 0x3001;
        code(0x4ED0);                                         // jmp (a0)
        cpu.step();
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_ADDRESS_ERROR), cpu.pc());
        assertEquals(0x10 | 0x06, bus.read16(SSP - 14));     // lecture, instruction, superviseur
        assertEquals(0x3001, bus.read32(SSP - 12));
    }

    @Test
    void doubleFaultHalts() {
        cpu.setSsp(0x8001);
        code(0x4E40);
        cpu.step();
        assertTrue(cpu.isHalted());
        assertEquals(4, cpu.step());
    }

    @Test
    void chkAndTrapv() {
        cpu.d[0] = 11;
        cpu.d[1] = 10;
        code(0x4181);                                         // chk d1,d0
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_CHK), cpu.pc());
        assertEquals(0, cpu.ccr() & N);
        assertEquals(CODE + 2, bus.read32(SSP - 4));
        cpu.reset();
        cpu.d[0] = 0xFFFF;
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_CHK), cpu.pc());
        assertEquals(N, cpu.ccr() & N);
        cpu.reset();
        cpu.d[0] = 5;
        cpu.step();
        assertEquals(CODE + 2, cpu.pc());

        cpu.reset();
        cpu.setCcr(V);
        code(0x4E76);                                         // trapv
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_TRAPV), cpu.pc());
        cpu.reset();
        cpu.setCcr(0);
        cpu.step();
        assertEquals(CODE + 2, cpu.pc());
    }

    @Test
    void traceAfterInstruction() {
        cpu.setSr(0xA700);
        code(0x4E71);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_TRACE), cpu.pc());
        assertEquals(CODE + 2, bus.read32(SSP - 4));
        assertEquals(0xA700, bus.read16(SSP - 6));
        assertEquals(0, cpu.sr() & 0x8000);
    }

    // ---------------------------------------------------------------- interruptions

    @Test
    void autovectoredInterruptRaisesMask() {
        cpu.setSr(0x2200);
        code(0x4E71, 0x4E71);
        cpu.setInterruptLine(2);
        cpu.step();                                           // niveau 2 masqué
        assertEquals(CODE + 2, cpu.pc());
        cpu.setInterruptLine(3);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_SPURIOUS + 3), cpu.pc());
        assertEquals(0x2300, cpu.sr());
        assertEquals(0x2200, bus.read16(SSP - 6));
        assertEquals(CODE + 2, bus.read32(SSP - 4));
    }

    @Test
    void level1InterruptFromUserMode() {
        cpu.setUsp(0x6000);
        cpu.setSr(0x0000);
        code(0x4E71);
        cpu.setInterruptLine(1);
        assertTrue(cpu.interruptPending());
        cpu.step();
        assertEquals(handler(25), cpu.pc());                  // $64
        assertEquals(0x2100, cpu.sr());
        assertEquals(SSP - 6, cpu.a[7]);
        assertEquals(0x6000, cpu.usp());
    }

    @Test
    void nonMaskableInterruptOnRisingEdge() {
        code(0x4E71);
        cpu.setInterruptLine(7);
        cpu.step();
        assertEquals(handler(Cpu68000.VEC_SPURIOUS + 7), cpu.pc());
        cpu.step();                                           // ligne toujours à 7 : pas repris
        assertEquals(handler(Cpu68000.VEC_SPURIOUS + 7) + 2, cpu.pc());
    }

    @Test
    void stopWaitsForInterrupt() {
        code(0x4E72, 0x2000);                                 // stop #$2000
        cpu.step();
        assertTrue(cpu.isStopped());
        assertEquals(0x2000, cpu.sr());
        assertEquals(4, cpu.step());
        assertEquals(CODE + 4, cpu.pc());
        cpu.setInterruptLine(4);
        cpu.step();
        assertFalse(cpu.isStopped());
        assertEquals(handler(Cpu68000.VEC_SPURIOUS + 4), cpu.pc());
        assertEquals(CODE + 4, bus.read32(SSP - 4));
    }

    @Test
    void immediateInterruptApi() {
        cpu.setSr(0x2300);
        assertFalse(cpu.interrupt(3));
        assertTrue(cpu.interrupt(6));
        assertEquals(handler(Cpu68000.VEC_SPURIOUS + 6), cpu.pc());
        assertEquals(0x2600, cpu.sr());
        code(0x4E71);
        assertTrue(cpu.step() >= 44);                          // coût de l'interruption reporté
    }

    @Test
    void cyclesAreCounted() {
        code(0x4E71);
        assertEquals(4, cpu.step());
        cpu.d[0] = 0;
        cpu.d[1] = 3;
        code(0xE3A8);                                         // lsl.l d1,d0 : 8 + 2n
        cpu.setPc(CODE);
        assertEquals(14, cpu.step());
    }
}
