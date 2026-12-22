package fr.eloane.kit.oracle;

/**
 * Le bus 24 bits vu par le 68000 : big-endian, adresses masquées à 24 bits par l'appelant
 * ({@code a & 0xFFFFFF}). Les accès mot et long à une adresse impaire sont refusés par le
 * processeur (erreur d'adresse) avant d'arriver ici.
 */
public interface Bus {

    int read8(int address);

    int read16(int address);

    int read32(int address);

    void write8(int address, int value);

    void write16(int address, int value);

    void write32(int address, int value);
}
