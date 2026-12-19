package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.FramePacer;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.ThreadedGame;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/**
 * La fenêtre d'un portage sur desktop (OpenGL, LWJGL) : image du jeu rendue par le shader
 * choisi, calée sur l'écran ({@link FramePacer}), plein écran, clavier et manettes.
 *
 * <pre>{@code
 * KitWindow w = KitWindow.tryOpen("Demo Game", "demo", Geometry.of(320, 256));
 * if (w == null) { ... repli Java2D ... }
 * w.bind(GLFW_KEY_SPACE, Button.FIRE).onKey((key, scancode, pressed, mods) -> { ... });
 * w.run(game);   // rend la main quand la fenêtre est fermée
 * }</pre>
 *
 * <p>Touches du kit : F11 ou Alt+Entrée pour le plein écran, F12 pour changer de rendu. Par
 * défaut les flèches sont les directions et Ctrl le tir ; {@link #bind} en ajoute d'autres.
 * Les réglages viennent de {@code ~/.amiga-ports/<id>/display.properties} (écran « Options » du
 * lanceur) et y retournent quand ils changent pendant le jeu.
 *
 * <p>À ouvrir et faire tourner sur le fil principal (obligatoire sur macOS).
 */
public final class KitWindow {

    /** Les touches, pour les commandes propres au jeu. */
    public interface KeyListener {
        /**
         * Une touche enfoncée ou relâchée (codes GLFW, sans les répétitions). Les touches liées à
         * un bouton arrivent aussi ici.
         */
        void key(int key, int scancode, boolean pressed, int mods);

        /** Un caractère tapé (saisie d'un nom). */
        default void character(int codepoint) {
        }
    }

    private final String id;
    private final Geometry geometry;
    private final DisplaySettings settings;
    private final PadMixer pad = new PadMixer();
    private final Map<Integer, Button> bindings = new HashMap<>();
    private final Set<Integer> heldKeys = new HashSet<>();
    private final Gamepads gamepads = new Gamepads();
    private KeyListener listener = (key, scancode, pressed, mods) -> { };
    private long window;
    private GpuInfo gpu;
    private GlPresenter presenter;
    private final int[] windowed = new int[4];
    private boolean fullscreen;

    private KitWindow(String id, Geometry geometry, DisplaySettings settings) {
        this.id = id;
        this.geometry = geometry;
        this.settings = settings;
        bind(GLFW_KEY_LEFT, Button.LEFT).bind(GLFW_KEY_RIGHT, Button.RIGHT).bind(GLFW_KEY_UP, Button.UP)
                .bind(GLFW_KEY_DOWN, Button.DOWN).bind(GLFW_KEY_LEFT_CONTROL, Button.FIRE)
                .bind(GLFW_KEY_RIGHT_CONTROL, Button.FIRE);
    }

    /**
     * Ouvre la fenêtre avec les réglages du portage {@code id}.
     *
     * @throws IllegalStateException sans OpenGL 2.0 (le portage peut alors se replier sur Java2D)
     */
    public static KitWindow open(String title, String id, Geometry geometry) {
        KitWindow w = new KitWindow(id, geometry, DisplaySettings.load(DisplaySettings.desktopFile(id)));
        w.create(title);
        return w;
    }

    /** Comme {@link #open}, mais renvoie null (avec la raison sur la sortie d'erreur) sans OpenGL. */
    public static KitWindow tryOpen(String title, String id, Geometry geometry) {
        try {
            return open(title, id, geometry);
        } catch (Throwable e) {
            System.err.println("No OpenGL window (" + e + ")");
            return null;
        }
    }

    // ------------------------------------------------------------------ réglages du jeu

    /** Lie une touche (code GLFW) à un bouton de la manette logique. */
    public KitWindow bind(int key, Button b) {
        bindings.put(key, b);
        return this;
    }

    /** Retire une touche (par exemple Ctrl, quand le jeu s'en sert autrement). */
    public KitWindow unbind(int key) {
        bindings.remove(key);
        return this;
    }

    public KitWindow onKey(KeyListener l) {
        listener = l;
        return this;
    }

    public DisplaySettings settings() {
        return settings;
    }

    /** La manette logique : un portage peut y ajouter sa propre source ({@link PadMixer#GAME}). */
    public PadMixer pad() {
        return pad;
    }

    public GpuInfo gpu() {
        return gpu;
    }

    /** Demande la fermeture (depuis n'importe quel fil) : {@link #run} rend la main. */
    public void close() {
        glfwSetWindowShouldClose(window, true);
    }

    /**
     * La lettre d'une touche selon la disposition du clavier (GLFW donne la place de la touche sur
     * un clavier QWERTY), en majuscule ; 0 si ce n'est pas une lettre.
     */
    public static char letter(int key, int scancode) {
        String name = key >= GLFW_KEY_A && key <= GLFW_KEY_Z ? glfwGetKeyName(key, scancode) : null;
        return name != null && name.length() == 1 ? Character.toUpperCase(name.charAt(0)) : 0;
    }

    // ------------------------------------------------------------------ ouverture

    private void create(String title) {
        GLFWErrorCallback.createPrint(System.err).set();
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit");
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
        GLFWVidMode desk = glfwGetVideoMode(glfwGetPrimaryMonitor());
        int[] size = windowSize(desk);
        window = glfwCreateWindow(size[0], size[1], title, 0, 0);
        if (window == 0) {
            glfwTerminate();
            throw new IllegalStateException("glfwCreateWindow (OpenGL 2.1)");
        }
        glfwSetWindowPos(window, (desk.width() - size[0]) / 2, (desk.height() - size[1]) / 2);
        glfwMakeContextCurrent(window);
        GLCapabilities caps = GL.createCapabilities();
        gpu = GpuInfo.current(caps);
        System.out.println("Graphics: " + gpu.summary() + " (" + gpu.vendor() + ")");
        if (!gpu.shaders()) {
            glfwDestroyWindow(window);
            glfwTerminate();
            throw new IllegalStateException("OpenGL 2.0 needed, the graphics card gives " + gpu.version());
        }
        if (gpu.software()) {
            System.err.println("Software rendering (" + gpu.renderer() + "): install the graphics card's driver");
        }
        if (!gpu.summary().equals(settings.gpu())) {
            settings.gpu(gpu.summary());
            settings.save();
        }
        glfwSwapInterval(1);
        presenter = new GlPresenter();

        glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> onKey(key, scancode, action, mods));
        glfwSetCharCallback(window, (win, codepoint) -> listener.character(codepoint));
        glfwSetWindowFocusCallback(window, (win, focused) -> {
            if (!focused) {
                heldKeys.clear();
                pad.set(PadMixer.KEYBOARD, 0);
            }
        });
        if (settings.fullscreen()) {
            setFullscreen(true);
        }
    }

    /** Taille de la fenêtre : multiple choisi de la surface du jeu, ou le plus grand qui tient. */
    private int[] windowSize(GLFWVidMode desk) {
        double stretch = settings.aspect() == DisplaySettings.Aspect.TV
                ? (4.0 / 3.0) / ((double) geometry.width() / geometry.height()) : 1.0;
        double amigaW = geometry.width() * stretch / geometry.subPixels();
        double amigaH = (double) geometry.height() / geometry.subPixels();
        int fits = Math.max(1, (int) Math.min(desk.width() * 0.9 / amigaW, desk.height() * 0.85 / amigaH));
        int scale = settings.windowScale() > 0 ? Math.min(settings.windowScale(), Math.max(fits, 1)) : fits;
        return new int[] {(int) Math.round(amigaW * scale), (int) Math.round(amigaH * scale)};
    }

    // ------------------------------------------------------------------ boucle

    /** Essais : {@code -Dkit.screenshot=<fichier.png>} enregistre l'image n° {@code -Dkit.screenshot.after} (300) et ferme. */
    private static final String SHOT = System.getProperty("kit.screenshot");
    private static final int SHOT_AFTER = Integer.getInteger("kit.screenshot.after", 300);
    private int pictures;

    /** Fait tourner le jeu jusqu'à la fermeture de la fenêtre, puis la détruit. */
    public void run(Game game) {
        glfwShowWindow(window);
        FramePacer pacer = new FramePacer(50, settings.strictSync(id));
        int[] fw = new int[1];
        int[] fh = new int[1];
        double pace = 0;
        try {
            while (!glfwWindowShouldClose(window)) {
                glfwPollEvents();
                pad.set(PadMixer.GAMEPAD, settings.gamepads() ? gamepads.poll() : 0);
                int steps = pacer.stepsDue(refreshRate(), System.nanoTime());
                if (pacer.stepsPerSecond() != pace) {
                    pace = pacer.stepsPerSecond();
                    game.pace(pace);
                }
                for (int i = 0; i < steps; i++) {
                    game.step(pad.step());
                }
                Frame f = game.frame();
                glfwGetFramebufferSize(window, fw, fh);
                presenter.draw(f, fw[0], fh[0], settings, geometry);
                if (++pictures == SHOT_AFTER && SHOT != null) {
                    Screenshot.save(fw[0], fh[0], java.nio.file.Path.of(SHOT));
                    glfwSetWindowShouldClose(window, true);
                }
                glfwSwapBuffers(window);
                pacer.swapped(System.nanoTime());
            }
        } finally {
            if (game instanceof ThreadedGame t) {
                t.close();
            }
            glfwDestroyWindow(window);
            glfwTerminate();
        }
    }

    // ------------------------------------------------------------------ écran

    private long refreshCheckedAt;
    private int refreshRate = 60;

    /** Fréquence de l'écran sous la fenêtre, vue chaque seconde : la fenêtre peut changer d'écran. */
    private int refreshRate() {
        long now = System.nanoTime();
        if (now - refreshCheckedAt < 1_000_000_000L) {
            return refreshRate;
        }
        refreshCheckedAt = now;
        long monitor = fullscreen ? glfwGetWindowMonitor(window) : monitorUnderWindow();
        GLFWVidMode mode = glfwGetVideoMode(monitor != 0 ? monitor : glfwGetPrimaryMonitor());
        if (mode != null && mode.refreshRate() > 0) {
            refreshRate = mode.refreshRate();
        }
        return refreshRate;
    }

    private long monitorUnderWindow() {
        int[] x = new int[1];
        int[] y = new int[1];
        int[] w = new int[1];
        int[] h = new int[1];
        glfwGetWindowPos(window, x, y);
        glfwGetWindowSize(window, w, h);
        int cx = x[0] + w[0] / 2;
        int cy = y[0] + h[0] / 2;
        PointerBuffer monitors = glfwGetMonitors();
        if (monitors == null) {
            return 0;
        }
        for (int i = 0; i < monitors.limit(); i++) {
            long m = monitors.get(i);
            int[] mx = new int[1];
            int[] my = new int[1];
            glfwGetMonitorPos(m, mx, my);
            GLFWVidMode mode = glfwGetVideoMode(m);
            if (mode != null && cx >= mx[0] && cx < mx[0] + mode.width() && cy >= my[0] && cy < my[0] + mode.height()) {
                return m;
            }
        }
        return 0;
    }

    /** L'écran choisi dans les réglages (0 : le principal). */
    private long chosenMonitor() {
        PointerBuffer monitors = glfwGetMonitors();
        int i = settings.monitor();
        if (monitors != null && i < monitors.limit()) {
            return monitors.get(i);
        }
        return glfwGetPrimaryMonitor();
    }

    private void setFullscreen(boolean on) {
        if (on == fullscreen) {
            return;
        }
        fullscreen = on;
        if (on) {
            int[] x = new int[1];
            int[] y = new int[1];
            int[] w = new int[1];
            int[] h = new int[1];
            glfwGetWindowPos(window, x, y);
            glfwGetWindowSize(window, w, h);
            windowed[0] = x[0];
            windowed[1] = y[0];
            windowed[2] = w[0];
            windowed[3] = h[0];
            long monitor = chosenMonitor();
            int[] mode = fullscreenMode(monitor);
            glfwSetWindowMonitor(window, monitor, 0, 0, mode[0], mode[1], mode[2]);
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_HIDDEN);
        } else {
            glfwSetWindowMonitor(window, 0, windowed[0], windowed[1], windowed[2], windowed[3], GLFW_DONT_CARE);
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
        glfwSwapInterval(1);
        refreshCheckedAt = 0;
    }

    /**
     * Mode du plein écran {largeur, hauteur, fréquence} : la résolution choisie (celle du bureau par
     * défaut) à la plus haute fréquence multiple de 50 Hz qu'elle propose, sinon à la fréquence du
     * bureau, sinon à la plus haute.
     */
    private int[] fullscreenMode(long monitor) {
        GLFWVidMode desk = glfwGetVideoMode(monitor);
        int w = settings.fullscreenWidth() > 0 ? settings.fullscreenWidth() : desk.width();
        int h = settings.fullscreenHeight() > 0 ? settings.fullscreenHeight() : desk.height();
        boolean strict = settings.strictSync(id);
        int pal = -1;
        int same = -1;
        int best = -1;
        GLFWVidMode.Buffer modes = glfwGetVideoModes(monitor);
        if (modes != null) {
            for (int i = 0; i < modes.limit(); i++) {
                GLFWVidMode m = modes.get(i);
                if (m.width() != w || m.height() != h) {
                    continue;
                }
                int r = m.refreshRate();
                if (FramePacer.isPal(r) && r > pal) {
                    pal = r;
                }
                if (r == desk.refreshRate()) {
                    same = r;
                }
                best = Math.max(best, r);
            }
        }
        if (best < 0) {
            // résolution plus proposée par cet écran : celle du bureau
            return new int[] {desk.width(), desk.height(), desk.refreshRate()};
        }
        int rate = !strict && pal > 0 ? pal : same > 0 ? same : best;
        return new int[] {w, h, rate};
    }

    // ------------------------------------------------------------------ clavier

    private void onKey(int key, int scancode, int action, int mods) {
        if (action == GLFW_REPEAT) {
            return;
        }
        boolean pressed = action == GLFW_PRESS;
        if (key == GLFW_KEY_F11 || key == GLFW_KEY_ENTER && (mods & GLFW_MOD_ALT) != 0) {
            if (pressed) {
                setFullscreen(!fullscreen);
                settings.fullscreen(fullscreen);
                settings.save();
            }
            return;
        }
        if (key == GLFW_KEY_F12) {
            if (pressed) {
                DisplaySettings.Shader[] all = DisplaySettings.Shader.values();
                DisplaySettings.Shader next = all[(settings.shader().ordinal() + 1) % all.length];
                settings.shader(next);
                settings.save();
                System.out.println("Rendering: " + next);
            }
            return;
        }
        if (bindings.containsKey(key)) {
            if (pressed) {
                heldKeys.add(key);
            } else {
                heldKeys.remove(key);
            }
            int bits = 0;
            for (int k : heldKeys) {
                Button b = bindings.get(k);
                if (b != null) {
                    bits |= b.bit();
                }
            }
            pad.set(PadMixer.KEYBOARD, bits);
        }
        listener.key(key, scancode, pressed, mods);
    }
}
