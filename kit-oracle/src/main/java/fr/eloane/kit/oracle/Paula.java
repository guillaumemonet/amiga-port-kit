package fr.eloane.kit.oracle;

/**
 * Registres audio de Paula ($0A0-$0DE), journalisés dans un {@link PaulaLog}, et interruptions
 * AUD0-3 approchées : aucun son n'est produit. Quand le DMA d'une voie s'allume, l'interruption de
 * la voie tombe une période d'échantillon plus tard (lecture du premier mot, rechargement de
 * AUDxLC/AUDxLEN dans les compteurs internes), puis à chaque bloc de {@code LEN × 2 × PER} cycles
 * couleur (PER minimum 124). Le contenu des échantillons n'est pas lu.
 */
final class Paula {

    final PaulaLog log = new PaulaLog();
    final int[] lc = new int[4];
    final int[] len = new int[4];
    final int[] per = new int[4];
    final int[] vol = new int[4];
    final int[] dat = new int[4];
    private final boolean[] on = new boolean[4];
    private final long[] next = new long[4];
    private int running;

    void write(int reg, int v, long frame, int line) {
        log.record(frame, line, reg, v);
        int ch = (reg - 0x0A0) >> 4;
        if (ch < 0 || ch > 3) {
            return;
        }
        switch (reg & 0xF) {
            case 0x0 -> lc[ch] = (v & 0x1F) << 16 | (lc[ch] & 0xFFFF);
            case 0x2 -> lc[ch] = (lc[ch] & 0x1F0000) | (v & 0xFFFE);
            case 0x4 -> len[ch] = v;
            case 0x6 -> per[ch] = v;
            case 0x8 -> vol[ch] = v & 0x7F;
            case 0xA -> dat[ch] = v;
            default -> {
            }
        }
    }

    private long period(int ch) {
        int p = per[ch] == 0 ? 0x10000 : per[ch];
        return Math.max(124, p);
    }

    /** DMACON a changé : allume ou éteint le DMA des voies. */
    void dmacon(int dmacon, long clock) {
        for (int ch = 0; ch < 4; ch++) {
            boolean en = (dmacon & 0x200) != 0 && (dmacon & (1 << ch)) != 0;
            if (en && !on[ch]) {
                on[ch] = true;
                next[ch] = clock + period(ch);
            } else if (!en) {
                on[ch] = false;
            }
        }
        running = 0;
        for (int ch = 0; ch < 4; ch++) {
            running += on[ch] ? 1 : 0;
        }
    }

    boolean active() {
        return running != 0;
    }

    /** Bits INTREQ (AUD0-3) à lever à l'horloge {@code clock}. */
    int tick(long clock) {
        int bits = 0;
        for (int ch = 0; ch < 4; ch++) {
            if (on[ch] && clock >= next[ch]) {
                bits |= 0x80 << ch;
                long words = len[ch] == 0 ? 0x10000 : len[ch];
                next[ch] = clock + words * 2 * period(ch);
            }
        }
        return bits;
    }
}
