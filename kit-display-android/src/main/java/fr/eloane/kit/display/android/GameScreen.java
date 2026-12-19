package fr.eloane.kit.display.android;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.launcher.android.PortDisks;
import java.util.List;

/**
 * L'écran de jeu Android complet : image ({@link KitGameView}), pad tactile ({@link VirtualPad}),
 * clavier et manettes ({@link PadInput}), avec les réglages de l'écran « Options » du lanceur.
 *
 * <pre>{@code
 * screen = new GameScreen(this, game, Geometry.of(320, 256),
 *         List.of(TouchKey.action(Button.FIRE, "FIRE"), TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT)));
 * setContentView(screen.view());
 * // onPause/onResume → screen.onPause()/onResume() ; dispatchKeyEvent → screen.onKey(e) ;
 * // dispatchGenericMotionEvent → screen.onMotion(e)
 * }</pre>
 */
public final class GameScreen {

    private final DisplaySettings settings;
    private final PadMixer pad = new PadMixer();
    private final KitGameView view;
    private final VirtualPad touch;
    private final PadInput input;
    private final FrameLayout root;

    public GameScreen(Activity activity, Game game, Geometry geometry, List<TouchKey> keys) {
        settings = PortDisks.settings(activity);
        String id = PortDisks.config(activity).id();
        view = new KitGameView(activity, id, geometry, settings, pad, game);
        touch = new VirtualPad(activity, pad, geometry, settings, keys);
        input = new PadInput(pad, settings);
        input.onPhysical(touch::physicalInput);
        root = new FrameLayout(activity);
        root.addView(view);
        root.addView(touch);
    }

    /** La vue à poser dans l'activité. */
    public View view() {
        return root;
    }

    public KitGameView gameView() {
        return view;
    }

    public VirtualPad touchPad() {
        return touch;
    }

    public PadInput input() {
        return input;
    }

    public PadMixer pad() {
        return pad;
    }

    public DisplaySettings settings() {
        return settings;
    }

    /** Fait passer une commande sur le fil du jeu. */
    public void queue(Runnable r) {
        view.queue(r);
    }

    public void onPause() {
        touch.releaseAll();
        input.releaseAll();
        view.onPause();
    }

    public void onResume() {
        view.onResume();
    }

    /** À appeler depuis {@code dispatchKeyEvent} ; true si la touche est prise. */
    public boolean onKey(KeyEvent e) {
        return input.onKey(e);
    }

    /** À appeler depuis {@code dispatchGenericMotionEvent} ; true si l'événement est pris. */
    public boolean onMotion(MotionEvent e) {
        return input.onMotion(e);
    }
}
