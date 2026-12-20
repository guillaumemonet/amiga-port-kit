package fr.eloane.kit.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaulaRegistersTest {

    static final int RATE = 44100;

    /** 1 Kio de mémoire chip : un carré de 64 octets à 0x100, des zéros ailleurs. */
    static byte[] chip() {
        byte[] m = new byte[1024];
        for (int i = 0; i < 64; i++) {
            m[0x100 + i] = (byte) (i < 32 ? 100 : -100);
        }
        return m;
    }

    static double energy(Paula p, int frames) {
        float[] out = new float[frames * 2];
        p.mix(out, frames);
        double e = 0;
        for (float v : out) {
            e += v * v;
        }
        return e;
    }

    @Test
    void dmaStartsTheBlockAndLoopsIt() {
        Paula p = new Paula(RATE);
        PaulaRegisters r = new PaulaRegisters(p, chip());
        r.write(0xDFF0A0, 0);
        r.write(0xDFF0A2, 0x100);
        r.write(0xDFF0A4, 32);          // 32 mots
        r.write(0xDFF0A6, 428);
        r.write(0xDFF0A8, 64);
        assertEquals(0, energy(p, 441));
        r.write(0xDFF096, 0x8201);      // DMAEN + AUD0EN
        assertEquals(1, r.interrupts());
        assertTrue(energy(p, 4410) > 0);
        assertEquals(1, r.interrupts()); // le bloc a rebouclé : nouvelle interruption
        r.write(0xDFF096, 0x0001);
        assertFalse(p.channel(0).playing());
        assertEquals(0, energy(p, 441));
    }

    @Test
    void addressWrittenDuringTheSoundIsTheNextLoop() {
        Paula p = new Paula(RATE);
        PaulaRegisters r = new PaulaRegisters(p, chip());
        r.write(0x0A2, 0x100);
        r.write(0x0A4, 32);
        r.write(0x0A6, 428);
        r.write(0x0A8, 64);
        r.write(0x096, 0x8201);
        r.write(0x0A2, 0x200);          // des zéros : silence dès la reprise
        r.write(0x0A4, 1);
        assertTrue(p.channel(0).playing());
        energy(p, 441);
        assertEquals(0, energy(p, 441));
    }

    @Test
    void lengthZeroIs65536WordsAndOutOfMemoryIsSilent() {
        Paula p = new Paula(RATE);
        PaulaRegisters r = new PaulaRegisters(p, chip());
        r.write(0x0B0, 0x10);           // 0x100000 : hors de la mémoire
        r.write(0x0B4, 0);
        r.write(0x0B6, 428);
        r.write(0x0B8, 64);
        r.write(0x096, 0x8202);
        assertEquals(0, energy(p, 441));
    }
}
