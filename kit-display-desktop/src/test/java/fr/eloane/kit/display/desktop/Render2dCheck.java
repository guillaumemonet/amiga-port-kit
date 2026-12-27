package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.render2d.Camera2D;
import fr.eloane.kit.render2d.GlowSprites;
import fr.eloane.kit.render2d.Lighting2D;
import fr.eloane.kit.render2d.PaletteImage;
import fr.eloane.kit.render2d.Region;
import fr.eloane.kit.render2d.SpriteBatch;
import fr.eloane.kit.render2d.Texture;
import fr.eloane.kit.render2d.Water2D;
import java.util.Random;

/**
 * Le rendu 2D de kit-render2d sur la vraie carte graphique, dans les deux profils, dans une image
 * hors écran relue pixel par pixel : l'image à palette doit être celle du calcul sur le CPU, et
 * les sprites doivent se poser comme attendu (opacité, masque, addition).
 * {@code ./gradlew :kit-display-desktop:render2dCheck}
 */
public final class Render2dCheck {

    private static final int W = 320;
    private static final int H = 216;

    private Render2dCheck() {
    }

    public static void main(String[] args) {
        int failures = 0;
        for (GlProfile profile : GlProfile.values()) {
            try (HeadlessGl headless = HeadlessGl.open(profile, W, H)) {
                if (headless == null) {
                    System.out.println(profile + ": not available on this machine");
                    continue;
                }
                failures += palette(headless, profile);
                failures += sprites(headless, profile);
                failures += lighting(headless, profile);
                failures += water(headless, profile);
            }
        }
        glfwTerminate();
        if (failures > 0) {
            throw new IllegalStateException(failures + " checks failed");
        }
    }

    /** Une image à palette au hasard, 16 couleurs par ligne toutes différentes : chaque pixel comparé. */
    private static int palette(HeadlessGl headless, GlProfile profile) {
        Gl gl = headless.gl();
        Random random = new Random(1);
        byte[] indices = new byte[W * H];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = (byte) random.nextInt(16);
        }
        int[] colors = new int[16 * H];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = random.nextInt(0x1000000);
        }
        PaletteImage image = new PaletteImage(W, H, 16);
        image.set(indices, colors);
        headless.clear();
        image.draw(gl, Camera2D.pixels(new float[16], W, H), 0, 0, W, H);
        int[] expected = new int[W * H];
        PaletteImage.toRgb(indices, colors, 16, W, H, expected);
        int[] found = headless.readRgb();
        int wrong = 0;
        for (int i = 0; i < expected.length; i++) {
            wrong += expected[i] == found[i] ? 0 : 1;
        }
        image.dispose(gl);
        return report(profile + " palette image: " + (W * H - wrong) + " / " + W * H + " pixels identical", wrong == 0);
    }

    /** Un sprite opaque, un à moitié transparent, un masque teinté, une lumière additive. */
    private static int sprites(HeadlessGl headless, GlProfile profile) {
        Gl gl = headless.gl();
        Texture red = Texture.ofArgb(2, 2, new int[] {0xFFFF0000, 0xFFFF0000, 0xFFFF0000, 0xFFFF0000});
        Texture halfBlue = Texture.ofArgb(1, 1, new int[] {0x800000FF});
        Texture mask = Texture.single(1, 1);
        mask.set(new byte[] {(byte) 255}, 0);
        SpriteBatch batch = new SpriteBatch();
        headless.clear();
        batch.begin(gl, Camera2D.pixels(new float[16], W, H));
        batch.draw(Region.of(red), 10, 10);
        batch.draw(Region.of(halfBlue), 20, 10, 1, 1, SpriteBatch.WHITE);
        batch.draw(Region.of(mask), 30, 10, 1, 1, 0xFF00FF00);
        batch.draw(Region.of(red), 40, 10);
        batch.blend(SpriteBatch.Blend.ADDITIVE);
        batch.draw(Region.of(mask), 40, 10, 1, 1, 0xFF0000FF);
        batch.end();
        int[] p = headless.readRgb();
        int failures = 0;
        failures += check(profile + " opaque sprite", p[10 * W + 10], 0xFF0000);
        failures += check(profile + " sprite edge", p[10 * W + 12], 0x000000);
        int blue = p[10 * W + 20] & 0xFF;
        failures += report(profile + " half transparent sprite: blue " + blue, Math.abs(blue - 128) <= 1);
        failures += check(profile + " tinted mask", p[10 * W + 30], 0x00FF00);
        failures += check(profile + " additive light", p[10 * W + 40], 0xFF00FF);
        failures += report(profile + " draw calls: " + batch.drawCalls(), batch.drawCalls() == 5);
        batch.dispose(gl);
        red.dispose(gl);
        halfBlue.dispose(gl);
        mask.dispose(gl);
        return failures;
    }

    /** Les quatre niveaux d'éclairage sur une image à palette au hasard. */
    private static int lighting(HeadlessGl headless, GlProfile profile) {
        Gl gl = headless.gl();
        Random random = new Random(2);
        byte[] indices = new byte[W * H];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = (byte) random.nextInt(16);
        }
        int[] colors = new int[16 * H];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = random.nextInt(0x1000000);
        }
        int[] scene = new int[W * H];
        PaletteImage.toRgb(indices, colors, 16, W, H, scene);
        PaletteImage image = new PaletteImage(W, H, 16);
        image.set(indices, colors);
        Lighting2D lighting = new Lighting2D(W, H);
        int failures = 0;

        lighting.quality(Lighting2D.Quality.OFF).ambient(0.3f, 0.3f, 0.3f);
        lighting.light(100, 100, 50, 0xFFFFFF);
        int[] off = lit(headless, image, lighting);
        failures += report(profile + " lighting off: " + same(off, scene, 0) + " / " + W * H + " pixels identical",
                same(off, scene, 0) == W * H);

        lighting.quality(Lighting2D.Quality.BASIC).ambient(1, 1, 1).clearLights();
        int[] neutral = lit(headless, image, lighting);
        failures += report(profile + " basic, full ambient, no light: " + same(neutral, scene, 0) + " identical",
                same(neutral, scene, 0) == W * H);

        lighting.ambient(0.5f, 0.5f, 0.5f).litRows(200);
        int[] half = lit(headless, image, lighting);
        int[] halfScene = new int[W * H];
        for (int i = 0; i < W * H; i++) {
            halfScene[i] = i / W < 200 ? scale(scene[i], 0.5f) : scene[i];
        }
        failures += report(profile + " basic, half ambient, panel kept: " + same(half, halfScene, 1) + " within 1",
                same(half, halfScene, 1) == W * H);

        lighting.light(160, 100, 40, 0xFFFFFF);
        int[] spot = lit(headless, image, lighting);
        failures += report(profile + " basic, a light: brighter in its middle, unchanged far away",
                luma(spot[100 * W + 160]) > luma(half[100 * W + 160]) + 20 || luma(scene[100 * W + 160]) < 30
                        ? spot[20 * W + 20] == half[20 * W + 20] : false);

        int[] flat = new int[W * H];
        java.util.Arrays.fill(indices, (byte) 3);
        for (int y = 0; y < H; y++) {
            colors[y * 16 + 3] = 0x8090A0;
        }
        image.set(indices, colors);
        PaletteImage.toRgb(indices, colors, 16, W, H, flat);
        int[] basicFlat = lit(headless, image, lighting);
        lighting.quality(Lighting2D.Quality.ADVANCED);
        int[] advancedFlat = lit(headless, image, lighting);
        failures += report(profile + " advanced on a flat picture: like basic (" + same(advancedFlat, basicFlat, 2)
                + " within 2)", same(advancedFlat, basicFlat, 2) == W * H);

        java.util.Arrays.fill(indices, (byte) 0);
        int[] black = new int[16 * H];
        for (int y = 0; y < H; y++) {
            black[y * 16 + 1] = 0xFFFFFF;
        }
        for (int y = 98; y < 102; y++) {
            for (int x = 158; x < 162; x++) {
                indices[y * W + x] = 1;
            }
        }
        image.set(indices, black);
        lighting.quality(Lighting2D.Quality.BASIC).ambient(1, 1, 1).clearLights();
        int[] dot = lit(headless, image, lighting);
        lighting.quality(Lighting2D.Quality.COMPLETE);
        int[] halo = lit(headless, image, lighting);
        failures += report(String.format("%s complete: halo around a white dot (%06x beside it, %06x without)",
                profile, halo[100 * W + 165], dot[100 * W + 165]),
                dot[100 * W + 165] == 0 && luma(halo[100 * W + 165]) > 0 && halo[20 * W + 20] == 0);

        java.util.Arrays.fill(indices, (byte) 0);
        for (int i = 200 * W; i < W * H; i++) {
            indices[i] = 1;
        }
        image.set(indices, black);
        lighting.litRows(200);
        int[] panel = lit(headless, image, lighting);
        failures += report(String.format("%s complete: no halo from the rows left unlit (%06x above them)", profile,
                panel[198 * W + 160]), panel[198 * W + 160] == 0 && panel[205 * W + 160] == 0xFFFFFF);

        headless.bind();
        int frames = 300;
        long start = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            lit(headless, image, lighting);
        }
        double ms = (System.nanoTime() - start) / 1e6 / frames;
        System.out.printf("      %s complete lighting: %.3f ms a picture, readback included%n", profile, ms);
        lighting.dispose(gl);
        image.dispose(gl);
        return failures;
    }

    /** L'eau ne change que les pixels marqués dans une étendue déclarée ; les lueurs s'ajoutent. */
    private static int water(HeadlessGl headless, GlProfile profile) {
        Gl gl = headless.gl();
        Random random = new Random(3);
        byte[] indices = new byte[W * H];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = (byte) random.nextInt(16);
        }
        int[] colors = new int[16 * H];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = random.nextInt(0x1000000);
        }
        int[] scene = new int[W * H];
        PaletteImage.toRgb(indices, colors, 16, W, H, scene);
        PaletteImage image = new PaletteImage(W, H, 16);
        image.set(indices, colors);
        Water2D water = new Water2D(W, H);
        byte[] mask = new byte[W * H];
        for (int y = 120; y < 180; y++) {
            for (int x = 40; x < 280; x++) {
                mask[y * W + x] = 1;
            }
        }
        water.mask(mask);
        water.time(1.5f);
        int failures = 0;
        int[] none = watered(headless, image, water);
        failures += report(profile + " water without surface: " + same(none, scene, 0) + " / " + W * H + " identical",
                same(none, scene, 0) == W * H);
        water.surface(40, 120, 279, 179);
        int[] wet = watered(headless, image, water);
        int outside = 0;
        int changed = 0;
        for (int i = 0; i < W * H; i++) {
            if (mask[i] == 0) {
                outside += wet[i] == scene[i] ? 1 : 0;
            } else {
                changed += wet[i] != scene[i] ? 1 : 0;
            }
        }
        failures += report(String.format("%s water: %d pixels outside it unchanged, %d of %d inside changed", profile,
                outside, changed, 240 * 60), outside == W * H - 240 * 60 && changed > 240 * 60 / 2);
        water.clearSurfaces();
        water.surface(40, 120, 279, 139);
        water.surface(40, 140, 279, 159);
        water.surface(40, 160, 279, 179);
        int[] stacked = watered(headless, image, water);
        failures += report(profile + " water in 3 stacked areas: " + same(stacked, wet, 0) + " / " + W * H
                + " as in one area", same(stacked, wet, 0) == W * H);

        // un rond ne change que le liquide
        water.ripple(160, 125, 0.3f);
        int[] rippled = watered(headless, image, water);
        int ringOut = 0;
        int ringIn = 0;
        for (int i = 0; i < W * H; i++) {
            if (rippled[i] != stacked[i]) {
                if (mask[i] == 0) {
                    ringOut++;
                } else {
                    ringIn++;
                }
            }
        }
        failures += report(String.format("%s ripple: %d liquid pixels changed, %d others", profile, ringIn, ringOut),
                ringIn > 50 && ringOut == 0);
        water.clearRipples();

        // l'air chaud ne change que les pixels marqués hors liquide
        byte[] heat = new byte[W * H];
        for (int y = 100; y < 130; y++) {
            for (int x = 40; x < 280; x++) {
                heat[y * W + x] = (byte) 255;
            }
        }
        water.heat(heat);
        int[] hot = watered(headless, image, water);
        int hotIn = 0;
        int hotOut = 0;
        for (int i = 0; i < W * H; i++) {
            if (hot[i] != stacked[i]) {
                if (heat[i] != 0 && mask[i] == 0) {
                    hotIn++;
                } else {
                    hotOut++;
                }
            }
        }
        failures += report(String.format("%s heat: %d marked pixels changed, %d others", profile, hotIn, hotOut),
                hotIn > 1000 && hotOut == 0);
        water.dispose(gl);

        GlowSprites glows = new GlowSprites();
        glows.add(160, 100, 10, 0xFF8040);
        headless.bind();
        headless.clear();
        glows.draw(gl, Camera2D.pixels(new float[16], W, H));
        int[] glow = headless.readRgb();
        failures += report(String.format("%s glow: %06x in its middle, %06x beyond it", profile, glow[100 * W + 160],
                glow[100 * W + 175]), luma(glow[100 * W + 160]) > 100 && glow[100 * W + 175] == 0);
        glows.dispose(gl);
        image.dispose(gl);
        return failures;
    }

    private static int[] watered(HeadlessGl headless, PaletteImage image, Water2D water) {
        Gl gl = headless.gl();
        headless.bind();
        int framebuffer = gl.glGetInteger(Gl.GL_FRAMEBUFFER_BINDING);
        water.beginScene(gl);
        image.draw(gl, Camera2D.pixels(new float[16], W, H), 0, 0, W, H);
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glViewport(0, 0, W, H);
        water.draw(gl);
        return headless.readRgb();
    }

    private static int[] lit(HeadlessGl headless, PaletteImage image, Lighting2D lighting) {
        Gl gl = headless.gl();
        headless.bind();
        int framebuffer = gl.glGetInteger(Gl.GL_FRAMEBUFFER_BINDING);
        lighting.beginScene(gl);
        image.draw(gl, Camera2D.pixels(new float[16], W, H), 0, 0, W, H);
        lighting.finish(gl, framebuffer, W, H);
        return headless.readRgb();
    }

    private static int same(int[] a, int[] b, int tolerance) {
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            boolean ok = true;
            for (int shift = 0; shift < 24; shift += 8) {
                ok &= Math.abs((a[i] >> shift & 0xFF) - (b[i] >> shift & 0xFF)) <= tolerance;
            }
            n += ok ? 1 : 0;
        }
        return n;
    }

    private static int scale(int rgb, float k) {
        int r = Math.round((rgb >> 16 & 0xFF) * k);
        int g = Math.round((rgb >> 8 & 0xFF) * k);
        int b = Math.round((rgb & 0xFF) * k);
        return r << 16 | g << 8 | b;
    }

    private static int luma(int rgb) {
        return ((rgb >> 16 & 0xFF) * 299 + (rgb >> 8 & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
    }

    private static int check(String what, int found, int expected) {
        return report(String.format("%s: %06x (expected %06x)", what, found, expected), found == expected);
    }

    private static int report(String line, boolean ok) {
        System.out.println((ok ? "ok    " : "WRONG ") + line);
        return ok ? 0 : 1;
    }
}
