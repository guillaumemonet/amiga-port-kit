package fr.eloane.kit.display;

import fr.eloane.kit.data.DataDirs;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;

/**
 * Réglages d'affichage et de commandes d'un portage, choisis dans l'écran « Options » du lanceur
 * et gardés d'une partie à l'autre ({@code display.properties}).
 *
 * <p>Sur desktop le fichier est {@code ~/.amiga-ports/<id>/display.properties} ; sur Android,
 * dans le stockage de l'application. La propriété système {@code -D<id>.sync=50} (ou
 * {@code -Dkit.sync=50}) impose l'horloge 50 Hz stricte.
 */
public final class DisplaySettings {

    public static final String FILE_NAME = "display.properties";

    /** Rendu de l'image. */
    public enum Shader { SHARP, SMOOTH, SCANLINES, CRT }

    /** Agrandissement : remplir l'écran, ou en pixels entiers. */
    public enum Scaling { FIT, INTEGER }

    /** Proportions : pixels carrés, ou celles d'un écran 4:3 de l'époque. */
    public enum Aspect { SQUARE, TV }

    /** Calage : sur l'écran quand c'est possible, ou horloge 50 Hz stricte. */
    public enum Sync { AUTO, STRICT }

    /** Intensité des scanlines. */
    public enum Strength { LIGHT, MEDIUM, STRONG }

    /** Pad tactile : caché quand une manette ou un clavier sert, toujours, ou jamais. */
    public enum TouchPad { AUTO, ALWAYS, NEVER }

    /** Taille du pad tactile. */
    public enum Size { SMALL, MEDIUM, LARGE }

    /**
     * Habillage du pad tactile : une console autour de l'image (Amiga 1200, Workbench 1.3, CD32,
     * Copper néon), ou des boutons transparents par-dessus l'image en plein écran.
     */
    public enum Skin { A1200, WORKBENCH, CD32, COPPER, GLASS }

    /** Commande de direction du pad tactile : croix fixe, ou stick qui se pose sous le pouce. */
    public enum Stick { DPAD, STICK }

    /**
     * Résolution de la 3D d'un {@link GlGame} : la trame de l'Amiga (colonnes du jeu, lignes PAL ;
     * l'aspect d'origine, gros pixels et tramage, est à la charge du jeu), la surface du jeu en
     * pixels Amiga basse résolution, son double, ou l'écran.
     */
    public enum Render3D { AMIGA, LORES, HIRES, SCREEN }

    /** Qui met en couleurs l'image 2D d'un jeu qui sait le faire des deux façons ({@link #gpu2d()}). */
    public enum Render2D { CPU, GPU }

    /** L'éclairage 2D sur GPU : aucun (l'image d'origine), basique, avec relief, avec halo. */
    public enum Lighting { OFF, BASIC, ADVANCED, COMPLETE }

    /** Les effets du jeu sur GPU (eau, téléportations…) : ceux d'origine, ou modernisés. */
    public enum Effects { ORIGINAL, MODERN }

    private boolean fullscreen;
    private int monitor;
    private int fullscreenWidth;
    private int fullscreenHeight;
    private int windowScale;
    private Shader shader = Shader.SHARP;
    private Strength scanlines = Strength.MEDIUM;
    private boolean curvature = true;
    private Scaling scaling = Scaling.FIT;
    private Aspect aspect = Aspect.SQUARE;
    private Sync sync = Sync.AUTO;
    private boolean gamepads = true;
    private TouchPad touchPad = TouchPad.AUTO;
    private Size touchSize = Size.MEDIUM;
    private Strength touchOpacity = Strength.MEDIUM;
    private boolean haptics = true;
    private Skin skin = Skin.A1200;
    private Stick stick = Stick.DPAD;
    private Render3D render3d = Render3D.AMIGA;
    /** Le jeu dessine en 3D : l'écran « Options » propose alors la résolution de la 3D (non enregistré). */
    private boolean threeD;
    private Render2D render2d = Render2D.CPU;
    private Lighting lighting = Lighting.OFF;
    private Effects effects = Effects.ORIGINAL;
    /** Le jeu sait dessiner sa 2D sur GPU : l'écran « Options » propose le rendu et l'éclairage (non enregistré). */
    private boolean gpu2d;
    private String gpu = "";

    private Path file;

    // ------------------------------------------------------------------ fichier

    /** Fichier des réglages d'un portage desktop : {@code ~/.amiga-ports/<id>/display.properties}. */
    public static Path desktopFile(String id) {
        return DataDirs.userDataDir(id).resolve(FILE_NAME);
    }

    /** Lit les réglages (valeurs par défaut si le fichier manque ou est illisible). */
    public static DisplaySettings load(Path file) {
        DisplaySettings s = new DisplaySettings();
        s.file = file;
        if (file != null && Files.isRegularFile(file)) {
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
                s.read(p);
            } catch (IOException | RuntimeException e) {
                System.err.println("display.properties illisible (" + e + ") : réglages par défaut");
            }
        }
        return s;
    }

    /** Enregistre les réglages dans le fichier d'où ils viennent (sans effet sans fichier). */
    public synchronized void save() {
        if (file == null) {
            return;
        }
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                write().store(out, "amiga-port-kit");
            }
        } catch (IOException e) {
            System.err.println("display.properties : " + e);
        }
    }

    public Path file() {
        return file;
    }

    private void read(Properties p) {
        fullscreen = bool(p, "fullscreen", fullscreen);
        monitor = integer(p, "monitor", monitor);
        fullscreenWidth = integer(p, "fullscreen.width", fullscreenWidth);
        fullscreenHeight = integer(p, "fullscreen.height", fullscreenHeight);
        windowScale = integer(p, "window.scale", windowScale);
        shader = choice(p, "shader", shader);
        scanlines = choice(p, "scanlines", scanlines);
        curvature = bool(p, "curvature", curvature);
        scaling = choice(p, "scaling", scaling);
        aspect = choice(p, "aspect", aspect);
        sync = choice(p, "sync", sync);
        gamepads = bool(p, "gamepads", gamepads);
        touchPad = choice(p, "touch.pad", touchPad);
        touchSize = choice(p, "touch.size", touchSize);
        touchOpacity = choice(p, "touch.opacity", touchOpacity);
        haptics = bool(p, "touch.haptics", haptics);
        skin = choice(p, "touch.skin", skin);
        stick = choice(p, "touch.stick", stick);
        render3d = choice(p, "render3d", render3d);
        render2d = choice(p, "render2d", render2d);
        lighting = choice(p, "lighting", lighting);
        effects = choice(p, "effects", effects);
        gpu = p.getProperty("gpu", gpu);
    }

    private Properties write() {
        Properties p = new Properties();
        p.setProperty("fullscreen", String.valueOf(fullscreen));
        p.setProperty("monitor", String.valueOf(monitor));
        p.setProperty("fullscreen.width", String.valueOf(fullscreenWidth));
        p.setProperty("fullscreen.height", String.valueOf(fullscreenHeight));
        p.setProperty("window.scale", String.valueOf(windowScale));
        p.setProperty("shader", shader.name().toLowerCase(Locale.ROOT));
        p.setProperty("scanlines", scanlines.name().toLowerCase(Locale.ROOT));
        p.setProperty("curvature", String.valueOf(curvature));
        p.setProperty("scaling", scaling.name().toLowerCase(Locale.ROOT));
        p.setProperty("aspect", aspect.name().toLowerCase(Locale.ROOT));
        p.setProperty("sync", sync.name().toLowerCase(Locale.ROOT));
        p.setProperty("gamepads", String.valueOf(gamepads));
        p.setProperty("touch.pad", touchPad.name().toLowerCase(Locale.ROOT));
        p.setProperty("touch.size", touchSize.name().toLowerCase(Locale.ROOT));
        p.setProperty("touch.opacity", touchOpacity.name().toLowerCase(Locale.ROOT));
        p.setProperty("touch.haptics", String.valueOf(haptics));
        p.setProperty("touch.skin", skin.name().toLowerCase(Locale.ROOT));
        p.setProperty("touch.stick", stick.name().toLowerCase(Locale.ROOT));
        p.setProperty("render3d", render3d.name().toLowerCase(Locale.ROOT));
        p.setProperty("render2d", render2d.name().toLowerCase(Locale.ROOT));
        p.setProperty("lighting", lighting.name().toLowerCase(Locale.ROOT));
        p.setProperty("effects", effects.name().toLowerCase(Locale.ROOT));
        p.setProperty("gpu", gpu);
        return p;
    }

    private static boolean bool(Properties p, String key, boolean def) {
        String v = p.getProperty(key);
        return v == null ? def : Boolean.parseBoolean(v.trim());
    }

    private static int integer(Properties p, String key, int def) {
        String v = p.getProperty(key);
        try {
            return v == null ? def : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static <E extends Enum<E>> E choice(Properties p, String key, E def) {
        String v = p.getProperty(key);
        if (v == null) {
            return def;
        }
        try {
            return Enum.valueOf(def.getDeclaringClass(), v.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    /** Horloge 50 Hz stricte : réglage, ou propriété système {@code -D<id>.sync=50} / {@code -Dkit.sync=50}. */
    public boolean strictSync(String id) {
        return sync == Sync.STRICT || "50".equals(System.getProperty(id + ".sync"))
                || "50".equals(System.getProperty("kit.sync"));
    }

    // ------------------------------------------------------------------ accès

    public synchronized boolean fullscreen() {
        return fullscreen;
    }

    public synchronized void fullscreen(boolean v) {
        fullscreen = v;
    }

    /** Écran du plein écran : 0 pour l'écran principal, puis les autres dans l'ordre du système. */
    public synchronized int monitor() {
        return monitor;
    }

    public synchronized void monitor(int v) {
        monitor = Math.max(0, v);
    }

    /** Résolution du plein écran ; 0 × 0 : celle du bureau. */
    public synchronized int fullscreenWidth() {
        return fullscreenWidth;
    }

    public synchronized int fullscreenHeight() {
        return fullscreenHeight;
    }

    public synchronized void fullscreenSize(int w, int h) {
        fullscreenWidth = Math.max(0, w);
        fullscreenHeight = Math.max(0, h);
    }

    /** Taille de la fenêtre en multiples de la surface du jeu ; 0 : la plus grande qui tient. */
    public synchronized int windowScale() {
        return windowScale;
    }

    public synchronized void windowScale(int v) {
        windowScale = Math.max(0, v);
    }

    public synchronized Shader shader() {
        return shader;
    }

    public synchronized void shader(Shader v) {
        shader = v;
    }

    public synchronized Strength scanlines() {
        return scanlines;
    }

    public synchronized void scanlines(Strength v) {
        scanlines = v;
    }

    /** Écran bombé (rendu CRT). */
    public synchronized boolean curvature() {
        return curvature;
    }

    public synchronized void curvature(boolean v) {
        curvature = v;
    }

    public synchronized Scaling scaling() {
        return scaling;
    }

    public synchronized void scaling(Scaling v) {
        scaling = v;
    }

    public synchronized Aspect aspect() {
        return aspect;
    }

    public synchronized void aspect(Aspect v) {
        aspect = v;
    }

    public synchronized Sync sync() {
        return sync;
    }

    public synchronized void sync(Sync v) {
        sync = v;
    }

    public synchronized boolean gamepads() {
        return gamepads;
    }

    public synchronized void gamepads(boolean v) {
        gamepads = v;
    }

    public synchronized TouchPad touchPad() {
        return touchPad;
    }

    public synchronized void touchPad(TouchPad v) {
        touchPad = v;
    }

    public synchronized Size touchSize() {
        return touchSize;
    }

    public synchronized void touchSize(Size v) {
        touchSize = v;
    }

    public synchronized Strength touchOpacity() {
        return touchOpacity;
    }

    public synchronized void touchOpacity(Strength v) {
        touchOpacity = v;
    }

    /** Vibration courte à l'appui d'un bouton du pad tactile. */
    public synchronized boolean haptics() {
        return haptics;
    }

    public synchronized void haptics(boolean v) {
        haptics = v;
    }

    public synchronized Skin skin() {
        return skin;
    }

    public synchronized void skin(Skin v) {
        skin = v;
    }

    public synchronized Stick stick() {
        return stick;
    }

    public synchronized Render3D render3d() {
        return render3d;
    }

    public synchronized void render3d(Render3D v) {
        render3d = v;
    }

    /** Le jeu dessine en 3D ({@link GlGame}, ou {@code "render3d": true} dans config_adf.json). */
    public synchronized boolean threeD() {
        return threeD;
    }

    public synchronized void threeD(boolean v) {
        threeD = v;
    }

    public synchronized Render2D render2d() {
        return render2d;
    }

    public synchronized void render2d(Render2D v) {
        render2d = v;
    }

    public synchronized Lighting lighting() {
        return lighting;
    }

    public synchronized void lighting(Lighting v) {
        lighting = v;
    }

    public synchronized Effects effects() {
        return effects;
    }

    public synchronized void effects(Effects v) {
        effects = v;
    }

    /** Le jeu sait dessiner sa 2D sur GPU ({@link GlGame#gpu2d()}, ou {@code "gpu2d": true} dans config_adf.json). */
    public synchronized boolean gpu2d() {
        return gpu2d;
    }

    public synchronized void gpu2d(boolean v) {
        gpu2d = v;
    }

    public synchronized void stick(Stick v) {
        stick = v;
    }

    /** Carte graphique vue au dernier lancement (information, écrite par l'affichage). */
    public synchronized String gpu() {
        return gpu;
    }

    public synchronized void gpu(String v) {
        gpu = v == null ? "" : v;
    }
}
