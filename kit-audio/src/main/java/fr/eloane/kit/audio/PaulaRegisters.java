package fr.eloane.kit.audio;

/**
 * Les registres audio de l'Amiga devant une {@link Paula} du kit, pour les portages qui émulent le
 * 68000 ou rejouent le code d'origine registre par registre : AUDxLC, AUDxLEN, AUDxPER, AUDxVOL et
 * DMACON, lus dans la mémoire « chip » du jeu.
 *
 * <p>Comme sur le circuit : allumer le DMA d'une voie lance le bloc LC/LEN, qui reboucle sans fin ;
 * LC et LEN écrits pendant le son ne servent qu'à la reprise suivante (c'est ainsi que les
 * lecteurs donnent la boucle d'un instrument). Chaque départ de bloc lève l'interruption audio de la
 * voie, que le jeu relève avec {@link #interrupts}. Les échantillons sont lus dans le tableau donné,
 * pendant le rendu : ce que le jeu y écrit s'entend.
 *
 * <p>Le rendu se fait par blocs et non à la ligne de balayage : la reprise de boucle et
 * l'interruption tombent au bon échantillon, mais le jeu ne les voit qu'à son appel suivant.
 * Sans modulation (ADKCON) ni écriture directe (AUDxDAT).
 */
public final class PaulaRegisters {

    /** Adresses des registres, depuis le début des registres du circuit (0xDFF000). */
    public static final int DMACON = 0x096, AUD0LC = 0x0A0, AUD3VOL = 0x0D8;
    private static final int DMAEN = 0x200, SET = 0x8000;

    private final Paula paula;
    private final byte[] chip;
    private final int[] lc = new int[4], len = new int[4], seen = new int[4];
    private int dmacon;

    /** @param chip la mémoire chip du jeu ; une adresse au-delà de sa fin donne du silence */
    public PaulaRegisters(Paula paula, byte[] chip) {
        this.paula = paula;
        this.chip = chip;
    }

    public Paula paula() {
        return paula;
    }

    /**
     * Écrit un mot dans un registre ; {@code reg} est l'adresse depuis 0xDFF000 ou l'adresse
     * complète (0xDFF0A0…). Les registres qui ne sont pas ceux du son sont ignorés.
     */
    public void write(int reg, int value) {
        reg &= 0x1FE;
        value &= 0xFFFF;
        if (reg == DMACON) {
            dmacon(value);
            return;
        }
        if (reg < AUD0LC || reg > AUD3VOL) {
            return;
        }
        int c = (reg - AUD0LC) >> 4;
        Paula.Channel ch = paula.channel(c);
        switch (reg & 0xF) {
            case 0x0 -> {
                lc[c] = (lc[c] & 0xFFFF) | (value << 16);
                relatch(c);
            }
            case 0x2 -> {
                lc[c] = (lc[c] & 0xFFFF0000) | (value & 0xFFFE);
                relatch(c);
            }
            case 0x4 -> {
                len[c] = value;
                relatch(c);
            }
            case 0x6 -> ch.period(value);
            case 0x8 -> ch.volume(Math.min(64, value & 0x7F));
            default -> {
            }
        }
    }

    /** DMACON : bit 15 à 1, les bits donnés s'allument ; à 0, ils s'éteignent. */
    public void dmacon(int value) {
        int before = audio(dmacon);
        dmacon = (value & SET) != 0 ? dmacon | (value & 0x7FFF) : dmacon & ~value;
        int now = audio(dmacon);
        for (int c = 0; c < 4; c++) {
            int bit = 1 << c;
            if ((now & bit) != 0 && (before & bit) == 0) {
                int[] b = block(c);
                Paula.Channel ch = paula.channel(c);
                ch.trigger(chip, b[0], b[1]);
                ch.loop(chip, b[0], b[1]);
            } else if ((now & bit) == 0 && (before & bit) != 0) {
                paula.channel(c).stop();
            }
        }
    }

    /** Valeur de DMACON (lecture : DMACONR). */
    public int dmacon() {
        return dmacon;
    }

    /**
     * Voies dont un bloc est parti depuis l'appel précédent : bit c pour la voie c (bits 7 à 10 de
     * INTREQ une fois décalés de 7).
     */
    public int interrupts() {
        int bits = 0;
        for (int c = 0; c < 4; c++) {
            int b = paula.channel(c).blocks();
            if (b != seen[c]) {
                seen[c] = b;
                bits |= 1 << c;
            }
        }
        return bits;
    }

    private static int audio(int dmacon) {
        return (dmacon & DMAEN) != 0 ? dmacon & 0xF : 0;
    }

    /** Le bloc LC/LEN de la voie en octets, borné à la mémoire ; LEN 0 vaut 65 536 mots. */
    private int[] block(int c) {
        int start = lc[c] & 0x1FFFFE;
        int bytes = (len[c] == 0 ? 0x10000 : len[c]) * 2;
        if (start >= chip.length) {
            return new int[]{0, 0};
        }
        return new int[]{start, Math.min(bytes, chip.length - start)};
    }

    /** Pendant le son, LC et LEN ne prennent effet qu'à la reprise : la boucle suivante. */
    private void relatch(int c) {
        if ((audio(dmacon) & (1 << c)) != 0) {
            int[] b = block(c);
            paula.channel(c).loop(chip, b[0], b[1]);
        }
    }
}
