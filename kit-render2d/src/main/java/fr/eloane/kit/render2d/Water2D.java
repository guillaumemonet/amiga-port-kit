package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;

/**
 * De l'eau modernisée, posée sur une image déjà dessinée : reflet de ce qui est au-dessus de la
 * surface, ondulation, reflets de lumière au fond (caustiques) et liseré brillant sur la surface.
 * Seuls les pixels que le jeu marque comme liquide ({@link #mask}) et qui sont dans une étendue
 * déclarée ({@link #surface}) changent : le décor, les personnages et les collisions restent ceux
 * du jeu. Pour une image : {@link #clearSurfaces()}, des {@link #surface}, {@link #mask},
 * {@link #time}, {@link #beginScene} et le dessin de l'image, puis {@link #draw} dans l'image de
 * destination liée (viewport posé).
 */
public final class Water2D implements GlResource {

    /** Les étendues de liquide d'une image, au plus. */
    public static final int MAX_SURFACES = 8;

    private static final String FRAGMENT = """
            uniform sampler2D uScene;
            uniform sampler2D uMask;
            uniform vec2 uSize;
            uniform float uTime;
            uniform vec4 uSurface[8];
            uniform int uCount;
            varying vec2 vUv;
            float liquid(vec2 p) {
                return texture2D(uMask, (p + 0.5) / uSize).r;
            }
            vec3 scene(vec2 p) {
                return texture2D(uScene, vec2((p.x + 0.5) / uSize.x, 1.0 - (p.y + 0.5) / uSize.y)).rgb;
            }
            void main() {
                vec2 p = vec2(floor(vUv.x * uSize.x), floor((1.0 - vUv.y) * uSize.y));
                vec3 c = scene(p);
                float top = -1.0;
                if (liquid(p) > 0.001) {
                    for (int i = 0; i < 8; i++) {
                        if (i < uCount) {
                            vec4 s = uSurface[i];
                            if (p.x >= s.x && p.x <= s.z && p.y >= s.y && p.y <= s.w) {
                                top = s.y;
                            }
                        }
                    }
                }
                if (top < 0.0) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }
                // étendues empilées : tant que le liquide continue au-dessus dans une autre étendue,
                // la vraie surface est plus haut ; pas de raccord entre elles
                for (int n = 0; n < 8; n++) {
                    vec2 above = vec2(p.x, top - 1.0);
                    if (above.y < 0.0 || liquid(above) <= 0.001) {
                        break;
                    }
                    float up = top;
                    for (int i = 0; i < 8; i++) {
                        if (i < uCount) {
                            vec4 s = uSurface[i];
                            if (above.x >= s.x && above.x <= s.z && above.y >= s.y && above.y <= s.w) {
                                up = min(up, s.y);
                            }
                        }
                    }
                    if (up >= top) {
                        break;
                    }
                    top = up;
                }
                float d = p.y - top;
                float wave = sin(p.y * 0.45 + uTime * 3.0) + 0.5 * sin(p.x * 0.05 + uTime * 1.7);
                vec2 q = vec2(floor(p.x + wave * 0.9 + 0.5), p.y);
                vec3 col = liquid(q) > 0.001 ? scene(q) : c;
                float ripple = 1.2 * sin(p.x * 0.18 + uTime * 2.4) + 0.8 * sin(d * 0.7 - uTime * 3.1);
                vec2 r = vec2(clamp(floor(p.x + ripple + 0.5), 0.0, uSize.x - 1.0), top - d - 1.0);
                float reach = 28.0;
                if (d < reach && r.y >= 0.0) {
                    col = mix(col, scene(r), 0.3 * (1.0 - d / reach));
                }
                float k = sin(p.x * 0.19 + uTime * 1.3 + sin(p.y * 0.11 + uTime))
                        * sin(p.y * 0.23 - uTime * 1.1 + p.x * 0.04);
                col += vec3(0.10, 0.13, 0.15) * pow(max(k, 0.0), 3.0) * clamp(1.0 - d / 80.0, 0.3, 1.0);
                if (d < 1.0) {
                    col = mix(col, vec3(1.0), 0.3 + 0.2 * sin(p.x * 0.35 + uTime * 4.0));
                }
                gl_FragColor = vec4(min(col, vec3(1.0)), 1.0);
            }
            """;

    private final int width;
    private final int height;
    private final ColorTarget scene;
    private final Texture mask;
    private final FullScreenQuad quad = new FullScreenQuad();
    private final float[] surfaces = new float[MAX_SURFACES * 4];
    private int count;
    private float time;
    private int program;
    private final int[] uSurface = new int[MAX_SURFACES];
    private int uCount;
    private int uTime;

    public Water2D(int width, int height) {
        this.width = width;
        this.height = height;
        scene = new ColorTarget(width, height, false);
        mask = Texture.single(width, height);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Enlève les étendues de l'image précédente. */
    public void clearSurfaces() {
        count = 0;
    }

    /**
     * Une étendue de liquide, en pixels de l'image (y vers le bas), {@code top} à la surface ; au-delà
     * de {@link #MAX_SURFACES}, les suivantes sont ignorées.
     */
    public void surface(int left, int top, int right, int bottom) {
        if (count == MAX_SURFACES) {
            return;
        }
        int o = count++ * 4;
        surfaces[o] = left;
        surfaces[o + 1] = top;
        surfaces[o + 2] = right;
        surfaces[o + 3] = bottom;
    }

    public int surfaces() {
        return count;
    }

    /** Les pixels de liquide : un octet par pixel, ligne par ligne depuis le haut, non nul = liquide. */
    public void mask(byte[] pixels) {
        mask.set(pixels, 0);
    }

    /** Le temps de l'animation, en secondes. */
    public void time(float seconds) {
        time = seconds;
    }

    /** Lie l'image où dessiner la scène, de la taille de l'eau, effacée en noir. */
    public void beginScene(Gl gl) {
        scene.bind(gl);
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT);
    }

    /** Dessine la scène avec son eau dans l'image liée, sur tout le viewport posé. */
    public void draw(Gl gl) {
        if (program == 0) {
            program = FullScreenQuad.program(gl, FRAGMENT, "uScene", "uMask");
            for (int i = 0; i < MAX_SURFACES; i++) {
                uSurface[i] = gl.glGetUniformLocation(program, "uSurface[" + i + "]");
            }
            uCount = gl.glGetUniformLocation(program, "uCount");
            uTime = gl.glGetUniformLocation(program, "uTime");
            gl.glUseProgram(program);
            gl.glUniform2f(gl.glGetUniformLocation(program, "uSize"), width, height);
            gl.glUseProgram(0);
        }
        gl.glDisable(Gl.GL_BLEND);
        gl.glUseProgram(program);
        for (int i = 0; i < count; i++) {
            gl.glUniform4f(uSurface[i], surfaces[i * 4], surfaces[i * 4 + 1], surfaces[i * 4 + 2], surfaces[i * 4 + 3]);
        }
        gl.glUniform1i(uCount, count);
        gl.glUniform1f(uTime, time);
        scene.bindTexture(gl, 0);
        mask.bind(gl, 1);
        quad.draw(gl);
        gl.glUseProgram(0);
        gl.glActiveTexture(Gl.GL_TEXTURE1);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
        gl.glActiveTexture(Gl.GL_TEXTURE0);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
    }

    @Override
    public void forget() {
        program = 0;
        scene.forget();
        mask.forget();
        quad.forget();
    }

    @Override
    public void dispose(Gl gl) {
        if (program != 0) {
            gl.glDeleteProgram(program);
        }
        scene.dispose(gl);
        mask.dispose(gl);
        quad.dispose(gl);
        forget();
    }
}
