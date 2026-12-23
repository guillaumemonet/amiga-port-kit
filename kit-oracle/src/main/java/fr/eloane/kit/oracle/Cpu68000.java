package fr.eloane.kit.oracle;

/**
 * Interpréteur du Motorola 68000, et du 68020 de l'A1200 ({@link Model#MC68020}).
 *
 * <p>En modèle 68020 (68EC020 : bus d'adresses de 24 bits, sans FPU ni MMU) s'ajoutent les modes
 * d'adressage indexés avec facteur d'échelle et les modes à format complet (déplacements de base et
 * externe, indirection mémoire pré- et post-indexée), les instructions propres au 68020
 * (MULS.L/MULU.L 32 et 64 bits, DIVS.L/DIVU.L/DIVSL.L/DIVUL.L, EXTB.L, champs de bits, Bcc.L,
 * BSR.L, LINK.L, CHK.L, CHK2/CMP2, CAS, PACK/UNPK, RTD, TRAPcc, MOVEC, MOVE depuis CCR), les
 * modes étendus de TST et CMPI, le VBR, les cadres de pile à mot de format (formats 0, 2 et A) et
 * les accès de données mal alignés. CAS2, CALLM/RTM, MOVES et les coprocesseurs n'y sont pas : ils
 * mènent à l'exception d'instruction illégale ou de ligne F, ce qui suffit pour un Amiga.
 *
 * <p>Modèle :
 * <ul>
 * <li>registres {@link #d} et {@link #a} publics ; {@code a[7]} est toujours la pile <em>active</em>
 *     (SSP en mode superviseur, USP en mode utilisateur), l'autre pile est rangée à part et
 *     accessible par {@link #usp()}/{@link #ssp()} ;</li>
 * <li>adresses sur 24 bits : toute adresse est masquée par {@code & 0xFFFFFF} avant d'aller au
 *     {@link Bus} ; un accès mot ou long à une adresse impaire (donnée ou instruction) lève l'erreur
 *     d'adresse (vecteur 3, cadre de pile de 7 mots du 68000) ;</li>
 * <li>exceptions du 68000 : erreur d'adresse, instruction illégale, division par zéro, CHK, TRAPV,
 *     violation de privilège, trace, lignes A et F, TRAP #n (vecteurs 32-47), interruptions
 *     auto-vectorisées (vecteur 24 + niveau) avec masque du SR et bascule USP/SSP ; une erreur
 *     d'adresse pendant le traitement d'une erreur d'adresse arrête le processeur
 *     ({@link #isHalted()}, « double faute ») ;</li>
 * <li>indicateurs X N Z V C exacts, y compris V de ASL, Z « collant » de ADDX/SUBX/NEGX/ABCD/
 *     SBCD/NBCD et les indicateurs non documentés des opérations BCD (formules vérifiées sur
 *     68000 réel) ;</li>
 * <li>durées approchées en cycles d'horloge (tables du manuel M68000UM, valeurs typiques pour
 *     les instructions dont la durée dépend des données, sauf décalages et MULU/MULS qui sont
 *     calculés) : assez pour faire avancer le faisceau vidéo, pas pour un minutage au cycle.</li>
 * </ul>
 *
 * <p>Le décodage est fait une fois pour toutes : une table de 65 536 entrées associe chaque mot
 * d'instruction à sa routine, les combinaisons de modes d'adressage interdites menant à
 * l'exception « instruction illégale », comme sur le processeur réel.
 *
 * <p>Une interruption ou une exception prise par {@link #step()} termine le pas : l'instruction
 * du gestionnaire n'est exécutée qu'au pas suivant, ce qui permet à la machine de poser des
 * crochets sur les points d'entrée des gestionnaires.
 */
public final class Cpu68000 {

    /** Le processeur émulé. */
    public enum Model {
        /** 68000 des Amiga OCS/ECS. */
        MC68000,
        /** 68EC020 de l'A1200 : jeu d'instructions du 68020, adresses sur 24 bits. */
        MC68020
    }

    /** Vecteur de l'erreur de format (RTE sur un cadre de pile inconnu), 68020. */
    public static final int VEC_FORMAT_ERROR = 14;

    /** Numéros de vecteur (adresse du vecteur = numéro × 4). */
    public static final int VEC_BUS_ERROR = 2;
    public static final int VEC_ADDRESS_ERROR = 3;
    public static final int VEC_ILLEGAL = 4;
    public static final int VEC_ZERO_DIVIDE = 5;
    public static final int VEC_CHK = 6;
    public static final int VEC_TRAPV = 7;
    public static final int VEC_PRIVILEGE = 8;
    public static final int VEC_TRACE = 9;
    public static final int VEC_LINE_A = 10;
    public static final int VEC_LINE_F = 11;
    /** Interruption parasite ; l'auto-vecteur du niveau n est {@code VEC_SPURIOUS + n}. */
    public static final int VEC_SPURIOUS = 24;
    /** Vecteur de TRAP #0 ; TRAP #n utilise {@code VEC_TRAP_0 + n}. */
    public static final int VEC_TRAP_0 = 32;

    private static final int ADDR_MASK = 0xFFFFFF;

    /** Registres de données D0-D7. */
    public final int[] d = new int[8];
    /** Registres d'adresse A0-A7 ; A7 est la pile active. */
    public final int[] a = new int[8];

    private final Bus bus;
    private int pc;
    private boolean trace;
    private boolean supervisor;
    private int intMask;
    private boolean fx, fn, fz, fv, fc;
    /** La pile inactive : USP en mode superviseur, SSP en mode utilisateur. */
    private int inactiveSp;

    private boolean stopped;
    private boolean halted;
    private int irqLine;
    private boolean nmiPending;

    private int cycles;
    private int pendingCycles;
    private long totalCycles;
    private long instructionCount;
    /** Adresse de l'instruction en cours et son premier mot. */
    private int opAddr;
    private int ir;
    private boolean exceptionInStep;
    private Runnable resetListener;
    /** Accès de données mal alignés permis (comme le 68020 de l'A1200), voir {@link #setMisalignedData}. */
    private boolean misalignedData;

    private final Model model;
    private final boolean m020;
    private final Op[] ops;
    /** Registres de contrôle du 68020 (MOVEC). */
    private int vbr, cacr, caar, sfc, dfc, msp;

    public Cpu68000(Bus bus) {
        this(bus, Model.MC68000);
    }

    /** Un processeur du modèle donné ; le 68020 accepte d'emblée les accès mal alignés. */
    public Cpu68000(Bus bus, Model model) {
        this.bus = bus;
        this.model = model;
        this.m020 = model == Model.MC68020;
        this.ops = m020 ? OPS_020 : OPS;
        this.misalignedData = m020;
        supervisor = true;
        intMask = 7;
    }

    public Model model() {
        return model;
    }

    /** Registre de base des vecteurs (68020 ; toujours 0 sur le 68000). */
    public int vbr() {
        return vbr;
    }

    public void setVbr(int value) {
        vbr = value;
    }

    // =====================================================================================
    // État public
    // =====================================================================================

    /** Compteur ordinal (24 bits). */
    public int pc() {
        return pc;
    }

    /** Pose le compteur ordinal (sort aussi de l'état STOP). */
    public void setPc(int value) {
        pc = value & ADDR_MASK;
        stopped = false;
    }

    /** Registre d'état complet (T, S, masque d'interruption, X N Z V C). */
    public int sr() {
        return (trace ? 0x8000 : 0) | (supervisor ? 0x2000 : 0) | (intMask << 8) | ccr();
    }

    /** Pose le registre d'état ; un changement du bit S échange les piles USP/SSP. */
    public void setSr(int value) {
        setSupervisor((value & 0x2000) != 0);
        trace = (value & 0x8000) != 0;
        intMask = (value >> 8) & 7;
        setCcr(value);
    }

    /** Les cinq indicateurs X N Z V C. */
    public int ccr() {
        return (fx ? 0x10 : 0) | (fn ? 8 : 0) | (fz ? 4 : 0) | (fv ? 2 : 0) | (fc ? 1 : 0);
    }

    public void setCcr(int value) {
        fx = (value & 0x10) != 0;
        fn = (value & 8) != 0;
        fz = (value & 4) != 0;
        fv = (value & 2) != 0;
        fc = (value & 1) != 0;
    }

    /** Pile utilisateur, quel que soit le mode. */
    public int usp() {
        return supervisor ? inactiveSp : a[7];
    }

    public void setUsp(int value) {
        if (supervisor) {
            inactiveSp = value;
        } else {
            a[7] = value;
        }
    }

    /** Pile superviseur, quel que soit le mode. */
    public int ssp() {
        return supervisor ? a[7] : inactiveSp;
    }

    public void setSsp(int value) {
        if (supervisor) {
            a[7] = value;
        } else {
            inactiveSp = value;
        }
    }

    public boolean isSupervisor() {
        return supervisor;
    }

    /** Le processeur attend une interruption après STOP. */
    public boolean isStopped() {
        return stopped;
    }

    /** Le processeur est arrêté (double faute) : seule une remise à zéro le relance. */
    public boolean isHalted() {
        return halted;
    }

    /** Cycles exécutés depuis la création. */
    public long cycles() {
        return totalCycles;
    }

    /** Instructions exécutées depuis la création (exceptions non comptées). */
    public long instructions() {
        return instructionCount;
    }

    /** Appelé par l'instruction RESET (remise à zéro des périphériques, pas du processeur). */
    public void setResetListener(Runnable listener) {
        resetListener = listener;
    }

    // =====================================================================================
    // Remise à zéro, interruptions
    // =====================================================================================

    /** Remise à zéro matérielle : SSP lu en $000000, PC en $000004, mode superviseur, masque 7. */
    public void reset() {
        reset(bus.read32(0), bus.read32(4));
    }

    /** Remise à zéro avec une pile superviseur et un point d'entrée donnés. */
    public void reset(int initialSsp, int initialPc) {
        supervisor = true;
        trace = false;
        intMask = 7;
        stopped = false;
        halted = false;
        nmiPending = false;
        a[7] = initialSsp;
        pc = initialPc & ADDR_MASK;
    }

    /**
     * État des broches IPL : le niveau d'interruption demandé (0-7) par les périphériques. Les
     * niveaux 1-6 sont pris tant qu'ils dépassent le masque ; le niveau 7 (non masquable) est
     * pris sur front montant.
     */
    public void setInterruptLine(int level) {
        if (level < 0 || level > 7) {
            throw new IllegalArgumentException("niveau d'interruption " + level);
        }
        if (level == 7 && irqLine != 7) {
            nmiPending = true;
        }
        irqLine = level;
    }

    public int interruptLine() {
        return irqLine;
    }

    /** Une interruption sera-t-elle prise au prochain {@link #step()} ? */
    public boolean interruptPending() {
        return !halted && (nmiPending || (irqLine > intMask && irqLine < 7));
    }

    /** Le prochain {@link #step()} exécutera-t-il l'instruction en {@link #pc()} ? */
    public boolean willExecute() {
        return !halted && !stopped && !interruptPending();
    }

    /**
     * Interruption immédiate de niveau {@code level} (1-7), auto-vectorisée, si le masque du SR
     * l'autorise (le niveau 7 passe toujours). Les cycles de prise en compte sont ajoutés au
     * prochain {@link #step()}.
     *
     * @return {@code true} si l'interruption a été prise
     */
    public boolean interrupt(int level) {
        if (level < 1 || level > 7) {
            throw new IllegalArgumentException("niveau d'interruption " + level);
        }
        if (halted || (level != 7 && level <= intMask)) {
            return false;
        }
        int saved = cycles;
        cycles = 0;
        try {
            acceptInterrupt(level);
        } catch (AddressError e) {
            groupZero(e);
        }
        pendingCycles += cycles;
        cycles = saved;
        return true;
    }

    // =====================================================================================
    // Exécution
    // =====================================================================================

    /**
     * Exécute une instruction (ou prend une interruption en attente, ou attend 4 cycles en état
     * STOP ou arrêté).
     *
     * @return la durée en cycles d'horloge 68000
     */
    public int step() {
        cycles = pendingCycles;
        pendingCycles = 0;
        exceptionInStep = false;
        if (halted) {
            cycles += 4;
            return finish();
        }
        try {
            if (nmiPending) {
                acceptInterrupt(7);
                return finish();
            }
            if (irqLine > intMask && irqLine < 7) {
                acceptInterrupt(irqLine);
                return finish();
            }
            if (stopped) {
                cycles += 4;
                return finish();
            }
            boolean traced = trace;
            opAddr = pc;
            ir = fetch16();
            ops[ir].execute(this, ir);
            instructionCount++;
            if (traced && !exceptionInStep) {
                exception(VEC_TRACE, pc, 2);
                cycles += 34;
            }
        } catch (AddressError e) {
            groupZero(e);
        }
        return finish();
    }

    private int finish() {
        totalCycles += cycles;
        return cycles;
    }

    /** Dépile une adresse de retour dans PC, comme RTS (pour les crochets de la machine). */
    public void returnFromSubroutine() {
        try {
            pc = pop32() & ADDR_MASK;
        } catch (AddressError e) {
            groupZero(e);
        }
    }

    /** Empile un long sur la pile active. */
    public void pushLong(int value) {
        a[7] -= 4;
        bus.write32(a[7] & ADDR_MASK, value);
    }

    /** Dépile un long de la pile active. */
    public int popLong() {
        int v = bus.read32(a[7] & ADDR_MASK);
        a[7] += 4;
        return v;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(256);
        sb.append(String.format("PC=%06X SR=%04X USP=%08X SSP=%08X%n", pc, sr(), usp(), ssp()));
        for (int i = 0; i < 8; i++) {
            sb.append(String.format("D%d=%08X ", i, d[i]));
        }
        sb.append(System.lineSeparator());
        for (int i = 0; i < 8; i++) {
            sb.append(String.format("A%d=%08X ", i, a[i]));
        }
        return sb.toString();
    }

    // =====================================================================================
    // Exceptions
    // =====================================================================================

    /** Erreur d'adresse : accès mot/long à une adresse impaire. */
    private static final class AddressError extends RuntimeException {
        final int address;
        final boolean read;
        final boolean instruction;

        AddressError(int address, boolean read, boolean instruction) {
            super(null, null, false, false);
            this.address = address;
            this.read = read;
            this.instruction = instruction;
        }
    }

    private void setSupervisor(boolean on) {
        if (on != supervisor) {
            int t = a[7];
            a[7] = inactiveSp;
            inactiveSp = t;
            supervisor = on;
        }
    }

    /** Exception des groupes 1 et 2 : cadre court (SR, PC) ; format 0 sur le 68020. */
    private void exception(int vector, int stackedPc) {
        exception(vector, stackedPc, 0);
    }

    /**
     * Exception avec le cadre de pile du modèle. Sur le 68000 : SR et PC. Sur le 68020 : un mot
     * format/décalage du vecteur sous le PC, et pour le format 2 (CHK, CHK2, TRAPcc, TRAPV, trace,
     * division par zéro) l'adresse de l'instruction en cause.
     */
    private void exception(int vector, int stackedPc, int format) {
        exceptionInStep = true;
        int oldSr = sr();
        setSupervisor(true);
        trace = false;
        stopped = false;
        if (m020) {
            if (format == 2) {
                push32(opAddr);
            }
            push16((format << 12) | (vector * 4));
        }
        push32(stackedPc);
        push16(oldSr);
        pc = read32(vbr + vector * 4) & ADDR_MASK;
    }

    private void acceptInterrupt(int level) {
        if (level == 7) {
            nmiPending = false;
        }
        exceptionInStep = true;
        int oldSr = sr();
        setSupervisor(true);
        trace = false;
        stopped = false;
        intMask = level;
        if (m020) {
            push16((VEC_SPURIOUS + level) * 4);
        }
        push32(pc);
        push16(oldSr);
        pc = read32(vbr + (VEC_SPURIOUS + level) * 4) & ADDR_MASK;
        cycles += 44;
    }

    /**
     * Erreur d'adresse (groupe 0) : cadre de 7 mots — mot d'état (R/W, I/N, code de fonction),
     * adresse fautive, registre d'instruction, SR, PC. Une seconde erreur pendant ce traitement
     * arrête le processeur.
     */
    private void groupZero(AddressError e) {
        try {
            exceptionInStep = true;
            boolean wasSupervisor = supervisor;
            int oldSr = sr();
            setSupervisor(true);
            trace = false;
            stopped = false;
            int functionCode = (wasSupervisor ? 4 : 0) | (e.instruction ? 2 : 1);
            if (m020) {
                // cadre court d'erreur de bus (format A, 16 mots) : seuls l'adresse fautive, le mot
                // d'état et l'instruction sont renseignés, le reste est l'état interne du processeur
                int ssw = (e.read ? 0x40 : 0) | functionCode;
                push32(0);
                push32(0);
                push32(0);
                push32(e.address);
                push16(0);
                push16(ir);
                push16(ssw);
                push16(0);
                push16(0xA000 | VEC_ADDRESS_ERROR * 4);
                push32(pc);
                push16(oldSr);
            } else {
                int status = (e.read ? 0x10 : 0) | (e.instruction ? 0 : 0x08) | functionCode;
                push32(pc);
                push16(oldSr);
                push16(ir);
                push32(e.address);
                push16(status);
            }
            pc = read32(vbr + VEC_ADDRESS_ERROR * 4) & ADDR_MASK;
            cycles += 50;
        } catch (AddressError twice) {
            halted = true;
        }
    }

    private boolean requireSupervisor() {
        if (supervisor) {
            return true;
        }
        exception(VEC_PRIVILEGE, opAddr);
        cycles += 34;
        return false;
    }

    /**
     * Accès de données mot et long à une adresse impaire : erreur d'adresse sur un 68000 (par
     * défaut), permis sur le 68020 de l'A1200, qui les découpe en accès octet. Des jeux AGA en
     * dépendent sans le savoir. Les
     * lectures d'instruction à une adresse impaire restent une erreur d'adresse.
     */
    public void setMisalignedData(boolean allowed) {
        misalignedData = allowed;
    }

    // =====================================================================================
    // Accès mémoire
    // =====================================================================================

    private int read8(int address) {
        return bus.read8(address & ADDR_MASK) & 0xFF;
    }

    private int read16(int address) {
        if ((address & 1) != 0) {
            if (misalignedData) {
                return read8(address) << 8 | read8(address + 1);
            }
            throw new AddressError(address, true, false);
        }
        return bus.read16(address & ADDR_MASK) & 0xFFFF;
    }

    private int read32(int address) {
        if ((address & 1) != 0) {
            if (misalignedData) {
                return read8(address) << 24 | read8(address + 1) << 16 | read8(address + 2) << 8 | read8(address + 3);
            }
            throw new AddressError(address, true, false);
        }
        return bus.read32(address & ADDR_MASK);
    }

    private void write8(int address, int value) {
        bus.write8(address & ADDR_MASK, value & 0xFF);
    }

    private void write16(int address, int value) {
        if ((address & 1) != 0) {
            if (misalignedData) {
                write8(address, value >> 8);
                write8(address + 1, value);
                return;
            }
            throw new AddressError(address, false, false);
        }
        bus.write16(address & ADDR_MASK, value & 0xFFFF);
    }

    private void write32(int address, int value) {
        if ((address & 1) != 0) {
            if (misalignedData) {
                write16(address, value >>> 16);
                write16(address + 2, value);
                return;
            }
            throw new AddressError(address, false, false);
        }
        bus.write32(address & ADDR_MASK, value);
    }

    private int read(int address, int size) {
        return switch (size) {
            case 1 -> read8(address);
            case 2 -> read16(address);
            default -> read32(address);
        };
    }

    private void write(int address, int size, int value) {
        switch (size) {
            case 1 -> write8(address, value);
            case 2 -> write16(address, value);
            default -> write32(address, value);
        }
    }

    private int fetch16() {
        if ((pc & 1) != 0) {
            throw new AddressError(pc, true, true);
        }
        int v = bus.read16(pc) & 0xFFFF;
        pc = (pc + 2) & ADDR_MASK;
        return v;
    }

    private int fetch32() {
        int hi = fetch16();
        return (hi << 16) | fetch16();
    }

    private void push16(int value) {
        a[7] -= 2;
        write16(a[7], value);
    }

    private void push32(int value) {
        a[7] -= 4;
        write32(a[7], value);
    }

    private int pop16() {
        int v = read16(a[7]);
        a[7] += 2;
        return v;
    }

    private int pop32() {
        int v = read32(a[7]);
        a[7] += 4;
        return v;
    }

    // =====================================================================================
    // Tailles et indicateurs
    // =====================================================================================

    /** Taille en octets d'après le champ standard (00 octet, 01 mot, 10 long). */
    private static int size(int bits) {
        return bits == 0 ? 1 : bits == 1 ? 2 : 4;
    }

    private static int mask(int size) {
        return size == 1 ? 0xFF : size == 2 ? 0xFFFF : 0xFFFFFFFF;
    }

    private static int msb(int size) {
        return size == 1 ? 0x80 : size == 2 ? 0x8000 : 0x80000000;
    }

    private static int signExtend(int value, int size) {
        return size == 1 ? (byte) value : size == 2 ? (short) value : value;
    }

    private void setD(int reg, int size, int value) {
        int m = mask(size);
        d[reg] = (d[reg] & ~m) | (value & m);
    }

    private void setNZ(int value, int size) {
        value &= mask(size);
        fn = (value & msb(size)) != 0;
        fz = value == 0;
    }

    /** Indicateurs des opérations logiques et des transferts : N Z, V = C = 0, X inchangé. */
    private void logicFlags(int value, int size) {
        setNZ(value, size);
        fv = false;
        fc = false;
    }

    private int add(int src, int dst, int size, boolean extend) {
        int m = mask(size);
        int sign = msb(size);
        long r = (src & m & 0xFFFFFFFFL) + (dst & m & 0xFFFFFFFFL) + (extend && fx ? 1 : 0);
        int res = (int) r & m;
        fc = (r >>> (size * 8)) != 0;
        fx = fc;
        fv = ((src ^ res) & (dst ^ res) & sign) != 0;
        fn = (res & sign) != 0;
        fz = extend ? fz && res == 0 : res == 0;
        return res;
    }

    /** {@code dst - src} ; {@code compare} laisse X intact (CMP). */
    private int sub(int src, int dst, int size, boolean extend, boolean compare) {
        int m = mask(size);
        int sign = msb(size);
        long r = (dst & m & 0xFFFFFFFFL) - (src & m & 0xFFFFFFFFL) - (extend && fx ? 1 : 0);
        int res = (int) r & m;
        fc = r < 0;
        if (!compare) {
            fx = fc;
        }
        fv = ((src ^ dst) & (dst ^ res) & sign) != 0;
        fn = (res & sign) != 0;
        fz = extend ? fz && res == 0 : res == 0;
        return res;
    }

    /** ABCD : {@code dst + src + X} en BCD (indicateurs N et V non documentés compris). */
    private int abcd(int src, int dst) {
        int ss = src + dst + (fx ? 1 : 0);
        int bc = ((src & dst) | (~ss & src) | (~ss & dst)) & 0x88;
        int dc = (((ss + 0x66) ^ ss) & 0x110) >> 1;
        int corf = (bc | dc) - ((bc | dc) >> 2);
        int res = ss + corf;
        fc = ((bc | (ss & ~res)) & 0x80) != 0;
        fx = fc;
        fv = (~ss & res & 0x80) != 0;
        res &= 0xFF;
        fn = (res & 0x80) != 0;
        if (res != 0) {
            fz = false;
        }
        return res;
    }

    /** SBCD/NBCD : {@code dst - src - X} en BCD. */
    private int sbcd(int src, int dst) {
        int dd = dst - src - (fx ? 1 : 0);
        int bc = ((~dst & src) | (dd & ~dst) | (dd & src)) & 0x88;
        int corf = bc - (bc >> 2);
        int res = dd - corf;
        fc = ((bc | (~dd & res)) & 0x80) != 0;
        fx = fc;
        fv = (dd & ~res & 0x80) != 0;
        res &= 0xFF;
        fn = (res & 0x80) != 0;
        if (res != 0) {
            fz = false;
        }
        return res;
    }

    private boolean condition(int cc) {
        return switch (cc) {
            case 0x0 -> true;
            case 0x1 -> false;
            case 0x2 -> !fc && !fz;      // HI
            case 0x3 -> fc || fz;        // LS
            case 0x4 -> !fc;             // CC
            case 0x5 -> fc;              // CS
            case 0x6 -> !fz;             // NE
            case 0x7 -> fz;              // EQ
            case 0x8 -> !fv;             // VC
            case 0x9 -> fv;              // VS
            case 0xA -> !fn;             // PL
            case 0xB -> fn;              // MI
            case 0xC -> fn == fv;        // GE
            case 0xD -> fn != fv;        // LT
            case 0xE -> fn == fv && !fz; // GT
            default -> fz || fn != fv;   // LE
        };
    }

    // =====================================================================================
    // Adressage
    // =====================================================================================

    private static final int EA_DREG = 0;
    private static final int EA_AREG = 1;
    private static final int EA_MEM = 2;
    private static final int EA_IMM = 3;

    /** Opérande résolu par {@link #resolve} : sa nature, son registre, son adresse ou sa valeur. */
    private int eaKind;
    private int eaReg;
    private int eaAddr;
    private int eaImm;

    /**
     * Résout l'adresse effective (mode, registre) pour un accès de {@code size} octets : lit les
     * mots d'extension, applique (An)+ et -(An) (pas de 2 pour A7 en octet), compte les cycles.
     */
    private void resolve(int mode, int reg, int size) {
        int t;
        switch (mode) {
            case 0 -> {
                eaKind = EA_DREG;
                eaReg = reg;
                return;
            }
            case 1 -> {
                eaKind = EA_AREG;
                eaReg = reg;
                return;
            }
            case 2 -> {
                eaAddr = a[reg];
                t = 4;
            }
            case 3 -> {
                eaAddr = a[reg];
                a[reg] += reg == 7 && size == 1 ? 2 : size;
                t = 4;
            }
            case 4 -> {
                a[reg] -= reg == 7 && size == 1 ? 2 : size;
                eaAddr = a[reg];
                t = 6;
            }
            case 5 -> {
                eaAddr = a[reg] + (short) fetch16();
                t = 8;
            }
            case 6 -> {
                eaAddr = indexed(a[reg]);
                t = 10;
            }
            default -> {
                switch (reg) {
                    case 0 -> {
                        eaAddr = (short) fetch16();
                        t = 8;
                    }
                    case 1 -> {
                        eaAddr = fetch32();
                        t = 12;
                    }
                    case 2 -> {
                        int base = pc;
                        eaAddr = base + (short) fetch16();
                        t = 8;
                    }
                    case 3 -> {
                        eaAddr = indexed(pc);
                        t = 10;
                    }
                    case 4 -> {
                        eaKind = EA_IMM;
                        eaImm = size == 4 ? fetch32() : size == 2 ? fetch16() : fetch16() & 0xFF;
                        cycles += size == 4 ? 8 : 4;
                        return;
                    }
                    default -> throw new IllegalStateException("mode d'adressage 7/" + reg);
                }
            }
        }
        eaKind = EA_MEM;
        cycles += size == 4 ? t + 4 : t;
    }

    /**
     * d8(base,Xn) : mot d'extension bref (D/A, registre, W/L, déplacement 8 bits). Sur le 68020,
     * l'index est multiplié par 1, 2, 4 ou 8, et le bit 8 annonce le format complet.
     */
    private int indexed(int base) {
        int ext = fetch16();
        int r = (ext >> 12) & 7;
        int index = (ext & 0x8000) != 0 ? a[r] : d[r];
        if ((ext & 0x0800) == 0) {
            index = (short) index;
        }
        if (!m020) {
            return base + (byte) ext + index;
        }
        index <<= (ext >> 9) & 3;
        if ((ext & 0x0100) == 0) {
            return base + (byte) ext + index;
        }
        return fullFormat(ext, base, index);
    }

    /**
     * Format complet du 68020 : base et index supprimables, déplacement de base nul, mot ou long,
     * puis éventuellement une indirection mémoire, l'index s'ajoutant avant (pré-indexée) ou après
     * (post-indexée) la lecture du pointeur, et un déplacement externe.
     */
    private int fullFormat(int ext, int base, int index) {
        if ((ext & 0x80) != 0) {
            base = 0;
        }
        if ((ext & 0x40) != 0) {
            index = 0;
        }
        int bd = switch ((ext >> 4) & 3) {
            case 2 -> (short) fetch16();
            case 3 -> fetch32();
            default -> 0;
        };
        int iis = ext & 7;
        if (iis == 0) {
            cycles += 4;
            return base + bd + index;
        }
        int od = switch (iis & 3) {
            case 2 -> (short) fetch16();
            case 3 -> fetch32();
            default -> 0;
        };
        cycles += 8;
        if ((iis & 4) == 0) {
            return read32(base + bd + index) + od;
        }
        return read32(base + bd) + index + od;
    }

    /** Valeur de l'opérande résolu, non signée sur {@code size} octets. */
    private int readEa(int size) {
        return switch (eaKind) {
            case EA_DREG -> d[eaReg] & mask(size);
            case EA_AREG -> a[eaReg] & mask(size);
            case EA_IMM -> eaImm & mask(size);
            default -> read(eaAddr, size);
        };
    }

    private void writeEa(int size, int value) {
        switch (eaKind) {
            case EA_DREG -> setD(eaReg, size, value);
            case EA_AREG -> a[eaReg] = signExtend(value, size);
            case EA_MEM -> write(eaAddr, size, value);
            default -> throw new IllegalStateException("écriture dans une donnée immédiate");
        }
    }

    private int operand(int mode, int reg, int size) {
        resolve(mode, reg, size);
        return readEa(size);
    }

    /** Adresse d'un mode de contrôle (LEA, PEA, JMP, JSR, MOVEM). */
    private int controlAddress(int mode, int reg) {
        resolve(mode, reg, 2);
        return eaAddr;
    }

    private static boolean registerOrImmediate(int mode, int reg) {
        return mode <= 1 || (mode == 7 && reg == 4);
    }

    // =====================================================================================
    // Décodage
    // =====================================================================================

    @FunctionalInterface
    private interface Op {
        void execute(Cpu68000 cpu, int opcode);
    }

    // Classes de modes d'adressage (un bit par mode, mode 7 étendu par registre).
    private static final int M_DN = 1;
    private static final int M_AN = 1 << 1;
    private static final int M_POSTINC = 1 << 3;
    private static final int M_PREDEC = 1 << 4;
    private static final int M_IMM = 1 << 11;
    private static final int M_ALL = 0xFFF;
    private static final int M_DATA = M_ALL & ~M_AN;
    private static final int M_CONTROL = 0x7E4;
    private static final int M_ALTERABLE = 0x1FF;
    private static final int M_DATA_ALT = M_ALTERABLE & ~M_AN;
    private static final int M_MEM_ALT = M_ALTERABLE & ~(M_DN | M_AN);
    private static final int M_CTRL_ALT = M_CONTROL & M_ALTERABLE;

    private static boolean valid(int mode, int reg, int allowed) {
        int bit = mode < 7 ? mode : 7 + reg;
        return bit < 12 && (allowed & (1 << bit)) != 0;
    }

    private static final Op[] OPS = new Op[0x10000];
    private static final Op[] OPS_020 = new Op[0x10000];

    static {
        for (int op = 0; op < 0x10000; op++) {
            Op o = decode(op);
            OPS[op] = o != null ? o : Cpu68000::opIllegal;
            Op o2 = decode020(op);
            OPS_020[op] = o2 != null ? o2 : Cpu68000::opIllegal;
        }
    }

    /** Le mot {@code opcode} est-il une instruction valide du modèle (hors lignes A et F) ? */
    public static boolean isValidOpcode(int opcode, Model model) {
        int line = (opcode >>> 12) & 0xF;
        if (line == 0xA || line == 0xF) {
            return false;
        }
        return (model == Model.MC68020 ? decode020(opcode & 0xFFFF) : decode(opcode & 0xFFFF)) != null;
    }

    /** Le décodage du 68020 : ses instructions propres et ses modes étendus, sinon celui du 68000. */
    private static Op decode020(int op) {
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int sz = (op >> 6) & 3;
        if ((op & 0xFFF8) == 0x49C0) {
            return Cpu68000::opExtb;
        }
        if ((op & 0xFFF8) == 0x4808) {
            return Cpu68000::opLinkLong;
        }
        if ((op & 0xFFC0) == 0x4C00) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opMulLong : null;
        }
        if ((op & 0xFFC0) == 0x4C40) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opDivLong : null;
        }
        if ((op & 0xF1C0) == 0x4100) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opChk : null;
        }
        if ((op & 0xF9C0) == 0x00C0 && ((op >> 9) & 3) != 3) {
            return valid(mode, reg, M_CONTROL) ? Cpu68000::opChk2Cmp2 : null;
        }
        if ((op & 0xF9C0) == 0x08C0 && ((op >> 9) & 3) != 0) {
            if (op == 0x0CFC || op == 0x0EFC) {
                return null;                                     // CAS2
            }
            return valid(mode, reg, M_MEM_ALT) ? Cpu68000::opCas : null;
        }
        if ((op & 0xFF00) == 0x4A00 && sz != 3) {
            return valid(mode, reg, sz == 0 ? M_ALL & ~M_AN : M_ALL) ? Cpu68000::opTst : null;
        }
        if ((op & 0xFF00) == 0x0C00 && sz != 3) {
            return valid(mode, reg, M_DATA & ~M_IMM) ? Cpu68000::opImmediate : null;
        }
        if ((op & 0xFFC0) == 0x42C0) {
            return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opMoveFromCcr : null;
        }
        if ((op & 0xFFC0) == 0x40C0) {
            return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opMoveFromSrPrivileged : null;
        }
        if (op == 0x4E74) {
            return Cpu68000::opRtd;
        }
        if (op == 0x4E7A || op == 0x4E7B) {
            return Cpu68000::opMovec;
        }
        if ((op & 0xF0F8) == 0x50F8 && reg >= 2 && reg <= 4) {
            return Cpu68000::opTrapcc;
        }
        if ((op & 0xF8C0) == 0xE8C0) {
            int type = (op >> 8) & 7;
            boolean readOnly = type == 0 || type == 1 || type == 3 || type == 5;
            return valid(mode, reg, M_DN | (readOnly ? M_CONTROL : M_CTRL_ALT)) ? Cpu68000::opBitField : null;
        }
        if ((op & 0xF1F0) == 0x8140) {
            return Cpu68000::opPack;
        }
        if ((op & 0xF1F0) == 0x8180) {
            return Cpu68000::opUnpk;
        }
        return decode(op);
    }

    /** Le mot {@code opcode} est-il une instruction valide du 68000 (hors lignes A et F) ? */
    public static boolean isValidOpcode(int opcode) {
        int line = (opcode >>> 12) & 0xF;
        return line != 0xA && line != 0xF && decode(opcode & 0xFFFF) != null;
    }

    /** La routine de l'instruction {@code op}, ou {@code null} si l'encodage est illégal. */
    private static Op decode(int op) {
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int sz = (op >> 6) & 3;
        int opmode = (op >> 6) & 7;
        switch (op >>> 12) {
            case 0x0:
                return decodeLine0(op, mode, reg, sz);
            case 0x1:
            case 0x2:
            case 0x3: {
                int size = (op >>> 12) == 1 ? 1 : 2;
                if (!valid(mode, reg, size == 1 ? M_ALL & ~M_AN : M_ALL)) {
                    return null;
                }
                int dm = (op >> 6) & 7;
                if (dm == 1) {
                    return size == 1 ? null : Cpu68000::opMove;
                }
                return valid(dm, (op >> 9) & 7, M_DATA_ALT) ? Cpu68000::opMove : null;
            }
            case 0x4:
                return decodeLine4(op, mode, reg, sz);
            case 0x5:
                if (sz == 3) {
                    if (mode == 1) {
                        return Cpu68000::opDbcc;
                    }
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opScc : null;
                }
                return valid(mode, reg, sz == 0 ? M_DATA_ALT : M_ALTERABLE) ? Cpu68000::opAddqSubq : null;
            case 0x6:
                return Cpu68000::opBranch;
            case 0x7:
                return (op & 0x100) == 0 ? Cpu68000::opMoveq : null;
            case 0x8:
                if (opmode == 3) {
                    return valid(mode, reg, M_DATA) ? Cpu68000::opDivu : null;
                }
                if (opmode == 7) {
                    return valid(mode, reg, M_DATA) ? Cpu68000::opDivs : null;
                }
                if ((op & 0x1F0) == 0x100) {
                    return Cpu68000::opAbcdSbcd;
                }
                return valid(mode, reg, opmode < 3 ? M_DATA : M_MEM_ALT) ? Cpu68000::opOr : null;
            case 0x9:
            case 0xD:
                if (opmode == 3 || opmode == 7) {
                    return valid(mode, reg, M_ALL) ? Cpu68000::opAddaSuba : null;
                }
                if ((op & 0x130) == 0x100) {
                    return Cpu68000::opAddxSubx;
                }
                if (opmode < 3) {
                    return valid(mode, reg, sz == 0 ? M_ALL & ~M_AN : M_ALL) ? Cpu68000::opAddSub : null;
                }
                return valid(mode, reg, M_MEM_ALT) ? Cpu68000::opAddSub : null;
            case 0xA:
                return Cpu68000::opLineA;
            case 0xB:
                if (opmode == 3 || opmode == 7) {
                    return valid(mode, reg, M_ALL) ? Cpu68000::opCmpa : null;
                }
                if (opmode < 3) {
                    return valid(mode, reg, sz == 0 ? M_ALL & ~M_AN : M_ALL) ? Cpu68000::opCmp : null;
                }
                if (mode == 1) {
                    return Cpu68000::opCmpm;
                }
                return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opEor : null;
            case 0xC:
                if (opmode == 3) {
                    return valid(mode, reg, M_DATA) ? Cpu68000::opMulu : null;
                }
                if (opmode == 7) {
                    return valid(mode, reg, M_DATA) ? Cpu68000::opMuls : null;
                }
                if ((op & 0x1F0) == 0x100) {
                    return Cpu68000::opAbcdSbcd;
                }
                if ((op & 0x1F8) == 0x140 || (op & 0x1F8) == 0x148 || (op & 0x1F8) == 0x188) {
                    return Cpu68000::opExg;
                }
                return valid(mode, reg, opmode < 3 ? M_DATA : M_MEM_ALT) ? Cpu68000::opAnd : null;
            case 0xE:
                if (sz == 3) {
                    return (op & 0x800) == 0 && valid(mode, reg, M_MEM_ALT) ? Cpu68000::opShiftMemory : null;
                }
                return Cpu68000::opShiftRegister;
            default:
                return Cpu68000::opLineF;
        }
    }

    private static Op decodeLine0(int op, int mode, int reg, int sz) {
        if (op == 0x003C || op == 0x023C || op == 0x0A3C) {
            return Cpu68000::opLogicToCcr;
        }
        if (op == 0x007C || op == 0x027C || op == 0x0A7C) {
            return Cpu68000::opLogicToSr;
        }
        if ((op & 0xF138) == 0x0108) {
            return Cpu68000::opMovep;
        }
        if ((op & 0x0100) != 0) {
            return valid(mode, reg, sz == 0 ? M_DATA : M_DATA_ALT) ? Cpu68000::opBit : null;
        }
        if ((op & 0x0F00) == 0x0800) {
            return valid(mode, reg, sz == 0 ? M_DATA & ~M_IMM : M_DATA_ALT) ? Cpu68000::opBit : null;
        }
        int kind = (op >> 9) & 7;
        if (sz == 3 || kind == 4 || kind == 7) {
            return null;
        }
        return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opImmediate : null;
    }

    private static Op decodeLine4(int op, int mode, int reg, int sz) {
        if ((op & 0xFFC0) == 0x40C0) {
            return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opMoveFromSr : null;
        }
        if ((op & 0xFFC0) == 0x44C0) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opMoveToCcr : null;
        }
        if ((op & 0xFFC0) == 0x46C0) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opMoveToSr : null;
        }
        if ((op & 0xF1C0) == 0x4180) {
            return valid(mode, reg, M_DATA) ? Cpu68000::opChk : null;
        }
        if ((op & 0xF1C0) == 0x41C0) {
            return valid(mode, reg, M_CONTROL) ? Cpu68000::opLea : null;
        }
        if (op == 0x4AFC) {
            return null;                                         // ILLEGAL
        }
        if ((op & 0xFFC0) == 0x4AC0) {
            return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opTas : null;
        }
        if (sz != 3) {
            switch ((op >> 8) & 0xF) {
                case 0x0:
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opNegx : null;
                case 0x2:
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opClr : null;
                case 0x4:
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opNeg : null;
                case 0x6:
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opNot : null;
                case 0xA:
                    return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opTst : null;
                default:
                    break;
            }
        }
        if ((op & 0xFFC0) == 0x4800) {
            return valid(mode, reg, M_DATA_ALT) ? Cpu68000::opNbcd : null;
        }
        if ((op & 0xFFF8) == 0x4840) {
            return Cpu68000::opSwap;
        }
        if ((op & 0xFFC0) == 0x4840) {
            return valid(mode, reg, M_CONTROL) ? Cpu68000::opPea : null;
        }
        if ((op & 0xFFF8) == 0x4880 || (op & 0xFFF8) == 0x48C0) {
            return Cpu68000::opExt;
        }
        if ((op & 0xFB80) == 0x4880) {
            int allowed = (op & 0x0400) == 0 ? M_CTRL_ALT | M_PREDEC : M_CONTROL | M_POSTINC;
            return valid(mode, reg, allowed) ? Cpu68000::opMovem : null;
        }
        if ((op & 0xFFF0) == 0x4E40) {
            return Cpu68000::opTrap;
        }
        if ((op & 0xFFF8) == 0x4E50) {
            return Cpu68000::opLink;
        }
        if ((op & 0xFFF8) == 0x4E58) {
            return Cpu68000::opUnlk;
        }
        if ((op & 0xFFF0) == 0x4E60) {
            return Cpu68000::opMoveUsp;
        }
        switch (op) {
            case 0x4E70:
                return Cpu68000::opReset;
            case 0x4E71:
                return Cpu68000::opNop;
            case 0x4E72:
                return Cpu68000::opStop;
            case 0x4E73:
                return Cpu68000::opRte;
            case 0x4E75:
                return Cpu68000::opRts;
            case 0x4E76:
                return Cpu68000::opTrapv;
            case 0x4E77:
                return Cpu68000::opRtr;
            default:
                break;
        }
        if ((op & 0xFFC0) == 0x4E80) {
            return valid(mode, reg, M_CONTROL) ? Cpu68000::opJsr : null;
        }
        if ((op & 0xFFC0) == 0x4EC0) {
            return valid(mode, reg, M_CONTROL) ? Cpu68000::opJmp : null;
        }
        return null;
    }

    // =====================================================================================
    // Instructions : exceptions d'encodage
    // =====================================================================================

    private void opIllegal(int op) {
        exception(VEC_ILLEGAL, opAddr);
        cycles += 34;
    }

    private void opLineA(int op) {
        exception(VEC_LINE_A, opAddr);
        cycles += 34;
    }

    private void opLineF(int op) {
        exception(VEC_LINE_F, opAddr);
        cycles += 34;
    }

    // =====================================================================================
    // Ligne 0 : immédiats, bits, MOVEP
    // =====================================================================================

    private void opLogicToCcr(int op) {
        int imm = fetch16() & 0xFF;
        int v = ccr();
        setCcr(switch ((op >> 9) & 7) {
            case 0 -> v | imm;
            case 1 -> v & imm;
            default -> v ^ imm;
        });
        cycles += 20;
    }

    private void opLogicToSr(int op) {
        if (!requireSupervisor()) {
            return;
        }
        int imm = fetch16();
        int v = sr();
        setSr(switch ((op >> 9) & 7) {
            case 0 -> v | imm;
            case 1 -> v & imm;
            default -> v ^ imm;
        });
        cycles += 20;
    }

    /** ORI, ANDI, SUBI, ADDI, EORI, CMPI. */
    private void opImmediate(int op) {
        int kind = (op >> 9) & 7;
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        int imm = size == 4 ? fetch32() : size == 2 ? fetch16() : fetch16() & 0xFF;
        resolve(mode, op & 7, size);
        int dst = readEa(size);
        int m = mask(size);
        switch (kind) {
            case 0 -> {
                int r = (dst | imm) & m;
                logicFlags(r, size);
                writeEa(size, r);
            }
            case 1 -> {
                int r = dst & imm & m;
                logicFlags(r, size);
                writeEa(size, r);
            }
            case 2 -> writeEa(size, sub(imm, dst, size, false, false));
            case 3 -> writeEa(size, add(imm, dst, size, false));
            case 5 -> {
                int r = (dst ^ imm) & m;
                logicFlags(r, size);
                writeEa(size, r);
            }
            default -> sub(imm, dst, size, false, true);
        }
        if (kind == 6) {
            cycles += mode == 0 ? (size == 4 ? 14 : 8) : (size == 4 ? 12 : 8);
        } else {
            cycles += mode == 0 ? (size == 4 ? 16 : 8) : (size == 4 ? 20 : 12);
        }
    }

    /** BTST, BCHG, BCLR, BSET (numéro de bit dynamique ou immédiat). */
    private void opBit(int op) {
        int type = (op >> 6) & 3;
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        boolean dynamic = (op & 0x0100) != 0;
        int bit = dynamic ? d[(op >> 9) & 7] : fetch16() & 0xFF;
        if (mode == 0) {
            bit &= 31;
            int v = d[reg];
            fz = ((v >>> bit) & 1) == 0;
            switch (type) {
                case 1 -> d[reg] = v ^ (1 << bit);
                case 2 -> d[reg] = v & ~(1 << bit);
                case 3 -> d[reg] = v | (1 << bit);
                default -> {
                }
            }
            cycles += (type == 0 ? 6 : type == 2 ? 10 : 8) + (dynamic ? 0 : 4);
        } else {
            bit &= 7;
            resolve(mode, reg, 1);
            int v = readEa(1);
            fz = ((v >>> bit) & 1) == 0;
            switch (type) {
                case 1 -> writeEa(1, v ^ (1 << bit));
                case 2 -> writeEa(1, v & ~(1 << bit));
                case 3 -> writeEa(1, v | (1 << bit));
                default -> {
                }
            }
            cycles += (type == 0 ? 4 : 8) + (dynamic ? 0 : 4);
        }
    }

    /** MOVEP : transfert vers/depuis un octet sur deux (périphériques 8 bits). */
    private void opMovep(int op) {
        int dn = (op >> 9) & 7;
        int address = a[op & 7] + (short) fetch16();
        switch ((op >> 6) & 3) {
            case 0 -> {
                d[dn] = (d[dn] & 0xFFFF0000) | (read8(address) << 8) | read8(address + 2);
                cycles += 16;
            }
            case 1 -> {
                d[dn] = (read8(address) << 24) | (read8(address + 2) << 16)
                        | (read8(address + 4) << 8) | read8(address + 6);
                cycles += 24;
            }
            case 2 -> {
                write8(address, d[dn] >> 8);
                write8(address + 2, d[dn]);
                cycles += 16;
            }
            default -> {
                write8(address, d[dn] >> 24);
                write8(address + 2, d[dn] >> 16);
                write8(address + 4, d[dn] >> 8);
                write8(address + 6, d[dn]);
                cycles += 24;
            }
        }
    }

    // =====================================================================================
    // Lignes 1-3 : MOVE, MOVEA
    // =====================================================================================

    private void opMove(int op) {
        int size = switch (op >>> 12) {
            case 1 -> 1;
            case 3 -> 2;
            default -> 4;
        };
        int v = operand((op >> 3) & 7, op & 7, size);
        int dm = (op >> 6) & 7;
        int dr = (op >> 9) & 7;
        cycles += 4;
        if (dm == 1) {
            a[dr] = signExtend(v, size);
            return;
        }
        resolve(dm, dr, size);
        logicFlags(v, size);
        writeEa(size, v);
    }

    // =====================================================================================
    // Ligne 4 : divers
    // =====================================================================================

    private void opMoveFromSr(int op) {
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, 2);
        writeEa(2, sr());
        cycles += mode == 0 ? 6 : 8;
    }

    private void opMoveToCcr(int op) {
        setCcr(operand((op >> 3) & 7, op & 7, 2));
        cycles += 12;
    }

    private void opMoveToSr(int op) {
        if (!requireSupervisor()) {
            return;
        }
        setSr(operand((op >> 3) & 7, op & 7, 2));
        cycles += 12;
    }

    private static int unaryCycles(int mode, int size) {
        return mode == 0 ? (size == 4 ? 6 : 4) : (size == 4 ? 12 : 8);
    }

    private void opNegx(int op) {
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, size);
        writeEa(size, sub(readEa(size), 0, size, true, false));
        cycles += unaryCycles(mode, size);
    }

    private void opClr(int op) {
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, size);
        writeEa(size, 0);
        fn = false;
        fz = true;
        fv = false;
        fc = false;
        cycles += unaryCycles(mode, size);
    }

    private void opNeg(int op) {
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, size);
        writeEa(size, sub(readEa(size), 0, size, false, false));
        cycles += unaryCycles(mode, size);
    }

    private void opNot(int op) {
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, size);
        int r = ~readEa(size) & mask(size);
        logicFlags(r, size);
        writeEa(size, r);
        cycles += unaryCycles(mode, size);
    }

    private void opTst(int op) {
        int size = size((op >> 6) & 3);
        logicFlags(operand((op >> 3) & 7, op & 7, size), size);
        cycles += 4;
    }

    private void opTas(int op) {
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, 1);
        int v = readEa(1);
        logicFlags(v, 1);
        writeEa(1, v | 0x80);
        cycles += mode == 0 ? 4 : 10;
    }

    /** CHK.W (et CHK.L du 68020) : piège si Dn &lt; 0 (N = 1) ou Dn &gt; borne (N = 0). */
    private void opChk(int op) {
        boolean wide = (op & 0x0080) == 0;                // 0x4100 : CHK.L ; 0x4180 : CHK.W
        int size = wide ? 4 : 2;
        int bound = signExtend(operand((op >> 3) & 7, op & 7, size), size);
        int value = signExtend(d[(op >> 9) & 7], size);
        cycles += 10;
        if (m020) {
            // indicateurs indéfinis chez Motorola ; ceux mesurés sur 680x0 réel : X, V, Z
            // intacts, N = valeur négative, C = hors bornes (lu circulairement si la borne est < 0)
            fn = value < 0;
            fc = bound >= 0 ? value < 0 || value > bound : value > bound && value < 0;
            if (fc) {
                exception(VEC_CHK, pc, 2);
                cycles += 30;
            }
            return;
        }
        fz = value == 0;   // Z, V, C indéfinis sur 68000 : valeurs les plus courantes du 68000 réel
        fv = false;
        fc = false;
        if (value < 0 || value > bound) {
            fn = value < 0;
            exception(VEC_CHK, pc, 2);
            cycles += 30;
        }
    }

    private void opLea(int op) {
        a[(op >> 9) & 7] = controlAddress((op >> 3) & 7, op & 7);
    }

    private void opPea(int op) {
        int address = controlAddress((op >> 3) & 7, op & 7);
        push32(address);
        cycles += 8;
    }

    private void opNbcd(int op) {
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, 1);
        writeEa(1, sbcd(readEa(1), 0));
        cycles += mode == 0 ? 6 : 8;
    }

    private void opSwap(int op) {
        int r = op & 7;
        int v = (d[r] << 16) | (d[r] >>> 16);
        d[r] = v;
        logicFlags(v, 4);
        cycles += 4;
    }

    private void opExt(int op) {
        int r = op & 7;
        if ((op & 0x40) == 0) {
            int v = (byte) d[r];
            setD(r, 2, v);
            logicFlags(v, 2);
        } else {
            d[r] = (short) d[r];
            logicFlags(d[r], 4);
        }
        cycles += 4;
    }

    /**
     * MOVEM. Vers -(An) : ordre A7…D0 et, si An est dans la liste, sa valeur initiale est écrite
     * (68000). Depuis (An)+ : An reçoit l'adresse finale même s'il est dans la liste. Les mots
     * chargés sont étendus en signe sur 32 bits, registres de données compris.
     */
    private void opMovem(int op) {
        boolean toRegisters = (op & 0x0400) != 0;
        int size = (op & 0x40) != 0 ? 4 : 2;
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int list = fetch16();
        int count = Integer.bitCount(list);
        if (toRegisters) {
            int address = mode == 3 ? a[reg] : controlAddress(mode, reg);
            for (int i = 0; i < 16; i++) {
                if ((list & (1 << i)) != 0) {
                    int v = size == 4 ? read32(address) : (short) read16(address);
                    if (i < 8) {
                        d[i] = v;
                    } else {
                        a[i - 8] = v;
                    }
                    address += size;
                }
            }
            if (mode == 3) {
                a[reg] = address;
            }
            cycles += 12 + count * (size == 4 ? 8 : 4);
        } else if (mode == 4) {
            int address = a[reg];
            for (int i = 0; i < 16; i++) {
                if ((list & (1 << i)) != 0) {
                    int r = 15 - i;
                    int v = r < 8 ? d[r] : a[r - 8];       // a[reg] pas encore modifié : valeur initiale
                    address -= size;
                    write(address, size, v);
                }
            }
            a[reg] = address;
            cycles += 8 + count * (size == 4 ? 8 : 4);
        } else {
            int address = controlAddress(mode, reg);
            for (int i = 0; i < 16; i++) {
                if ((list & (1 << i)) != 0) {
                    write(address, size, i < 8 ? d[i] : a[i - 8]);
                    address += size;
                }
            }
            cycles += 8 + count * (size == 4 ? 8 : 4);
        }
    }

    private void opTrap(int op) {
        exception(VEC_TRAP_0 + (op & 15), pc);
        cycles += 34;
    }

    private void opLink(int op) {
        int r = op & 7;
        int displacement = (short) fetch16();
        a[7] -= 4;
        write32(a[7], r == 7 ? a[7] : a[r]);
        a[r] = a[7];
        a[7] += displacement;
        cycles += 16;
    }

    private void opUnlk(int op) {
        int r = op & 7;
        a[7] = a[r];
        int v = read32(a[7]);
        a[7] += 4;
        a[r] = v;
        cycles += 12;
    }

    private void opMoveUsp(int op) {
        if (!requireSupervisor()) {
            return;
        }
        if ((op & 8) == 0) {
            setUsp(a[op & 7]);
        } else {
            a[op & 7] = usp();
        }
        cycles += 4;
    }

    private void opReset(int op) {
        if (!requireSupervisor()) {
            return;
        }
        if (resetListener != null) {
            resetListener.run();
        }
        cycles += 132;
    }

    private void opNop(int op) {
        cycles += 4;
    }

    private void opStop(int op) {
        if (!requireSupervisor()) {
            return;
        }
        setSr(fetch16());
        stopped = true;
        cycles += 4;
    }

    private void opRte(int op) {
        if (!requireSupervisor()) {
            return;
        }
        int newSr = pop16();
        int newPc = pop32();
        if (m020) {
            int format = pop16() >>> 12;
            int extra = switch (format) {
                case 0, 1 -> 0;
                case 2 -> 4;
                case 9 -> 12;
                case 0xA -> 24;
                case 0xB -> 84;
                default -> -1;
            };
            if (extra < 0) {
                a[7] -= 8;
                exception(VEC_FORMAT_ERROR, opAddr);
                cycles += 34;
                return;
            }
            a[7] += extra;
        }
        setSr(newSr);
        pc = newPc & ADDR_MASK;
        cycles += 20;
    }

    private void opRts(int op) {
        pc = pop32() & ADDR_MASK;
        cycles += 16;
    }

    private void opTrapv(int op) {
        cycles += 4;
        if (fv) {
            exception(VEC_TRAPV, pc, 2);
            cycles += 30;
        }
    }

    private void opRtr(int op) {
        int newCcr = pop16();
        pc = pop32() & ADDR_MASK;
        setCcr(newCcr);
        cycles += 20;
    }

    private void opJsr(int op) {
        int target = controlAddress((op >> 3) & 7, op & 7);
        push32(pc);
        pc = target & ADDR_MASK;
        cycles += 12;
    }

    private void opJmp(int op) {
        pc = controlAddress((op >> 3) & 7, op & 7) & ADDR_MASK;
        cycles += 4;
    }

    // =====================================================================================
    // Ligne 5 : ADDQ, SUBQ, Scc, DBcc
    // =====================================================================================

    private void opAddqSubq(int op) {
        int data = (op >> 9) & 7;
        if (data == 0) {
            data = 8;
        }
        boolean subtract = (op & 0x100) != 0;
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        if (mode == 1) {                       // vers An : 32 bits, indicateurs intacts
            a[reg] += subtract ? -data : data;
            cycles += 8;
            return;
        }
        resolve(mode, reg, size);
        int v = readEa(size);
        writeEa(size, subtract ? sub(data, v, size, false, false) : add(data, v, size, false));
        cycles += mode == 0 ? (size == 4 ? 8 : 4) : (size == 4 ? 12 : 8);
    }

    private void opScc(int op) {
        boolean t = condition((op >> 8) & 15);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, 1);
        writeEa(1, t ? 0xFF : 0);
        cycles += mode == 0 ? (t ? 6 : 4) : 8;
    }

    private void opDbcc(int op) {
        int base = pc;
        int displacement = (short) fetch16();
        if (condition((op >> 8) & 15)) {
            cycles += 12;
            return;
        }
        int r = op & 7;
        int count = (d[r] - 1) & 0xFFFF;
        d[r] = (d[r] & 0xFFFF0000) | count;
        if (count != 0xFFFF) {
            pc = (base + displacement) & ADDR_MASK;
            cycles += 10;
        } else {
            cycles += 14;
        }
    }

    // =====================================================================================
    // Lignes 6 et 7 : branchements, MOVEQ
    // =====================================================================================

    /** Bcc, BRA, BSR ; déplacement 8 bits, ou 16 bits si l'octet vaut 0 ($FF = -1 sur 68000). */
    private void opBranch(int op) {
        int cond = (op >> 8) & 15;
        int base = pc;
        int displacement = (byte) op;
        boolean word = displacement == 0;
        if (word) {
            displacement = (short) fetch16();
        } else if (displacement == -1 && m020) {
            displacement = fetch32();                    // Bcc.L, BSR.L du 68020
            word = true;
        }
        int target = (base + displacement) & ADDR_MASK;
        if (cond == 1) {
            push32(pc);
            pc = target;
            cycles += 18;
        } else if (cond == 0 || condition(cond)) {
            pc = target;
            cycles += 10;
        } else {
            cycles += word ? 12 : 8;
        }
    }

    // =====================================================================================
    // Instructions du 68020
    // =====================================================================================

    private void opExtb(int op) {
        int r = op & 7;
        d[r] = (byte) d[r];
        logicFlags(d[r], 4);
        cycles += 4;
    }

    private void opLinkLong(int op) {
        int r = op & 7;
        int displacement = fetch32();
        a[7] -= 4;
        write32(a[7], r == 7 ? a[7] : a[r]);
        a[r] = a[7];
        a[7] += displacement;
        cycles += 16;
    }

    private void opRtd(int op) {
        int displacement = (short) fetch16();
        pc = pop32() & ADDR_MASK;
        a[7] += displacement;
        cycles += 16;
    }

    private void opMoveFromCcr(int op) {
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, 2);
        writeEa(2, ccr());
        cycles += mode == 0 ? 6 : 8;
    }

    /** MOVE depuis SR, privilégié à partir du 68010. */
    private void opMoveFromSrPrivileged(int op) {
        if (requireSupervisor()) {
            opMoveFromSr(op);
        }
    }

    /** MULU.L, MULS.L : 32 × 32 vers 32 bits (V si le résultat déborde) ou vers 64 bits Dh:Dl. */
    private void opMulLong(int op) {
        int ext = fetch16();
        int src = operand((op >> 3) & 7, op & 7, 4);
        int dl = (ext >> 12) & 7;
        int dh = ext & 7;
        boolean signed = (ext & 0x0800) != 0;
        long r = signed ? (long) d[dl] * src : (d[dl] & 0xFFFFFFFFL) * (src & 0xFFFFFFFFL);
        fc = false;
        if ((ext & 0x0400) != 0) {
            d[dh] = (int) (r >>> 32);
            d[dl] = (int) r;
            fn = r < 0;
            fz = r == 0;
            fv = false;
        } else {
            int low = (int) r;
            d[dl] = low;
            fn = low < 0;
            fz = low == 0;
            fv = signed ? r != low : (r >>> 32) != 0;
        }
        cycles += 44;
    }

    /**
     * DIVU.L, DIVS.L (32 / 32), DIVUL.L, DIVSL.L (reste dans Dr) et la forme 64 / 32 (Dr:Dq).
     * Dépassement : V = 1, registres intacts. Si Dr = Dq, seul le quotient est gardé.
     */
    private void opDivLong(int op) {
        int ext = fetch16();
        int divisor = operand((op >> 3) & 7, op & 7, 4);
        int dq = (ext >> 12) & 7;
        int dr = ext & 7;
        boolean signed = (ext & 0x0800) != 0;
        boolean quad = (ext & 0x0400) != 0;
        if (divisor == 0) {
            fc = false;
            exception(VEC_ZERO_DIVIDE, pc, 2);
            cycles += 38;
            return;
        }
        long q;
        long r;
        boolean overflow;
        if (signed) {
            long dividend = quad ? ((long) d[dr] << 32) | (d[dq] & 0xFFFFFFFFL) : d[dq];
            if (dividend == Long.MIN_VALUE && divisor == -1) {
                q = 0;
                r = 0;
                overflow = true;
            } else {
                q = dividend / divisor;
                r = dividend % divisor;
                overflow = q != (int) q;
            }
        } else {
            long dividend = quad ? ((long) d[dr] << 32) | (d[dq] & 0xFFFFFFFFL) : d[dq] & 0xFFFFFFFFL;
            long div = divisor & 0xFFFFFFFFL;
            q = Long.divideUnsigned(dividend, div);
            r = Long.remainderUnsigned(dividend, div);
            overflow = (q >>> 32) != 0;
        }
        fc = false;
        cycles += 90;
        if (overflow) {
            fv = true;                       // N, Z indéfinis : N intact, Z effacé, comme mesuré
            fz = false;
            return;
        }
        d[dr] = (int) r;
        d[dq] = (int) q;
        fv = false;
        fn = (int) q < 0;
        fz = (int) q == 0;
    }

    /**
     * CHK2 et CMP2 : Rn comparé à deux bornes lues en mémoire (basse puis haute), en signé :
     * bornes étendues en signe, et Rn aussi quand c'est un registre de données (à la taille de
     * l'opération). Z si Rn égale une borne ; C s'il est hors bornes, l'intervalle étant lu
     * circulairement si la borne basse dépasse la haute (comportement mesuré sur 680x0 réel) ;
     * CHK2 déclenche alors l'exception CHK. X, N et V intacts.
     */
    private void opChk2Cmp2(int op) {
        int ext = fetch16();
        int size = size((op >> 9) & 3);
        int address = controlAddress((op >> 3) & 7, op & 7);
        int lower = signExtend(read(address, size), size);
        int upper = signExtend(read(address + size, size), size);
        int r = (ext >> 12) & 7;
        int value = (ext & 0x8000) != 0 ? a[r] : signExtend(d[r], size);
        fz = value == lower || value == upper;
        fc = lower <= upper ? value < lower || value > upper : value > upper && value < lower;
        cycles += 18;
        if (fc && (ext & 0x0800) != 0) {
            exception(VEC_CHK, pc, 2);
            cycles += 30;
        }
    }

    /** CAS Dc,Du,&lt;ea&gt; : compare Dc à l'opérande ; égal : y écrit Du, sinon le charge dans Dc. */
    private void opCas(int op) {
        int ext = fetch16();
        int size = size(((op >> 9) & 3) - 1);
        resolve((op >> 3) & 7, op & 7, size);
        int dst = readEa(size);
        int dc = ext & 7;
        int du = (ext >> 6) & 7;
        sub(d[dc] & mask(size), dst, size, false, true);
        if (fz) {
            writeEa(size, d[du]);
        } else {
            setD(dc, size, dst);
        }
        cycles += 16;
    }

    private void opTrapcc(int op) {
        int extra = op & 7;
        if (extra == 2) {
            fetch16();
        } else if (extra == 3) {
            fetch32();
        }
        cycles += 4;
        if (condition((op >> 8) & 15)) {
            exception(VEC_TRAPV, pc, 2);
            cycles += 30;
        }
    }

    /** MOVEC : registres de contrôle du 68020 (SFC, DFC, CACR, USP, VBR, CAAR, MSP, ISP). */
    private void opMovec(int op) {
        if (!requireSupervisor()) {
            return;
        }
        int ext = fetch16();
        int r = (ext >> 12) & 7;
        boolean address = (ext & 0x8000) != 0;
        int control = ext & 0xFFF;
        if ((op & 1) == 0) {
            int v;
            switch (control) {
                case 0x000 -> v = sfc;
                case 0x001 -> v = dfc;
                case 0x002 -> v = cacr;
                case 0x800 -> v = usp();
                case 0x801 -> v = vbr;
                case 0x802 -> v = caar;
                case 0x803 -> v = msp;
                case 0x804 -> v = a[7];
                default -> {
                    opIllegal(op);
                    return;
                }
            }
            if (address) {
                a[r] = v;
            } else {
                d[r] = v;
            }
        } else {
            int v = address ? a[r] : d[r];
            switch (control) {
                case 0x000 -> sfc = v & 7;
                case 0x001 -> dfc = v & 7;
                case 0x002 -> cacr = v & 0x0F;      // 68020 : E, F, CE, C
                case 0x800 -> setUsp(v);
                case 0x801 -> vbr = v;
                case 0x802 -> caar = v;
                case 0x803 -> msp = v;
                case 0x804 -> a[7] = v;
                default -> {
                    opIllegal(op);
                    return;
                }
            }
        }
        cycles += 12;
    }

    /** PACK : deux chiffres BCD décompactés (+ ajustement) vers un octet. */
    private void opPack(int op) {
        int adjust = fetch16();
        int rx = op & 7;
        int ry = (op >> 9) & 7;
        if ((op & 8) == 0) {
            int v = (d[rx] + adjust) & 0xFFFF;
            setD(ry, 1, ((v >> 4) & 0xF0) | (v & 0x0F));
        } else {
            a[rx] -= rx == 7 ? 2 : 1;
            int lo = read8(a[rx]);
            a[rx] -= rx == 7 ? 2 : 1;
            int hi = read8(a[rx]);
            int v = ((hi << 8) | lo) + adjust;
            a[ry] -= ry == 7 ? 2 : 1;
            write8(a[ry], ((v >> 4) & 0xF0) | (v & 0x0F));
        }
        cycles += 8;
    }

    /** UNPK : un octet BCD vers deux chiffres décompactés, plus l'ajustement. */
    private void opUnpk(int op) {
        int adjust = fetch16();
        int rx = op & 7;
        int ry = (op >> 9) & 7;
        if ((op & 8) == 0) {
            int b = d[rx] & 0xFF;
            setD(ry, 2, (((b & 0xF0) << 4) | (b & 0x0F)) + adjust);
        } else {
            a[rx] -= rx == 7 ? 2 : 1;
            int b = read8(a[rx]);
            int v = (((b & 0xF0) << 4) | (b & 0x0F)) + adjust;
            a[ry] -= ry == 7 ? 2 : 1;
            write8(a[ry], v);
            a[ry] -= ry == 7 ? 2 : 1;
            write8(a[ry], v >> 8);
        }
        cycles += 8;
    }

    /**
     * Champs de bits (BFTST, BFEXTU, BFCHG, BFEXTS, BFCLR, BFFFO, BFSET, BFINS). Le champ part du
     * bit de poids fort ; dans un registre, le décalage est pris modulo 32 et le champ fait le tour
     * du registre ; en mémoire, le décalage est signé et le champ couvre jusqu'à cinq octets.
     * N et Z décrivent le champ d'origine, ou la valeur insérée pour BFINS.
     */
    private void opBitField(int op) {
        int ext = fetch16();
        int type = (op >> 8) & 7;
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int offset = (ext & 0x0800) != 0 ? d[(ext >> 6) & 7] : (ext >> 6) & 31;
        int width = (ext & 0x0020) != 0 ? d[ext & 7] : ext;
        width = ((width - 1) & 31) + 1;
        int dr = (ext >> 12) & 7;
        long fieldMask = width == 32 ? 0xFFFFFFFFL : (1L << width) - 1;

        long field;
        long data = 0;
        int shift;
        int address = 0;
        int bytes = 0;
        if (mode == 0) {
            int rot = Integer.rotateLeft(d[reg], offset & 31);
            field = (rot >>> (32 - width)) & fieldMask;
            shift = 32 - width;
            data = rot & 0xFFFFFFFFL;
        } else {
            address = controlAddress(mode, reg) + (offset >> 3);
            int bit = offset & 7;
            bytes = (bit + width + 7) >> 3;
            for (int i = 0; i < bytes; i++) {
                data = (data << 8) | read8(address + i);
            }
            shift = bytes * 8 - bit - width;
            field = (data >>> shift) & fieldMask;
        }

        long result = field;
        boolean write = false;
        switch (type) {
            case 1 -> d[dr] = (int) field;
            case 2 -> {
                result = ~field & fieldMask;
                write = true;
            }
            case 3 -> d[dr] = (int) (field << (64 - width) >> (64 - width));
            case 4 -> {
                result = 0;
                write = true;
            }
            case 5 -> {
                int first = 0;
                while (first < width && ((field >>> (width - 1 - first)) & 1) == 0) {
                    first++;
                }
                d[dr] = (mode == 0 ? offset & 31 : offset) + first;
            }
            case 6 -> {
                result = fieldMask;
                write = true;
            }
            case 7 -> {
                result = d[dr] & fieldMask;
                field = result;
                write = true;
            }
            default -> { }
        }
        fn = ((field >>> (width - 1)) & 1) != 0;
        fz = field == 0;
        fv = false;
        fc = false;
        if (write) {
            data = (data & ~(fieldMask << shift)) | (result << shift);
            if (mode == 0) {
                d[reg] = Integer.rotateRight((int) data, offset & 31);
            } else {
                for (int i = bytes - 1; i >= 0; i--) {
                    write8(address + i, (int) data);
                    data >>>= 8;
                }
            }
        }
        cycles += mode == 0 ? 8 : 16;
    }

    private void opMoveq(int op) {
        int v = (byte) op;
        d[(op >> 9) & 7] = v;
        logicFlags(v, 4);
        cycles += 4;
    }

    // =====================================================================================
    // Lignes 8, 9, B, C, D : arithmétique et logique
    // =====================================================================================

    private void opOr(int op) {
        logicOp(op, true);
    }

    private void opAnd(int op) {
        logicOp(op, false);
    }

    private void logicOp(int op, boolean or) {
        int dn = (op >> 9) & 7;
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int m = mask(size);
        if ((op & 0x100) == 0) {
            int src = operand(mode, reg, size);
            int r = (or ? d[dn] | src : d[dn] & src) & m;
            setD(dn, size, r);
            logicFlags(r, size);
            cycles += size == 4 ? (registerOrImmediate(mode, reg) ? 8 : 6) : 4;
        } else {
            resolve(mode, reg, size);
            int v = readEa(size);
            int r = (or ? v | d[dn] : v & d[dn]) & m;
            logicFlags(r, size);
            writeEa(size, r);
            cycles += size == 4 ? 12 : 8;
        }
    }

    private void opEor(int op) {
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        resolve(mode, op & 7, size);
        int r = (readEa(size) ^ d[(op >> 9) & 7]) & mask(size);
        logicFlags(r, size);
        writeEa(size, r);
        cycles += mode == 0 ? (size == 4 ? 8 : 4) : (size == 4 ? 12 : 8);
    }

    private void opAddSub(int op) {
        boolean isAdd = (op >>> 12) == 0xD;
        int dn = (op >> 9) & 7;
        int size = size((op >> 6) & 3);
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        if ((op & 0x100) == 0) {
            int src = operand(mode, reg, size);
            setD(dn, size, isAdd ? add(src, d[dn], size, false) : sub(src, d[dn], size, false, false));
            cycles += size == 4 ? (registerOrImmediate(mode, reg) ? 8 : 6) : 4;
        } else {
            resolve(mode, reg, size);
            int v = readEa(size);
            writeEa(size, isAdd ? add(d[dn], v, size, false) : sub(d[dn], v, size, false, false));
            cycles += size == 4 ? 12 : 8;
        }
    }

    private void opAddaSuba(int op) {
        boolean isAdd = (op >>> 12) == 0xD;
        int size = (op & 0x100) != 0 ? 4 : 2;
        int mode = (op >> 3) & 7;
        int reg = op & 7;
        int src = signExtend(operand(mode, reg, size), size);
        int an = (op >> 9) & 7;
        a[an] = isAdd ? a[an] + src : a[an] - src;
        cycles += size == 4 && !registerOrImmediate(mode, reg) ? 6 : 8;
    }

    private void opAddxSubx(int op) {
        boolean isAdd = (op >>> 12) == 0xD;
        int size = size((op >> 6) & 3);
        int rx = (op >> 9) & 7;
        int ry = op & 7;
        if ((op & 8) == 0) {
            int r = isAdd ? add(d[ry], d[rx], size, true) : sub(d[ry], d[rx], size, true, false);
            setD(rx, size, r);
            cycles += size == 4 ? 8 : 4;
        } else {
            resolve(4, ry, size);
            int src = readEa(size);
            resolve(4, rx, size);
            int dst = readEa(size);
            writeEa(size, isAdd ? add(src, dst, size, true) : sub(src, dst, size, true, false));
            cycles += size == 4 ? 10 : 6;
        }
    }

    private void opAbcdSbcd(int op) {
        boolean isAdd = (op >>> 12) == 0xC;
        int rx = (op >> 9) & 7;
        int ry = op & 7;
        if ((op & 8) == 0) {
            int src = d[ry] & 0xFF;
            int dst = d[rx] & 0xFF;
            setD(rx, 1, isAdd ? abcd(src, dst) : sbcd(src, dst));
        } else {
            resolve(4, ry, 1);
            int src = readEa(1);
            resolve(4, rx, 1);
            int dst = readEa(1);
            writeEa(1, isAdd ? abcd(src, dst) : sbcd(src, dst));
        }
        cycles += 6;
    }

    private void opCmp(int op) {
        int size = size((op >> 6) & 3);
        sub(operand((op >> 3) & 7, op & 7, size), d[(op >> 9) & 7], size, false, true);
        cycles += size == 4 ? 6 : 4;
    }

    private void opCmpa(int op) {
        int size = (op & 0x100) != 0 ? 4 : 2;
        int src = signExtend(operand((op >> 3) & 7, op & 7, size), size);
        sub(src, a[(op >> 9) & 7], 4, false, true);
        cycles += 6;
    }

    private void opCmpm(int op) {
        int size = size((op >> 6) & 3);
        resolve(3, op & 7, size);
        int src = readEa(size);
        resolve(3, (op >> 9) & 7, size);
        int dst = readEa(size);
        sub(src, dst, size, false, true);
        cycles += 4;
    }

    private void opMulu(int op) {
        int src = operand((op >> 3) & 7, op & 7, 2);
        int dn = (op >> 9) & 7;
        int r = (d[dn] & 0xFFFF) * src;
        d[dn] = r;
        logicFlags(r, 4);
        cycles += 38 + 2 * Integer.bitCount(src);
    }

    private void opMuls(int op) {
        int src = (short) operand((op >> 3) & 7, op & 7, 2);
        int dn = (op >> 9) & 7;
        int r = (short) d[dn] * src;
        d[dn] = r;
        logicFlags(r, 4);
        cycles += 38 + 2 * Integer.bitCount((src ^ (src << 1)) & 0xFFFF);
    }

    /**
     * DIVU : quotient 16 bits en bas, reste en haut. Dépassement : V = 1, registre intact (N = 1,
     * Z = 0 comme le 68000 réel). Division par zéro : exception 5, C = 0.
     */
    private void opDivu(int op) {
        int src = operand((op >> 3) & 7, op & 7, 2);
        int dn = (op >> 9) & 7;
        if (src == 0) {
            fc = false;
            exception(VEC_ZERO_DIVIDE, pc, 2);
            cycles += 38;
            return;
        }
        long dividend = d[dn] & 0xFFFFFFFFL;
        long q = dividend / src;
        long r = dividend % src;
        fc = false;
        if (q > 0xFFFF) {
            fv = true;
            fn = true;
            fz = false;
            cycles += 10;
            return;
        }
        d[dn] = (int) ((r << 16) | q);
        fv = false;
        fn = (q & 0x8000) != 0;
        fz = q == 0;
        cycles += 140;
    }

    /** DIVS : quotient signé arrondi vers zéro, reste du signe du dividende. */
    private void opDivs(int op) {
        int src = (short) operand((op >> 3) & 7, op & 7, 2);
        int dn = (op >> 9) & 7;
        if (src == 0) {
            fc = false;
            exception(VEC_ZERO_DIVIDE, pc, 2);
            cycles += 38;
            return;
        }
        long dividend = d[dn];
        long q = dividend / src;
        long r = dividend % src;
        fc = false;
        if (q < -32768 || q > 32767) {
            fv = true;
            fn = true;
            fz = false;
            cycles += 16;
            return;
        }
        d[dn] = (int) (((r & 0xFFFF) << 16) | (q & 0xFFFF));
        fv = false;
        fn = q < 0;
        fz = q == 0;
        cycles += 158;
    }

    private void opExg(int op) {
        int rx = (op >> 9) & 7;
        int ry = op & 7;
        switch ((op >> 3) & 0x1F) {
            case 0x08 -> {
                int t = d[rx];
                d[rx] = d[ry];
                d[ry] = t;
            }
            case 0x09 -> {
                int t = a[rx];
                a[rx] = a[ry];
                a[ry] = t;
            }
            default -> {
                int t = d[rx];
                d[rx] = a[ry];
                a[ry] = t;
            }
        }
        cycles += 6;
    }

    // =====================================================================================
    // Ligne E : décalages et rotations
    // =====================================================================================

    private void opShiftRegister(int op) {
        int cr = (op >> 9) & 7;
        int size = size((op >> 6) & 3);
        int reg = op & 7;
        int count = (op & 0x20) != 0 ? d[cr] & 63 : (cr == 0 ? 8 : cr);
        int r = shift((op >> 3) & 3, (op & 0x100) != 0, d[reg] & mask(size), size, count);
        setD(reg, size, r);
        cycles += (size == 4 ? 8 : 6) + 2 * count;
    }

    private void opShiftMemory(int op) {
        resolve((op >> 3) & 7, op & 7, 2);
        int v = readEa(2);
        writeEa(2, shift((op >> 9) & 3, (op & 0x100) != 0, v, 2, 1));
        cycles += 8;
    }

    /**
     * Un décalage de {@code count} positions, pas à pas pour des indicateurs exacts.
     *
     * @param type 0 AS, 1 LS, 2 ROX, 3 RO
     */
    private int shift(int type, boolean left, int value, int size, int count) {
        int m = mask(size);
        int sign = msb(size);
        fv = false;
        if (count == 0) {
            fc = type == 2 && fx;            // ROX : C = X ; sinon C = 0, X intact
            setNZ(value, size);
            return value;
        }
        for (int i = 0; i < count; i++) {
            boolean out;
            int next;
            if (left) {
                out = (value & sign) != 0;
                next = (value << 1) & m;
                if (type == 0 && ((value ^ next) & sign) != 0) {
                    fv = true;                 // ASL : le bit de signe a changé en cours de route
                } else if (type == 2 && fx) {
                    next |= 1;
                } else if (type == 3 && out) {
                    next |= 1;
                }
            } else {
                out = (value & 1) != 0;
                next = (value & m) >>> 1;
                if (type == 0) {
                    next |= value & sign;
                } else if (type == 2 && fx) {
                    next |= sign;
                } else if (type == 3 && out) {
                    next |= sign;
                }
            }
            value = next;
            fc = out;
            if (type != 3) {
                fx = out;
            }
        }
        setNZ(value, size);
        return value;
    }
}
