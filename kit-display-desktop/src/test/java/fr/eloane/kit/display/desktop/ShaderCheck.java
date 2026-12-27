package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.Shaders;
import org.lwjgl.opengl.GL;

/**
 * Compile chaque rendu de l'image ({@link Shaders}) dans les deux profils d'OpenGL, sur la carte
 * graphique de la machine, dans une fenêtre cachée. {@code ./gradlew :kit-display-desktop:shaderCheck}
 */
public final class ShaderCheck {

    private ShaderCheck() {
    }

    public static void main(String[] args) {
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit");
        }
        int failures = 0;
        for (GlProfile profile : GlProfile.values()) {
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
            long window = glfwCreateWindow(64, 64, "shaders", 0, 0);
            if (window == 0) {
                System.out.println(profile + ": not available on this machine");
                continue;
            }
            glfwMakeContextCurrent(window);
            LwjglGl gl = new LwjglGl(GL.createCapabilities(), profile == GlProfile.GL3);
            for (DisplaySettings.Shader shader : DisplaySettings.Shader.values()) {
                try {
                    gl.glDeleteProgram(gl.program(Shaders.VERTEX, Shaders.fragment(shader), "aPos"));
                    System.out.println(profile + " " + shader + ": ok");
                } catch (IllegalStateException e) {
                    failures++;
                    System.out.println(profile + " " + shader + ": " + e.getMessage());
                }
            }
            glfwDestroyWindow(window);
        }
        glfwTerminate();
        if (failures > 0) {
            throw new IllegalStateException(failures + " shaders refused");
        }
    }
}
