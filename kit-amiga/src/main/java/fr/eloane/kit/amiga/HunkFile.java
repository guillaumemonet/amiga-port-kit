package fr.eloane.kit.amiga;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Exécutable AmigaDOS (format « hunk »), tel que {@code LoadSeg} le lit : des
 * jeux y gardent des tables, des données packées ou des overlays.
 *
 * <h2>Disposition</h2>
 * <pre>
 *   $3F3 HUNK_HEADER : 0 (pas de bibliothèque résidente), nombre de hunks, premier, dernier,
 *                      puis une taille allouée par hunk (mots longs ; bit 30 = CHIP, bit 31 = FAST,
 *                      les deux : un mot long d'attributs suit)
 *   pour chaque hunk :
 *     $3E9 CODE / $3EA DATA : n mots longs, puis les données
 *     $3EB BSS              : n mots longs à zéro
 *     $3EC RELOC32          : (nombre, hunk visé, décalages…)… 0
 *     $3F7 / $3FC RELOC32SHORT : idem en mots de 16 bits, puis alignement
 *     $3F0 SYMBOL, $3F1 DEBUG, $3E8 NAME : ignorés
 *     $3F2 END (peut manquer : le bloc de données suivant, ou la fin du fichier, clôt le hunk ;
 *          les exécutables packés par StoneCracker en profitent)
 * </pre>
 * Un mot long relogé contient, dans le fichier, le décalage dans le hunk visé ; {@code LoadSeg}
 * y ajoute l'adresse où ce hunk a été chargé ({@link #image}).
 *
 * <pre>{@code
 * HunkFile exe = HunkFile.read(bytes);
 * byte[] code = exe.hunk(0).data();                 // tel que chargé
 * List<byte[]> mem = exe.image(new int[]{0x20000, 0x40000});   // relogé, à la taille allouée
 * }</pre>
 */
public final class HunkFile {

    public static final int HUNK_HEADER = 0x3F3;
    public static final int HUNK_CODE = 0x3E9;
    public static final int HUNK_DATA = 0x3EA;
    public static final int HUNK_BSS = 0x3EB;
    public static final int HUNK_RELOC32 = 0x3EC;
    public static final int HUNK_SYMBOL = 0x3F0;
    public static final int HUNK_DEBUG = 0x3F1;
    public static final int HUNK_END = 0x3F2;
    public static final int HUNK_NAME = 0x3E8;
    public static final int HUNK_DREL32 = 0x3F7;
    public static final int HUNK_RELOC32SHORT = 0x3FC;

    /** Un mot long à reloger : en {@code offset} du hunk, l'adresse du hunk {@code target} s'ajoute. */
    public record Reloc(int offset, int target) {
    }

    /**
     * Un hunk : {@code type} ({@link #HUNK_CODE}, {@link #HUNK_DATA}, {@link #HUNK_BSS}),
     * {@code data} tel que dans le fichier (vide pour un BSS), {@code allocSize} la taille réservée
     * par le chargeur (souvent plus grande : la fin est à zéro), {@code chip} s'il veut de la
     * mémoire CHIP.
     */
    public record Hunk(int type, byte[] data, int allocSize, boolean chip, List<Reloc> relocs) {
        public int u16(int off) {
            return (data[off] & 0xFF) << 8 | data[off + 1] & 0xFF;
        }

        public int s16(int off) {
            return (short) u16(off);
        }

        public int s32(int off) {
            return (data[off] & 0xFF) << 24 | (data[off + 1] & 0xFF) << 16 | (data[off + 2] & 0xFF) << 8
                    | data[off + 3] & 0xFF;
        }
    }

    private final List<Hunk> hunks;

    private HunkFile(List<Hunk> hunks) {
        this.hunks = Collections.unmodifiableList(hunks);
    }

    /** Vrai si {@code d} commence par {@code HUNK_HEADER}. */
    public static boolean is(byte[] d) {
        return d != null && d.length >= 24 && ByteBuffer.wrap(d).getInt() == HUNK_HEADER;
    }

    /**
     * Lit un exécutable.
     *
     * @throws IllegalArgumentException pas un exécutable, bloc inconnu, ou fichier tronqué
     */
    public static HunkFile read(byte[] file) {
        try {
            return parse(ByteBuffer.wrap(file));
        } catch (BufferUnderflowException | IndexOutOfBoundsException e) {
            throw new IllegalArgumentException("exécutable AmigaDOS tronqué", e);
        }
    }

    private static HunkFile parse(ByteBuffer b) {
        if (b.getInt() != HUNK_HEADER) {
            throw new IllegalArgumentException("pas un exécutable AmigaDOS (HUNK_HEADER absent)");
        }
        if (b.getInt() != 0) {
            throw new IllegalArgumentException("bibliothèques résidentes non gérées");
        }
        b.getInt();                                            // taille de la table
        int first = b.getInt();
        int last = b.getInt();
        int n = last - first + 1;
        if (n <= 0 || n > 4096) {
            throw new IllegalArgumentException("nombre de hunks invraisemblable : " + n);
        }
        int[] alloc = new int[n];
        boolean[] chip = new boolean[n];
        for (int i = 0; i < n; i++) {
            int s = b.getInt();
            if ((s & 0xC0000000) == 0xC0000000) {
                b.getInt();                                    // attributs de mémoire explicites
            }
            chip[i] = (s & 0xC0000000) == 0x40000000;
            alloc[i] = (s & 0x3FFFFFFF) * 4;
        }
        List<Hunk> out = new ArrayList<>();
        int type = 0;
        byte[] data = null;
        List<Reloc> relocs = new ArrayList<>();
        while (b.remaining() >= 4 && out.size() < n) {
            int t = b.getInt() & 0x3FFFFFFF;
            if ((t == HUNK_CODE || t == HUNK_DATA || t == HUNK_BSS) && data != null) {
                int i = out.size();                            // HUNK_END omis : le bloc suivant clôt le hunk
                out.add(new Hunk(type, data, Math.max(alloc[i], data.length), chip[i], List.copyOf(relocs)));
                relocs = new ArrayList<>();
                data = null;
                if (out.size() == n) {
                    break;
                }
            }
            switch (t) {
                case HUNK_CODE, HUNK_DATA -> {
                    type = t;
                    data = new byte[(b.getInt() & 0x3FFFFFFF) * 4];
                    b.get(data);
                }
                case HUNK_BSS -> {
                    type = t;
                    b.getInt();
                    data = new byte[0];
                }
                case HUNK_RELOC32 -> {
                    for (int c; (c = b.getInt()) != 0; ) {
                        int target = b.getInt();
                        for (int k = 0; k < c; k++) {
                            relocs.add(new Reloc(b.getInt(), target));
                        }
                    }
                }
                case HUNK_RELOC32SHORT, HUNK_DREL32 -> {
                    int words = 0;
                    for (int c; (c = b.getShort() & 0xFFFF) != 0; ) {
                        int target = b.getShort() & 0xFFFF;
                        words += 2;
                        for (int k = 0; k < c; k++) {
                            relocs.add(new Reloc(b.getShort() & 0xFFFF, target));
                            words++;
                        }
                    }
                    if ((words + 1 & 1) != 0) {
                        b.getShort();                          // alignement sur un mot long
                    }
                }
                case HUNK_SYMBOL -> {
                    for (int c; (c = b.getInt()) != 0; ) {
                        b.position(b.position() + (c & 0xFFFFFF) * 4 + 4);
                    }
                }
                case HUNK_DEBUG, HUNK_NAME -> b.position(b.position() + b.getInt() * 4);
                case HUNK_END -> {
                    int i = out.size();
                    out.add(new Hunk(type, data == null ? new byte[0] : data, Math.max(alloc[i], data == null ? 0 : data.length),
                            chip[i], List.copyOf(relocs)));
                    relocs = new ArrayList<>();
                    data = null;
                }
                default -> throw new IllegalArgumentException("bloc de hunk inconnu : $" + Integer.toHexString(t));
            }
        }
        if (data != null && out.size() < n) {                // dernier hunk sans HUNK_END : LoadSeg l'accepte
            int i = out.size();
            out.add(new Hunk(type, data, Math.max(alloc[i], data.length), chip[i], List.copyOf(relocs)));
        }
        if (out.size() < n) {
            throw new IllegalArgumentException("exécutable incomplet : " + out.size() + " hunks sur " + n);
        }
        return new HunkFile(out);
    }

    public List<Hunk> hunks() {
        return hunks;
    }

    public Hunk hunk(int i) {
        return hunks.get(i);
    }

    public int count() {
        return hunks.size();
    }

    /**
     * Les hunks tels que {@code LoadSeg} les pose en mémoire : à leur taille allouée (fin à zéro),
     * chaque mot long relogé augmenté de {@code bases[cible]}.
     */
    public List<byte[]> image(int[] bases) {
        if (bases.length < hunks.size()) {
            throw new IllegalArgumentException(hunks.size() + " adresses de chargement attendues");
        }
        List<byte[]> mem = new ArrayList<>();
        for (Hunk h : hunks) {
            byte[] m = new byte[h.allocSize()];
            System.arraycopy(h.data(), 0, m, 0, h.data().length);
            for (Reloc r : h.relocs()) {
                int o = r.offset();
                int v = ((m[o] & 0xFF) << 24 | (m[o + 1] & 0xFF) << 16 | (m[o + 2] & 0xFF) << 8 | m[o + 3] & 0xFF)
                        + bases[r.target()];
                m[o] = (byte) (v >> 24);
                m[o + 1] = (byte) (v >> 16);
                m[o + 2] = (byte) (v >> 8);
                m[o + 3] = (byte) v;
            }
            mem.add(m);
        }
        return mem;
    }
}
