package fr.eloane.kit.render2d;

import fr.eloane.kit.display.Gl;
import fr.eloane.kit.display.Gl3;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Un éclairage 2D sur le GPU, posé sur une image déjà dessinée, à quatre niveaux que le joueur
 * choisit :
 * <ul>
 * <li>{@link Quality#OFF} : rien, l'image passe telle quelle (le mieux est alors de dessiner sans
 * l'éclairage ; {@link #finish} la recopie au pixel près) ;</li>
 * <li>{@link Quality#BASIC} : l'image multipliée par une ambiance et des lumières additives,
 * dessinées comme des sprites dans un tampon de lumière (nombre de lumières sans limite) ;</li>
 * <li>{@link Quality#ADVANCED} : en plus, du relief : des normales tirées de la luminosité de
 * l'image, la direction de la lumière tirée de la pente du tampon de lumière ;</li>
 * <li>{@link Quality#COMPLETE} : en plus, un halo (bloom) autour des parties les plus claires.</li>
 * </ul>
 * Les lignes du bas que {@link #litRows} laisse de côté (un panneau des scores) restent intactes.
 * Pour une image : {@link #clearLights()}, des {@link #light}, {@link #beginScene} puis le dessin
 * de l'image (dans un viewport de la taille de l'éclairage), puis {@link #finish}.
 */
public final class Lighting2D implements GlResource {

    /** Les niveaux d'éclairage, du plus léger au plus complet. */
    public enum Quality { OFF, BASIC, ADVANCED, COMPLETE }

    private static final String VERTEX = """
            attribute vec4 aPos;
            varying vec2 vUv;
            void main() {
                gl_Position = vec4(aPos.xy, 0.0, 1.0);
                vUv = aPos.zw;
            }
            """;

    /** L'image éclairée ; RELIEF et les lignes laissées de côté par des define et des uniforms. */
    private static final String COMPOSE = """
            uniform sampler2D uScene;
            uniform sampler2D uLight;
            uniform vec3 uAmbient;
            uniform vec2 uTexel;
            uniform float uLitBottom;
            uniform float uRelief;
            varying vec2 vUv;
            float luma(vec3 c) {
                return dot(c, vec3(0.299, 0.587, 0.114));
            }
            void main() {
                vec3 scene = texture2D(uScene, vUv).rgb;
                if (vUv.y < uLitBottom) {
                    gl_FragColor = vec4(scene, 1.0);
                    return;
                }
                vec3 light = texture2D(uLight, vUv).rgb;
            #ifdef RELIEF
                vec2 tx = vec2(uTexel.x, 0.0);
                vec2 ty = vec2(0.0, uTexel.y);
                float sx = luma(texture2D(uScene, vUv + tx).rgb) - luma(texture2D(uScene, vUv - tx).rgb);
                float sy = luma(texture2D(uScene, vUv + ty).rgb) - luma(texture2D(uScene, vUv - ty).rgb);
                vec3 n = normalize(vec3(-sx * uRelief, -sy * uRelief, 1.0));
                float lx = luma(texture2D(uLight, vUv + tx * 2.0).rgb) - luma(texture2D(uLight, vUv - tx * 2.0).rgb);
                float ly = luma(texture2D(uLight, vUv + ty * 2.0).rgb) - luma(texture2D(uLight, vUv - ty * 2.0).rgb);
                vec3 l = normalize(vec3(lx * 8.0, ly * 8.0, 1.0));
                light *= clamp(dot(n, l) / l.z, 0.0, 2.0);
            #endif
                gl_FragColor = vec4(min(scene * (uAmbient + light), vec3(1.0)), 1.0);
            }
            """;

    /** Les parties claires des lignes éclairées, à mi-résolution. */
    private static final String BRIGHT = """
            uniform sampler2D uScene;
            uniform float uThreshold;
            uniform float uLitBottom;
            varying vec2 vUv;
            void main() {
                if (vUv.y < uLitBottom) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                vec3 c = texture2D(uScene, vUv).rgb;
                float l = dot(c, vec3(0.299, 0.587, 0.114));
                gl_FragColor = vec4(c * smoothstep(uThreshold, 1.0, l), 1.0);
            }
            """;

    /** Un flou gaussien sur 9 points, dans une direction. */
    private static final String BLUR = """
            uniform sampler2D uScene;
            uniform vec2 uStep;
            varying vec2 vUv;
            void main() {
                vec3 c = texture2D(uScene, vUv).rgb * 0.2270270;
                c += texture2D(uScene, vUv + uStep * 1.3846154).rgb * 0.3162162;
                c += texture2D(uScene, vUv - uStep * 1.3846154).rgb * 0.3162162;
                c += texture2D(uScene, vUv + uStep * 3.2307692).rgb * 0.0702703;
                c += texture2D(uScene, vUv - uStep * 3.2307692).rgb * 0.0702703;
                gl_FragColor = vec4(c, 1.0);
            }
            """;

    /** L'image éclairée et son halo. */
    private static final String ADD = """
            uniform sampler2D uScene;
            uniform sampler2D uBloom;
            uniform float uStrength;
            uniform float uLitBottom;
            varying vec2 vUv;
            void main() {
                vec3 c = texture2D(uScene, vUv).rgb;
                if (vUv.y >= uLitBottom) {
                    c = min(c + texture2D(uBloom, vUv).rgb * uStrength, vec3(1.0));
                }
                gl_FragColor = vec4(c, 1.0);
            }
            """;

    private static final int GLOW = 64;

    private final int width;
    private final int height;
    private final ColorTarget scene;
    private final ColorTarget lightBuffer;
    private final ColorTarget lit;
    private final ColorTarget bloomA;
    private final ColorTarget bloomB;
    private final Texture glow;
    private final SpriteBatch batch = new SpriteBatch(4096);
    private final float[] matrix = new float[16];
    private final FloatBuffer quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private Quality quality = Quality.OFF;
    private float ambientR = 1;
    private float ambientG = 1;
    private float ambientB = 1;
    private int litRows;
    private float relief = 6;
    private float threshold = 0.7f;
    private float strength = 0.6f;
    private float[] lights = new float[64 * 4];
    private int[] colors = new int[64];
    private int lightCount;
    private int buffer;
    private int vertexArray;
    private int basic;
    private int advanced;
    private int bright;
    private int blur;
    private int add;

    public Lighting2D(int width, int height) {
        this.width = width;
        this.height = height;
        litRows = height;
        scene = new ColorTarget(width, height, false);
        lightBuffer = new ColorTarget(width, height, true);
        lit = new ColorTarget(width, height, false);
        bloomA = new ColorTarget(Math.max(1, width / 2), Math.max(1, height / 2), true);
        bloomB = new ColorTarget(Math.max(1, width / 2), Math.max(1, height / 2), true);
        glow = Texture.ofArgb(GLOW, GLOW, glowPixels()).smooth(true);
        Camera2D.pixels(matrix, width, height);
        quad.put(new float[] {-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1}).flip();
    }

    /** Une tache de lumière blanche, opaque au centre, qui s'éteint en douceur au bord. */
    private static int[] glowPixels() {
        int[] p = new int[GLOW * GLOW];
        for (int y = 0; y < GLOW; y++) {
            for (int x = 0; x < GLOW; x++) {
                double dx = (x + 0.5) / GLOW * 2 - 1;
                double dy = (y + 0.5) / GLOW * 2 - 1;
                double d = Math.min(1, Math.sqrt(dx * dx + dy * dy));
                double a = (1 - d) * (1 - d);
                p[y * GLOW + x] = (int) Math.round(a * 255) << 24 | 0xFFFFFF;
            }
        }
        return p;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Quality quality() {
        return quality;
    }

    public Lighting2D quality(Quality q) {
        quality = q;
        return this;
    }

    /** La lumière partout, avant celle des lumières : 1 garde l'image, moins l'assombrit. */
    public Lighting2D ambient(float r, float g, float b) {
        ambientR = r;
        ambientG = g;
        ambientB = b;
        return this;
    }

    /** Les lignes éclairées, depuis le haut ; celles du dessous restent telles quelles. */
    public Lighting2D litRows(int rows) {
        litRows = Math.max(0, Math.min(height, rows));
        return this;
    }

    /** La force du relief ({@link Quality#ADVANCED} et plus) : 0 pour une image plate. */
    public Lighting2D relief(float r) {
        relief = r;
        return this;
    }

    /** Le halo ({@link Quality#COMPLETE}) : à partir de quelle clarté (0 à 1), et sa force. */
    public Lighting2D bloom(float fromLuma, float force) {
        threshold = fromLuma;
        strength = force;
        return this;
    }

    /** Enlève les lumières de l'image précédente. */
    public void clearLights() {
        lightCount = 0;
    }

    /**
     * Une lumière de l'image, en pixels de l'image (y vers le bas).
     *
     * @param radius portée, en pixels
     * @param rgb    couleur et force ({@code 0xRRGGBB} : plus sombre, plus faible)
     */
    public void light(float x, float y, float radius, int rgb) {
        if (lightCount == colors.length) {
            lights = java.util.Arrays.copyOf(lights, lights.length * 2);
            colors = java.util.Arrays.copyOf(colors, colors.length * 2);
        }
        int o = lightCount * 4;
        lights[o] = x;
        lights[o + 1] = y;
        lights[o + 2] = radius;
        colors[lightCount++] = 0xFF000000 | rgb;
    }

    public int lights() {
        return lightCount;
    }

    /** Lie l'image où dessiner la scène, de la taille de l'éclairage, effacée en noir. */
    public void beginScene(Gl gl) {
        scene.bind(gl);
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT);
    }

    /**
     * Éclaire la scène et la pose dans {@code framebuffer} (0 pour l'écran), sur tout le viewport
     * donné, puis y laisse ce framebuffer lié.
     */
    public void finish(Gl gl, int framebuffer, int viewportWidth, int viewportHeight) {
        if (buffer == 0) {
            create(gl);
        }
        gl.glDisable(Gl.GL_BLEND);
        lightBuffer.bind(gl);
        gl.glClearColor(0, 0, 0, 1);
        gl.glClear(Gl.GL_COLOR_BUFFER_BIT);
        boolean off = quality == Quality.OFF;
        if (lightCount > 0 && !off) {
            batch.begin(gl, matrix);
            batch.blend(SpriteBatch.Blend.ADDITIVE);
            for (int i = 0; i < lightCount; i++) {
                float r = lights[i * 4 + 2];
                batch.draw(glow, lights[i * 4] - r, lights[i * 4 + 1] - r, 2 * r, 2 * r, 0, 0, 1, 1, colors[i]);
            }
            batch.end();
        }
        float litBottom = 1f - (float) litRows / height;
        boolean bloom = quality == Quality.COMPLETE;
        int program = quality == Quality.BASIC || off ? basic : advanced;
        if (bloom) {
            lit.bind(gl);
        } else {
            target(gl, framebuffer, viewportWidth, viewportHeight);
        }
        gl.glUseProgram(program);
        if (off) {
            uniform(gl, program, "uAmbient", 1, 1, 1);
        } else {
            uniform(gl, program, "uAmbient", ambientR, ambientG, ambientB);
        }
        gl.glUniform2f(gl.glGetUniformLocation(program, "uTexel"), 1f / width, 1f / height);
        gl.glUniform1f(gl.glGetUniformLocation(program, "uLitBottom"), litBottom);
        gl.glUniform1f(gl.glGetUniformLocation(program, "uRelief"), relief);
        scene.bindTexture(gl, 0);
        lightBuffer.bindTexture(gl, 1);
        drawQuad(gl);
        if (bloom) {
            bloomA.bind(gl);
            gl.glUseProgram(bright);
            gl.glUniform1f(gl.glGetUniformLocation(bright, "uThreshold"), threshold);
            gl.glUniform1f(gl.glGetUniformLocation(bright, "uLitBottom"), litBottom);
            lit.bindTexture(gl, 0);
            drawQuad(gl);
            blurPass(gl, bloomA, bloomB, 1f / bloomA.width(), 0);
            blurPass(gl, bloomB, bloomA, 0, 1f / bloomA.height());
            target(gl, framebuffer, viewportWidth, viewportHeight);
            gl.glUseProgram(add);
            gl.glUniform1f(gl.glGetUniformLocation(add, "uStrength"), strength);
            gl.glUniform1f(gl.glGetUniformLocation(add, "uLitBottom"), litBottom);
            lit.bindTexture(gl, 0);
            bloomA.bindTexture(gl, 1);
            drawQuad(gl);
        }
        gl.glUseProgram(0);
        gl.glActiveTexture(Gl.GL_TEXTURE1);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
        gl.glActiveTexture(Gl.GL_TEXTURE0);
        gl.glBindTexture(Gl.GL_TEXTURE_2D, 0);
    }

    private void blurPass(Gl gl, ColorTarget from, ColorTarget to, float dx, float dy) {
        to.bind(gl);
        gl.glUseProgram(blur);
        gl.glUniform2f(gl.glGetUniformLocation(blur, "uStep"), dx, dy);
        from.bindTexture(gl, 0);
        drawQuad(gl);
    }

    private static void target(Gl gl, int framebuffer, int w, int h) {
        gl.glBindFramebuffer(Gl.GL_FRAMEBUFFER, framebuffer);
        gl.glViewport(0, 0, w, h);
    }

    private static void uniform(Gl gl, int program, String name, float x, float y, float z) {
        gl.glUniform3f(gl.glGetUniformLocation(program, name), x, y, z);
    }

    private void drawQuad(Gl gl) {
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

    private void create(Gl gl) {
        basic = program(gl, COMPOSE, "uScene", "uLight");
        advanced = program(gl, "#define RELIEF\n" + COMPOSE, "uScene", "uLight");
        bright = program(gl, BRIGHT, "uScene");
        blur = program(gl, BLUR, "uScene");
        add = program(gl, ADD, "uScene", "uBloom");
        buffer = gl.glGenBuffer();
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, buffer);
        gl.glBufferData(Gl.GL_ARRAY_BUFFER, quad, Gl.GL_STATIC_DRAW);
        gl.glBindBuffer(Gl.GL_ARRAY_BUFFER, 0);
        Gl3 gl3 = gl.gl3();
        vertexArray = gl3 != null ? gl3.glGenVertexArray() : 0;
    }

    private static int program(Gl gl, String fragment, String... samplers) {
        int p = gl.program(VERTEX, fragment, "aPos");
        gl.glUseProgram(p);
        for (int i = 0; i < samplers.length; i++) {
            gl.glUniform1i(gl.glGetUniformLocation(p, samplers[i]), i);
        }
        gl.glUseProgram(0);
        return p;
    }

    @Override
    public void forget() {
        buffer = 0;
        vertexArray = 0;
        basic = advanced = bright = blur = add = 0;
        scene.forget();
        lightBuffer.forget();
        lit.forget();
        bloomA.forget();
        bloomB.forget();
        glow.forget();
        batch.forget();
    }

    @Override
    public void dispose(Gl gl) {
        if (buffer != 0) {
            for (int p : new int[] {basic, advanced, bright, blur, add}) {
                gl.glDeleteProgram(p);
            }
            gl.glDeleteBuffer(buffer);
            if (vertexArray != 0 && gl.gl3() != null) {
                gl.gl3().glDeleteVertexArray(vertexArray);
            }
        }
        scene.dispose(gl);
        lightBuffer.dispose(gl);
        lit.dispose(gl);
        bloomA.dispose(gl);
        bloomB.dispose(gl);
        glow.dispose(gl);
        batch.dispose(gl);
        forget();
    }
}
