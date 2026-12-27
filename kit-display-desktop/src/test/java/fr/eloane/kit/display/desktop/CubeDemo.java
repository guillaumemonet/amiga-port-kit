package fr.eloane.kit.display.desktop;

import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import fr.eloane.kit.display.GlGame;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.Pad;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Démo du mode 3D : un cube texturé qui tourne (flèches : le tourner, tir : changer de
 * résolution). {@code ./gradlew :kit-display-desktop:demo3d}, ou {@code demo3d -Pgl3} pour
 * OpenGL 3.3 Core (mêmes shaders, VAO en plus).
 */
public final class CubeDemo implements GlGame {

    private static final String VERTEX = """
            uniform mat4 uMvp;
            attribute vec3 aPos;
            attribute vec2 aUv;
            varying vec2 vUv;
            void main() {
                gl_Position = uMvp * vec4(aPos, 1.0);
                vUv = aUv;
            }
            """;

    private static final String FRAGMENT = """
            uniform sampler2D uTex;
            varying vec2 vUv;
            void main() {
                gl_FragColor = texture2D(uTex, vUv);
            }
            """;

    private final DisplaySettings settings;
    private int program;
    /** En OpenGL 3.3 Core seulement. */
    private int vertexArray;
    private int uMvp;
    private int buffer;
    private int texture;
    private float yaw;
    private float pitch = 0.4f;

    CubeDemo(DisplaySettings settings) {
        this.settings = settings;
    }

    public static void main(String[] args) {
        GlProfile profile = java.util.List.of(args).contains("gl3") ? GlProfile.GL3 : GlProfile.GL2;
        KitWindow w = KitWindow.open("Kit 3D demo", "kit-demo-3d", Geometry.of(320, 256), profile);
        System.out.println("OpenGL profile: " + w.profile());
        w.run(new CubeDemo(w.settings()));
    }

    @Override
    public void glInit(Gl gl) {
        Gl3 gl3 = gl.gl3();
        vertexArray = gl3 != null ? gl3.glGenVertexArray() : 0;
        program = gl.program(VERTEX, FRAGMENT, "aPos", "aUv");
        uMvp = gl.glGetUniformLocation(program, "uMvp");
        gl.glUseProgram(program);
        gl.glUniform1i(gl.glGetUniformLocation(program, "uTex"), 0);
        // six faces, deux triangles chacune : x, y, z, u, v
        float[] v = new float[6 * 6 * 5];
        int[][] faces = {{0, 1}, {0, -1}, {1, 1}, {1, -1}, {2, 1}, {2, -1}};
        int k = 0;
        float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, -1}, {1, 1}, {-1, 1}};
        for (int[] f : faces) {
            for (float[] c : corners) {
                float[] p = new float[3];
                p[f[0]] = f[1];
                p[(f[0] + 1) % 3] = c[0] * f[1];
                p[(f[0] + 2) % 3] = c[1];
                v[k++] = p[0];
                v[k++] = p[1];
                v[k++] = p[2];
                v[k++] = (c[0] + 1) / 2;
                v[k++] = (c[1] + 1) / 2;
            }
        }
        FloatBuffer fb = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(v).flip();
        buffer = gl.glGenBuffer();
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
        gl.glBufferData(Gl.GL_ARRAY_BUFFER, fb, Gl.GL_STATIC_DRAW);
        // damier 16 x 16 aux couleurs de l'Amiga
        ByteBuffer px = ByteBuffer.allocateDirect(16 * 16 * 4);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean on = ((x / 4) + (y / 4)) % 2 == 0;
                px.put((byte) (on ? 0xFF : 0x00)).put((byte) (on ? 0x88 : 0x55)).put((byte) (on ? 0x00 : 0xAA))
                        .put((byte) 0xFF);
            }
        }
        px.flip();
        texture = gl.glGenTexture();
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MIN_FILTER, Gl.GL_NEAREST);
        gl.glTexParameteri(Gl.GL_TEXTURE_2D, Gl.GL_TEXTURE_MAG_FILTER, Gl.GL_NEAREST);
        gl.glTexImage2D(Gl.GL_TEXTURE_2D, 0, Gl.GL_RGBA, 16, 16, 0, Gl.GL_RGBA, Gl.GL_UNSIGNED_BYTE, px);
    }

    @Override
    public boolean scene() {
        return true;
    }

    @Override
    public void step(Pad pad) {
        yaw += pad.left() ? -0.05f : pad.right() ? 0.05f : 0.02f;
        pitch += pad.up() ? -0.04f : pad.down() ? 0.04f : 0;
        if (pad.pressed(fr.eloane.kit.display.Button.FIRE)) {
            DisplaySettings.Render3D[] all = DisplaySettings.Render3D.values();
            settings.render3d(all[(settings.render3d().ordinal() + 1) % all.length]);
            System.out.println("3D: " + settings.render3d());
        }
    }

    @Override
    public void render(Gl gl, int width, int height, DisplaySettings.Render3D mode) {
        gl.glEnable(Gl.GL_DEPTH_TEST);
        gl.glUseProgram(program);
        gl.glUniformMatrix4fv(uMvp, mvp((float) width / height));
        gl.glActiveTexture(Gl.GL_TEXTURE0);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, texture);
        if (vertexArray != 0) {
            gl.gl3().glBindVertexArray(vertexArray);
        }
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
        gl.glEnableVertexAttribArray(0);
        gl.glEnableVertexAttribArray(1);
        gl.glVertexAttribPointer(0, 3, Gl.GL_FLOAT, false, 20, 0);
        gl.glVertexAttribPointer(1, 2, Gl.GL_FLOAT, false, 20, 12);
        gl.glDrawArrays(Gl.GL_TRIANGLES, 0, 36);
        if (vertexArray != 0) {
            gl.gl3().glBindVertexArray(0);
        }
    }

    @Override
    public Frame frame() {
        return null;
    }

    /** Perspective × recul × tangage × lacet, colonne par colonne. */
    private float[] mvp(float aspect) {
        float f = (float) (1 / Math.tan(Math.toRadians(30)));
        float n = 0.1f;
        float far = 20f;
        float[] p = {f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + n) / (n - far), -1, 0, 0, 2 * far * n / (n - far), 0};
        float cy = (float) Math.cos(yaw);
        float sy = (float) Math.sin(yaw);
        float cp = (float) Math.cos(pitch);
        float sp = (float) Math.sin(pitch);
        // rotation : tangage (x) puis lacet (y), puis recul de 4 en z
        float[] m = {cy, sp * sy, -cp * sy, 0, 0, cp, sp, 0, sy, -sp * cy, cp * cy, 0, 0, 0, -4, 1};
        return multiply(p, m);
    }

    private static float[] multiply(float[] a, float[] b) {
        float[] r = new float[16];
        for (int c = 0; c < 4; c++) {
            for (int row = 0; row < 4; row++) {
                float s = 0;
                for (int k = 0; k < 4; k++) {
                    s += a[k * 4 + row] * b[c * 4 + k];
                }
                r[c * 4 + row] = s;
            }
        }
        return r;
    }
}
