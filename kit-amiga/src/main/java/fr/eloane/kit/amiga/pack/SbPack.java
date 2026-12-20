package fr.eloane.kit.amiga.pack;

/**
 * Fichiers {@code =SB=} : un
 * en-tête de 12 octets devant un flux <b>LZH {@code -lh6-}</b> (fenêtre de 32 Ko), décodé par
 * {@link Lzh}.
 *
 * <pre>
 *   +0  4  '=SB='  ($3D53423D)
 *   +4  4  taille dépackée
 *   +8  4  taille packée (le flux qui suit)
 *   +12 …  flux LZH -lh6-
 * </pre>
 *
 * <p>Décodé en {@code -lh5-}, le flux part en vrille dès le premier bloc.
 */
public final class SbPack {

    /** {@code '=SB='}. */
    public static final int MAGIC = 0x3D53423D;
    /** Taille de l'en-tête. */
    public static final int HEADER = 12;

    private SbPack() {
    }

    /** Vrai si {@code d} commence par un en-tête {@code =SB=}. */
    public static boolean is(byte[] d) {
        return d != null && d.length >= HEADER && Bytes.magic(d, 0, MAGIC);
    }

    /** Taille dépackée annoncée, ou -1 si {@code d} n'est pas un fichier {@code =SB=}. */
    public static int unpackedSize(byte[] d) {
        return is(d) ? Bytes.s32(d, 4) : -1;
    }

    /**
     * Dépacke un fichier {@code =SB=}.
     *
     * @throws DepackException pas de signature, ou flux abîmé
     */
    public static byte[] unpack(byte[] d) {
        if (!is(d)) {
            throw new DepackException("=SB= : signature absente");
        }
        int size = DepackException.size(Bytes.u32(d, 4), "=SB=");
        long end = HEADER + Bytes.u32(d, 8);
        return Lzh.decode(d, HEADER, (int) Math.min(end, d.length), size, Lzh.Method.LH6);
    }
}
