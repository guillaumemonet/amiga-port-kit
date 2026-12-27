package fr.eloane.kit.display.android;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.GlProfile;
import fr.eloane.kit.display.OptionList;
import fr.eloane.kit.display.PadMixer;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.launcher.android.OptionsView;
import fr.eloane.kit.launcher.android.PortDisks;
import java.util.List;

/**
 * L'écran de jeu Android complet : image ({@link KitGameView}), pad tactile ({@link VirtualPad}),
 * clavier et manettes ({@link PadInput}), avec les réglages de l'écran « Options » du lanceur.
 * Le bouton « Options » du pad tactile ouvre cet écran par-dessus le jeu, mis en attente ; le
 * bouton Retour (ou B de la manette) le referme.
 *
 * <pre>{@code
 * screen = new GameScreen(this, game, Geometry.of(320, 256),
 *         List.of(TouchKey.action(Button.FIRE, "FIRE"), TouchKey.top(Button.START, "PAUSE", TouchKey.Place.TOP_RIGHT)));
 * setContentView(screen.view());
 * // onPause/onResume → screen.onPause()/onResume() ; dispatchKeyEvent → screen.onKey(e) ;
 * // dispatchGenericMotionEvent → screen.onMotion(e) ; onBackPressed → if (screen.onBack()) return;
 * }</pre>
 */
public final class GameScreen {

    private final DisplaySettings settings;
    private final PadMixer pad = new PadMixer();
    private final KitGameView view;
    private final VirtualPad touch;
    private final PadInput input;
    private final FrameLayout root;
    private final Activity activity;
    private OptionsView options;

    public GameScreen(Activity activity, Game game, Geometry geometry, List<TouchKey> keys) {
        this(activity, game, geometry, keys, GlProfile.GL2);
    }

    /** Comme l'autre constructeur, avec le profil d'OpenGL demandé ({@link GlProfile#GL3} : ES 3.0 si l'appareil l'a). */
    public GameScreen(Activity activity, Game game, Geometry geometry, List<TouchKey> keys, GlProfile profile) {
        settings = PortDisks.settings(activity);
        String id = PortDisks.config(activity).id();
        view = new KitGameView(activity, id, geometry, settings, pad, game, profile);
        touch = new VirtualPad(activity, pad, geometry, settings, keys);
        input = new PadInput(pad, settings);
        input.onPhysical(touch::physicalInput);
        root = new FrameLayout(activity);
        root.addView(view);
        root.addView(touch);
        this.activity = activity;
        touch.onOptions(this::openOptions);
    }

    /** Ouvre l'écran « Options » par-dessus le jeu, mis en attente. */
    public void openOptions() {
        if (options != null) {
            return;
        }
        touch.releaseAll();
        input.releaseAll();
        view.hold(true);
        options = new OptionsView(activity, settings, OptionList.text("resume"), this::closeOptions,
                activity.getString(fr.eloane.kit.launcher.android.R.string.kit_quit), activity::finishAndRemoveTask);
        options.onChanged(touch::refresh);
        root.addView(options);
        options.focusFirst();
    }

    /** Referme l'écran « Options » : le jeu reprend. */
    public void closeOptions() {
        if (options == null) {
            return;
        }
        root.removeView(options);
        options = null;
        touch.refresh();
        view.hold(false);
        view.requestFocus();
    }

    public boolean optionsOpen() {
        return options != null;
    }

    /** À appeler au début de {@code onBackPressed} : true si Retour a refermé les options. */
    public boolean onBack() {
        if (options == null) {
            return false;
        }
        closeOptions();
        return true;
    }

    /** La vue à poser dans l'activité. */
    public View view() {
        return root;
    }

    public KitGameView gameView() {
        return view;
    }

    /** Les touchers sur l'image du jeu, comme une souris (voir {@link VirtualPad#mouse()}). */
    public fr.eloane.kit.display.Mouse mouse() {
        return touch.mouse();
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

    /**
     * Montre ou cache le clavier du téléphone (saisie d'un nom) : les caractères arrivent à
     * {@code dispatchKeyEvent} de l'activité, avec {@link KeyEvent#getUnicodeChar()}.
     */
    public void showKeyboard(boolean on) {
        InputMethodManager im = view.getContext().getSystemService(InputMethodManager.class);
        if (im == null) {
            return;
        }
        if (on) {
            view.requestFocus();
            im.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
        } else {
            im.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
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
        if (options != null) {
            // options ouvertes : les touches vont à l'écran des options, Retour et B le referment
            int code = e.getKeyCode();
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE) {
                if (e.getAction() == KeyEvent.ACTION_UP) {
                    closeOptions();
                }
                return true;
            }
            options.dispatchKeyEvent(e);
            return true;
        }
        return input.onKey(e);
    }

    /** À appeler depuis {@code dispatchGenericMotionEvent} ; true si l'événement est pris. */
    public boolean onMotion(MotionEvent e) {
        if (options != null) {
            return false;
        }
        return input.onMotion(e);
    }
}
