package fr.eloane.kit.data;

/**
 * Suivi d'une opération longue (recherche, import). Appelé depuis le thread qui travaille : à
 * l'interface de repasser sur son propre thread.
 */
@FunctionalInterface
public interface Progress {

    /** Ne fait rien. */
    Progress NONE = (fraction, message) -> { };

    /**
     * @param fraction avancement entre 0 et 1
     * @param message  nom du fichier en cours de traitement, ou chaîne vide
     */
    void update(double fraction, String message);
}
