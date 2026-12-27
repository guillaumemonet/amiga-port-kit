package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Un OpenGL qui ne dessine rien et compte les appels, en profil 2 ou 3. */
final class FakeGl {

    final Map<String, Integer> calls = new HashMap<>();
    final Gl gl;
    private int ids;

    FakeGl(boolean gl3) {
        Class<?> type = gl3 ? Gl3.class : Gl.class;
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            calls.merge(name, 1, Integer::sum);
            if (name.equals("gl3")) {
                return gl3 ? proxy : null;
            }
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            if (name.startsWith("glGen") || name.equals("glCreateShader") || name.equals("glCreateProgram")) {
                return ++ids;
            }
            if (name.equals("glGetShaderi") || name.equals("glGetProgrami")) {
                return 1;
            }
            if (name.equals("glCheckFramebufferStatus")) {
                return Gl.GL_FRAMEBUFFER_COMPLETE;
            }
            Class<?> r = method.getReturnType();
            return r == boolean.class ? Boolean.FALSE : r == int.class ? 0 : null;
        };
        gl = (Gl) Proxy.newProxyInstance(Gl.class.getClassLoader(), new Class<?>[] {type}, handler);
    }

    int count(String name) {
        return calls.getOrDefault(name, 0);
    }
}
