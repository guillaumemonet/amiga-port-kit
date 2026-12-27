package fr.eloane.kit.display;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DisplayTest {

    private static final long SECOND = 1_000_000_000L;

    /** Pas faits pendant une seconde d'un écran à {@code rate} Hz. */
    private static int stepsInOneSecond(FramePacer p, int rate) {
        long t = 0;
        p.stepsDue(rate, t);
        int steps = 0;
        for (int i = 0; i < rate; i++) {
            t += SECOND / rate;
            steps += p.stepsDue(rate, t);
        }
        return steps;
    }

    @Test
    void pacerFollowsThe60HzPattern() {
        FramePacer p = new FramePacer(50, false);
        assertEquals(50, stepsInOneSecond(p, 60));
        assertTrue(p.locked());
    }

    @Test
    void pacerAt100HzStepsEveryOtherPicture() {
        FramePacer p = new FramePacer(50, false);
        long t = 0;
        p.stepsDue(100, t);
        int[] seen = new int[6];
        for (int i = 0; i < 6; i++) {
            t += SECOND / 100;
            seen[i] = p.stepsDue(100, t);
        }
        assertArrayEquals(new int[] {0, 1, 0, 1, 0, 1}, seen);
    }

    @Test
    void pacerAt144HzRunsAThirdOfTheRefreshes() {
        assertTrue(FramePacer.isPal(144));
        assertEquals(48, stepsInOneSecond(new FramePacer(50, false), 144));
    }

    @Test
    void strictPacerKeepsTheClock() {
        FramePacer p = new FramePacer(50, true);
        assertEquals(50, stepsInOneSecond(p, 144), 1);
        assertFalse(p.locked());
    }

    @Test
    void padSeesPressesAndReleases() {
        PadMixer m = new PadMixer();
        m.hold(PadMixer.KEYBOARD, Button.FIRE, true);
        m.hold(PadMixer.TOUCH, Button.FIRE, true);
        Pad a = m.step();
        assertTrue(a.pressed(Button.FIRE));
        m.hold(PadMixer.KEYBOARD, Button.FIRE, false);
        Pad b = m.step();
        assertTrue(b.fire());
        assertFalse(b.pressed(Button.FIRE));
        m.set(PadMixer.TOUCH, 0);
        assertTrue(m.step().released(Button.FIRE));
    }

    @Test
    void eightDirections() {
        assertEquals(Button.LEFT.bit(), Button.directions(-1, 0.1f, 0.3f));
        assertEquals(Button.UP.bit() | Button.RIGHT.bit(), Button.directions(1, -1, 0.3f));
        assertEquals(0, Button.directions(0.1f, 0.1f, 0.3f));
    }

    @Test
    void placesThePicture() {
        DisplaySettings s = new DisplaySettings();
        Geometry g = Geometry.of(320, 256);
        assertArrayEquals(new int[] {285, 0, 1350, 1080}, g.place(320, 256, 1920, 1080, s));
        s.scaling(DisplaySettings.Scaling.INTEGER);
        assertArrayEquals(new int[] {320, 28, 1280, 1024}, g.place(320, 256, 1920, 1080, s));
        // un écran de titre plus petit garde l'échelle de la surface
        assertArrayEquals(new int[] {320, 156, 1280, 768}, g.place(320, 192, 1920, 1080, s));
        s.scaling(DisplaySettings.Scaling.FIT);
        s.aspect(DisplaySettings.Aspect.TV);
        assertArrayEquals(new int[] {240, 0, 1440, 1080}, g.place(320, 256, 1920, 1080, s));
    }

    @Test
    void settingsAreKept(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sub").resolve(DisplaySettings.FILE_NAME);
        DisplaySettings s = DisplaySettings.load(file);
        assertEquals(DisplaySettings.Shader.SHARP, s.shader());
        s.shader(DisplaySettings.Shader.CRT);
        s.fullscreen(true);
        s.fullscreenSize(1920, 1080);
        s.touchSize(DisplaySettings.Size.LARGE);
        s.save();
        assertTrue(Files.isRegularFile(file));
        DisplaySettings t = DisplaySettings.load(file);
        assertEquals(DisplaySettings.Shader.CRT, t.shader());
        assertTrue(t.fullscreen());
        assertEquals(1080, t.fullscreenHeight());
        assertEquals(DisplaySettings.Size.LARGE, t.touchSize());
    }

    @Test
    void optionsChangeTheSettings() {
        DisplaySettings s = new DisplaySettings();
        var options = OptionList.desktop(s, java.util.List.of("A", "B"), java.util.List.of(new int[] {1920, 1080}));
        var shader = options.stream().filter(o -> o.key().equals("shader")).findFirst().orElseThrow();
        shader.select(3);
        assertEquals(DisplaySettings.Shader.CRT, s.shader());
        shader.next();
        assertEquals(DisplaySettings.Shader.SHARP, s.shader());
        var res = options.stream().filter(o -> o.key().equals("resolution")).findFirst().orElseThrow();
        res.select(1);
        assertEquals(1920, s.fullscreenWidth());
        assertEquals(1, res.index());
    }

    /** Un pas, puis la valeur de l'image qui en sort. */
    private static int next(ThreadedGame link) throws InterruptedException {
        link.step(Pad.NONE);
        long until = System.nanoTime() + 2 * SECOND;
        while (System.nanoTime() < until) {
            Frame f = link.frame();
            if (f != null && f.rgb()[0] >= seen) {
                seen = f.rgb()[0] + 1;
                return f.rgb()[0];
            }
            Thread.sleep(5);
        }
        throw new AssertionError("pas d'image");
    }

    private static int seen;

    @Test
    void threadedGameHandsTheFrames() throws Exception {
        ThreadedGame link = new ThreadedGame();
        seen = 0;
        Thread game = new Thread(() -> {
            int n = 0;
            while (link.waitFrame()) {
                link.present(new int[] {n++}, 1, 1);
            }
        });
        game.start();
        assertEquals(0, next(link));
        assertEquals(1, next(link));
        link.close();
        game.join(2000);
        assertFalse(game.isAlive());
    }

    @Test
    void render3dSizesFollowTheChoice() {
        Geometry g = new Geometry(640, 512, 2);
        assertArrayEquals(new int[] {640, 256}, RenderTarget.size(DisplaySettings.Render3D.AMIGA, g, 1600, 1280));
        assertArrayEquals(new int[] {320, 256}, RenderTarget.size(DisplaySettings.Render3D.LORES, g, 1600, 1280));
        assertArrayEquals(new int[] {640, 512}, RenderTarget.size(DisplaySettings.Render3D.HIRES, g, 1600, 1280));
        assertArrayEquals(new int[] {1600, 1280}, RenderTarget.size(DisplaySettings.Render3D.SCREEN, g, 1600, 1280));
        // jamais plus de RenderTarget.MAX de côté
        assertArrayEquals(new int[] {2048, 1024}, RenderTarget.size(DisplaySettings.Render3D.SCREEN, g, 4096, 2048));
    }

    @Test
    void renderingAndLightingOptionsOnlyForGpu2dGames() throws Exception {
        java.nio.file.Path file = java.nio.file.Files.createTempFile("display", ".properties");
        DisplaySettings s = DisplaySettings.load(file);
        java.util.function.Predicate<String> shown = key -> OptionList.android(s).stream().anyMatch(o -> o.key().equals(key));
        assertFalse(shown.test("render2d"));
        s.gpu2d(true);
        assertTrue(shown.test("render2d"));
        assertFalse(shown.test("lighting"), "l'éclairage ne vient qu'avec la carte graphique");
        assertFalse(shown.test("effects"));
        s.render2d(DisplaySettings.Render2D.GPU);
        assertTrue(shown.test("lighting"));
        assertTrue(shown.test("effects"));
        s.lighting(DisplaySettings.Lighting.COMPLETE);
        s.effects(DisplaySettings.Effects.MODERN);
        s.save();
        DisplaySettings again = DisplaySettings.load(file);
        assertEquals(DisplaySettings.Render2D.GPU, again.render2d());
        assertEquals(DisplaySettings.Lighting.COMPLETE, again.lighting());
        assertEquals(DisplaySettings.Effects.MODERN, again.effects());
        assertFalse(again.gpu2d(), "la capacité du jeu n'est pas enregistrée");
        java.nio.file.Files.delete(file);
    }

    @Test
    void render3dOptionOnlyForThreeDGames() throws Exception {
        java.nio.file.Path file = java.nio.file.Files.createTempFile("display", ".properties");
        DisplaySettings s = DisplaySettings.load(file);
        assertFalse(OptionList.android(s).stream().anyMatch(o -> o.key().equals("render3d")));
        s.threeD(true);
        assertTrue(OptionList.android(s).stream().anyMatch(o -> o.key().equals("render3d")));
        s.render3d(DisplaySettings.Render3D.SCREEN);
        s.save();
        assertEquals(DisplaySettings.Render3D.SCREEN, DisplaySettings.load(file).render3d());
        java.nio.file.Files.delete(file);
    }

    @Test
    void mouseAccumulatesMotionAndButtons() {
        Mouse m = new Mouse();
        m.moved(3, -2);
        m.moved(1.5, 4);
        assertArrayEquals(new double[] {4.5, 2}, m.takeMotion());
        assertArrayEquals(new double[] {0, 0}, m.takeMotion());
        m.button(Mouse.RIGHT, true);
        assertTrue(m.held(Mouse.RIGHT));
        assertFalse(m.held(Mouse.LEFT));
        m.position(10.7, 20.2);
        assertTrue(m.inside());
        assertEquals(10, m.x());
        m.captured(true);
        assertFalse(m.inside());
        m.release();
        assertEquals(0, m.buttons());
    }
}
