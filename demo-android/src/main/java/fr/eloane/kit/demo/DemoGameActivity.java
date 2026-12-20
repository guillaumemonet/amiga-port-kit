package fr.eloane.kit.demo;

import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Pad;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.display.android.GameActivity;
import java.util.List;

/**
 * Tient lieu de jeu : mire animée (damier qui défile, dégradés) et un carré qui suit la manette,
 * pour essayer l'affichage, les rendus, le pad tactile et les manettes du kit. Exemple minimal de
 * {@link GameActivity} : rien à préparer, pas de disquette exigée.
 */
public final class DemoGameActivity extends GameActivity<Void> {

    @Override
    protected boolean ready(DiskSet disks) {
        return true;                                       // la mire n'a besoin d'aucune disquette
    }

    @Override
    protected Void prepare(DiskSet disks, Progress progress) {
        return null;
    }

    @Override
    protected Game game(Void prepared) {
        return new Pattern();
    }

    @Override
    protected Geometry geometry() {
        return Geometry.of(320, 256);
    }

    @Override
    protected List<TouchKey> touchKeys() {
        return List.of(
                TouchKey.action(Button.FIRE, "FIRE"),
                TouchKey.action(Button.FIRE2, "JUMP"),
                TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT),
                TouchKey.top(Button.Y, "SOUND", TouchKey.Place.TOP_RIGHT),
                TouchKey.top(Button.SELECT, "MENU", TouchKey.Place.TOP_LEFT));
    }

    /** La mire. */
    private static final class Pattern implements Game {
        private final int[] rgb = new int[320 * 256];
        private int t;
        private int x = 152;
        private int y = 140;
        private int color = 0xFFE040;

        @Override
        public void step(Pad pad) {
            t++;
            x = Math.max(0, Math.min(304, x + (pad.left() ? -2 : 0) + (pad.right() ? 2 : 0)));
            y = Math.max(64, Math.min(240, y + (pad.up() ? -2 : 0) + (pad.down() ? 2 : 0)));
            color = pad.fire() ? 0xFF4040 : pad.held(Button.FIRE2) ? 0x40FF40 : pad.held(Button.START) ? 0x40A0FF
                    : 0xFFE040;
        }

        @Override
        public Frame frame() {
            for (int j = 0; j < 256; j++) {
                for (int i = 0; i < 320; i++) {
                    int c;
                    if (j < 32) {
                        c = (i * 255 / 319) * 0x010101;
                    } else if (j < 64) {
                        int v = i * 255 / 319;
                        c = i < 107 ? v << 16 : i < 214 ? v << 8 : v;
                    } else {
                        c = (((i + t) / 16) + (j / 16)) % 2 == 0 ? 0x203060 : 0x6080C0;
                    }
                    rgb[j * 320 + i] = c;
                }
            }
            for (int j = y; j < y + 16; j++) {
                for (int i = x; i < x + 16; i++) {
                    rgb[j * 320 + i] = color;
                }
            }
            return new Frame(rgb, 320, 256);
        }
    }
}
