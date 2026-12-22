package fr.eloane.kit.oracle;

/**
 * La copper d'Agnus/Alice.
 *
 * <p>Minutage modélisé : la copper n'utilise que les cycles couleur <b>pairs</b> laissés libres
 * par le DMA des plans. Une instruction lit deux mots, donc prend deux créneaux libres :
 * <ul>
 * <li>MOVE : l'écriture du registre a lieu au cycle du second mot (horodatée par ce cycle : un
 *     registre de Denise change donc au pixel lores {@code 2 × cycle + 3}) ;</li>
 * <li>WAIT : le comparateur est évalué à chaque cycle pair, même occupé par les plans ; quand il
 *     est vrai au cycle {@code h}, la lecture suivante a lieu au premier créneau libre
 *     {@code ≥ h + 2} ;</li>
 * <li>SKIP : comparaison au cycle du second mot ; si vraie, l'instruction suivante est sautée.</li>
 * <li>COPJMP1/2 écrit par la copper elle-même : deux créneaux perdus avant la première lecture à
 *     la nouvelle adresse (comme WinUAE : lecture factice puis attente). Sans eux, une
 *     liste qui change les pointeurs de sprites juste après le saut le ferait avant la lecture du
 *     sprite 2 sur la même ligne, et ce sprite ne serait jamais affiché.</li>
 * </ul>
 * Comparaison : V7-V0 (V7 jamais masqué) puis H8-H2 (bit 0 ignoré), avec les masques VE/HE ; BFD
 * (bit 15 du second mot) à 0 attend en plus la fin du blitter. Sans CDANG, un MOVE vers un
 * registre inférieur à $80 arrête la copper ; avec CDANG (ECS/AGA), tout est permis.
 */
final class Copper {

    static final int FETCH1 = 0;
    static final int FETCH2 = 1;
    static final int WAIT = 2;
    static final int STOPPED = 3;
    static final int JUMP_DELAY1 = 4;
    static final int JUMP_DELAY2 = 5;

    int lc1;
    int lc2;
    int pc;
    int ir1;
    int ir2;
    int state = STOPPED;
    boolean cdang;

    void jump(int lc) {
        pc = lc;
        state = FETCH1;
    }

    /** Un cycle pair : {@code slotFree} dit si le DMA des plans laisse le créneau. */
    void cycle(AgaChipset cs, int line, int hpos, boolean slotFree) {
        switch (state) {
            case WAIT -> {
                if (compare(line, hpos, cs.blitterBusy())) {
                    state = FETCH1;
                }
            }
            case FETCH1 -> {
                if (slotFree) {
                    ir1 = cs.chipWord(pc);
                    pc = (pc + 2) & 0x1FFFFE;
                    state = FETCH2;
                }
            }
            case FETCH2 -> {
                if (slotFree) {
                    ir2 = cs.chipWord(pc);
                    pc = (pc + 2) & 0x1FFFFE;
                    if ((ir1 & 1) == 0) {
                        int reg = ir1 & 0x1FE;
                        if (reg < (cdang ? 0 : 0x80)) {
                            state = STOPPED;
                        } else {
                            state = FETCH1;
                            cs.write(reg, ir2);
                            if (reg == 0x088 || reg == 0x08A) {
                                state = JUMP_DELAY1;
                            }
                        }
                    } else if ((ir2 & 1) == 0) {
                        state = WAIT;
                    } else {
                        state = FETCH1;
                        if (compare(line, hpos, cs.blitterBusy())) {
                            pc = (pc + 4) & 0x1FFFFE;
                        }
                    }
                }
            }
            case JUMP_DELAY1 -> {
                if (slotFree) {
                    state = JUMP_DELAY2;
                }
            }
            case JUMP_DELAY2 -> {
                if (slotFree) {
                    state = FETCH1;
                }
            }
            default -> {
            }
        }
    }

    private boolean compare(int line, int hpos, boolean blitBusy) {
        if ((ir2 & 0x8000) == 0 && blitBusy) {
            return false;
        }
        int vm = ((ir2 >> 8) & 0x7F) | 0x80;
        int hm = ir2 & 0xFE;
        int v = line & vm & 0xFF;
        int vp = (ir1 >> 8) & vm;
        if (v != vp) {
            return v > vp;
        }
        return (hpos & hm) >= (ir1 & 0xFE & hm);
    }
}
