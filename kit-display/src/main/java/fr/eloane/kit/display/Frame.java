package fr.eloane.kit.display;

/**
 * Une image du jeu : pixels {@code 0x00RRGGBB}, ligne par ligne. Le tableau peut être plus grand
 * que {@code width * height} et être réutilisé d'une image à l'autre.
 */
public record Frame(int[] rgb, int width, int height) {
}
