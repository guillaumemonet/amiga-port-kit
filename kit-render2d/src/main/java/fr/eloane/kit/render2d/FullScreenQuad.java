package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Un rectangle qui couvre tout le viewport, l'attribut 0 = (x, y, u, v) : pour les passes plein écran. */
final class FullScreenQuad implements GlResource {

    /** Le shader de sommets des passes plein écran ; {@code vUv} va de (0, 0) en bas à gauche à (1, 1). */
    static final String VERTEX = """
            attribute vec4 aPos;
            varying vec2 vUv;
            void main() {
                gl_Position = vec4(aPos.xy, 0.0, 1.0);
                vUv = aPos.zw;
            }
            """;

    private final FloatBuffer quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private int buffer;
    private int vertexArray;

    FullScreenQuad() {
        quad.put(new float[] {-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1}).flip();
    }

    /** Un programme des passes plein écran, ses textures sur les unités 0, 1… dans l'ordre donné. */
    static int program(Gl gl, String fragment, String... samplers) {
        int p = gl.program(VERTEX, fragment, "aPos");
        gl.glUseProgram(p);
        for (int i = 0; i < samplers.length; i++) {
            gl.glUniform1i(gl.glGetUniformLocation(p, samplers[i]), i);
        }
        gl.glUseProgram(0);
        return p;
    }

    void draw(Gl gl) {
        if (buffer == 0) {
            buffer = gl.glGenBuffer();
            gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
            gl.glBufferData(Gl.GL_ARRAY_BUFFER, quad, Gl.GL_STATIC_DRAW);
            Gl3 gl3 = gl.gl3();
            vertexArray = gl3 != null ? gl3.glGenVertexArray() : 0;
        }
        Gl3 gl3 = gl.gl3();
        if (gl3 != null) {
            gl3.glBindVertexArray(vertexArray);
        }
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
        gl.glEnableVertexAttribArray(0);
        gl.glVertexAttribPointer(0, 4, Gl.GL_FLOAT, false, 16, 0);
        gl.glDrawArrays(Gl.GL_TRIANGLE_STRIP, 0, 4);
        gl.glDisableVertexAttribArray(0);
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, 0);
        if (gl3 != null) {
            gl3.glBindVertexArray(0);
        }
    }

    @Override
    public void forget() {
        buffer = 0;
        vertexArray = 0;
    }

    @Override
    public void dispose(Gl gl) {
        if (buffer != 0) {
            gl.glDeleteBuffer(buffer);
            if (vertexArray != 0 && gl.gl3() != null) {
                gl.gl3().glDeleteVertexArray(vertexArray);
            }
        }
        forget();
    }
}
