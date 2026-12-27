package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.render2d.Camera2D;
import fr.eloane.kit.render2d.PaletteImage;
import fr.eloane.kit.render2d.Region;
import fr.eloane.kit.render2d.SpriteBatch;
import fr.eloane.kit.render2d.Texture;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import org.lwjgl.opengl.GL;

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
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit");
        }
        int failures = 0;
        for (GlProfile profile : GlProfile.values()) {
            long window = hiddenWindow(profile);
            if (window == 0) {
                System.out.println(profile + ": not available on this machine");
                continue;
            }
            LwjglGl gl = new LwjglGl(GL.createCapabilities(), profile == GlProfile.GL3);
            int[] target = offScreen(gl);
            failures += palette(gl, profile);
            failures += sprites(gl, profile);
            gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, 0);
            gl.glDeleteFramebuffer(target[0]);
            gl.glDeleteTexture(target[1]);
            glfwDestroyWindow(window);
        }
        glfwTerminate();
        if (failures > 0) {
            throw new IllegalStateException(failures + " checks failed");
        }
    }

    /** Une image à palette au hasard, 16 couleurs par ligne toutes différentes : chaque pixel comparé. */
    private static int palette(Gl gl, GlProfile profile) {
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
        clear(gl);
        image.draw(gl, Camera2D.pixels(new float[16], W, H), 0, 0, W, H);
        int[] expected = new int[W * H];
        PaletteImage.toRgb(indices, colors, 16, W, H, expected);
        int[] found = read(gl);
        int wrong = 0;
        for (int i = 0; i < expected.length; i++) {
            wrong += expected[i] == found[i] ? 0 : 1;
        }
        image.dispose(gl);
        return report(profile + " palette image: " + (W * H - wrong) + " / " + W * H + " pixels identical", wrong == 0);
    }

    /** Un sprite opaque, un à moitié transparent, un masque teinté, une lumière additive. */
    private static int sprites(Gl gl, GlProfile profile) {
        Texture red = Texture.ofArgb(2, 2, new int[] {0xFFFF0000, 0xFFFF0000, 0xFFFF0000, 0xFFFF0000});
        Texture halfBlue = Texture.ofArgb(1, 1, new int[] {0x800000FF});
        Texture mask = Texture.single(1, 1);
        mask.set(new byte[] {(byte) 255}, 0);
        SpriteBatch batch = new SpriteBatch();
        clear(gl);
        batch.begin(gl, Camera2D.pixels(new float[16], W, H));
        batch.draw(Region.of(red), 10, 10);
        batch.draw(Region.of(halfBlue), 20, 10, 1, 1, SpriteBatch.WHITE);
        batch.draw(Region.of(mask), 30, 10, 1, 1, 0xFF00FF00);
        batch.draw(Region.of(red), 40, 10);
        batch.blend(SpriteBatch.Blend.ADDITIVE);
        batch.draw(Region.of(mask), 40, 10, 1, 1, 0xFF0000FF);
        batch.end();
        int[] p = read(gl);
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

    private static int check(String what, int found, int expected) {
        return report(String.format("%s: %06x (expected %06x)", what, found, expected), found == expected);
    }

    private static int report(String line, boolean ok) {
        System.out.println((ok ? "ok    " : "WRONG ") + line);
        return ok ? 0 : 1;
    }

    private static long hiddenWindow(GlProfile profile) {
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        if (profile == GlProfile.GL3) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
        } else {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        }
        long window = glfwCreateWindow(64, 64, "render2d", 0, 0);
        if (window != 0) {
            glfwMakeContextCurrent(window);
        }
        return window;
    }

    /** Une image RGBA hors écran de W × H, liée : {framebuffer, texture}. */
    private static int[] offScreen(Gl gl) {
        int texture = gl.glGenTexture();
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, Gl.GL_RGBA, W, H, 0, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, null);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, Gl.GL_NEAREST);
        int fbo = gl.glGenFramebuffer();
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, fbo);
        gl.glFramebufferTexture2D(Gl.GL_FRAMEBUFFER, Gl.GL_COLOR_ATTACHMENT0, Gl.GL_TEXTURE_2D, texture, 0);
        if (gl.glCheckFramebufferStatus(Gl.GL_FRAMEBUFFER) != Gl.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("framebuffer incomplete");
        }
        gl.glViewport(0, 0, W, H);
        return new int[] {fbo, texture};
    }

    private static void clear(Gl gl) {
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT);
    }

    /** Les pixels {@code 0xRRGGBB}, ligne du haut d'abord. */
    private static int[] read(Gl gl) {
        ByteBuffer b = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder());
        gl.glReadPixels(0, 0, W, H, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, b);
        int[] rgb = new int[W * H];
        for (int row = 0; row < H; row++) {
            for (int x = 0; x < W; x++) {
                int o = (row * W + x) * 4;
                rgb[(H - 1 - row) * W + x] = (b.get(o) & 0xFF) << 16 | (b.get(o + 1) & 0xFF) << 8 | b.get(o + 2) & 0xFF;
            }
        }
        return rgb;
    }
}
