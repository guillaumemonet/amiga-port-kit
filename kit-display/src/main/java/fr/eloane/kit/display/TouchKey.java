package fr.eloane.kit.display;

/**
 * Un bouton du pad tactile : quel bouton de la manette logique il tient, son libellé, sa place.
 * Le stick des directions est toujours à gauche.
 *
 * <pre>{@code
 * List.of(TouchKey.action(Button.FIRE, "FIRE"),
 *         TouchKey.action(Button.FIRE2, "SPELLS"),
 *         TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT),
 *         TouchKey.top(Button.SELECT, "ABORT", TouchKey.Place.TOP_LEFT))
 * }</pre>
 */
public record TouchKey(Button button, String label, Place place) {

    /**
     * Places : {@link #ACTION} pour les gros boutons ronds à droite (le premier est le plus gros,
     * les suivants se rangent autour), {@link #TOP_LEFT} et {@link #TOP_RIGHT} pour les petits
     * boutons du haut, de l'extérieur vers le centre.
     */
    public enum Place { ACTION, TOP_LEFT, TOP_RIGHT }

    public static TouchKey action(Button b, String label) {
        return new TouchKey(b, label, Place.ACTION);
    }

    public static TouchKey top(Button b, String label, Place place) {
        return new TouchKey(b, label, place);
    }
}
