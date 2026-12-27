package fr.eloane.kit.display.desktop;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15.GL_STATIC_DRAW;
import static org.lwjgl.opengl.GL15.glBindBuffer;
import static org.lwjgl.opengl.GL15.glBufferData;
import static org.lwjgl.opengl.GL15.glGenBuffers;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.glBindVertexArray;
import static org.lwjgl.opengl.GL30.glGenVertexArrays;

import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.Shaders;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Dessine les images du jeu avec le shader choisi, en OpenGL 2.1 comme en 3.3 Core : les sommets
 * sont dans un buffer, et en Core dans un VAO à lui. À utiliser sur le fil du contexte.
 */
final class GlPresenter {

    private final GlProfile profile;
    /** Le rectangle de l'image : x, y, u, v pour chacun des 4 coins. */
    private final int quad;
    /** En Core seulement : sans VAO lié, rien ne se dessine. */
    private final int vertexArray;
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

    /** @param core le contexte est en OpenGL 3.3 Core */
    GlPresenter(boolean core) {
        profile = core ? GlProfile.GL3 : GlProfile.GL2;
        FloatBuffer corners = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
        corners.put(new float[] {-1, 1, 0, 0, 1, 1, 1, 0, -1, -1, 0, 1, 1, -1, 1, 1}).flip();
        vertexArray = core ? glGenVertexArrays() : 0;
        quad = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, quad);
        glBufferData(GL_ARRAY_BUFFER, corners, GL_STATIC_DRAW);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    }

    /** Efface la sortie et dessine l'image (null : écran noir). */
    void draw(Frame f, int outWidth, int outHeight, DisplaySettings s, Geometry g) {
        glViewport(0, 0, outWidth, outHeight);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        if (f == null || f.width() <= 0 || f.height() <= 0 || outWidth <= 0 || outHeight <= 0) {
            return;
        }
        use(s.shader());
        upload(f);
        int[] r = g.place(f.width(), f.height(), outWidth, outHeight, s);
        quad(texture, textureWidth, textureHeight, f.width(), f.height(), g.subPixels(), false, r, outHeight, s);
    }

    /**
     * Efface la sortie et dessine l'image qu'un jeu en 3D a rendue dans {@code tex}
     * ({@code width × height}, toute la surface du jeu).
     */
    void drawRendered(int tex, int width, int height, int outWidth, int outHeight, DisplaySettings s, Geometry g) {
        glViewport(0, 0, outWidth, outHeight);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        if (outWidth <= 0 || outHeight <= 0) {
            return;
        }
        use(s.shader());
        int[] r = g.place(g.width(), g.height(), outWidth, outHeight, s);
        // une ligne Amiga fait height / (hauteur en lignes Amiga) pixels de cette image
        float sub = (float) height * g.subPixels() / g.height();
        quad(tex, width, height, width, height, sub, true, r, outHeight, s);
    }

    /** La zone de l'écran où le jeu est montré : {x, y, largeur, hauteur} depuis le haut. */
    static int[] area(Geometry g, int outWidth, int outHeight, DisplaySettings s) {
        return g.place(g.width(), g.height(), outWidth, outHeight, s);
    }

    private void quad(int tex, int texW, int texH, int w, int h, float sub, boolean rendered, int[] r, int outHeight,
            DisplaySettings s) {
        glViewport(r[0], outHeight - r[1] - r[3], r[2], r[3]);
        glUseProgram(program);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, tex);
        glUniform2f(uTexSize, texW, texH);
        glUniform2f(uSize, w, h);
        glUniform2f(uOut, r[2], r[3]);
        glUniform1f(uSub, sub);
        glUniform1f(uStrength, Shaders.strength(s.scanlines()));
        glUniform1f(uCurve, s.curvature() ? 1 : 0);
        glUniform1f(uRendered, rendered ? 1 : 0);
        if (vertexArray != 0) {
            glBindVertexArray(vertexArray);
        }
        glBindBuffer(GL_ARRAY_BUFFER, quad);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 4, GL_FLOAT, false, 16, 0);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glDisableVertexAttribArray(0);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
        if (vertexArray != 0) {
            glBindVertexArray(0);
        }
        glUseProgram(0);
    }

    private void upload(Frame f) {
        int n = f.width() * f.height();
        glBindTexture(GL_TEXTURE_2D, texture);
        if (f.width() > textureWidth || f.height() > textureHeight) {
            textureWidth = Math.max(f.width(), textureWidth);
            textureHeight = Math.max(f.height(), textureHeight);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, textureWidth, textureHeight, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                    (ByteBuffer) null);
        }
        if (upload.capacity() < n * 4) {
            upload = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.LITTLE_ENDIAN);
        }
        upload.clear();
        // 0x00RRGGBB petit-boutiste : octets B, G, R, 0 ; le shader lit .bgr
        upload.asIntBuffer().put(f.rgb(), 0, n);
        upload.limit(n * 4);
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, f.width(), f.height(), GL_RGBA, GL_UNSIGNED_BYTE, upload);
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
            System.err.println("Shader " + shader + " refused by the driver: " + e.getMessage());
            if (shader == DisplaySettings.Shader.SHARP) {
                throw e;
            }
            p = link(Shaders.fragment(DisplaySettings.Shader.SHARP));
        }
        if (program != 0) {
            glDeleteProgram(program);
        }
        program = p;
        current = shader;
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "uTex"), 0);
        uTexSize = glGetUniformLocation(program, "uTexSize");
        uSize = glGetUniformLocation(program, "uSize");
        uOut = glGetUniformLocation(program, "uOut");
        uSub = glGetUniformLocation(program, "uSub");
        uStrength = glGetUniformLocation(program, "uStrength");
        uCurve = glGetUniformLocation(program, "uCurve");
        uRendered = glGetUniformLocation(program, "uRendered");
        glUseProgram(0);
    }

    private int link(String fragment) {
        int vs = compile(GL_VERTEX_SHADER, Shaders.vertexHeader(false, profile) + Shaders.VERTEX);
        int fs = compile(GL_FRAGMENT_SHADER, Shaders.fragmentHeader(false, profile) + fragment);
        int p = glCreateProgram();
        glAttachShader(p, vs);
        glAttachShader(p, fs);
        glBindAttribLocation(p, 0, "aPos");
        glLinkProgram(p);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE) {
            String log = glGetProgramInfoLog(p);
            glDeleteProgram(p);
            throw new IllegalStateException(log);
        }
        return p;
    }

    private static int compile(int type, String source) {
        int s = glCreateShader(type);
        glShaderSource(s, source);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(s);
            glDeleteShader(s);
            throw new IllegalStateException(log);
        }
        return s;
    }
}
