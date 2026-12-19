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
}
