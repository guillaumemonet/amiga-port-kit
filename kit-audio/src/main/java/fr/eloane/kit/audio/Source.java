package fr.eloane.kit.audio;

/**
 * Une source de son du {@link Mixer} : une puce {@link Paula}, ou tout son produit par le jeu.
 *
 * <p>Appelée sur le fil audio, à la fréquence du mélangeur.
 */
public interface Source {

    /**
     * Ajoute {@code frames} trames stéréo (gauche, droite entrelacées) à {@code out}, en pleine
     * échelle ±1. N'écrase pas : d'autres sources s'y ajoutent.
     */
    void mix(float[] out, int frames);
}
