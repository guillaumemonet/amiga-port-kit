package fr.eloane.kit.amiga.pack;

/**
 * Point d'entrée des dépackers : reconnaît un fichier packé à sa signature et le dépacke.
 *
 * <pre>{@code
 * byte[] data = Depack.unpack(Files.readAllBytes(file));   // dépacké, ou rendu tel quel
 * Depack.Format f = Depack.detect(bytes);                  // null si aucune signature connue
 * }</pre>
 *
 * <p>Seuls les formats <b>à signature</b> sont reconnus. Ceux qui n'en ont pas s'appellent
 * directement, le jeu sachant où ils sont : {@link ByteKiller},
 * {@link PowerPacker#unpackBlock} (blocs à longueur en tête), {@link CrunchMania#decode} (encadrement
 * maison), {@link StoneCracker#decode} (flux sans signature), {@link Lzh#decode} (flux LHA nu). Voir
 * {@code docs/depack.md} pour la table complète : format, signature, appel.
 */
public final class Depack {

    /** Un format reconnu à sa signature (en tête du fichier). */
    public enum Format {
        /** {@code RNC\1} et {@code RNC\2} : {@link Rnc}. */
        RNC,
        /** {@code PP20} : {@link PowerPacker}. */
        POWERPACKER,
        /** {@code IMP!}, {@code ATN!}, {@code EDAM}, {@code M.H.} (somme de contrôle vérifiée) : {@link Imploder}. */
        IMPLODER,
        /** {@code CrM!} et {@code CrM2} : {@link CrunchMania}. */
        CRUNCHMANIA,
        /** {@code =SB=} : {@link SbPack}. */
        SB,
        /** {@code S404} en tête : {@link StoneCracker}. */
        STONECRACKER,
        /** {@code TPWM} : {@link Tpwm}. */
        TPWM
    }

    private Depack() {
    }

    /** Le format de {@code d} d'après sa signature, ou null s'il n'est pas reconnu. */
    public static Format detect(byte[] d) {
        if (d == null || d.length < 8) {
            return null;
        }
        if (Rnc.is(d)) {
            return Format.RNC;
        }
        if (PowerPacker.is(d)) {
            return Format.POWERPACKER;
        }
        if (Imploder.is(d)) {
            return Format.IMPLODER;
        }
        if (CrunchMania.is(d)) {
            return Format.CRUNCHMANIA;
        }
        if (SbPack.is(d)) {
            return Format.SB;
        }
        if (StoneCracker.is(d, 0)) {
            return Format.STONECRACKER;
        }
        return Tpwm.is(d) ? Format.TPWM : null;
    }

    /** Vrai si {@code d} porte une signature de packer connue. */
    public static boolean isPacked(byte[] d) {
        return detect(d) != null;
    }

    /**
     * Dépacke {@code d} selon sa signature, ou le rend <b>tel quel</b> s'il n'en a pas : c'est le
     * comportement des chargeurs des jeux, qui ne dépackent que ce qui est marqué.
     *
     * @throws DepackException signature reconnue mais données abîmées
     */
    public static byte[] unpack(byte[] d) {
        Format f = detect(d);
        if (f == null) {
            return d;
        }
        return switch (f) {
            case RNC -> Rnc.unpack(d);
            case POWERPACKER -> PowerPacker.unpack(d);
            case IMPLODER -> Imploder.unpack(d);
            case CRUNCHMANIA -> CrunchMania.unpack(d);
            case SB -> SbPack.unpack(d);
            case STONECRACKER -> StoneCracker.unpack(d, 0);
            case TPWM -> Tpwm.unpack(d);
        };
    }
}
