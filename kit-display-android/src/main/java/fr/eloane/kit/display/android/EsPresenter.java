package fr.eloane.kit.display.android;

import android.opengl.GLES20;
import android.util.Log;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.Shaders;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Dessine les images du jeu avec le shader choisi (OpenGL ES 2.0). À utiliser sur le fil du rendu. */
final class EsPresenter {

    private static final String TAG = "kit-display";

    private final FloatBuffer quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private ByteBuffer upload = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN);
    private DisplaySettings.Shader current;
    private int program;
    private int texture;
    private int textureWidth;
    private int textureHeight;
    private int uTexSize;
    private int uSize;
    private int uOut;
    private int uSub;
    private int uStrength;
    private int uCurve;
    private int uRendered;

    /** À appeler à chaque nouvelle surface (le contexte, et tout ce qu'il contenait, est neuf). */
    EsPresenter() {
        quad.put(new float[] {-1, 1, 0, 0, 1, 1, 1, 0, -1, -1, 0, 1, 1, -1, 1, 1}).position(0);
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        texture = id[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    /** Efface la sortie et dessine l'image (null : écran noir). */
    void draw(Frame f, int outWidth, int outHeight, int[] area, DisplaySettings s, Geometry g) {
        GLES20.glViewport(0, 0, outWidth, outHeight);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (f == null || f.width() <= 0 || f.height() <= 0 || outWidth <= 0 || outHeight <= 0) {
            return;
        }
        use(s.shader());
        upload(f);
        // dans la zone laissée par le pad tactile habillé : {x, y, largeur, hauteur}, depuis le haut
        int[] r = g.place(f.width(), f.height(), area[2], area[3], s);
        quad(texture, textureWidth, textureHeight, f.width(), f.height(), g.subPixels(), false, area, r, outHeight, s);
    }

    /** La place du jeu à l'écran, dans la zone {@code area} : {x, y, largeur, hauteur} depuis le haut. */
    static int[] place(Geometry g, int[] area, DisplaySettings s) {
        int[] r = g.place(g.width(), g.height(), area[2], area[3], s);
        return new int[] {area[0] + r[0], area[1] + r[1], r[2], r[3]};
    }

    /** Efface la sortie et dessine l'image qu'un jeu en 3D a rendue dans {@code tex}. */
    void drawRendered(int tex, int width, int height, int outWidth, int outHeight, int[] area, DisplaySettings s,
            Geometry g) {
        GLES20.glViewport(0, 0, outWidth, outHeight);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (outWidth <= 0 || outHeight <= 0) {
            return;
        }
        use(s.shader());
        int[] r = g.place(g.width(), g.height(), area[2], area[3], s);
        float sub = (float) height * g.subPixels() / g.height();
        quad(tex, width, height, width, height, sub, true, area, r, outHeight, s);
    }

    private void quad(int tex, int texW, int texH, int w, int h, float sub, boolean rendered, int[] area, int[] r,
            int outHeight, DisplaySettings s) {
        GLES20.glViewport(area[0] + r[0], outHeight - area[1] - r[1] - r[3], r[2], r[3]);
        GLES20.glUseProgram(program);
        GLES20.glUniform2f(uTexSize, texW, texH);
        GLES20.glUniform2f(uSize, w, h);
        GLES20.glUniform2f(uOut, r[2], r[3]);
        GLES20.glUniform1f(uSub, sub);
        GLES20.glUniform1f(uStrength, Shaders.strength(s.scanlines()));
        GLES20.glUniform1f(uCurve, s.curvature() ? 1 : 0);
        GLES20.glUniform1f(uRendered, rendered ? 1 : 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);
        quad.position(0);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glVertexAttribPointer(0, 4, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(0);
    }

    private void upload(Frame f) {
        int n = f.width() * f.height();
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        if (f.width() > textureWidth || f.height() > textureHeight) {
            textureWidth = Math.max(f.width(), textureWidth);
            textureHeight = Math.max(f.height(), textureHeight);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, textureWidth, textureHeight, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        }
        if (upload.capacity() < n * 4) {
            upload = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN);
        }
        upload.clear();
        // 0x00RRGGBB petit-boutiste : octets B, G, R, 0 ; le shader lit .bgr
        upload.asIntBuffer().put(f.rgb(), 0, n);
        upload.limit(n * 4);
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, f.width(), f.height(), GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE, upload);
    }

    /** Compile le shader demandé ; repli sur les pixels nets si le pilote le refuse. */
    private void use(DisplaySettings.Shader shader) {
        if (shader == current) {
            return;
        }
        int p;
        try {
            p = link(Shaders.fragment(shader));
        } catch (IllegalStateException e) {
            Log.w(TAG, "Shader " + shader + " refusé par le pilote : " + e.getMessage());
            if (shader == DisplaySettings.Shader.SHARP) {
                throw e;
            }
            p = link(Shaders.fragment(DisplaySettings.Shader.SHARP));
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program);
        }
        program = p;
        current = shader;
        GLES20.glUseProgram(program);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTex"), 0);
        uTexSize = GLES20.glGetUniformLocation(program, "uTexSize");
        uSize = GLES20.glGetUniformLocation(program, "uSize");
        uOut = GLES20.glGetUniformLocation(program, "uOut");
        uSub = GLES20.glGetUniformLocation(program, "uSub");
        uStrength = GLES20.glGetUniformLocation(program, "uStrength");
        uCurve = GLES20.glGetUniformLocation(program, "uCurve");
        uRendered = GLES20.glGetUniformLocation(program, "uRendered");
    }

    private static int link(String fragment) {
        int vs = compile(GLES20.GL_VERTEX_SHADER, Shaders.ES + Shaders.VERTEX);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, Shaders.ES + fragment);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glBindAttribLocation(p, 0, "aPos");
        GLES20.glLinkProgram(p);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(p);
            GLES20.glDeleteProgram(p);
            throw new IllegalStateException(log);
        }
        return p;
    }

    private static int compile(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new IllegalStateException(log);
        }
        return s;
    }
}
