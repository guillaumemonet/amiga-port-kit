package fr.eloane.kit.display.android;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.FramePacer;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.ThreadedGame;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * L'image du jeu sur Android (OpenGL ES 2.0) : à chaque image de l'écran, les pas du jeu dus
 * ({@link FramePacer}, comme sur desktop), puis l'image rendue par le shader choisi.
 *
 * <p>{@link Game#step} et {@link Game#frame} sont appelés sur le fil du rendu ; {@link #queue}
 * y fait passer une commande depuis le fil de l'interface.
 */
@SuppressLint("ViewConstructor")
public final class KitGameView extends GLSurfaceView implements GLSurfaceView.Renderer {

    private final Geometry geometry;
    private final DisplaySettings settings;
    private final PadMixer pad;
    private final Game game;
    private final FramePacer pacer;
    private final boolean strict;
    private volatile int refreshRate = 60;
    private EsPresenter presenter;
    private int width = 1;
    private int height = 1;

    private final DisplayManager.DisplayListener displays = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }

        @Override
        public void onDisplayChanged(int displayId) {
            readRefreshRate();
        }
    };

    /**
     * @param id       identifiant du portage ({@code config_adf.json}), pour {@code -D<id>.sync}
     * @param settings réglages de l'écran « Options »
     */
    public KitGameView(Context context, String id, Geometry geometry, DisplaySettings settings, PadMixer pad, Game game) {
        super(context);
        this.geometry = geometry;
        this.settings = settings;
        this.pad = pad;
        this.game = game;
        this.strict = settings.strictSync(id);
        this.pacer = new FramePacer(50, strict);
        setEGLContextClientVersion(2);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
    }

    /** Fait passer une commande sur le fil du jeu. */
    public void queue(Runnable r) {
        queueEvent(r);
    }

    @Override
    public void onResume() {
        super.onResume();
        readRefreshRate();
        queueEvent(pacer::reset);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        readRefreshRate();
        DisplayManager dm = getContext().getSystemService(DisplayManager.class);
        if (dm != null) {
            dm.registerDisplayListener(displays, getHandler());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        DisplayManager dm = getContext().getSystemService(DisplayManager.class);
        if (dm != null) {
            dm.unregisterDisplayListener(displays);
        }
        if (game instanceof ThreadedGame t) {
            t.close();
        }
        super.onDetachedFromWindow();
    }

    private void readRefreshRate() {
        Display d = getDisplay();
        if (d != null) {
            refreshRate = Math.round(d.getRefreshRate());
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        super.surfaceCreated(holder);
        // Android 11+ : demander un mode de l'écran adapté à 50 images par seconde (100 Hz, 50 Hz…)
        if (Build.VERSION.SDK_INT >= 30 && !strict) {
            holder.getSurface().setFrameRate(50f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        }
    }

    // ------------------------------------------------------------------ fil du rendu

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        presenter = new EsPresenter();
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = w;
        height = h;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        int steps = pacer.stepsDue(refreshRate, System.nanoTime());
        for (int i = 0; i < steps; i++) {
            game.step(pad.step());
        }
        presenter.draw(game.frame(), width, height, settings, geometry);
        pacer.swapped(System.nanoTime());
    }
}
