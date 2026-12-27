package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Frame;
import fr.eloane.kit.display.FramePacer;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.GlGame;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.Mouse;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.RenderTarget;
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
 * <p>Touches du kit : F11 ou Alt+Entrée pour le plein écran, F12 pour changer de rendu, F10 pour
 * changer la résolution de la 3D (jeux {@link GlGame}). Par
 * défaut les flèches sont les directions et Ctrl le tir ; {@link #bind} en ajoute d'autres.
 *
 * <p>Souris : {@link #bindMouse} fait tenir un bouton de la manette par un bouton de la souris,
 * {@link #mouse()} donne les boutons, le pointeur sur l'image du jeu et le déplacement relatif ;
 * {@link #grabMouse} capture la souris au premier clic (visée des jeux en 3D), jusqu'à la perte
 * du focus (Alt+Tab) ou {@link #releaseMouse}.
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
    /** Toutes les touches enfoncées et leur scancode, pour les relâcher à la perte du focus. */
    private final Map<Integer, Integer> downKeys = new HashMap<>();
    private volatile boolean closeRequested;
    private final Gamepads gamepads = new Gamepads();
    private final Mouse mouse = new Mouse();
    private final Map<Integer, Button> mouseBindings = new HashMap<>();
    private boolean grab;
    private boolean grabbed;
    private boolean hasCursor;
    private double cursorX;
    private double cursorY;
    /** Dernière image dessinée : {largeur, hauteur} et sa place {x, y, l, h} dans la sortie. */
    private int[] lastFrame = {0, 0};
    private int[] lastPlace = {0, 0, 0, 0};
    private KeyListener listener = (key, scancode, pressed, mods) -> { };
    private long window;
    private GpuInfo gpu;
    private GLCapabilities caps;
    /** Le contexte est en OpenGL 3.3 Core ({@link GlProfile#GL3} demandé et obtenu). */
    private boolean core;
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
        return open(title, id, geometry, GlProfile.GL2);
    }

    /**
     * Ouvre la fenêtre avec les réglages du portage {@code id}, avec le profil d'OpenGL demandé ;
     * {@link GlProfile#GL2} si la machine n'a pas OpenGL 3.3.
     *
     * @throws IllegalStateException sans OpenGL 2.0 (le portage peut alors se replier sur Java2D)
     */
    public static KitWindow open(String title, String id, Geometry geometry, GlProfile profile) {
        KitWindow w = new KitWindow(id, geometry, DisplaySettings.load(DisplaySettings.desktopFile(id)));
        w.create(title, profile);
        return w;
    }

    /** Comme {@link #open}, mais renvoie null (avec la raison sur la sortie d'erreur) sans OpenGL. */
    public static KitWindow tryOpen(String title, String id, Geometry geometry) {
        return tryOpen(title, id, geometry, GlProfile.GL2);
    }

    /** Comme {@link #open(String, String, Geometry, GlProfile)}, mais renvoie null sans OpenGL. */
    public static KitWindow tryOpen(String title, String id, Geometry geometry, GlProfile profile) {
        try {
            return open(title, id, geometry, profile);
        } catch (Throwable e) {
            System.err.println("No OpenGL window (" + e + ")");
            return null;
        }
    }

    /** Le profil d'OpenGL obtenu. */
    public GlProfile profile() {
        return core ? GlProfile.GL3 : GlProfile.GL2;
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

    /** Lie un bouton de la souris ({@link Mouse#LEFT}, {@link Mouse#RIGHT}…) à un bouton de la manette. */
    public KitWindow bindMouse(int button, Button b) {
        mouseBindings.put(button, b);
        return this;
    }

    /** La souris : boutons, pointeur sur l'image du jeu, déplacement relatif. */
    public Mouse mouse() {
        return mouse;
    }

    /**
     * Capture la souris au prochain clic dans la fenêtre (pointeur caché, déplacement brut) ; ce
     * clic-là ne va pas au jeu. {@code false} la relâche et ne la capture plus. À appeler sur le
     * fil de la fenêtre, avant {@link #run} ou depuis {@link Game#step}.
     */
    public KitWindow grabMouse(boolean on) {
        grab = on;
        if (!on) {
            releaseMouse();
        }
        return this;
    }

    /**
     * Pixels de l'image du jeu par pixel de la fenêtre, {x, y} : pour convertir le déplacement de
     * {@link Mouse#takeMotion} (souris capturée) en déplacement d'un pointeur dessiné par le jeu.
     * {1, 1} tant que rien n'est affiché. À appeler sur le fil de la fenêtre.
     */
    public double[] motionScale() {
        int[] r = lastPlace;
        if (r[2] <= 0 || r[3] <= 0) {
            return new double[] {1, 1};
        }
        int[] ww = new int[1];
        int[] wh = new int[1];
        int[] fw = new int[1];
        int[] fh = new int[1];
        glfwGetWindowSize(window, ww, wh);
        glfwGetFramebufferSize(window, fw, fh);
        double sx = ww[0] > 0 ? (double) fw[0] / ww[0] : 1;
        double sy = wh[0] > 0 ? (double) fh[0] / wh[0] : 1;
        return new double[] {sx * lastFrame[0] / r[2], sy * lastFrame[1] / r[3]};
    }

    /** Relâche la souris capturée ; elle le sera de nouveau au prochain clic si {@link #grabMouse} est actif. */
    public void releaseMouse() {
        if (grabbed) {
            grabbed = false;
            mouse.captured(false);
            glfwSetInputMode(window, GLFW_CURSOR, fullscreen ? GLFW_CURSOR_HIDDEN : GLFW_CURSOR_NORMAL);
            if (glfwRawMouseMotionSupported()) {
                glfwSetInputMode(window, GLFW_RAW_MOUSE_MOTION, GLFW_FALSE);
            }
            hasCursor = false;
        }
    }

    private void captureMouse() {
        grabbed = true;
        mouse.captured(true);
        glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
        if (glfwRawMouseMotionSupported()) {
            glfwSetInputMode(window, GLFW_RAW_MOUSE_MOTION, GLFW_TRUE);
        }
        hasCursor = false;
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

    /** Demande la fermeture (depuis n'importe quel fil, même après) : {@link #run} rend la main. */
    public void close() {
        closeRequested = true;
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

    private void create(String title, GlProfile profile) {
        GLFWErrorCallback.createPrint(System.err).set();
        if (!glfwInit()) {
            throw new IllegalStateException("glfwInit");
        }
        glfwDefaultWindowHints();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
        GLFWVidMode desk = glfwGetVideoMode(glfwGetPrimaryMonitor());
        int[] size = windowSize(desk);
        if (profile == GlProfile.GL3) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            window = glfwCreateWindow(size[0], size[1], title, 0, 0);
            core = window != 0;
            if (!core) {
                System.err.println("No OpenGL 3.3 Core: OpenGL 2.1");
            }
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_ANY_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_FALSE);
        }
        if (window == 0) {
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 2);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 1);
            window = glfwCreateWindow(size[0], size[1], title, 0, 0);
        }
        if (window == 0) {
            glfwTerminate();
            throw new IllegalStateException("glfwCreateWindow (OpenGL 2.1)");
        }
        glfwSetWindowPos(window, (desk.width() - size[0]) / 2, (desk.height() - size[1]) / 2);
        glfwMakeContextCurrent(window);
        caps = GL.createCapabilities();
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
        presenter = new GlPresenter(core);

        glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> onKey(key, scancode, action, mods));
        glfwSetCharCallback(window, (win, codepoint) -> listener.character(codepoint));
        glfwSetWindowFocusCallback(window, (win, focused) -> {
            if (!focused) {
                // le jeu ne verra pas les relâchements : on les lui donne (Alt d'un Alt+Tab…)
                Map<Integer, Integer> down = new HashMap<>(downKeys);
                downKeys.clear();
                heldKeys.clear();
                down.forEach((key, scancode) -> listener.key(key, scancode, false, 0));
                mouse.release();
                releaseMouse();
                pad.set(PadMixer.KEYBOARD, 0);
            }
        });
        glfwSetMouseButtonCallback(window, (win, button, action, mods) -> onMouseButton(button, action));
        glfwSetCursorPosCallback(window, (win, x, y) -> onCursor(x, y));
        glfwSetCursorEnterCallback(window, (win, entered) -> {
            if (!entered && !grabbed) {
                hasCursor = false;
                mouse.position(-1, -1);
            }
        });
        glfwSetScrollCallback(window, (win, dx, dy) -> mouse.wheel(dy));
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

    /**
     * Fait tourner le jeu jusqu'à la fermeture de la fenêtre, puis la détruit. Un {@link GlGame}
     * dessine lui-même sa 3D, dans une image hors écran à la résolution choisie.
     */
    public void run(Game game) {
        GlGame game3d = game instanceof GlGame g3 ? g3 : null;
        LwjglGl gl = null;
        RenderTarget target = new RenderTarget();
        if (game3d != null) {
            gl = new LwjglGl(caps, core);
            if (!gl.framebuffers()) {
                throw new IllegalStateException("The graphics card's driver cannot draw off screen (framebuffer objects)");
            }
            settings.threeD(game3d.threeD());
            settings.gpu2d(game3d.gpu2d());
            game3d.settings(settings);
            game3d.glInit(gl);
            target.unbind(gl);
        }
        glfwShowWindow(window);
        FramePacer pacer = new FramePacer(50, settings.strictSync(id));
        int[] fw = new int[1];
        int[] fh = new int[1];
        double pace = 0;
        boolean iconified = false;
        try {
            while (!glfwWindowShouldClose(window) && !closeRequested) {
                glfwPollEvents();
                // fenêtre réduite : le jeu attend (pas de pas, son coupé) jusqu'à son retour
                boolean nowIconified = glfwGetWindowAttrib(window, GLFW_ICONIFIED) == GLFW_TRUE;
                if (nowIconified != iconified) {
                    iconified = nowIconified;
                    game.paused(iconified);
                    if (!iconified) {
                        pacer.reset(); // pas de rattrapage du temps passé réduit
                    }
                }
                if (iconified) {
                    glfwWaitEventsTimeout(0.1);
                    continue;
                }
                pad.set(PadMixer.GAMEPAD, settings.gamepads() ? gamepads.poll() : 0);
                int steps = pacer.stepsDue(refreshRate(), System.nanoTime());
                if (pacer.stepsPerSecond() != pace) {
                    pace = pacer.stepsPerSecond();
                    game.pace(pace);
                }
                for (int i = 0; i < steps; i++) {
                    game.step(pad.step());
                }
                glfwGetFramebufferSize(window, fw, fh);
                if (game3d != null && game3d.scene() && fw[0] > 0 && fh[0] > 0) {
                    int[] area = GlPresenter.area(geometry, fw[0], fh[0], settings);
                    int[] size = RenderTarget.size(settings.render3d(), geometry, area[2], area[3]);
                    target.bind(gl, size[0], size[1]);
                    game3d.render(gl, size[0], size[1], settings.render3d());
                    target.unbind(gl);
                    presenter.drawRendered(target.texture(), target.width(), target.height(), fw[0], fh[0],
                            settings, geometry);
                    lastFrame = new int[] {geometry.width(), geometry.height()};
                    lastPlace = area;
                } else {
                    Frame f = game.frame();
                    presenter.draw(f, fw[0], fh[0], settings, geometry);
                    if (f != null) {
                        lastFrame = new int[] {f.width(), f.height()};
                        lastPlace = geometry.place(f.width(), f.height(), fw[0], fh[0], settings);
                    }
                }
                if (++pictures == SHOT_AFTER && SHOT != null) {
                    Screenshot.save(fw[0], fh[0], java.nio.file.Path.of(SHOT));
                    glfwSetWindowShouldClose(window, true);
                }
                glfwSwapBuffers(window);
                pacer.swapped(System.nanoTime());
            }
        } finally {
            game.close();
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
            if (!grabbed) {
                glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_HIDDEN);
            }
        } else {
            glfwSetWindowMonitor(window, 0, windowed[0], windowed[1], windowed[2], windowed[3], GLFW_DONT_CARE);
            if (!grabbed) {
                glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
            }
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
        if (pressed) {
            downKeys.put(key, scancode);
        } else {
            downKeys.remove(key);
        }
        if (key == GLFW_KEY_F11 || key == GLFW_KEY_ENTER && (mods & GLFW_MOD_ALT) != 0) {
            if (pressed) {
                setFullscreen(!fullscreen);
                settings.fullscreen(fullscreen);
                settings.save();
            }
            return;
        }
        if (key == GLFW_KEY_F10 && settings.threeD()) {
            if (pressed) {
                DisplaySettings.Render3D[] all = DisplaySettings.Render3D.values();
                DisplaySettings.Render3D next = all[(settings.render3d().ordinal() + 1) % all.length];
                settings.render3d(next);
                settings.save();
                System.out.println("3D resolution: " + next);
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
            updateKeyboard();
        }
        listener.key(key, scancode, pressed, mods);
    }

    /** Boutons de la manette tenus par le clavier et la souris. */
    private void updateKeyboard() {
        int bits = 0;
        for (int k : heldKeys) {
            Button b = bindings.get(k);
            if (b != null) {
                bits |= b.bit();
            }
        }
        for (Map.Entry<Integer, Button> e : mouseBindings.entrySet()) {
            if (mouse.held(e.getKey())) {
                bits |= e.getValue().bit();
            }
        }
        pad.set(PadMixer.KEYBOARD, bits);
    }

    // ------------------------------------------------------------------ souris

    private void onMouseButton(int button, int action) {
        boolean down = action == GLFW_PRESS;
        if (down && grab && !grabbed) {
            captureMouse();
            return;
        }
        if (!down && !mouse.held(button)) {
            return;
        }
        mouse.button(button, down);
        updateKeyboard();
    }

    private void onCursor(double x, double y) {
        if (hasCursor) {
            mouse.moved(x - cursorX, y - cursorY);
        }
        hasCursor = true;
        cursorX = x;
        cursorY = y;
        if (grabbed) {
            return;
        }
        // fenêtre -> pixels de la sortie (écrans à haute densité) -> pixels de l'image du jeu
        int[] ww = new int[1];
        int[] wh = new int[1];
        int[] fw = new int[1];
        int[] fh = new int[1];
        glfwGetWindowSize(window, ww, wh);
        glfwGetFramebufferSize(window, fw, fh);
        double ox = ww[0] > 0 ? x * fw[0] / ww[0] : x;
        double oy = wh[0] > 0 ? y * fh[0] / wh[0] : y;
        int[] r = lastPlace;
        if (r[2] <= 0 || r[3] <= 0 || ox < r[0] || oy < r[1] || ox >= r[0] + r[2] || oy >= r[1] + r[3]) {
            mouse.position(-1, -1);
        } else {
            mouse.position((ox - r[0]) * lastFrame[0] / r[2], (oy - r[1]) * lastFrame[1] / r[3]);
        }
    }
}
