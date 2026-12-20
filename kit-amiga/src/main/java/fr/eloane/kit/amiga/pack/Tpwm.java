package fr.eloane.kit.amiga.pack;

/**
 * TPWM (Turbo Packer de Wolfgang Mayerle), signature {@code TPWM}. LZ77 à octets de contrôle, lu dans l'ordre.
 *
 * <pre>
 *   +0  4  'TPWM'
 *   +4  4  taille dépackée
 *   +8  …  groupes : un octet de contrôle (lu du bit 7 au bit 0) puis 8 éléments
 * </pre>
 * Bit à 0 : un littéral. Bit à 1 : deux octets {@code a b}, copie de {@code (a & 15) + 3}
 * octets pris {@code ((a & $F0) << 4) | b} octets plus tôt. La taille packée n'est pas dans
 * l'en-tête : le décodage s'arrête sur la taille dépackée.
 */
public final class Tpwm {

    /** {@code 'TPWM'}. */
    public static final int MAGIC = 0x5450574D;

    private Tpwm() {
    }

    /** Vrai si {@code d} commence par {@code TPWM}. */
    public static boolean is(byte[] d) {
        return d != null && d.length >= 8 && Bytes.magic(d, 0, MAGIC);
    }

    /**
     * Dépacke un fichier TPWM.
     *
     * @throws DepackException signature absente ou flux abîmé
     */
    public static byte[] unpack(byte[] d) {
        if (!is(d)) {
            throw new DepackException("TPWM : signature absente");
        }
        int size = DepackException.size(Bytes.u32(d, 4), "TPWM");
        byte[] out = new byte[size];
        int in = 8;
        int o = 0;
        try {
            while (o < size) {
                int ctrl = d[in++] & 0xFF;
                for (int k = 0; k < 8 && o < size; k++, ctrl <<= 1) {
                    if ((ctrl & 0x80) == 0) {
                        out[o++] = d[in++];
                        continue;
                    }
                    int a = d[in++] & 0xFF;
                    int b = d[in++] & 0xFF;
                    int from = o - ((a & 0xF0) << 4 | b);
                    if (from < 0) {
                        throw new DepackException("TPWM : copie hors limites");
                    }
                    // la dernière copie peut dépasser la taille annoncée : on la coupe
                    for (int n = (a & 15) + 3; n > 0 && o < size; n--) {
                        out[o++] = out[from++];
                    }
                }
            }
        } catch (ArrayIndexOutOfBoundsException e) {
            throw DepackException.corrupt("TPWM", e);
        }
        return out;
    }
}
