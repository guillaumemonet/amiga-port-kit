package fr.eloane.kit.display;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * OpenGL pour les jeux en 3D, le même sur desktop (OpenGL 2.1, LWJGL) et sur Android (OpenGL ES
 * 2.0) : le sous-ensemble commun aux deux, avec les noms et les constantes d'OpenGL. Un jeu écrit
 * avec lui tourne sans changement sur les deux plateformes ; ses shaders commencent par
 * {@link #header()} (GLSL 1.20 ou GLSL ES 1.00, voir {@link Shaders}).
 *
 * <p>Les sommets passent par des buffers ({@link #glBindBuffer} puis {@link #glVertexAttribPointer}
 * avec un décalage), seule forme sûre sur les deux plateformes. À n'appeler que depuis
 * {@link GlGame#glInit} et {@link GlGame#render}, sur le fil de l'affichage.
 */
public interface Gl {

    // ------------------------------------------------------------------ constantes

    int GL_NO_ERROR = 0;
    int GL_ZERO = 0;
    int GL_ONE = 1;
    int GL_POINTS = 0x0000;
    int GL_LINES = 0x0001;
    int GL_LINE_STRIP = 0x0003;
    int GL_TRIANGLES = 0x0004;
    int GL_TRIANGLE_STRIP = 0x0005;
    int GL_TRIANGLE_FAN = 0x0006;
    int GL_NEVER = 0x0200;
    int GL_LESS = 0x0201;
    int GL_EQUAL = 0x0202;
    int GL_LEQUAL = 0x0203;
    int GL_GREATER = 0x0204;
    int GL_ALWAYS = 0x0207;
    int GL_SRC_ALPHA = 0x0302;
    int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    int GL_DST_COLOR = 0x0306;
    int GL_FRONT = 0x0404;
    int GL_BACK = 0x0405;
    int GL_FRONT_AND_BACK = 0x0408;
    int GL_CW = 0x0900;
    int GL_CCW = 0x0901;
    int GL_CULL_FACE = 0x0B44;
    int GL_DEPTH_TEST = 0x0B71;
    int GL_BLEND = 0x0BE2;
    int GL_SCISSOR_TEST = 0x0C11;
    int GL_UNPACK_ALIGNMENT = 0x0CF5;
    int GL_TEXTURE_2D = 0x0DE1;
    int GL_BYTE = 0x1400;
    int GL_UNSIGNED_BYTE = 0x1401;
    int GL_SHORT = 0x1402;
    int GL_UNSIGNED_SHORT = 0x1403;
    int GL_INT = 0x1404;
    int GL_FLOAT = 0x1406;
    int GL_RGB = 0x1907;
    int GL_RGBA = 0x1908;
    int GL_LUMINANCE = 0x1909;
    int GL_ALPHA = 0x1906;
    int GL_NEAREST = 0x2600;
    int GL_LINEAR = 0x2601;
    int GL_NEAREST_MIPMAP_NEAREST = 0x2700;
    int GL_LINEAR_MIPMAP_LINEAR = 0x2703;
    int GL_TEXTURE_MAG_FILTER = 0x2800;
    int GL_TEXTURE_MIN_FILTER = 0x2801;
    int GL_TEXTURE_WRAP_S = 0x2802;
    int GL_TEXTURE_WRAP_T = 0x2803;
    int GL_REPEAT = 0x2901;
    int GL_CLAMP_TO_EDGE = 0x812F;
    int GL_MIRRORED_REPEAT = 0x8370;
    int GL_TEXTURE0 = 0x84C0;
    int GL_TEXTURE1 = 0x84C1;
    int GL_TEXTURE2 = 0x84C2;
    int GL_DEPTH_BUFFER_BIT = 0x0100;
    int GL_COLOR_BUFFER_BIT = 0x4000;
    int GL_ARRAY_BUFFER = 0x8892;
    int GL_ELEMENT_ARRAY_BUFFER = 0x8893;
    int GL_STREAM_DRAW = 0x88E0;
    int GL_STATIC_DRAW = 0x88E4;
    int GL_DYNAMIC_DRAW = 0x88E8;
    int GL_FRAGMENT_SHADER = 0x8B30;
    int GL_VERTEX_SHADER = 0x8B31;
    int GL_COMPILE_STATUS = 0x8B81;
    int GL_LINK_STATUS = 0x8B82;
    int GL_FRAMEBUFFER = 0x8D40;
    int GL_RENDERBUFFER = 0x8D41;
    int GL_COLOR_ATTACHMENT0 = 0x8CE0;
    int GL_DEPTH_ATTACHMENT = 0x8D00;
    int GL_DEPTH_COMPONENT16 = 0x81A5;
    int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
    int GL_FRAMEBUFFER_BINDING = 0x8CA6;
    int GL_VIEWPORT = 0x0BA2;
    int GL_MAX_TEXTURE_SIZE = 0x0D33;

    // ------------------------------------------------------------------ plateforme

    /** OpenGL ES (Android) plutôt qu'OpenGL (desktop). */
    boolean es();

    /**
     * L'en-tête des shaders GLSL 1.20 / GLSL ES 1.00 : {@link Shaders#ES} ou {@link Shaders#DESKTOP}.
     * Pour un shader qui doit aussi tourner en {@link GlProfile#GL3}, voir {@link #vertexHeader()}
     * et {@link #fragmentHeader()}.
     */
    default String header() {
        return es() ? Shaders.ES : Shaders.DESKTOP;
    }

    /** Le profil du contexte : {@link GlProfile#GL3} si {@link #gl3()} n'est pas null. */
    default GlProfile profile() {
        return gl3() != null ? GlProfile.GL3 : GlProfile.GL2;
    }

    /** Les fonctions d'OpenGL 3.3 Core / ES 3.0 ; null si l'affichage n'a que {@link GlProfile#GL2}. */
    default Gl3 gl3() {
        return null;
    }

    /** L'en-tête d'un vertex shader écrit en GLSL 1.20, pour le profil du contexte ({@link Shaders#vertexHeader}). */
    default String vertexHeader() {
        return Shaders.vertexHeader(es(), profile());
    }

    /** L'en-tête d'un fragment shader écrit en GLSL 1.20, pour le profil du contexte ({@link Shaders#fragmentHeader}). */
    default String fragmentHeader() {
        return Shaders.fragmentHeader(es(), profile());
    }

    // ------------------------------------------------------------------ état

    void glViewport(int x, int y, int width, int height);

    void glScissor(int x, int y, int width, int height);

    void glClearColor(float r, float g, float b, float a);

    void glClearDepth(float depth);

    void glClear(int mask);

    void glEnable(int cap);

    void glDisable(int cap);

    void glBlendFunc(int sfactor, int dfactor);

    void glDepthFunc(int func);

    void glDepthMask(boolean flag);

    void glColorMask(boolean r, boolean g, boolean b, boolean a);

    void glCullFace(int mode);

    void glFrontFace(int mode);

    void glLineWidth(float width);

    int glGetError();

    /**
     * Une valeur entière de l'état ; {@link #GL_FRAMEBUFFER_BINDING} donne l'image où le kit fait
     * dessiner, à relier après avoir dessiné dans les siennes.
     */
    int glGetInteger(int pname);

    // ------------------------------------------------------------------ textures

    int glGenTexture();

    void glDeleteTexture(int texture);

    void glActiveTexture(int unit);

    void glBindTexture(int target, int texture);

    void glTexParameteri(int target, int pname, int param);

    void glPixelStorei(int pname, int param);

    /** {@code pixels} peut être null (texture réservée, remplie plus tard ou par un framebuffer). */
    void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format,
            int type, ByteBuffer pixels);

    void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
            ByteBuffer pixels);

    void glGenerateMipmap(int target);

    /** Lit des pixels du framebuffer lié (GL_RGBA / GL_UNSIGNED_BYTE, rangées du bas vers le haut). */
    void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels);

    // ------------------------------------------------------------------ buffers

    int glGenBuffer();

    void glDeleteBuffer(int buffer);

    void glBindBuffer(int target, int buffer);

    /** Les octets de {@code position} à {@code limit}. */
    void glBufferData(int target, ByteBuffer data, int usage);

    void glBufferData(int target, FloatBuffer data, int usage);

    void glBufferData(int target, ShortBuffer data, int usage);

    void glBufferSubData(int target, long offset, FloatBuffer data);

    // ------------------------------------------------------------------ shaders

    int glCreateShader(int type);

    void glShaderSource(int shader, String source);

    void glCompileShader(int shader);

    int glGetShaderi(int shader, int pname);

    String glGetShaderInfoLog(int shader);

    void glDeleteShader(int shader);

    int glCreateProgram();

    void glAttachShader(int program, int shader);

    void glBindAttribLocation(int program, int index, String name);

    void glLinkProgram(int program);

    int glGetProgrami(int program, int pname);

    String glGetProgramInfoLog(int program);

    void glUseProgram(int program);

    void glDeleteProgram(int program);

    int glGetUniformLocation(int program, String name);

    int glGetAttribLocation(int program, String name);

    void glUniform1i(int location, int x);

    void glUniform1f(int location, float x);

    void glUniform2f(int location, float x, float y);

    void glUniform3f(int location, float x, float y, float z);

    void glUniform4f(int location, float x, float y, float z, float w);

    /** Seize valeurs, colonne par colonne (OpenGL ES n'accepte pas la transposition). */
    void glUniformMatrix4fv(int location, float[] matrix);

    // ------------------------------------------------------------------ sommets

    void glEnableVertexAttribArray(int index);

    void glDisableVertexAttribArray(int index);

    /** Lit l'attribut dans le buffer lié à {@link #GL_ARRAY_BUFFER}, à {@code offset} octets. */
    void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset);

    void glVertexAttrib4f(int index, float x, float y, float z, float w);

    void glDrawArrays(int mode, int first, int count);

    /** Indices dans le buffer lié à {@link #GL_ELEMENT_ARRAY_BUFFER}, à {@code offset} octets. */
    void glDrawElements(int mode, int count, int type, long offset);

    // ------------------------------------------------------------------ framebuffers

    int glGenFramebuffer();

    void glDeleteFramebuffer(int framebuffer);

    void glBindFramebuffer(int target, int framebuffer);

    void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level);

    int glCheckFramebufferStatus(int target);

    int glGenRenderbuffer();

    void glDeleteRenderbuffer(int renderbuffer);

    void glBindRenderbuffer(int target, int renderbuffer);

    void glRenderbufferStorage(int target, int internalFormat, int width, int height);

    void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer);

    // ------------------------------------------------------------------ aides

    /**
     * Compile et lie un programme ; les sources n'ont pas d'en-tête ({@link #vertexHeader()} et
     * {@link #fragmentHeader()} sont ajoutés, soit {@link #header()} en {@link GlProfile#GL2}).
     *
     * @param attributes noms des attributs, liés aux indices 0, 1, 2…
     * @throws IllegalStateException avec le journal du pilote
     */
    default int program(String vertex, String fragment, String... attributes) {
        int vs = compile(GL_VERTEX_SHADER, vertexHeader() + vertex);
        int fs = compile(GL_FRAGMENT_SHADER, fragmentHeader() + fragment);
        int p = glCreateProgram();
        glAttachShader(p, vs);
        glAttachShader(p, fs);
        for (int i = 0; i < attributes.length; i++) {
            glBindAttribLocation(p, i, attributes[i]);
        }
        glLinkProgram(p);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(p, GL_LINK_STATUS) == 0) {
            String log = glGetProgramInfoLog(p);
            glDeleteProgram(p);
            throw new IllegalStateException(log);
        }
        return p;
    }

    private int compile(int type, String source) {
        int s = glCreateShader(type);
        glShaderSource(s, source);
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) {
            String log = glGetShaderInfoLog(s);
            glDeleteShader(s);
            throw new IllegalStateException(log);
        }
        return s;
    }
}
