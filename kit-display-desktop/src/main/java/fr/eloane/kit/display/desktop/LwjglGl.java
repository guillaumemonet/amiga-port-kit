package fr.eloane.kit.display.desktop;

import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import org.lwjgl.opengl.ARBFramebufferObject;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GLCapabilities;

/**
 * {@link fr.eloane.kit.display.Gl} sur OpenGL 2.1 (LWJGL), et {@link Gl3} quand le contexte est en
 * OpenGL 3.3 Core. Les framebuffers viennent d'OpenGL 3.0, de l'extension ARB ou, sur les plus
 * vieux pilotes, de l'extension EXT.
 */
final class LwjglGl implements Gl3 {

    private enum Fbo { CORE, ARB, EXT, NONE }

    private final Fbo fbo;
    private final boolean core;

    /** @param core le contexte est en OpenGL 3.3 Core */
    LwjglGl(GLCapabilities caps, boolean core) {
        fbo = caps.OpenGL30 ? Fbo.CORE : caps.GL_ARB_framebuffer_object ? Fbo.ARB
                : caps.GL_EXT_framebuffer_object ? Fbo.EXT : Fbo.NONE;
        this.core = core;
    }

    @Override
    public Gl3 gl3() {
        return core ? this : null;
    }

    /** Le pilote sait dessiner dans une image hors écran (nécessaire aux jeux en 3D). */
    boolean framebuffers() {
        return fbo != Fbo.NONE;
    }

    @Override
    public boolean es() {
        return false;
    }

    @Override
    public void glViewport(int x, int y, int width, int height) {
        GL11.glViewport(x, y, width, height);
    }

    @Override
    public void glScissor(int x, int y, int width, int height) {
        GL11.glScissor(x, y, width, height);
    }

    @Override
    public void glClearColor(float r, float g, float b, float a) {
        GL11.glClearColor(r, g, b, a);
    }

    @Override
    public void glClearDepth(float depth) {
        GL11.glClearDepth(depth);
    }

    @Override
    public void glClear(int mask) {
        GL11.glClear(mask);
    }

    @Override
    public void glEnable(int cap) {
        GL11.glEnable(cap);
    }

    @Override
    public void glDisable(int cap) {
        GL11.glDisable(cap);
    }

    @Override
    public void glBlendFunc(int sfactor, int dfactor) {
        GL11.glBlendFunc(sfactor, dfactor);
    }

    @Override
    public void glDepthFunc(int func) {
        GL11.glDepthFunc(func);
    }

    @Override
    public void glDepthMask(boolean flag) {
        GL11.glDepthMask(flag);
    }

    @Override
    public void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        GL11.glColorMask(r, g, b, a);
    }

    @Override
    public void glCullFace(int mode) {
        GL11.glCullFace(mode);
    }

    @Override
    public void glFrontFace(int mode) {
        GL11.glFrontFace(mode);
    }

    @Override
    public void glLineWidth(float width) {
        GL11.glLineWidth(width);
    }

    @Override
    public int glGetError() {
        return GL11.glGetError();
    }

    @Override
    public int glGetInteger(int pname) {
        return GL11.glGetInteger(pname);
    }

    @Override
    public int glGenTexture() {
        return GL11.glGenTextures();
    }

    @Override
    public void glDeleteTexture(int texture) {
        GL11.glDeleteTextures(texture);
    }

    @Override
    public void glActiveTexture(int unit) {
        GL13.glActiveTexture(unit);
    }

    @Override
    public void glBindTexture(int target, int texture) {
        GL11.glBindTexture(target, texture);
    }

    @Override
    public void glTexParameteri(int target, int pname, int param) {
        GL11.glTexParameteri(target, pname, param);
    }

    @Override
    public void glPixelStorei(int pname, int param) {
        GL11.glPixelStorei(pname, param);
    }

    @Override
    public void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
            int format, int type, ByteBuffer pixels) {
        // GL_RGBA comme format interne vaut RGBA8 sur desktop
        GL11.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels);
    }

    @Override
    public void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        GL11.glReadPixels(x, y, width, height, format, type, pixels);
    }

    @Override
    public void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
            ByteBuffer pixels) {
        GL11.glTexSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    @Override
    public void glGenerateMipmap(int target) {
        switch (fbo) {
            case CORE -> GL30.glGenerateMipmap(target);
            case ARB -> ARBFramebufferObject.glGenerateMipmap(target);
            case EXT -> EXTFramebufferObject.glGenerateMipmapEXT(target);
            default -> throw new UnsupportedOperationException("glGenerateMipmap");
        }
    }

    @Override
    public int glGenBuffer() {
        return GL15.glGenBuffers();
    }

    @Override
    public void glDeleteBuffer(int buffer) {
        GL15.glDeleteBuffers(buffer);
    }

    @Override
    public void glBindBuffer(int target, int buffer) {
        GL15.glBindBuffer(target, buffer);
    }

    @Override
    public void glBufferData(int target, ByteBuffer data, int usage) {
        GL15.glBufferData(target, data, usage);
    }

    @Override
    public void glBufferData(int target, FloatBuffer data, int usage) {
        GL15.glBufferData(target, data, usage);
    }

    @Override
    public void glBufferData(int target, ShortBuffer data, int usage) {
        GL15.glBufferData(target, data, usage);
    }

    @Override
    public void glBufferSubData(int target, long offset, FloatBuffer data) {
        GL15.glBufferSubData(target, offset, data);
    }

    @Override
    public int glCreateShader(int type) {
        return GL20.glCreateShader(type);
    }

    @Override
    public void glShaderSource(int shader, String source) {
        GL20.glShaderSource(shader, source);
    }

    @Override
    public void glCompileShader(int shader) {
        GL20.glCompileShader(shader);
    }

    @Override
    public int glGetShaderi(int shader, int pname) {
        return GL20.glGetShaderi(shader, pname);
    }

    @Override
    public String glGetShaderInfoLog(int shader) {
        return GL20.glGetShaderInfoLog(shader);
    }

    @Override
    public void glDeleteShader(int shader) {
        GL20.glDeleteShader(shader);
    }

    @Override
    public int glCreateProgram() {
        return GL20.glCreateProgram();
    }

    @Override
    public void glAttachShader(int program, int shader) {
        GL20.glAttachShader(program, shader);
    }

    @Override
    public void glBindAttribLocation(int program, int index, String name) {
        GL20.glBindAttribLocation(program, index, name);
    }

    @Override
    public void glLinkProgram(int program) {
        GL20.glLinkProgram(program);
    }

    @Override
    public int glGetProgrami(int program, int pname) {
        return GL20.glGetProgrami(program, pname);
    }

    @Override
    public String glGetProgramInfoLog(int program) {
        return GL20.glGetProgramInfoLog(program);
    }

    @Override
    public void glUseProgram(int program) {
        GL20.glUseProgram(program);
    }

    @Override
    public void glDeleteProgram(int program) {
        GL20.glDeleteProgram(program);
    }

    @Override
    public int glGetUniformLocation(int program, String name) {
        return GL20.glGetUniformLocation(program, name);
    }

    @Override
    public int glGetAttribLocation(int program, String name) {
        return GL20.glGetAttribLocation(program, name);
    }

    @Override
    public void glUniform1i(int location, int x) {
        GL20.glUniform1i(location, x);
    }

    @Override
    public void glUniform1f(int location, float x) {
        GL20.glUniform1f(location, x);
    }

    @Override
    public void glUniform2f(int location, float x, float y) {
        GL20.glUniform2f(location, x, y);
    }

    @Override
    public void glUniform3f(int location, float x, float y, float z) {
        GL20.glUniform3f(location, x, y, z);
    }

    @Override
    public void glUniform4f(int location, float x, float y, float z, float w) {
        GL20.glUniform4f(location, x, y, z, w);
    }

    @Override
    public void glUniformMatrix4fv(int location, float[] matrix) {
        GL20.glUniformMatrix4fv(location, false, matrix);
    }

    @Override
    public void glEnableVertexAttribArray(int index) {
        GL20.glEnableVertexAttribArray(index);
    }

    @Override
    public void glDisableVertexAttribArray(int index) {
        GL20.glDisableVertexAttribArray(index);
    }

    @Override
    public void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        GL20.glVertexAttribPointer(index, size, type, normalized, stride, offset);
    }

    @Override
    public void glVertexAttrib4f(int index, float x, float y, float z, float w) {
        GL20.glVertexAttrib4f(index, x, y, z, w);
    }

    @Override
    public void glDrawArrays(int mode, int first, int count) {
        GL11.glDrawArrays(mode, first, count);
    }

    @Override
    public void glDrawElements(int mode, int count, int type, long offset) {
        GL11.glDrawElements(mode, count, type, offset);
    }

    @Override
    public int glGenFramebuffer() {
        return switch (fbo) {
            case CORE -> GL30.glGenFramebuffers();
            case ARB -> ARBFramebufferObject.glGenFramebuffers();
            case EXT -> EXTFramebufferObject.glGenFramebuffersEXT();
            default -> throw new UnsupportedOperationException("no framebuffer objects");
        };
    }

    @Override
    public void glDeleteFramebuffer(int framebuffer) {
        switch (fbo) {
            case CORE -> GL30.glDeleteFramebuffers(framebuffer);
            case ARB -> ARBFramebufferObject.glDeleteFramebuffers(framebuffer);
            case EXT -> EXTFramebufferObject.glDeleteFramebuffersEXT(framebuffer);
            default -> { }
        }
    }

    @Override
    public void glBindFramebuffer(int target, int framebuffer) {
        switch (fbo) {
            case CORE -> GL30.glBindFramebuffer(target, framebuffer);
            case ARB -> ARBFramebufferObject.glBindFramebuffer(target, framebuffer);
            case EXT -> EXTFramebufferObject.glBindFramebufferEXT(target, framebuffer);
            default -> { }
        }
    }

    @Override
    public void glFramebufferTexture2D(int target, int attachment, int textarget, int texture, int level) {
        switch (fbo) {
            case CORE -> GL30.glFramebufferTexture2D(target, attachment, textarget, texture, level);
            case ARB -> ARBFramebufferObject.glFramebufferTexture2D(target, attachment, textarget, texture, level);
            case EXT -> EXTFramebufferObject.glFramebufferTexture2DEXT(target, attachment, textarget, texture, level);
            default -> { }
        }
    }

    @Override
    public int glCheckFramebufferStatus(int target) {
        return switch (fbo) {
            case CORE -> GL30.glCheckFramebufferStatus(target);
            case ARB -> ARBFramebufferObject.glCheckFramebufferStatus(target);
            case EXT -> EXTFramebufferObject.glCheckFramebufferStatusEXT(target);
            default -> 0;
        };
    }

    @Override
    public int glGenRenderbuffer() {
        return switch (fbo) {
            case CORE -> GL30.glGenRenderbuffers();
            case ARB -> ARBFramebufferObject.glGenRenderbuffers();
            case EXT -> EXTFramebufferObject.glGenRenderbuffersEXT();
            default -> throw new UnsupportedOperationException("no framebuffer objects");
        };
    }

    @Override
    public void glDeleteRenderbuffer(int renderbuffer) {
        switch (fbo) {
            case CORE -> GL30.glDeleteRenderbuffers(renderbuffer);
            case ARB -> ARBFramebufferObject.glDeleteRenderbuffers(renderbuffer);
            case EXT -> EXTFramebufferObject.glDeleteRenderbuffersEXT(renderbuffer);
            default -> { }
        }
    }

    @Override
    public void glBindRenderbuffer(int target, int renderbuffer) {
        switch (fbo) {
            case CORE -> GL30.glBindRenderbuffer(target, renderbuffer);
            case ARB -> ARBFramebufferObject.glBindRenderbuffer(target, renderbuffer);
            case EXT -> EXTFramebufferObject.glBindRenderbufferEXT(target, renderbuffer);
            default -> { }
        }
    }

    @Override
    public void glRenderbufferStorage(int target, int internalFormat, int width, int height) {
        switch (fbo) {
            case CORE -> GL30.glRenderbufferStorage(target, internalFormat, width, height);
            case ARB -> ARBFramebufferObject.glRenderbufferStorage(target, internalFormat, width, height);
            case EXT -> EXTFramebufferObject.glRenderbufferStorageEXT(target, internalFormat, width, height);
            default -> { }
        }
    }

    @Override
    public void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        switch (fbo) {
            case CORE -> GL30.glFramebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
            case ARB -> ARBFramebufferObject.glFramebufferRenderbuffer(target, attachment, renderbufferTarget,
                    renderbuffer);
            case EXT -> EXTFramebufferObject.glFramebufferRenderbufferEXT(target, attachment, renderbufferTarget,
                    renderbuffer);
            default -> { }
        }
    }

    // ------------------------------------------------------------------ OpenGL 3.3 Core

    @Override
    public int glGenVertexArray() {
        return GL30.glGenVertexArrays();
    }

    @Override
    public void glDeleteVertexArray(int array) {
        GL30.glDeleteVertexArrays(array);
    }

    @Override
    public void glBindVertexArray(int array) {
        GL30.glBindVertexArray(array);
    }

    @Override
    public void glVertexAttribDivisor(int index, int divisor) {
        GL33.glVertexAttribDivisor(index, divisor);
    }

    @Override
    public void glDrawArraysInstanced(int mode, int first, int count, int instances) {
        GL31.glDrawArraysInstanced(mode, first, count, instances);
    }

    @Override
    public void glDrawElementsInstanced(int mode, int count, int type, long offset, int instances) {
        GL31.glDrawElementsInstanced(mode, count, type, offset, instances);
    }

    @Override
    public void glBufferData(int target, long size, int usage) {
        GL15.glBufferData(target, size, usage);
    }

    @Override
    public void glBufferSubData(int target, long offset, ByteBuffer data) {
        GL15.glBufferSubData(target, offset, data);
    }
}
