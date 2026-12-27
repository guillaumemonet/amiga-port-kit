package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Une image comme les machines à palette la faisaient : un numéro de couleur par pixel, et les
 * couleurs de chaque ligne (dégradés du copper, palette sous l'eau, fondus). La conversion en
 * couleurs se fait sur le GPU, au pixel près : deux textures (numéros sur un octet, couleurs des
 * lignes) et un shader.
 */
public final class PaletteImage implements GlResource {

    private static final String VERTEX = """
            uniform mat4 uMatrix;
            attribute vec4 aPos;
            varying vec2 vUv;
            void main() {
                gl_Position = uMatrix * vec4(aPos.xy, 0.0, 1.0);
                vUv = aPos.zw;
            }
            """;

    private static final String FRAGMENT = """
            uniform sampler2D uIndices;
            uniform sampler2D uColors;
            uniform vec2 uSize;
            uniform float uColorCount;
            varying vec2 vUv;
            void main() {
                float index = floor(texture2D(uIndices, vUv).r * 255.0 + 0.5);
                float line = min(floor(vUv.y * uSize.y), uSize.y - 1.0);
                gl_FragColor = vec4(texture2D(uColors, vec2((index + 0.5) / uColorCount, (line + 0.5) / uSize.y)).rgb, 1.0);
            }
            """;

    private final int width;
    private final int height;
    private final int colorCount;
    private final Texture indices;
    private final Texture colors;
    private final int[] argb;
    private final FloatBuffer quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int program;
    private int uMatrix;
    private int buffer;
    private int vertexArray;

    /**
     * @param colorCount couleurs par ligne (16 pour 4 plans, 32 pour 5…), au plus 256
     */
    public PaletteImage(int width, int height, int colorCount) {
        if (colorCount < 1 || colorCount > 256) {
            throw new IllegalArgumentException("colours: " + colorCount);
        }
        this.width = width;
        this.height = height;
        this.colorCount = colorCount;
        indices = Texture.single(width, height);
        colors = Texture.rgba(colorCount, height);
        argb = new int[colorCount * height];
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * Remplace l'image : les numéros de couleur (un octet par pixel, ligne par ligne) et les
     * couleurs de chaque ligne ({@code 0xRRGGBB}, la couleur c de la ligne y en {@code y * colorCount + c}).
     */
    public void set(byte[] pixelIndices, int[] lineColors) {
        indices.set(pixelIndices, 0);
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | lineColors[i];
        }
        colors.setArgb(argb);
    }

    /** Dessine l'image dans le rectangle donné (coordonnées de la matrice, y vers le bas). */
    public void draw(Gl gl, float[] matrix, float x, float y, float w, float h) {
        if (program == 0) {
            create(gl);
        }
        corner(0, x, y, 0, 0);
        corner(4, x + w, y, 1, 0);
        corner(8, x, y + h, 0, 1);
        corner(12, x + w, y + h, 1, 1);
        quad.position(0).limit(16);
        indices.bind(gl, 0);
        colors.bind(gl, 1);
        gl.glUseProgram(program);
        gl.glUniformMatrix4fv(uMatrix, matrix);
        Gl3 gl3 = gl.gl3();
        if (gl3 != null) {
            gl3.glBindVertexArray(vertexArray);
        }
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
        gl.glBufferData(Gl.GL_ARRAY_BUFFER, quad, Gl.GL_STREAM_DRAW);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 4, Gl.GL_FLOAT, false, 16, 0);
        gl.glDrawArrays(Gl.GL_TRIANGLE_STRIP, 0, 4);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, 0);
        if (gl3 != null) {
            gl3.glBindVertexArray(0);
        }
        gl.glUseProgram(0);
        gl.glActiveTexture(Gl.GL_TEXTURE0);
    }

    private void corner(int at, float x, float y, float u, float v) {
        quad.put(at, x).put(at + 1, y).put(at + 2, u).put(at + 3, v);
    }

    /** La même conversion sur le CPU, pixel par pixel ({@code 0xRRGGBB}) : la référence du shader. */
    public static void toRgb(byte[] pixelIndices, int[] lineColors, int colorCount, int width, int height, int[] rgb) {
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                rgb[y * width + x] = lineColors[y * colorCount + (pixelIndices[y * width + x] & 0xFF)];
            }
        }
    }

    private void create(Gl gl) {
        program = gl.program(VERTEX, FRAGMENT, "aPos");
        uMatrix = gl.glGetUniformLocation(program, "uMatrix");
        gl.glUseProgram(program);
        gl.glUniform1i(gl.glGetUniformLocation(program, "uIndices"), 0);
        gl.glUniform1i(gl.glGetUniformLocation(program, "uColors"), 1);
        gl.glUniform2f(gl.glGetUniformLocation(program, "uSize"), width, height);
        gl.glUniform1f(gl.glGetUniformLocation(program, "uColorCount"), colorCount);
        gl.glUseProgram(0);
        buffer = gl.glGenBuffer();
        Gl3 gl3 = gl.gl3();
        vertexArray = gl3 != null ? gl3.glGenVertexArray() : 0;
    }

    @Override
    public void forget() {
        program = 0;
        buffer = 0;
        vertexArray = 0;
        indices.forget();
        colors.forget();
    }

    @Override
    public void dispose(Gl gl) {
        if (program != 0) {
            gl.glDeleteProgram(program);
            gl.glDeleteBuffer(buffer);
            if (vertexArray != 0 && gl.gl3() != null) {
                gl.gl3().glDeleteVertexArray(vertexArray);
            }
        }
        indices.dispose(gl);
        colors.dispose(gl);
        program = 0;
        buffer = 0;
        vertexArray = 0;
    }
}
