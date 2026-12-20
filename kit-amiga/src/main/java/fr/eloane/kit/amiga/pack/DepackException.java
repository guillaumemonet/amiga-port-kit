package fr.eloane.kit.amiga.pack;

/**
 * Données packées illisibles : en-tête incohérent, flux tronqué ou abîmé, somme de contrôle fausse.
 *
 * <p>Tous les dépackers de ce paquetage ne lèvent que cette exception (non vérifiée) sur des
 * données invalides : jamais d'{@link ArrayIndexOutOfBoundsException}, jamais de boucle infinie,
 * jamais d'allocation démesurée (les tailles annoncées sont plafonnées par {@link #MAX_SIZE}).
 */
public final class DepackException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Taille dépackée maximale acceptée (64 Mo) : au-delà, l'en-tête est tenu pour faux. */
    public static final int MAX_SIZE = 64 << 20;

    public DepackException(String message) {
        super(message);
    }

    public DepackException(String message, Throwable cause) {
        super(message, cause);
    }

    /** Contrôle une taille annoncée par un en-tête. */
    static int size(long n, String format) {
        if (n < 0 || n > MAX_SIZE) {
            throw new DepackException(format + " : taille annoncée invraisemblable (" + n + ")");
        }
        return (int) n;
    }

    /** Lecture hors des données : flux tronqué ou abîmé. */
    static DepackException corrupt(String format, RuntimeException cause) {
        return cause instanceof DepackException d ? d : new DepackException(format + " : données abîmées ou tronquées", cause);
    }
}
