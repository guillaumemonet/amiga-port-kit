package fr.eloane.kit.display;

/**
 * Les shaders de rendu de l'image, écrits pour tourner tels quels en OpenGL 2.1 (GLSL 1.20,
 * desktop) et en OpenGL ES 2.0 (GLSL ES 1.00, Android) : seul l'en-tête change.
 *
 * <p>Entrées communes :
 * <ul>
 *   <li>attribut {@code aPos} : x, y (de -1 à 1) puis u, v (de 0 à 1 sur l'image) ;</li>
 *   <li>{@code uTex} : la texture, filtrage linéaire ; ses pixels sont les octets B, G, R, X
 *       d'un {@code int 0x00RRGGBB} petit-boutiste chargé en RGBA, d'où le {@code .bgr} ;</li>
 *   <li>{@code uTexSize} : taille de la texture ; {@code uSize} : taille de l'image dedans ;</li>
 *   <li>{@code uOut} : taille de l'image à l'écran, en pixels ;</li>
 *   <li>{@code uSub} : pixels d'image par pixel Amiga ({@link Geometry#subPixels}) ;</li>
 *   <li>{@code uStrength} : intensité des scanlines, de 0 à 1 ; {@code uCurve} : 1 pour l'écran bombé ;</li>
 *   <li>{@code uRendered} : 1 pour une image dessinée par OpenGL ({@link GlGame}) : couleurs RGB et
 *       lignes de bas en haut ; 0 (par défaut) pour une {@link Frame}.</li>
 * </ul>
 */
public final class Shaders {

    private Shaders() {
    }

    /** En-tête GLSL 1.20 (OpenGL 2.1). */
    public static final String DESKTOP = "#version 120\n";

    /** En-tête GLSL ES 1.00 : précision haute si possible (coordonnées en pixels jusqu'à 1024). */
    public static final String ES = "#version 100\n#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n"
            + "#else\nprecision mediump float;\n#endif\n";

    /** En-tête GLSL 3.30 (OpenGL 3.3 Core). */
    public static final String DESKTOP3 = "#version 330 core\n";

    /** En-tête GLSL ES 3.00, précision haute (garantie dans les vertex shaders, quasi partout ailleurs en ES 3.0). */
    public static final String ES3 = "#version 300 es\nprecision highp float;\nprecision highp int;\n";

    /**
     * En-tête d'un vertex shader écrit en GLSL 1.20 / ES 1.00, pour le profil donné : en GLSL 3,
     * {@code attribute} et {@code varying} deviennent {@code in} et {@code out}.
     */
    public static String vertexHeader(boolean es, GlProfile profile) {
        if (profile == GlProfile.GL2) {
            return es ? ES : DESKTOP;
        }
        return (es ? ES3 : DESKTOP3) + "#define attribute in\n#define varying out\n";
    }

    /**
     * En-tête d'un fragment shader écrit en GLSL 1.20 / ES 1.00, pour le profil donné : en GLSL 3,
     * {@code varying} devient {@code in}, {@code texture2D} devient {@code texture} et
     * {@code gl_FragColor} une sortie déclarée.
     */
    public static String fragmentHeader(boolean es, GlProfile profile) {
        if (profile == GlProfile.GL2) {
            return es ? ES : DESKTOP;
        }
        return (es ? ES3 : DESKTOP3)
                + "#define varying in\n#define texture2D texture\nout vec4 kitFragColor;\n#define gl_FragColor kitFragColor\n";
    }

    public static final String VERTEX = """
            attribute vec4 aPos;
            varying vec2 vUv;
            void main() {
                gl_Position = vec4(aPos.xy, 0.0, 1.0);
                vUv = aPos.zw;
            }
            """;

    private static final String COMMON = """
            uniform sampler2D uTex;
            uniform vec2 uTexSize;
            uniform vec2 uSize;
            uniform vec2 uOut;
            uniform float uSub;
            uniform float uStrength;
            uniform float uCurve;
            uniform float uRendered;
            varying vec2 vUv;

            // couleur au point donné en pixels de l'image (depuis le haut), sans sortir de l'image
            vec3 fetch(vec2 texel) {
                texel = clamp(texel, vec2(0.5), uSize - 0.5);
                if (uRendered > 0.5) {
                    return texture2D(uTex, vec2(texel.x, uSize.y - texel.y) / uTexSize).rgb;
                }
                return texture2D(uTex, texel / uTexSize).bgr;
            }

            // « sharp bilinear » : pixels nets, transitions d'un seul pixel d'écran au plus
            vec2 sharp(vec2 texel, vec2 scale) {
                vec2 fl = floor(texel);
                vec2 cd = fract(texel) - 0.5;
                vec2 rr = 0.5 - 0.5 / scale;
                return fl + (cd - clamp(cd, -rr, rr)) * scale + 0.5;
            }
            """;

    private static final String SHARP = COMMON + """
            void main() {
                vec2 scale = max(uOut / uSize, vec2(1.0));
                gl_FragColor = vec4(fetch(sharp(vUv * uSize, scale)), 1.0);
            }
            """;

    private static final String SMOOTH = COMMON + """
            void main() {
                gl_FragColor = vec4(fetch(vUv * uSize), 1.0);
            }
            """;

    private static final String SCANLINES = COMMON + """
            void main() {
                vec2 texel = vUv * uSize;
                vec2 scale = max(uOut / uSize, vec2(1.0));
                float lines = uSize.y / uSub;
                float y = vUv.y * lines;
                float row = floor(y);
                float d = fract(y) - 0.5;
                vec3 c = fetch(vec2(sharp(texel, scale).x, (row + 0.5) * uSub));
                // pas de scanlines quand une ligne fait moins de deux pixels d'écran
                float k = uStrength * clamp(uOut.y / lines - 1.5, 0.0, 1.0);
                float lum = dot(c, vec3(0.299, 0.587, 0.114));
                float sigma = mix(0.26, 0.42, lum);
                float w = exp(-0.5 * d * d / (sigma * sigma));
                gl_FragColor = vec4(c * mix(1.0, w * 1.25, k), 1.0);
            }
            """;

    private static final String CRT = COMMON + """
            // un faisceau : la ligne row, vue à la distance dy (en lignes) de son centre
            vec3 beam(float row, float dy, float tx) {
                vec3 c = fetch(vec2(tx, (row + 0.5) * uSub));
                c = c * c;
                float lum = max(max(c.r, c.g), c.b);
                float sigma = mix(0.24, 0.40, lum);
                return c * exp(-0.5 * dy * dy / (sigma * sigma));
            }

            void main() {
                vec2 uv = vUv;
                if (uCurve > 0.5) {
                    vec2 cc = uv * 2.0 - 1.0;
                    cc *= 1.0 + vec2(0.030, 0.042) * (cc.yx * cc.yx);
                    uv = cc * 0.5 + 0.5;
                    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) {
                        gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                        return;
                    }
                }
                float lines = uSize.y / uSub;
                float y = uv.y * lines;
                float row = floor(y);
                float d = fract(y) - 0.5;
                float tx = uv.x * uSize.x;
                float k = uStrength * clamp(uOut.y / lines - 1.5, 0.0, 1.0);

                vec3 plain = fetch(vec2(tx, (row + 0.5) * uSub));
                vec3 beams = beam(row, d, tx) + beam(row - 1.0, d + 1.0, tx) + beam(row + 1.0, d - 1.0, tx);
                vec3 col = mix(plain * plain, beams * 1.45, k);

                // grille de couleurs d'un tube, une colonne de pixels d'écran sur trois
                float m = mod(floor(gl_FragCoord.x), 3.0);
                vec3 mask = vec3(0.72);
                if (m < 0.5) {
                    mask.r = 1.0;
                } else if (m < 1.5) {
                    mask.g = 1.0;
                } else {
                    mask.b = 1.0;
                }
                col *= mix(vec3(1.0), mask * 1.22, 0.7 * k);
                col = sqrt(max(col, vec3(0.0)));

                if (uCurve > 0.5) {
                    // coins arrondis et bords un peu plus sombres
                    vec2 e = min(uv, 1.0 - uv) * uOut;
                    float r = 0.025 * min(uOut.x, uOut.y);
                    float dist = length(max(vec2(r) - e, vec2(0.0)));
                    col *= clamp(r - dist, 0.0, 1.0);
                    vec2 v = uv * (1.0 - uv);
                    col *= mix(0.80, 1.0, clamp(v.x * v.y * 30.0, 0.0, 1.0));
                }
                gl_FragColor = vec4(col, 1.0);
            }
            """;

    /** Le fragment shader d'un rendu, sans en-tête. */
    public static String fragment(DisplaySettings.Shader shader) {
        return switch (shader) {
            case SHARP -> SHARP;
            case SMOOTH -> SMOOTH;
            case SCANLINES -> SCANLINES;
            case CRT -> CRT;
        };
    }

    /** Intensité des scanlines, de 0 à 1. */
    public static float strength(DisplaySettings.Strength s) {
        return switch (s) {
            case LIGHT -> 0.35f;
            case MEDIUM -> 0.6f;
            case STRONG -> 0.85f;
        };
    }
}
