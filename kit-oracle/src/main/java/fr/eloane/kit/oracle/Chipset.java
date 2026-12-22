package fr.eloane.kit.oracle;

/**
 * Les puces spécialisées (Agnus/Alice, Denise/Lisa, Paula) vues par la {@link Machine}.
 *
 * <p>Contrat entre la machine et le chipset :
 * <ul>
 * <li>la machine route vers {@link #read}/{@link #write} tout accès mot à $DFF000-$DFF1FE (décalage
 *     pair 0-$1FE) ; une écriture octet y arrive dupliquée (valeur × $101, comme le bus 16 bits de
 *     l'Amiga), une lecture octet prend la moitié adressée du mot ;</li>
 * <li>la machine fait avancer le faisceau par {@link #advance(int)} en cycles couleur (3,546895 MHz
 *     PAL, 227 par ligne de 313 lignes) pendant que le processeur tourne ; le chipset y exécute la
 *     copper, le blitter, les DMA et compose l'image ligne par ligne ;</li>
 * <li>le chipset lit et écrit la chip RAM directement ({@link #attach(byte[])}) ;</li>
 * <li>{@link #interruptLevel()} rend le niveau d'interruption 68000 demandé (INTENA &amp; INTREQ,
 *     maître bit 14), ou 0 ;</li>
 * <li>{@link #frame()} rend la dernière image complète, en ARGB.</li>
 * </ul>
 */
public interface Chipset {

    /** Cycles couleur par ligne et lignes par image (PAL, ligne longue ignorée). */
    int CYCLES_PER_LINE = 227;
    int LINES_PER_FRAME = 313;

    void attach(byte[] chipRam);

    /** Lecture d'un registre ($000-$1FE). */
    int read(int register);

    /** Écriture d'un registre ($000-$1FE), valeur 16 bits. */
    void write(int register, int value);

    /** Avance le faisceau de {@code colorClocks} cycles couleur. */
    void advance(int colorClocks);

    /** Position du faisceau : ligne (0-312) et cycle couleur dans la ligne (0-226). */
    int beamLine();

    int beamCycle();

    /** Le blitter travaille-t-il encore (DMACONR bit 14) ? */
    boolean blitterBusy();

    /** Niveau d'interruption 68000 demandé (1-6), ou 0. */
    int interruptLevel();

    /** Nombre d'images complètes depuis le départ. */
    long frameCount();

    /** La dernière image complète. */
    Frame frame();

    /** Entrées du joueur : JOY0DAT/JOY1DAT et boutons (POTGOR, CIA-A PRA lus par la machine). */
    void setJoystick(int port, int joyDat);

    /** Journal des écritures de Paula (son), pour comparer les appels au pilote audio. */
    PaulaLog paula();
}
