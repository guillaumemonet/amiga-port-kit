package fr.eloane.kit.display.android;

import fr.eloane.kit.display.DisplaySettings;

/**
 * Les couleurs d'un habillage du pad tactile ({@link DisplaySettings.Skin}).
 *
 * @param bodyTop       haut du corps de la console
 * @param bodyBottom    bas du corps
 * @param groove        rainures et bord des cuvettes
 * @param bezel         cadre de l'écran
 * @param bezelRim      liseré du cadre
 * @param well          cuvette de la croix
 * @param cross         croix
 * @param crossEdge     bord de la croix et flèches
 * @param buttons       boutons d'action, dans l'ordre (le premier est le tir)
 * @param buttonText    texte écrit dans chaque bouton (si {@code labelInside})
 * @param pill          petits boutons allongés (Select, Start…)
 * @param label         textes gravés sur le corps
 * @param labelInside   texte dans les boutons d'action plutôt que dessous
 * @param neon          contours lumineux plutôt que reliefs
 */
record PadSkin(int bodyTop, int bodyBottom, int groove, int bezel, int bezelRim, int well, int cross, int crossEdge,
               int[] buttons, int[] buttonText, int pill, int label, boolean labelInside, boolean neon) {

    static PadSkin of(DisplaySettings.Skin skin) {
        return switch (skin) {
            case A1200 -> new PadSkin(0xFFEEE7D6, 0xFFDCD3BE, 0xFFC4BAA3, 0xFF3B3A38, 0xFFCBC1AA, 0xFFE2DAC6,
                    0xFF77756F, 0xFF55534E,
                    new int[] {0xFFD5292E, 0xFFE9E1CD, 0xFFE9E1CD, 0xFFE9E1CD},
                    new int[] {0xFFFFFFFF, 0xFF4A4843, 0xFF4A4843, 0xFF4A4843},
                    0xFF8C8A84, 0xFF55524B, false, false);
            case WORKBENCH -> new PadSkin(0xFF1D66BC, 0xFF0D52A2, 0xFF0A4386, 0xFF0B2A55, 0xFF5B95D6, 0xFF155AAA,
                    0xFF3C3C3E, 0xFF1E1E20,
                    new int[] {0xFFF2601C, 0xFFF4F4F4, 0xFFFF9A1C, 0xFFF4F4F4},
                    new int[] {0xFFFFFFFF, 0xFF0D52A2, 0xFFFFFFFF, 0xFF0D52A2},
                    0xFFE6E6E6, 0xFFFFFFFF, false, false);
            case CD32 -> new PadSkin(0xFF333336, 0xFF232325, 0xFF4A4A4F, 0xFF121213, 0xFF4A4A4E, 0xFF2A2A2D,
                    0xFF5C5C61, 0xFF1A1A1C,
                    new int[] {0xFFD32A2C, 0xFF2D63BE, 0xFFF0C419, 0xFF3BA640},
                    new int[] {0xFFFFFFFF, 0xFFFFFFFF, 0xFF2A2A2A, 0xFFFFFFFF},
                    0xFF6A6A70, 0xFFB5B5BA, true, false);
            case COPPER -> new PadSkin(0xFF1C1640, 0xFF0D0A22, 0xFF2E2560, 0xFF0A0818, 0xFF5B4CA8, 0xFF15102F,
                    0xFFFF8A3D, 0xFFFFB27A,
                    new int[] {0xFFFF3B4E, 0xFF3BE3FF, 0xFFFF9A3D, 0xFFB85CFF},
                    new int[] {0xFFFF8A96, 0xFF9CF1FF, 0xFFFFC48F, 0xFFD9A8FF},
                    0xFF6656C4, 0xFFFF9A5C, true, true);
            case GLASS -> new PadSkin(0, 0, 0, 0, 0, 0, 0x33FFFFFF, 0x66FFFFFF,
                    new int[] {0x33FFFFFF, 0x33FFFFFF, 0x33FFFFFF, 0x33FFFFFF},
                    new int[] {0xCCFFFFFF, 0xCCFFFFFF, 0xCCFFFFFF, 0xCCFFFFFF},
                    0x33FFFFFF, 0xCCFFFFFF, true, false);
        };
    }

    int button(int i) {
        return buttons[Math.min(i, buttons.length - 1)];
    }

    int buttonText(int i) {
        return buttonText[Math.min(i, buttonText.length - 1)];
    }

    /** Mélange de deux couleurs opaques : t = 0 donne a, t = 1 donne b. */
    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xff) * (1 - t) + ((b >> 16) & 0xff) * t);
        int g = Math.round(((a >> 8) & 0xff) * (1 - t) + ((b >> 8) & 0xff) * t);
        int bl = Math.round((a & 0xff) * (1 - t) + (b & 0xff) * t);
        int al = Math.round(((a >>> 24) & 0xff) * (1 - t) + ((b >>> 24) & 0xff) * t);
        return al << 24 | r << 16 | g << 8 | bl;
    }

    static int lighter(int c, float t) {
        return mix(c, (c & 0xFF000000) | 0xFFFFFF, t);
    }

    static int darker(int c, float t) {
        return mix(c, c & 0xFF000000, t);
    }
}
