package fr.eloane.kit.oracle;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/**
 * Un Amiga virtuel sans système : 68000, chip RAM (2 Mo par défaut, A1200), mémoire « fast »
 * optionnelle, CIA-A et CIA-B, et le {@link Chipset}. Il n'y a ni Kickstart ni disquette : le
 * banc d'essai d'un portage dépose le code et les données d'origine en mémoire, pose le
 * processeur sur le point d'entrée, et remplace les appels au chargeur de disquette par des
 * {@link Hook crochets} qui lisent les fichiers en Java.
 *
 * <p>Pas de minutage exact au cycle près : chaque instruction compte un nombre de cycles
 * approché ({@link Cpu68000}), converti en cycles couleur (2 cycles processeur à 7,09 MHz par
 * cycle couleur) pour faire avancer le faisceau, et en tops d'horloge E (1 pour 5 cycles
 * couleur) pour les temporisateurs des CIA. C'est assez pour suivre une boucle de jeu
 * synchronisée sur une interruption du faisceau. La contention du bus chip (DMA, blitter) est
 * ignorée.
 *
 * <p>Plan mémoire (adresses 24 bits) :
 * <ul>
 * <li>$000000-$1FFFFF : chip RAM, répétée tous les {@code taille arrondie à une puissance de 2}
 *     octets (512 Ko vus quatre fois, comme sur un Agnus qui masque les adresses) ;</li>
 * <li>une zone de fast RAM optionnelle dans $200000-$9FFFFF ;</li>
 * <li>$A00000-$BFFFFF : les CIA. Le CIA-A est choisi par A12 = 0 et répond sur les octets
 *     impairs ($BFE001 + $100 × registre), le CIA-B par A13 = 0 sur les octets pairs ($BFD000 +
 *     $100 × registre) ;</li>
 * <li>$DFF000-$DFF1FF : registres du chipset. Un accès octet en écriture écrit l'octet dans les
 *     deux moitiés du registre (valeur × $101, comme le bus 16 bits de l'Amiga) ; une lecture
 *     octet rend la moitié adressée (paire = haute, impaire = basse) ;</li>
 * <li>tout le reste (Kickstart compris, l'overlay de CIA-A PRA bit 0 est sans effet) se lit 0 et
 *     ignore les écritures.</li>
 * </ul>
 *
 * <p>Interruptions : le niveau 68000 est celui que rend {@link Chipset#interruptLevel()}
 * (INTENA &amp; INTREQ). Tant que la ligne /IRQ d'un CIA est active, la machine positionne le
 * bit correspondant d'INTREQ par une écriture {@code INTREQ = $8000 | bit} : PORTS (bit 3,
 * niveau 2) pour le CIA-A, EXTER (bit 13, niveau 6) pour le CIA-B. Comme sur le vrai matériel,
 * effacer INTREQ sans lire l'ICR du CIA fait revenir l'interruption.
 *
 * <p>Entrées : boutons de tir sur CIA-A PRA (bit 6 port 0, bit 7 port 1, actifs à l'état bas),
 * manettes par {@link Chipset#setJoystick}, clavier sur le port série du CIA-A
 * ({@link #key(int, boolean)}).
 */
public final class Machine implements Bus {

    /** Un crochet posé sur une adresse : appelé quand le processeur va y exécuter une instruction. */
    @FunctionalInterface
    public interface Hook {
        /**
         * @return {@code true} si le crochet a fait le travail de la routine (la machine fait
         *         alors un {@code rts}), {@code false} pour laisser le processeur exécuter
         *         l'instruction au PC courant (que le crochet a pu changer)
         */
        boolean run(Machine m);
    }

    /** Taille de chip RAM par défaut : 2 Mo (A1200). */
    public static final int DEFAULT_CHIP_BYTES = 2 << 20;

    private static final int INTREQ = 0x09C;
    private static final int INTF_SETCLR = 0x8000;
    private static final int INTF_PORTS = 0x0008;
    private static final int INTF_EXTER = 0x2000;
    /** Cycles processeur d'une image PAL (2 par cycle couleur). */
    private static final long FRAME_CYCLES = 2L * Chipset.CYCLES_PER_LINE * Chipset.LINES_PER_FRAME;

    private final byte[] chip;
    private final int chipMask;
    private final byte[] fast;
    private final int fastStart;
    private final int fastEnd;
    private final Chipset chipset;
    private final Cpu68000 cpu;
    private final Cia8520 ciaA = new Cia8520();
    private final Cia8520 ciaB = new Cia8520();

    private final Map<Integer, Hook> hooks = new HashMap<>();
    private final BitSet hookAddresses = new BitSet();

    private long cycleCount;
    private int halfColorClock;
    private int eClockRemainder;

    private final boolean[] fire = new boolean[2];
    private final ArrayDeque<Integer> keyQueue = new ArrayDeque<>();
    private boolean keyAwaitingAck;
    private long keySentAt;

    /** 2 Mo de chip RAM, pas de fast RAM, processeur 68000 (une A1200 et son 68020 : {@link #a1200}). */
    public Machine(Chipset chipset) {
        this(DEFAULT_CHIP_BYTES, chipset);
    }

    public Machine(int chipBytes, Chipset chipset) {
        this(chipBytes, 0, 0, chipset);
    }

    /**
     * @param chipBytes taille de la chip RAM (au plus 2 Mo)
     * @param fastStart début de la fast RAM (dans $200000-$9FFFFF), ignoré si {@code fastBytes} = 0
     * @param fastBytes taille de la fast RAM, ou 0
     */
    public Machine(int chipBytes, int fastStart, int fastBytes, Chipset chipset) {
        this(chipBytes, fastStart, fastBytes, chipset, Cpu68000.Model.MC68000);
    }

    /**
     * Une A1200 : 2 Mo de chip RAM et son 68EC020 ({@link Cpu68000.Model#MC68020}), pour les jeux
     * AGA écrits pour le 68020.
     */
    public static Machine a1200(Chipset chipset) {
        return new Machine(DEFAULT_CHIP_BYTES, 0, 0, chipset, Cpu68000.Model.MC68020);
    }

    /**
     * @param chipBytes taille de la chip RAM (au plus 2 Mo)
     * @param fastStart début de la fast RAM (dans $200000-$9FFFFF), ignoré si {@code fastBytes} = 0
     * @param fastBytes taille de la fast RAM, ou 0
     * @param model le processeur : 68000, ou 68020 d'une A1200
     */
    public Machine(int chipBytes, int fastStart, int fastBytes, Chipset chipset, Cpu68000.Model model) {
        if (chipBytes <= 0 || chipBytes > 0x200000) {
            throw new IllegalArgumentException("chip RAM de " + chipBytes + " octets");
        }
        if (fastBytes < 0 || (fastBytes > 0 && (fastStart < 0x200000 || fastStart + (long) fastBytes > 0xA00000))) {
            throw new IllegalArgumentException(String.format("fast RAM $%X+$%X hors de $200000-$9FFFFF",
                    fastStart, fastBytes));
        }
        this.chip = new byte[chipBytes];
        int window = Integer.highestOneBit(chipBytes);
        if (window != chipBytes) {
            window <<= 1;
        }
        this.chipMask = window - 1;
        this.fast = new byte[fastBytes];
        this.fastStart = fastBytes > 0 ? fastStart : 0;
        this.fastEnd = fastBytes > 0 ? fastStart + fastBytes : 0;
        this.chipset = chipset;
        chipset.attach(chip);
        this.cpu = new Cpu68000(this, model);
        cpu.setResetListener(this::resetPeripherals);
        ciaA.setSerialHandshake(() -> keyAwaitingAck = false);
        updatePortA();
    }

    public byte[] chipRam() {
        return chip;
    }

    /** La fast RAM (tableau vide s'il n'y en a pas). */
    public byte[] fastRam() {
        return fast;
    }

    public Chipset chipset() {
        return chipset;
    }

    public Cpu68000 cpu() {
        return cpu;
    }

    public Cia8520 ciaA() {
        return ciaA;
    }

    public Cia8520 ciaB() {
        return ciaB;
    }

    /** Cycles processeur écoulés depuis la création. */
    public long cycles() {
        return cycleCount;
    }

    /** Remise à zéro : CIA, puis processeur sur les vecteurs en $000000 (SSP) et $000004 (PC). */
    public void reset() {
        resetPeripherals();
        cpu.reset();
    }

    private void resetPeripherals() {
        ciaA.reset();
        ciaB.reset();
        updatePortA();
    }

    /** Copie {@code data} en mémoire à partir de {@code address} (par le bus). */
    public void load(int address, byte[] data) {
        load(address, data, 0, data.length);
    }

    public void load(int address, byte[] data, int offset, int length) {
        for (int i = 0; i < length; i++) {
            write8(address + i, data[offset + i]);
        }
    }

    // =====================================================================================
    // Crochets
    // =====================================================================================

    /**
     * Pose un crochet sur {@code address} : il est appelé avant chaque exécution d'une instruction
     * à cette adresse, que l'on y arrive par saut, appel, retour ou entrée d'exception
     * (TRAP, interruption : la prise d'exception est un pas à elle seule).
     */
    public void hook(int address, Hook h) {
        address &= 0xFFFFFF;
        hooks.put(address, h);
        hookAddresses.set(address);
    }

    public void unhook(int address) {
        address &= 0xFFFFFF;
        hooks.remove(address);
        hookAddresses.clear(address);
    }

    // =====================================================================================
    // Exécution
    // =====================================================================================

    /**
     * Un pas : une instruction (ou la prise d'une interruption, ou une attente en STOP), précédé
     * du crochet éventuel, puis le faisceau et les CIA avancent d'autant.
     *
     * @return cycles processeur consommés
     */
    public int step() {
        cpu.setInterruptLine(chipset.interruptLevel());
        int pc = cpu.pc();
        if (hookAddresses.get(pc) && cpu.willExecute()) {
            Hook h = hooks.get(pc);
            if (h.run(this)) {
                cpu.returnFromSubroutine();
                elapse(16);
                return 16;
            }
            cpu.setInterruptLine(chipset.interruptLevel());
        }
        int c = cpu.step();
        elapse(c);
        return c;
    }

    /** Exécute au moins {@code n} cycles processeur ; rend le nombre de cycles exécutés. */
    public long runCycles(long n) {
        long start = cycleCount;
        while (cycleCount - start < n) {
            step();
        }
        return cycleCount - start;
    }

    /**
     * Exécute jusqu'à la fin de l'image en cours ({@link Chipset#frameCount()} augmente).
     *
     * @return cycles exécutés
     * @throws IllegalStateException si le chipset ne termine pas d'image en 4 images de temps
     */
    public long runFrame() {
        long frame = chipset.frameCount();
        long start = cycleCount;
        while (chipset.frameCount() == frame) {
            if (cycleCount - start > 4 * FRAME_CYCLES) {
                throw new IllegalStateException("le chipset ne termine pas d'image (frameCount immobile)");
            }
            step();
        }
        return cycleCount - start;
    }

    /**
     * Exécute au moins un pas, puis continue jusqu'à ce que le PC vaille {@code pc} (avant
     * l'exécution de l'instruction qui s'y trouve) ou que {@code maxCycles} soient écoulés.
     *
     * @return {@code true} si le PC a été atteint
     */
    public boolean runUntil(int pc, long maxCycles) {
        pc &= 0xFFFFFF;
        long start = cycleCount;
        do {
            step();
            if (cpu.pc() == pc) {
                return true;
            }
        } while (cycleCount - start < maxCycles);
        return false;
    }

    /** Fait passer le temps : faisceau, temporisateurs, TOD, clavier, lignes d'interruption. */
    private void elapse(int cpuCycles) {
        cycleCount += cpuCycles;
        int total = cpuCycles + halfColorClock;
        int colorClocks = total >> 1;
        halfColorClock = total & 1;
        if (colorClocks > 0) {
            long frameBefore = chipset.frameCount();
            int lineBefore = chipset.beamLine();
            chipset.advance(colorClocks);
            int e = colorClocks + eClockRemainder;
            ciaA.tick(e / 5);
            ciaB.tick(e / 5);
            eClockRemainder = e % 5;
            long frames = chipset.frameCount() - frameBefore;
            for (long i = 0; i < frames; i++) {
                ciaA.todPulse();
            }
            int lines = Math.floorMod(chipset.beamLine() - lineBefore, Chipset.LINES_PER_FRAME);
            if (lines == 0 && colorClocks >= Chipset.CYCLES_PER_LINE) {
                lines = colorClocks / Chipset.CYCLES_PER_LINE;
            }
            for (int i = 0; i < lines; i++) {
                ciaB.todPulse();
            }
        }
        if (!keyQueue.isEmpty() && (!keyAwaitingAck || cycleCount - keySentAt > FRAME_CYCLES)) {
            ciaA.serialInput(keyQueue.poll());
            keyAwaitingAck = true;
            keySentAt = cycleCount;
        }
        if (ciaA.irq()) {
            chipset.write(INTREQ, INTF_SETCLR | INTF_PORTS);
        }
        if (ciaB.irq()) {
            chipset.write(INTREQ, INTF_SETCLR | INTF_EXTER);
        }
    }

    // =====================================================================================
    // Entrées
    // =====================================================================================

    /** Bouton de tir du port 0 (souris, CIA-A PRA bit 6) ou 1 (manette, bit 7), actif bas. */
    public void setFire(int port, boolean down) {
        fire[port & 1] = down;
        updatePortA();
    }

    /** JOY0DAT / JOY1DAT (compteurs de direction) transmis au chipset. */
    public void setJoystick(int port, int joyDat) {
        chipset.setJoystick(port, joyDat);
    }

    /**
     * Une touche du clavier Amiga ({@code rawCode} = code brut 0-$7F, ex. $45 Échap). Le clavier
     * émet l'octet {@code code << 1 | relâchée}, inversé (ligne active basse) : le CIA-A reçoit
     * dans SDR {@code ~((rawCode << 1) | (down ? 0 : 1)) & $FF}, que le programme décode par
     * {@code not.b} puis {@code ror.b #1} (bit 7 = relâchée), et le bit SP de l'ICR est levé
     * (interruption PORTS de niveau 2 si autorisée). Les octets partent un par un : le suivant
     * quand le programme a fait la poignée de main (CRA bit 6 mis puis remis à 0) ou au bout
     * d'environ une image.
     */
    public void key(int rawCode, boolean down) {
        int b = ((rawCode & 0x7F) << 1) | (down ? 0 : 1);
        keyQueue.add(~b & 0xFF);
    }

    private void updatePortA() {
        // bits 2-5 : /CHNG /WPRO /TK0 /RDY inactifs (hauts) ; bits 6-7 : boutons de tir
        int v = 0x3F | (fire[0] ? 0 : 0x40) | (fire[1] ? 0 : 0x80);
        ciaA.setInputA(v);
    }

    // =====================================================================================
    // Bus
    // =====================================================================================

    private static boolean isCustom(int address) {
        return (address & 0xFFF000) == 0xDFF000 && (address & 0xFFF) < 0x200;
    }

    private static boolean isCia(int address) {
        return (address & 0xE00000) == 0xA00000;
    }

    private boolean isFast(int address) {
        return address >= fastStart && address < fastEnd;
    }

    private int ciaRead(int address) {
        int reg = (address >> 8) & 0xF;
        if ((address & 1) != 0) {
            return (address & 0x1000) == 0 ? ciaA.read(reg) : 0xFF;
        }
        return (address & 0x2000) == 0 ? ciaB.read(reg) : 0xFF;
    }

    private void ciaWrite(int address, int value) {
        int reg = (address >> 8) & 0xF;
        if ((address & 1) != 0) {
            if ((address & 0x1000) == 0) {
                ciaA.write(reg, value);
            }
        } else if ((address & 0x2000) == 0) {
            ciaB.write(reg, value);
        }
    }

    @Override
    public int read8(int address) {
        address &= 0xFFFFFF;
        if (address < 0x200000) {
            int i = address & chipMask;
            return i < chip.length ? chip[i] & 0xFF : 0;
        }
        if (isFast(address)) {
            return fast[address - fastStart] & 0xFF;
        }
        if (isCia(address)) {
            return ciaRead(address);
        }
        if (isCustom(address)) {
            int w = chipset.read(address & 0x1FE);
            return (address & 1) != 0 ? w & 0xFF : (w >> 8) & 0xFF;
        }
        return 0;
    }

    @Override
    public int read16(int address) {
        address &= 0xFFFFFF;
        if (address < 0x200000) {
            int i = address & chipMask;
            if (i + 1 < chip.length) {
                return ((chip[i] & 0xFF) << 8) | (chip[i + 1] & 0xFF);
            }
            return (read8(address) << 8) | read8(address + 1);
        }
        if (isFast(address) && address + 1 < fastEnd) {
            int i = address - fastStart;
            return ((fast[i] & 0xFF) << 8) | (fast[i + 1] & 0xFF);
        }
        if (isCustom(address)) {
            return chipset.read(address & 0x1FE) & 0xFFFF;
        }
        if (isCia(address)) {
            return (ciaRead(address & ~1) << 8) | ciaRead(address | 1);
        }
        return 0;
    }

    @Override
    public int read32(int address) {
        return (read16(address) << 16) | read16(address + 2);
    }

    @Override
    public void write8(int address, int value) {
        address &= 0xFFFFFF;
        if (address < 0x200000) {
            int i = address & chipMask;
            if (i < chip.length) {
                chip[i] = (byte) value;
            }
        } else if (isFast(address)) {
            fast[address - fastStart] = (byte) value;
        } else if (isCia(address)) {
            ciaWrite(address, value & 0xFF);
        } else if (isCustom(address)) {
            chipset.write(address & 0x1FE, (value & 0xFF) * 0x101);
        }
    }

    @Override
    public void write16(int address, int value) {
        address &= 0xFFFFFF;
        if (address < 0x200000) {
            int i = address & chipMask;
            if (i + 1 < chip.length) {
                chip[i] = (byte) (value >> 8);
                chip[i + 1] = (byte) value;
            } else {
                write8(address, value >> 8);
                write8(address + 1, value);
            }
        } else if (isFast(address) && address + 1 < fastEnd) {
            int i = address - fastStart;
            fast[i] = (byte) (value >> 8);
            fast[i + 1] = (byte) value;
        } else if (isCustom(address)) {
            chipset.write(address & 0x1FE, value & 0xFFFF);
        } else if (isCia(address)) {
            ciaWrite(address & ~1, (value >> 8) & 0xFF);
            ciaWrite(address | 1, value & 0xFF);
        }
    }

    @Override
    public void write32(int address, int value) {
        write16(address, value >>> 16);
        write16(address + 2, value);
    }
}
