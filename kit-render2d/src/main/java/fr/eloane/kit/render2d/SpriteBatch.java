package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/**
 * Dessine des rectangles texturés par lots : tant que la texture et le mélange ne changent pas,
 * les rectangles s'accumulent et partent en un seul appel de dessin (buffer de sommets, buffer
 * d'indices, VAO en OpenGL 3). Tourne dans les deux profils ; aucune allocation par sprite.
 *
 * <pre>{@code
 * batch.begin(gl, camera.matrix(m));
 * batch.draw(region, x, y);
 * batch.end();
 * }</pre>
 *
 * Une texture {@link Texture.Format#SINGLE} sert de masque : sa valeur donne l'opacité, la couleur
 * vient de la teinte du rectangle.
 */
public final class SpriteBatch implements GlResource {

    /** Comment les rectangles se posent sur ce qui est déjà dessiné. */
    public enum Blend {
        /** Par-dessus, selon leur opacité. */
        ALPHA,
        /** Ajoutés à la lumière déjà là (halos, lumières, étincelles). */
        ADDITIVE
    }

    /** Plus grand nombre de rectangles d'un lot (indices sur 16 bits). */
    public static final int MAX_QUADS = 16383;
    /** Blanc opaque : la texture telle quelle. */
    public static final int WHITE = 0xFFFFFFFF;

    private static final int VERTEX_BYTES = 20;

    private static final String VERTEX = """
            uniform mat4 uMatrix;
            attribute vec2 aPos;
            attribute vec2 aUv;
            attribute vec4 aColor;
            varying vec2 vUv;
            varying vec4 vColor;
            void main() {
                gl_Position = uMatrix * vec4(aPos, 0.0, 1.0);
                vUv = aUv;
                vColor = aColor;
            }
            """;

    private static final String FRAGMENT = """
            uniform sampler2D uTex;
            uniform float uSingle;
            varying vec2 vUv;
            varying vec4 vColor;
            void main() {
                vec4 t = texture2D(uTex, vUv);
                gl_FragColor = uSingle > 0.5 ? vec4(vColor.rgb, vColor.a * t.r) : vColor * t;
            }
            """;

    private final int capacity;
    private final ByteBuffer vertices;
    private final FloatBuffer floats;
    private final IntBuffer ints;
    private final boolean littleEndian = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    private int program;
    private int uMatrix;
    private int uSingle;
    private int vertexBuffer;
    private int indexBuffer;
    private int vertexArray;

    private Gl gl;
    private Texture texture;
    private Blend blend = Blend.ALPHA;
    private int quads;
    private int drawCalls;
    private int sprites;

    /** Un lot de {@link #MAX_QUADS} rectangles au plus. */
    public SpriteBatch() {
        this(MAX_QUADS);
    }

    /** @param capacity rectangles par appel de dessin, de 1 à {@link #MAX_QUADS} */
    public SpriteBatch(int capacity) {
        if (capacity < 1 || capacity > MAX_QUADS) {
            throw new IllegalArgumentException("capacity " + capacity);
        }
        this.capacity = capacity;
        vertices = ByteBuffer.allocateDirect(capacity * 4 * VERTEX_BYTES).order(ByteOrder.nativeOrder());
        floats = vertices.asFloatBuffer();
        ints = vertices.asIntBuffer();
    }

    /** Commence une image : la matrice (16 valeurs, colonne par colonne) va des coordonnées du jeu à OpenGL. */
    public void begin(Gl gl, float[] matrix) {
        if (this.gl != null) {
            throw new IllegalStateException("begin twice");
        }
        this.gl = gl;
        if (program == 0) {
            create(gl);
        }
        drawCalls = 0;
        sprites = 0;
        quads = 0;
        texture = null;
        gl.glUseProgram(program);
        gl.glUniformMatrix4fv(uMatrix, matrix);
        Gl3 gl3 = gl.gl3();
        if (gl3 != null) {
            gl3.glBindVertexArray(vertexArray);
        }
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, vertexBuffer);
        gl.glBindBuffer(Gl.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        gl.glEnableVertexAttribArray(0);
        gl.glEnableVertexAttribArray(1);
        gl.glEnableVertexAttribArray(2);
        gl.glVertexAttribPointer(0, 2, Gl.GL_FLOAT, false, VERTEX_BYTES, 0);
        gl.glVertexAttribPointer(1, 2, Gl.GL_FLOAT, false, VERTEX_BYTES, 8);
        gl.glVertexAttribPointer(2, 4, Gl.GL_UNSIGNED_BYTE, true, VERTEX_BYTES, 16);
        gl.glEnable(Gl.GL_BLEND);
        applyBlend();
    }

    /** Change de matrice en cours d'image (un calque qui défile autrement) ; envoie le lot en cours. */
    public void matrix(float[] matrix) {
        if (gl == null) {
            throw new IllegalStateException("matrix outside begin / end");
        }
        flush();
        gl.glUniformMatrix4fv(uMatrix, matrix);
    }

    /** Change de mélange ; envoie le lot en cours si besoin. */
    public void blend(Blend b) {
        if (b != blend) {
            flush();
            blend = b;
            if (gl != null) {
                applyBlend();
            }
        }
    }

    /** Toute une région, à sa taille, sans teinte. */
    public void draw(Region r, float x, float y) {
        draw(r.texture(), x, y, r.width(), r.height(), r.u0(), r.v0(), r.u1(), r.v1(), WHITE);
    }

    /** Une région étirée à {@code width × height}, teintée par {@code argb} ({@code 0xAARRGGBB}). */
    public void draw(Region r, float x, float y, float width, float height, int argb) {
        draw(r.texture(), x, y, width, height, r.u0(), r.v0(), r.u1(), r.v1(), argb);
    }

    /**
     * Un rectangle : coin haut gauche, taille, coordonnées de texture (u0, v0 en haut à gauche),
     * teinte {@code 0xAARRGGBB}. Une largeur négative retourne l'image.
     */
    public void draw(Texture t, float x, float y, float width, float height, float u0, float v0, float u1, float v1,
            int argb) {
        if (gl == null) {
            throw new IllegalStateException("draw outside begin / end");
        }
        if (t != texture || quads == capacity) {
            flush();
            texture = t;
        }
        int color = vertexColor(argb);
        int v = quads * 4 * 5;
        float x1 = x + width;
        float y1 = y + height;
        put(v, x, y, u0, v0, color);
        put(v + 5, x1, y, u1, v0, color);
        put(v + 10, x1, y1, u1, v1, color);
        put(v + 15, x, y1, u0, v1, color);
        quads++;
        sprites++;
    }

    private void put(int at, float x, float y, float u, float v, int color) {
        floats.put(at, x).put(at + 1, y).put(at + 2, u).put(at + 3, v);
        ints.put(at + 4, color);
    }

    /** Les octets R, G, B, A dans l'ordre de la mémoire. */
    private int vertexColor(int argb) {
        int r = argb >> 16 & 0xFF;
        int g = argb >> 8 & 0xFF;
        int b = argb & 0xFF;
        int a = argb >>> 24;
        return littleEndian ? a << 24 | b << 16 | g << 8 | r : r << 24 | g << 16 | b << 8 | a;
    }

    /** Envoie les rectangles en attente. */
    public void flush() {
        if (quads == 0 || gl == null) {
            return;
        }
        texture.bind(gl, 0);
        gl.glUniform1f(uSingle, texture.format() == Texture.Format.SINGLE ? 1 : 0);
        vertices.position(0).limit(quads * 4 * VERTEX_BYTES);
        gl.glBufferData(Gl.GL_ARRAY_BUFFER, vertices, Gl.GL_STREAM_DRAW);
        vertices.clear();
        gl.glDrawElements(Gl.GL_TRIANGLES, quads * 6, Gl.GL_UNSIGNED_SHORT, 0);
        drawCalls++;
        quads = 0;
    }

    /** Termine l'image : envoie le dernier lot et rend l'état d'OpenGL propre (rien de lié). */
    public void end() {
        flush();
        gl.glDisableVertexAttribArray(0);
        gl.glDisableVertexAttribArray(1);
        gl.glDisableVertexAttribArray(2);
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, 0);
        Gl3 gl3 = gl.gl3();
        if (gl3 != null) {
            gl3.glBindVertexArray(0);
        }
        gl.glBindBuffer(Gl.GL_ELEMENT_ARRAY_BUFFER, 0);
        gl.glDisable(Gl.GL_BLEND);
        gl.glUseProgram(0);
        gl = null;
        texture = null;
    }

    /** Appels de dessin de l'image en cours ou de la dernière. */
    public int drawCalls() {
        return drawCalls;
    }

    /** Rectangles dessinés dans l'image en cours ou la dernière. */
    public int sprites() {
        return sprites;
    }

    private void applyBlend() {
        gl.glBlendFunc(Gl.GL_SRC_ALPHA, blend == Blend.ALPHA ? Gl.GL_ONE_MINUS_SRC_ALPHA : Gl.GL_ONE);
    }

    private void create(Gl gl) {
        program = gl.program(VERTEX, FRAGMENT, "aPos", "aUv", "aColor");
        uMatrix = gl.glGetUniformLocation(program, "uMatrix");
        uSingle = gl.glGetUniformLocation(program, "uSingle");
        gl.glUseProgram(program);
        gl.glUniform1i(gl.glGetUniformLocation(program, "uTex"), 0);
        Gl3 gl3 = gl.gl3();
        vertexArray = gl3 != null ? gl3.glGenVertexArray() : 0;
        if (gl3 != null) {
            gl3.glBindVertexArray(vertexArray);
        }
        vertexBuffer = gl.glGenBuffer();
        indexBuffer = gl.glGenBuffer();
        ShortBuffer indices = ByteBuffer.allocateDirect(capacity * 6 * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
        for (int q = 0; q < capacity; q++) {
            short first = (short) (q * 4);
            indices.put(first).put((short) (first + 1)).put((short) (first + 2))
                    .put(first).put((short) (first + 2)).put((short) (first + 3));
        }
        indices.flip();
        gl.glBindBuffer(Gl.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
        gl.glBufferData(Gl.GL_ELEMENT_ARRAY_BUFFER, indices, Gl.GL_STATIC_DRAW);
        if (gl3 != null) {
            gl3.glBindVertexArray(0);
        }
        gl.glBindBuffer(Gl.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    @Override
    public void forget() {
        program = 0;
        vertexBuffer = 0;
        indexBuffer = 0;
        vertexArray = 0;
    }

    @Override
    public void dispose(Gl gl) {
        if (program != 0) {
            gl.glDeleteProgram(program);
            gl.glDeleteBuffer(vertexBuffer);
            gl.glDeleteBuffer(indexBuffer);
            if (vertexArray != 0 && gl.gl3() != null) {
                gl.gl3().glDeleteVertexArray(vertexArray);
            }
        }
        forget();
    }
}
