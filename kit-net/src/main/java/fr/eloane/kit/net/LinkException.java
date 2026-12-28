package fr.eloane.kit.net;

/**
 * La liaison n'a pas pu s'établir, ou s'est arrêtée. Non vérifiée, pour traverser le code traduit du
 * jeu jusqu'à la boucle qui revient au menu ; {@link #reason()} dit quoi afficher au joueur.
 */
public final class LinkException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Pourquoi. */
    public enum Reason {
        /** Aucun autre joueur trouvé dans le délai. */
        NOT_FOUND,
        /** Un autre joueur a répondu, mais avec une autre version du jeu. */
        INCOMPATIBLE,
        /** Le réseau de cette machine refuse d'ouvrir la liaison. */
        FAILED,
        /** Recherche abandonnée, ou fil interrompu. */
        CANCELLED,
        /** L'autre joueur a quitté la partie. */
        PEER_LEFT,
        /** L'autre joueur ne répond plus : câble débranché, Wi-Fi perdu, programme arrêté. */
        PEER_LOST,
        /** Rien reçu dans le délai de lecture ; la liaison reste ouverte. */
        TIMEOUT,
        /** Liaison déjà fermée de ce côté. */
        CLOSED
    }

    private final Reason reason;

    LinkException(Reason reason, String message) {
        this(reason, message, null);
    }

    LinkException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    /** Pourquoi la liaison manque. */
    public Reason reason() {
        return reason;
    }
}
