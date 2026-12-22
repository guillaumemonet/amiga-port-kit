package fr.eloane.kit.oracle;

/** 16 Mo de RAM plate pour les tests du processeur. */
final class RamBus implements Bus {

    final byte[] mem = new byte[1 << 24];

    @Override
    public int read8(int address) {
        return mem[address & 0xFFFFFF] & 0xFF;
    }

    @Override
    public int read16(int address) {
        return (read8(address) << 8) | read8(address + 1);
    }

    @Override
    public int read32(int address) {
        return (read16(address) << 16) | read16(address + 2);
    }

    @Override
    public void write8(int address, int value) {
        mem[address & 0xFFFFFF] = (byte) value;
    }

    @Override
    public void write16(int address, int value) {
        write8(address, value >> 8);
        write8(address + 1, value);
    }

    @Override
    public void write32(int address, int value) {
        write16(address, value >>> 16);
        write16(address + 2, value);
    }
}
