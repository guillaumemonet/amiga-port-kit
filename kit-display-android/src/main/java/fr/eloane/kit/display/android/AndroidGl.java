package fr.eloane.kit.display.android;

import android.opengl.GLES20;
import android.opengl.GLES30;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** {@link fr.eloane.kit.display.Gl} sur OpenGL ES 2.0 (Android), et {@link Gl3} quand le contexte est en ES 3.0. */
final class AndroidGl implements Gl3 {

    private final int[] one = new int[1];
    private final boolean es3;

    /** @param es3 le contexte est en OpenGL ES 3.0 */
    AndroidGl(boolean es3) {
        this.es3 = es3;
    }

    @Override
    public Gl3 gl3() {
        return es3 ? this : null;
    }

    @Override
    public boolean es() {
        return true;
    }

    @Override
    public void glViewport(int x, int y, int width, int height) {
        GLES20.glViewport(x, y, width, height);
    }

    @Override
    public void glScissor(int x, int y, int width, int height) {
        GLES20.glScissor(x, y, width, height);
    }

    @Override
    public void glClearColor(float r, float g, float b, float a) {
        GLES20.glClearColor(r, g, b, a);
    }

    @Override
    public void glClearDepth(float depth) {
        GLES20.glClearDepthf(depth);
    }

    @Override
    public void glClear(int mask) {
        GLES20.glClear(mask);
    }

    @Override
    public void glEnable(int cap) {
        GLES20.glEnable(cap);
    }

    @Override
    public void glDisable(int cap) {
        GLES20.glDisable(cap);
    }

    @Override
    public void glBlendFunc(int sfactor, int dfactor) {
        GLES20.glBlendFunc(sfactor, dfactor);
    }

    @Override
    public void glDepthFunc(int func) {
        GLES20.glDepthFunc(func);
    }

    @Override
    public void glDepthMask(boolean flag) {
        GLES20.glDepthMask(flag);
    }

    @Override
    public void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        GLES20.glColorMask(r, g, b, a);
    }

    @Override
    public void glCullFace(int mode) {
        GLES20.glCullFace(mode);
    }

    @Override
    public void glFrontFace(int mode) {
        GLES20.glFrontFace(mode);
    }

    @Override
    public void glLineWidth(float width) {
        GLES20.glLineWidth(width);
    }

    @Override
    public int glGetError() {
        return GLES20.glGetError();
    }

    @Override
    public int glGetInteger(int pname) {
        GLES20.glGetIntegerv(pname, one, 0);
        return one[0];
    }

    @Override
    public int glGenTexture() {
        GLES20.glGenTextures(1, one, 0);
        return one[0];
    }

    @Override
    public void glDeleteTexture(int texture) {
        one[0] = texture;
        GLES20.glDeleteTextures(1, one, 0);
    }

    @Override
    public void glActiveTexture(int unit) {
        GLES20.glActiveTexture(unit);
    }

    @Override
    public void glBindTexture(int target, int texture) {
        GLES20.glBindTexture(target, texture);
    }

    @Override
    public void glTexParameteri(int target, int pname, int param) {
        GLES20.glTexParameteri(target, pname, param);
    }

    @Override
    public void glPixelStorei(int pname, int param) {
        GLES20.glPixelStorei(pname, param);
    }

    @Override
    public void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
            int format, int type, ByteBuffer pixels) {
        GLES20.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
    }

    @Override
    public void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        GLES20.glReadPixels(x, y, width, height, format, type, pixels);
    }

    @Override
    public void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
            ByteBuffer pixels) {
        GLES20.glTexSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    @Override
    public void glGenerateMipmap(int target) {
        GLES20.glGenerateMipmap(target);
    }

    @Override
    public int glGenBuffer() {
        GLES20.glGenBuffers(1, one, 0);
        return one[0];
    }

    @Override
    public void glDeleteBuffer(int buffer) {
        one[0] = buffer;
        GLES20.glDeleteBuffers(1, one, 0);
    }

    @Override
    public void glBindBuffer(int target, int buffer) {
        GLES20.glBindBuffer(target, buffer);
    }

    @Override
    public void glBufferData(int target, ByteBuffer data, int usage) {
        GLES20.glBufferData(target, data.remaining(), data, usage);
    }

    @Override
    public void glBufferData(int target, FloatBuffer data, int usage) {
        GLES20.glBufferData(target, data.remaining() * 4, data, usage);
    }

    @Override
    public void glBufferData(int target, ShortBuffer data, int usage) {
        GLES20.glBufferData(target, data.remaining() * 2, data, usage);
    }

    @Override
    public void glBufferSubData(int target, long offset, FloatBuffer data) {
        GLES20.glBufferSubData(target, (int) offset, data.remaining() * 4, data);
    }

    @Override
    public int glCreateShader(int type) {
        return GLES20.glCreateShader(type);
    }

    @Override
    public void glShaderSource(int shader, String source) {
        GLES20.glShaderSource(shader, source);
    }

    @Override
    public void glCompileShader(int shader) {
        GLES20.glCompileShader(shader);
    }

    @Override
    public int glGetShaderi(int shader, int pname) {
        GLES20.glGetShaderiv(shader, pname, one, 0);
        return one[0];
    }

    @Override
    public String glGetShaderInfoLog(int shader) {
        return GLES20.glGetShaderInfoLog(shader);
    }

    @Override
    public void glDeleteShader(int shader) {
        GLES20.glDeleteShader(shader);
    }

    @Override
    public int glCreateProgram() {
        return GLES20.glCreateProgram();
    }

    @Override
    public void glAttachShader(int program, int shader) {
        GLES20.glAttachShader(program, shader);
    }

    @Override
    public void glBindAttribLocation(int program, int index, String name) {
        GLES20.glBindAttribLocation(program, index, name);
    }

    @Override
    public void glLinkProgram(int program) {
        GLES20.glLinkProgram(program);
    }

    @Override
    public int glGetProgrami(int program, int pname) {
        GLES20.glGetProgramiv(program, pname, one, 0);
        return one[0];
    }

    @Override
    public String glGetProgramInfoLog(int program) {
        return GLES20.glGetProgramInfoLog(program);
    }

    @Override
    public void glUseProgram(int program) {
        GLES20.glUseProgram(program);
    }

    @Override
    public void glDeleteProgram(int program) {
        GLES20.glDeleteProgram(program);
    }

    @Override
    public int glGetUniformLocation(int program, String name) {
        return GLES20.glGetUniformLocation(program, name);
    }

    @Override
    public int glGetAttribLocation(int program, String name) {
        return GLES20.glGetAttribLocation(program, name);
    }

    @Override
    public void glUniform1i(int location, int x) {
        GLES20.glUniform1i(location, x);
    }

    @Override
    public void glUniform1f(int location, float x) {
        GLES20.glUniform1f(location, x);
    }

    @Override
    public void glUniform2f(int location, float x, float y) {
        GLES20.glUniform2f(location, x, y);
    }

    @Override
    public void glUniform3f(int location, float x, float y, float z) {
        GLES20.glUniform3f(location, x, y, z);
    }

    @Override
    public void glUniform4f(int location, float x, float y, float z, float w) {
        GLES20.glUniform4f(location, x, y, z, w);
    }

    @Override
    public void glUniformMatrix4fv(int location, float[] matrix) {
        GLES20.glUniformMatrix4fv(location, 1, false, matrix, 0);
    }

    @Override
    public void glEnableVertexAttribArray(int index) {
        GLES20.glEnableVertexAttribArray(index);
    }

    @Override
    public void glDisableVertexAttribArray(int index) {
        GLES20.glDisableVertexAttribArray(index);
    }

    @Override
    public void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        GLES20.glVertexAttribPointer(index, size, type, normalized, stride, (int) offset);
    }

    @Override
    public void glVertexAttrib4f(int index, float x, float y, float z, float w) {
        GLES20.glVertexAttrib4f(index, x, y, z, w);
    }

    @Override
    public void glDrawArrays(int mode, int first, int count) {
        GLES20.glDrawArrays(mode, first, count);
    }

    @Override
    public void glDrawElements(int mode, int count, int type, long offset) {
        GLES20.glDrawElements(mode, count, type, (int) offset);
    }

    @Override
    public int glGenFramebuffer() {
        GLES20.glGenFramebuffers(1, one, 0);
        return one[0];
    }

    @Override
    public void glDeleteFramebuffer(int framebuffer) {
        one[0] = framebuffer;
        GLES20.glDeleteFramebuffers(1, one, 0);
    }

    @Override
    public void glBindFramebuffer(int target, int framebuffer) {
        GLES20.glBindFramebuffer(target, framebuffer);
    }

    @Override
    public void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        GLES20.glFramebufferTexture2D(target, attachment, textarget, texture, level);
    }

    @Override
    public int glCheckFramebufferStatus(int target) {
        return GLES20.glCheckFramebufferStatus(target);
    }

    @Override
    public int glGenRenderbuffer() {
        GLES20.glGenRenderbuffers(1, one, 0);
        return one[0];
    }

    @Override
    public void glDeleteRenderbuffer(int renderbuffer) {
        one[0] = renderbuffer;
        GLES20.glDeleteRenderbuffers(1, one, 0);
    }

    @Override
    public void glBindRenderbuffer(int target, int renderbuffer) {
        GLES20.glBindRenderbuffer(target, renderbuffer);
    }

    @Override
    public void glRenderbufferStorage(int target, int internalFormat, int width, int height) {
        GLES20.glRenderbufferStorage(target, internalFormat, width, height);
    }

    @Override
    public void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        GLES20.glFramebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
    }

    // ------------------------------------------------------------------ OpenGL ES 3.0

    @Override
    public int glGenVertexArray() {
        GLES30.glGenVertexArrays(1, one, 0);
        return one[0];
    }

    @Override
    public void glDeleteVertexArray(int array) {
        one[0] = array;
        GLES30.glDeleteVertexArrays(1, one, 0);
    }

    @Override
    public void glBindVertexArray(int array) {
        GLES30.glBindVertexArray(array);
    }

    @Override
    public void glVertexAttribDivisor(int index, int divisor) {
        GLES30.glVertexAttribDivisor(index, divisor);
    }

    @Override
    public void glDrawArraysInstanced(int mode, int first, int count, int instances) {
        GLES30.glDrawArraysInstanced(mode, first, count, instances);
    }

    @Override
    public void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances) {
        GLES30.glDrawElementsInstanced(mode, count, type, (int) offset, instances);
    }

    @Override
    public void glBufferData(int target, long size, int usage) {
        GLES20.glBufferData(target, (int) size, null, usage);
    }

    @Override
    public void glBufferSubData(int target, long offset, ByteBuffer data) {
        GLES20.glBufferSubData(target, (int) offset, data.remaining(), data);
    }
}
