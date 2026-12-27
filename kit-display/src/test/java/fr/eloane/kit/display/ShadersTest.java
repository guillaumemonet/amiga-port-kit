package fr.eloane.kit.display;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShadersTest {

    @Test
    void lesShadersDuProfilGl2GardentLeurEnTete() {
        assertEquals(Shaders.DESKTOP, Shaders.vertexHeader(false, GlProfile.GL2));
        assertEquals(Shaders.DESKTOP, Shaders.fragmentHeader(false, GlProfile.GL2));
        assertEquals(Shaders.ES, Shaders.vertexHeader(true, GlProfile.GL2));
        assertEquals(Shaders.ES, Shaders.fragmentHeader(true, GlProfile.GL2));
    }

    @Test
    void enGl3LesMotsDeGlsl120DeviennentCeuxDeGlsl3() {
        String vertex = Shaders.vertexHeader(false, GlProfile.GL3);
        assertTrue(vertex.startsWith("#version 330 core\n"));
        assertTrue(vertex.contains("#define attribute in\n") && vertex.contains("#define varying out\n"));
        String fragment = Shaders.fragmentHeader(true, GlProfile.GL3);
        assertTrue(fragment.startsWith("#version 300 es\n"));
        assertTrue(fragment.contains("#define varying in\n") && fragment.contains("#define texture2D texture\n"));
        assertTrue(fragment.contains("out vec4 kitFragColor;\n#define gl_FragColor kitFragColor\n"));
    }

    @Test
    void unGlSansProfil3RestEnGl2() {
        Gl gl = (Gl) java.lang.reflect.Proxy.newProxyInstance(Gl.class.getClassLoader(), new Class<?>[] {Gl.class},
                (proxy, method, args) -> method.isDefault()
                        ? java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args)
                        : method.getName().equals("es") ? Boolean.TRUE : null);
        assertEquals(GlProfile.GL2, gl.profile());
        assertEquals(Shaders.ES, gl.vertexHeader());
    }
}
