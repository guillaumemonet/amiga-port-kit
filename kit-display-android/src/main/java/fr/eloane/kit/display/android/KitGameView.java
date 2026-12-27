package fr.eloane.kit.display.android;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.text.InputType;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.FramePacer;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.GlGame;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.RenderTarget;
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
    private volatile boolean held;
    private boolean resumed = true;
    private boolean pausedSent;
    private EsPresenter presenter;
    private final GlGame game3d;
    private final AndroidGl es;
    private final RenderTarget target = new RenderTarget();
    private int width = 1;
    private double pace;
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
        this(context, id, geometry, settings, pad, game, GlProfile.GL2);
    }

    /**
     * @param id       identifiant du portage ({@code config_adf.json}), pour {@code -D<id>.sync}
     * @param settings réglages de l'écran « Options »
     * @param profile  le profil d'OpenGL demandé : {@link GlProfile#GL3} donne OpenGL ES 3.0 si
     *                 l'appareil l'a, sinon ES 2.0
     */
    public KitGameView(Context context, String id, Geometry geometry, DisplaySettings settings, PadMixer pad, Game game,
            GlProfile profile) {
        super(context);
        boolean es3 = profile == GlProfile.GL3 && hasEs3(context);
        this.es = new AndroidGl(es3);
        this.geometry = geometry;
        this.settings = settings;
        this.pad = pad;
        this.game = game;
        this.game3d = game instanceof GlGame g3 ? g3 : null;
        if (game3d != null) {
            settings.threeD(settings.threeD() || game3d.threeD());
            settings.gpu2d(settings.gpu2d() || game3d.gpu2d());
            game3d.settings(settings);
        }
        this.strict = settings.strictSync(id);
        this.pacer = new FramePacer(50, strict);
        setEGLContextClientVersion(es3 ? 3 : 2);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    /** L'appareil annonce OpenGL ES 3.0 ou plus. */
    private static boolean hasEs3(Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        return am != null && am.getDeviceConfigurationInfo().reqGlEsVersion >= 0x30000;
    }

    /** Le profil d'OpenGL obtenu. */
    public GlProfile profile() {
        return es.profile();
    }

    /** Clavier du téléphone (saisie d'un nom) : les lettres arrivent comme des touches à l'activité. */
    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo info) {
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        info.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_DONE;
        return new BaseInputConnection(this, false);
    }

    /** Fait passer une commande sur le fil du jeu. */
    public void queue(Runnable r) {
        queueEvent(r);
    }

    /** Met le jeu en attente (écran « Options » ouvert) : l'image reste, les pas s'arrêtent. */
    public void hold(boolean on) {
        held = on;
        updatePaused();
        if (!on) {
            queueEvent(pacer::reset);
        }
    }

    @Override
    public void onPause() {
        resumed = false;
        updatePaused();
        super.onPause();
    }

    /** Le jeu attend quand l'application est en arrière-plan ou que l'écran « Options » est ouvert. */
    private void updatePaused() {
        boolean p = held || !resumed;
        if (p != pausedSent) {
            pausedSent = p;
            game.paused(p);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        resumed = true;
        updatePaused();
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
        game.close();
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
        if (game3d != null) {
            // contexte neuf : tout ce qu'il contenait est perdu
            target.forget();
            game3d.glInit(es);
            target.unbind(es);
        }
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = w;
        height = h;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        int steps = held ? 0 : pacer.stepsDue(refreshRate, System.nanoTime());
        if (pacer.stepsPerSecond() != pace) {
            pace = pacer.stepsPerSecond();
            game.pace(pace);
        }
        for (int i = 0; i < steps; i++) {
            game.step(pad.step());
        }
        int[] area = VirtualPad.pictureArea(width, height, settings);
        if (game3d != null && game3d.scene()) {
            int[] place = EsPresenter.place(geometry, area, settings);
            int[] size = RenderTarget.size(settings.render3d(), geometry, place[2], place[3]);
            target.bind(es, size[0], size[1]);
            game3d.render(es, size[0], size[1], settings.render3d());
            target.unbind(es);
            presenter.drawRendered(target.texture(), target.width(), target.height(), width, height, area, settings,
                    geometry);
        } else {
            presenter.draw(game.frame(), width, height, area, settings, geometry);
        }
        pacer.swapped(System.nanoTime());
    }
}
