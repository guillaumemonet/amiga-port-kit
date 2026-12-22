package fr.eloane.kit.oracle;

import java.util.ArrayList;
import java.util.List;

/**
 * Chipset minimal pour les tests de la machine : registres mémorisés, INTENA/INTREQ avec la
 * sémantique SET/CLR et les niveaux d'interruption de Paula, faisceau PAL qui avance, interruption
 * VERTB levée à chaque fin d'image.
 */
final class StubChipset implements Chipset {

    /** Une écriture reçue : registre, valeur. */
    record Write(int register, int value) {
    }

    final int[] regs = new int[0x100];
    final List<Write> writes = new ArrayList<>();
    final int[] joy = new int[2];
    int intena;
    int intreq;
    int line;
    int cycle;
    long frames;
    long colorClocks;
    private final PaulaLog paula = new PaulaLog();

    @Override
    public void attach(byte[] chipRam) {
    }

    @Override
    public int read(int register) {
        return switch (register) {
            case 0x01C -> intena;
            case 0x01E -> intreq;
            case 0x006 -> ((line & 0xFF) << 8) | (cycle & 0xFF);
            default -> regs[register >> 1];
        };
    }

    @Override
    public void write(int register, int value) {
        writes.add(new Write(register, value));
        switch (register) {
            case 0x09A -> intena = setClr(intena, value);
            case 0x09C -> intreq = setClr(intreq, value);
            default -> regs[register >> 1] = value & 0xFFFF;
        }
    }

    private static int setClr(int reg, int value) {
        return (value & 0x8000) != 0 ? reg | (value & 0x7FFF) : reg & ~value;
    }

    @Override
    public void advance(int clocks) {
        colorClocks += clocks;
        cycle += clocks;
        while (cycle >= CYCLES_PER_LINE) {
            cycle -= CYCLES_PER_LINE;
            if (++line >= LINES_PER_FRAME) {
                line = 0;
                frames++;
                intreq |= 0x0020;
            }
        }
    }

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
        return false;
    }

    @Override
    public int interruptLevel() {
        if ((intena & 0x4000) == 0) {
            return 0;
        }
        int p = intena & intreq & 0x3FFF;
        if ((p & 0x6000) != 0) {
            return 6;
        }
        if ((p & 0x1800) != 0) {
            return 5;
        }
        if ((p & 0x0780) != 0) {
            return 4;
        }
        if ((p & 0x0070) != 0) {
            return 3;
        }
        if ((p & 0x0008) != 0) {
            return 2;
        }
        return (p & 0x0007) != 0 ? 1 : 0;
    }

    @Override
    public long frameCount() {
        return frames;
    }

    @Override
    public Frame frame() {
        return new Frame(new int[0], 0, 0, 0, 0);
    }

    @Override
    public void setJoystick(int port, int joyDat) {
        joy[port & 1] = joyDat;
    }

    @Override
    public PaulaLog paula() {
        return paula;
    }
}
