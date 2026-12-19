package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE;

import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Pad;

/**
 * Mire animée : damier qui défile (on voit tout de suite les saccades), dégradés, et un carré
 * qui suit la manette. F11 plein écran, F12 change de rendu, Échap quitte.
 */
public final class WindowDemo {

    private WindowDemo() {
    }

    public static void main(String[] args) {
        KitWindow w = KitWindow.open("amiga-port-kit — démo", "kit-demo", Geometry.of(320, 256));
        w.bind(GLFW_KEY_SPACE, Button.FIRE);
        w.onKey((key, scancode, pressed, mods) -> {
            if (key == GLFW_KEY_ESCAPE && pressed) {
                w.close();
            }
        });
        int[] rgb = new int[320 * 256];
        w.run(new Game() {
            int t;
            int x = 152;
            int y = 120;
            boolean fire;

            @Override
            public void step(Pad pad) {
                t++;
                x = Math.max(0, Math.min(304, x + (pad.left() ? -2 : 0) + (pad.right() ? 2 : 0)));
                y = Math.max(0, Math.min(240, y + (pad.up() ? -2 : 0) + (pad.down() ? 2 : 0)));
                fire = pad.fire();
            }

            @Override
            public Frame frame() {
                for (int j = 0; j < 256; j++) {
                    for (int i = 0; i < 320; i++) {
                        int c;
                        if (j < 32) {
                            c = (i * 255 / 319) * 0x010101; // dégradé de gris
                        } else if (j < 64) {
                            int v = i * 255 / 319;
                            c = i < 107 ? v << 16 : i < 214 ? v << 8 : v; // rouge, vert, bleu
                        } else {
                            boolean dark = (((i + t) / 16) + (j / 16)) % 2 == 0;
                            c = dark ? 0x203060 : 0x6080C0;
                        }
                        rgb[j * 320 + i] = c;
                    }
                }
                for (int j = y; j < y + 16; j++) {
                    for (int i = x; i < x + 16; i++) {
                        rgb[j * 320 + i] = fire ? 0xFF4040 : 0xFFE040;
                    }
                }
                return new Frame(rgb, 320, 256);
            }
        });
    }
}
