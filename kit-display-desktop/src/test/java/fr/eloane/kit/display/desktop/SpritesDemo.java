package fr.eloane.kit.display.desktop;

import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.GlGame;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.Pad;
import fr.eloane.kit.render2d.Camera2D;
import fr.eloane.kit.render2d.GlResources;
import fr.eloane.kit.render2d.SpriteBatch;
import fr.eloane.kit.render2d.SpriteLayers;
import fr.eloane.kit.render2d.TextureAtlas;
import java.util.Random;

/**
 * Démo de kit-render2d : des milliers de sprites d'un atlas qui rebondissent dans un monde plus
 * grand que l'écran, un fond en parallaxe, une caméra qui suit (flèches : la pousser). Écrit sur
 * la sortie le nombre de sprites, d'appels de dessin et le temps de préparation d'une image.
 * {@code ./gradlew :kit-display-desktop:demo2d [-Pgl3] [-Psprites=20000]}
 */
public final class SpritesDemo implements GlGame {

    private static final int WORLD_W = 1280;
    private static final int WORLD_H = 1024;
    private static final int KINDS = 16;

    private final int count;
    private final float[] x;
    private final float[] y;
    private final float[] dx;
    private final float[] dy;
    private final int[] kind;
    private final GlResources resources = new GlResources();
    private final SpriteBatch batch = resources.add(new SpriteBatch());
    private final SpriteLayers layers = new SpriteLayers(2).scroll(0, 0.5f);
    private final Camera2D camera = new Camera2D(320, 256);
    private final float[] matrix = new float[16];
    private TextureAtlas atlas;
    private float cameraX;
    private float cameraY;
    private long renderNanos;
    private int renders;

    SpritesDemo(int count) {
        this.count = count;
        Random random = new Random(1);
        x = new float[count];
        y = new float[count];
        dx = new float[count];
        dy = new float[count];
        kind = new int[count];
        for (int i = 0; i < count; i++) {
            x[i] = random.nextFloat() * WORLD_W;
            y[i] = random.nextFloat() * WORLD_H;
            dx[i] = random.nextFloat() * 4 - 2;
            dy[i] = random.nextFloat() * 4 - 2;
            kind[i] = random.nextInt(KINDS);
        }
    }

    public static void main(String[] args) {
        GlProfile profile = java.util.List.of(args).contains("gl3") ? GlProfile.GL3 : GlProfile.GL2;
        int count = Integer.getInteger("sprites", 20000);
        KitWindow w = KitWindow.open("Kit 2D demo", "kit-demo-2d", Geometry.of(320, 256), profile);
        System.out.println("OpenGL profile: " + w.profile() + ", " + count + " sprites");
        w.run(new SpritesDemo(count));
    }

    @Override
    public void glInit(Gl gl) {
        resources.forget();
        if (atlas == null) {
            TextureAtlas.Builder builder = new TextureAtlas.Builder(1024);
            for (int k = 0; k < KINDS; k++) {
                builder.add(8, 8, ball(k));
            }
            builder.add(64, 64, star());
            atlas = builder.build();
            resources.add(atlas.texture());
        }
    }

    /** Une boule de 8 pixels, d'une couleur par sorte. */
    private static int[] ball(int k) {
        int color = java.awt.Color.HSBtoRGB(k / (float) KINDS, 0.8f, 1) & 0xFFFFFF;
        int[] p = new int[64];
        for (int i = 0; i < 64; i++) {
            float ddx = i % 8 - 3.5f;
            float ddy = i / 8 - 3.5f;
            p[i] = ddx * ddx + ddy * ddy <= 13 ? 0xFF000000 | color : 0;
        }
        return p;
    }

    /** Un motif du fond. */
    private static int[] star() {
        int[] p = new int[64 * 64];
        for (int i = 0; i < p.length; i++) {
            int px = i % 64;
            int py = i / 64;
            p[i] = (px == 32 || py == 32) ? 0xFF303060 : 0xFF101020;
        }
        return p;
    }

    @Override
    public boolean scene() {
        return true;
    }

    @Override
    public void step(Pad pad) {
        for (int i = 0; i < count; i++) {
            x[i] += dx[i];
            y[i] += dy[i];
            if (x[i] < 0 || x[i] > WORLD_W - 8) {
                dx[i] = -dx[i];
            }
            if (y[i] < 0 || y[i] > WORLD_H - 8) {
                dy[i] = -dy[i];
            }
        }
        cameraX = Math.max(0, Math.min(cameraX + (pad.left() ? -4 : pad.right() ? 4 : 1), WORLD_W - 320));
        cameraY = Math.max(0, Math.min(cameraY + (pad.up() ? -4 : pad.down() ? 4 : 0.5f), WORLD_H - 256));
        if (cameraX >= WORLD_W - 320) {
            cameraX = 0;
        }
        if (cameraY >= WORLD_H - 256) {
            cameraY = 0;
        }
    }

    @Override
    public void render(Gl gl, int width, int height, DisplaySettings.Render3D mode) {
        long start = System.nanoTime();
        camera.moveTo(cameraX, cameraY);
        for (int ty = 0; ty < WORLD_H; ty += 64) {
            for (int tx = 0; tx < WORLD_W; tx += 64) {
                layers.add(0, atlas.region(KINDS), tx, ty);
            }
        }
        for (int i = 0; i < count; i++) {
            layers.add(1, atlas.region(kind[i]), x[i], y[i]);
        }
        batch.begin(gl, camera.matrix(matrix));
        layers.draw(batch, camera, matrix);
        batch.end();
        renderNanos += System.nanoTime() - start;
        if (++renders == 120) {
            System.out.printf("%d sprites, %d draw calls, %.2f ms to prepare a picture%n", batch.sprites(),
                    batch.drawCalls(), renderNanos / 1e6 / renders);
            renders = 0;
            renderNanos = 0;
        }
    }

    @Override
    public Frame frame() {
        return null;
    }
}
