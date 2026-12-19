package fr.eloane.kit.display;

/**
 * Un jeu affiché par le kit (fenêtre desktop ou vue Android). Le kit appelle {@link #step} au
 * rythme du jeu (50 fois par seconde), calé sur l'écran, puis montre {@link #frame}. Les deux
 * appels viennent du même fil, celui de l'affichage.
 *
 * <p>Un jeu qui tourne sur son propre fil passe par {@link ThreadedGame}.
 */
public interface Game {

    /** Un pas du jeu, avec l'état de la manette. */
    void step(Pad pad);

    /** L'image à montrer maintenant ; null si aucune image n'est encore prête. */
    Frame frame();

    /**
     * Le rythme réel des pas a changé : 50 par seconde, ou un peu moins quand le jeu suit un écran
     * à 144 Hz (48). Un jeu dont le son suit le rythme (pour rester calé sur l'image) s'en sert.
     */
    default void pace(double stepsPerSecond) {
    }

    /**
     * Le jeu est mis en attente (fenêtre réduite, application en arrière-plan, écran « Options »
     * ouvert) ou repart : les pas s'arrêtent pendant l'attente, le son doit se taire
     * ({@code Speaker.pause} de kit-audio). Peut venir d'un autre fil que {@link #step}.
     */
    default void paused(boolean on) {
    }

    /** L'affichage se ferme (fenêtre fermée, activité détruite) : le jeu arrête son fil s'il en a un. */
    default void close() {
    }
}
