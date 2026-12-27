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
 *
 * <p>En plus : des ronds dans l'eau ({@link #ripple}, là où quelque chose traverse la surface), et
 * de l'air chaud qui tremble ({@link #heat}, au-dessus de la lave ou du sable au soleil), seulement
 * sur les pixels hors liquide que le jeu marque.
 */
public final class Water2D implements GlResource {

    /** Les étendues de liquide d'une image, au plus. */
    public static final int MAX_SURFACES = 8;

    /** Les ronds dans l'eau d'une image, au plus. */
    public static final int MAX_RIPPLES = 16;

    /** Durée de vie d'un rond, en secondes : plus vieux, il ne se voit plus. */
    public static final float RIPPLE_LIFE = 1.2f;

    private static final String FRAGMENT = """
            uniform sampler2D uScene;
            uniform sampler2D uMask;
            uniform vec2 uSize;
            uniform float uTime;
            uniform sampler2D uHeat;
            uniform vec4 uSurface[8];
            uniform int uCount;
            uniform vec3 uRipple[16];
            uniform int uRipples;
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
                    float h = texture2D(uHeat, (p + 0.5) / uSize).r;
                    if (h > 0.001) {
                        // air chaud : les lignes tremblent, plus près du sol
                        float s = sin(p.y * 0.7 - uTime * 5.0 + sin(p.x * 0.05 + uTime * 0.8));
                        vec2 q = vec2(clamp(floor(p.x + h * 1.8 * s + 0.5), 0.0, uSize.x - 1.0), p.y);
                        c = scene(q) * (1.0 + 0.05 * h * sin(p.y * 0.9 + uTime * 6.0));
                    }
                    gl_FragColor = vec4(min(c, vec3(1.0)), 1.0);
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
                // ronds dans l'eau : des anneaux aplatis qui s'élargissent et s'éteignent
                float rings = 0.0;
                for (int i = 0; i < 16; i++) {
                    if (i < uRipples) {
                        vec3 r = uRipple[i];
                        vec2 dd = p - r.xy;
                        dd.y *= 2.5;
                        float e = (length(dd) - 4.0 - r.z * 45.0) / 2.2;
                        rings += exp(-e * e) * clamp(1.0 - r.z / 1.2, 0.0, 1.0);
                    }
                }
                float wave = sin(p.y * 0.45 + uTime * 3.0) + 0.5 * sin(p.x * 0.05 + uTime * 1.7) + rings * 2.0;
                vec2 q = vec2(clamp(floor(p.x + wave * 0.9 + 0.5), 0.0, uSize.x - 1.0), p.y);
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
                col += vec3(0.18, 0.22, 0.26) * min(rings, 1.0);
                gl_FragColor = vec4(min(col, vec3(1.0)), 1.0);
            }
            """;

    private final int width;
    private final int height;
    private final ColorTarget scene;
    private final Texture mask;
    private final Texture heat;
    private final float[] ripples = new float[MAX_RIPPLES * 3];
    private int rippleCount;
    private final int[] uRipple = new int[MAX_RIPPLES];
    private int uRipples;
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
        heat = Texture.single(width, height);
        heat.set(new byte[width * height], 0);
    }

    /** Enlève les ronds de l'image précédente. */
    public void clearRipples() {
        rippleCount = 0;
    }

    /**
     * Un rond dans l'eau, centré en ({@code x}, {@code y}), en pixels de l'image, âgé de
     * {@code age} secondes ; au-delà de {@link #MAX_RIPPLES}, les suivants sont ignorés. Il ne
     * change que les pixels de liquide.
     */
    public void ripple(float x, float y, float age) {
        if (rippleCount == MAX_RIPPLES || age >= RIPPLE_LIFE) {
            return;
        }
        int o = rippleCount++ * 3;
        ripples[o] = x;
        ripples[o + 1] = y;
        ripples[o + 2] = age;
    }

    public int ripples() {
        return rippleCount;
    }

    /**
     * L'air chaud : un octet par pixel, ligne par ligne depuis le haut, sa force de 0 (rien) à 255 ;
     * il ne change que les pixels qui ne sont pas du liquide.
     */
    public void heat(byte[] pixels) {
        heat.set(pixels, 0);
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
            program = FullScreenQuad.program(gl, FRAGMENT, "uScene", "uMask", "uHeat");
            for (int i = 0; i < MAX_RIPPLES; i++) {
                uRipple[i] = gl.glGetUniformLocation(program, "uRipple[" + i + "]");
            }
            uRipples = gl.glGetUniformLocation(program, "uRipples");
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
        for (int i = 0; i < rippleCount; i++) {
            gl.glUniform3f(uRipple[i], ripples[i * 3], ripples[i * 3 + 1], ripples[i * 3 + 2]);
        }
        gl.glUniform1i(uRipples, rippleCount);
        gl.glUniform1f(uTime, time);
        scene.bindTexture(gl, 0);
        mask.bind(gl, 1);
        heat.bind(gl, 2);
        quad.draw(gl);
        gl.glUseProgram(0);
        gl.glActiveTexture(Gl.GL_TEXTURE2);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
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
        heat.forget();
        quad.forget();
    }

    @Override
    public void dispose(Gl gl) {
        if (program != 0) {
            gl.glDeleteProgram(program);
        }
        scene.dispose(gl);
        mask.dispose(gl);
        heat.dispose(gl);
        quad.dispose(gl);
        forget();
    }
}
