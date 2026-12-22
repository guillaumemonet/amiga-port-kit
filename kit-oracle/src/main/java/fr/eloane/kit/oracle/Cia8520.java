package fr.eloane.kit.oracle;

/**
 * Un CIA MOS 8520 (Complex Interface Adapter) tel que l'Amiga l'utilise : deux ports 8 bits avec
 * registres de direction, deux temporisateurs 16 bits (A et B), le compteur « TOD » 24 bits avec
 * alarme, le registre à décalage série (clavier sur le CIA-A) et le registre d'interruptions.
 *
 * <p>Registres (numéro = bits 8-11 de l'adresse) : 0 PRA, 1 PRB, 2 DDRA, 3 DDRB, 4 TALO, 5 TAHI,
 * 6 TBLO, 7 TBHI, 8 TOD bas, 9 TOD milieu, A TOD haut, C SDR, D ICR, E CRA, F CRB.
 *
 * <p>Simplifications : les temporisateurs comptent l'horloge E (CPU / 10) ou, pour B, les
 * débordements de A ; l'entrée CNT n'est pas modélisée (toujours haute) ; un octet écrit dans
 * SDR en mode sortie est « émis » immédiatement (bit SP de l'ICR). La période d'un temporisateur
 * de valeur N est de N + 1 tops, comme sur le circuit réel.
 */
public final class Cia8520 {

    /** Bits de l'ICR. */
    public static final int ICR_TA = 0x01;
    public static final int ICR_TB = 0x02;
    public static final int ICR_ALARM = 0x04;
    public static final int ICR_SP = 0x08;
    public static final int ICR_FLAG = 0x10;

    private int pra;
    private int prb;
    private int ddra;
    private int ddrb;
    /** Niveaux présents sur les broches des ports configurées en entrée. */
    private int inputA = 0xFF;
    private int inputB = 0xFF;

    private int taLatch;
    private int taCounter;
    private int tbLatch;
    private int tbCounter;
    private int cra;
    private int crb;

    private int tod;
    private int todAlarm;
    private int todLatch;
    private boolean todLatched;
    private boolean todStopped;

    private int sdr;
    private int icrData;
    private int icrMask;

    private Runnable serialHandshake;

    public Cia8520() {
        reset();
    }

    /** Remise à zéro (broche /RES) : ports en entrée, temporisateurs arrêtés, interruptions masquées. */
    public void reset() {
        pra = 0;
        prb = 0;
        ddra = 0;
        ddrb = 0;
        taLatch = 0xFFFF;
        taCounter = 0xFFFF;
        tbLatch = 0xFFFF;
        tbCounter = 0xFFFF;
        cra = 0;
        crb = 0;
        tod = 0;
        todAlarm = 0;
        todLatched = false;
        todStopped = false;
        sdr = 0;
        icrData = 0;
        icrMask = 0;
    }

    /** Appelé quand le programme termine la poignée de main série (bit SPMODE de CRA 1 → 0). */
    void setSerialHandshake(Runnable r) {
        serialHandshake = r;
    }

    /** Niveaux des broches du port A vues en entrée. */
    public void setInputA(int value) {
        inputA = value & 0xFF;
    }

    public void setInputB(int value) {
        inputB = value & 0xFF;
    }

    /** Sortie du port A (bits en sortie : latch ; en entrée : 1 par tirage). */
    public int outputA() {
        return (pra & ddra) | (~ddra & 0xFF);
    }

    public int outputB() {
        return (prb & ddrb) | (~ddrb & 0xFF);
    }

    /** Ligne /IRQ du CIA : un événement de l'ICR est autorisé par le masque. */
    public boolean irq() {
        return (icrData & icrMask) != 0;
    }

    /** Lecture d'un registre (avec ses effets : ICR remis à zéro, TOD verrouillé…). */
    public int read(int reg) {
        switch (reg & 0xF) {
            case 0x0:
                return (pra & ddra) | (inputA & ~ddra & 0xFF);
            case 0x1:
                return (prb & ddrb) | (inputB & ~ddrb & 0xFF);
            case 0x2:
                return ddra;
            case 0x3:
                return ddrb;
            case 0x4:
                return taCounter & 0xFF;
            case 0x5:
                return taCounter >> 8;
            case 0x6:
                return tbCounter & 0xFF;
            case 0x7:
                return tbCounter >> 8;
            case 0x8: {
                int v = todLatched ? todLatch : tod;
                todLatched = false;
                return v & 0xFF;
            }
            case 0x9:
                return ((todLatched ? todLatch : tod) >> 8) & 0xFF;
            case 0xA:
                if (!todLatched) {
                    todLatch = tod;
                    todLatched = true;
                }
                return (todLatch >> 16) & 0xFF;
            case 0xC:
                return sdr;
            case 0xD: {
                int v = icrData | (irq() ? 0x80 : 0);
                icrData = 0;
                return v;
            }
            case 0xE:
                return cra;
            case 0xF:
                return crb;
            default:
                return 0xFF;
        }
    }

    /** Lecture sans effet de bord (débogage, tests). */
    public int peek(int reg) {
        return switch (reg & 0xF) {
            case 0x8 -> tod & 0xFF;
            case 0x9 -> (tod >> 8) & 0xFF;
            case 0xA -> (tod >> 16) & 0xFF;
            case 0xD -> icrData | (irq() ? 0x80 : 0);
            default -> {
                boolean latched = todLatched;
                int latch = todLatch;
                int icr = icrData;
                int v = read(reg);
                todLatched = latched;
                todLatch = latch;
                icrData = icr;
                yield v;
            }
        };
    }

    /** Masque d'interruption courant (bits 0-4). */
    public int interruptMask() {
        return icrMask;
    }

    public void write(int reg, int value) {
        value &= 0xFF;
        switch (reg & 0xF) {
            case 0x0 -> pra = value;
            case 0x1 -> prb = value;
            case 0x2 -> ddra = value;
            case 0x3 -> ddrb = value;
            case 0x4 -> taLatch = (taLatch & 0xFF00) | value;
            case 0x5 -> {
                taLatch = (value << 8) | (taLatch & 0xFF);
                if ((cra & 1) == 0) {
                    taCounter = taLatch;
                }
                if ((cra & 8) != 0) {                 // mono-coup : l'écriture de l'octet haut démarre
                    taCounter = taLatch;
                    cra |= 1;
                }
            }
            case 0x6 -> tbLatch = (tbLatch & 0xFF00) | value;
            case 0x7 -> {
                tbLatch = (value << 8) | (tbLatch & 0xFF);
                if ((crb & 1) == 0) {
                    tbCounter = tbLatch;
                }
                if ((crb & 8) != 0) {
                    tbCounter = tbLatch;
                    crb |= 1;
                }
            }
            case 0x8 -> writeTod(0, value, false);
            case 0x9 -> writeTod(8, value, false);
            case 0xA -> writeTod(16, value, true);
            case 0xC -> {
                sdr = value;
                if ((cra & 0x40) != 0) {
                    icrData |= ICR_SP;
                }
            }
            case 0xD -> {
                if ((value & 0x80) != 0) {
                    icrMask |= value & 0x1F;
                } else {
                    icrMask &= ~value & 0x1F;
                }
            }
            case 0xE -> {
                int old = cra;
                if ((value & 0x10) != 0) {
                    taCounter = taLatch;              // LOAD : chargement forcé (non mémorisé)
                }
                cra = value & ~0x10;
                if ((old & 0x40) != 0 && (value & 0x40) == 0 && serialHandshake != null) {
                    serialHandshake.run();
                }
            }
            case 0xF -> {
                if ((value & 0x10) != 0) {
                    tbCounter = tbLatch;
                }
                crb = value & ~0x10;
            }
            default -> {
            }
        }
    }

    private void writeTod(int shift, int value, boolean high) {
        if ((crb & 0x80) != 0) {
            todAlarm = (todAlarm & ~(0xFF << shift)) | (value << shift);
            return;
        }
        tod = (tod & ~(0xFF << shift)) | (value << shift);
        if (high) {
            todStopped = true;                         // arrêté jusqu'à l'écriture de l'octet bas
        } else if (shift == 0) {
            todStopped = false;
        }
    }

    /** Fait avancer les temporisateurs de {@code ticks} tops d'horloge E. */
    public void tick(int ticks) {
        if (ticks <= 0) {
            return;
        }
        int underflowsA = 0;
        if ((cra & 1) != 0 && (cra & 0x20) == 0) {
            underflowsA = countA(ticks);
        }
        if ((crb & 1) != 0) {
            int source = (crb >> 5) & 3;
            if (source == 0) {
                countB(ticks);
            } else if (source >= 2 && underflowsA > 0) {
                countB(underflowsA);
            }
        }
    }

    private int countA(int n) {
        int underflows = 0;
        while (n > 0 && (cra & 1) != 0) {
            if (taCounter >= n) {
                taCounter -= n;
                break;
            }
            n -= taCounter + 1;
            taCounter = taLatch;
            underflows++;
            icrData |= ICR_TA;
            if ((cra & 8) != 0) {
                cra &= ~1;
            }
        }
        return underflows;
    }

    private void countB(int n) {
        while (n > 0 && (crb & 1) != 0) {
            if (tbCounter >= n) {
                tbCounter -= n;
                return;
            }
            n -= tbCounter + 1;
            tbCounter = tbLatch;
            icrData |= ICR_TB;
            if ((crb & 8) != 0) {
                crb &= ~1;
            }
        }
    }

    /** Une impulsion sur l'entrée TOD (VSYNC pour le CIA-A, HSYNC pour le CIA-B). */
    public void todPulse() {
        if (todStopped) {
            return;
        }
        tod = (tod + 1) & 0xFFFFFF;
        if (tod == todAlarm) {
            icrData |= ICR_ALARM;
        }
    }

    /** Un octet reçu sur l'entrée série (SP) : rangé dans SDR, bit SP de l'ICR. */
    public void serialInput(int value) {
        sdr = value & 0xFF;
        icrData |= ICR_SP;
    }

    /** Le bit FLAG (broche /FLAG, ex. index disque sur le CIA-B). */
    public void flag() {
        icrData |= ICR_FLAG;
    }
}
