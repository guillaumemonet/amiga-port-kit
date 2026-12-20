package fr.eloane.kit.display.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.Game;
import fr.eloane.kit.display.Geometry;
import fr.eloane.kit.display.TouchKey;
import fr.eloane.kit.launcher.android.PortDisks;
import fr.eloane.kit.launcher.android.PortLauncherActivity;
import java.util.List;

/**
 * L'activité du jeu d'un portage, commune à tous : un portage en hérite et ne fournit que ce qui
 * lui est propre. Les disquettes ont été trouvées avant par {@link PortLauncherActivity} (déclarée
 * dans le manifeste comme activité de lancement, avec le nom de cette activité en métadonnée).
 *
 * <h2>Déroulé</h2>
 * <ol>
 *   <li>{@link #ready(DiskSet)} : peut-on jouer avec ces disquettes ? Sinon (processus recréé
 *       directement sur le jeu, disquettes effacées entre-temps), retour au lanceur.</li>
 *   <li>{@link #prepare(DiskSet, Progress)} sur un fil de travail : lecture des disquettes,
 *       extraction ou conversion des données. Au-delà de 300 ms, un message s'affiche, complété
 *       par les étapes données à {@link Progress#step}.</li>
 *   <li>{@link #game(Object)} sur le fil de l'interface : le jeu ; puis {@link GameScreen} avec
 *       {@link #geometry()}, {@link #touchKeys()} et {@link #bindKeys(PadInput)}, et enfin
 *       {@link #started(GameScreen)} pour ce que le portage ajoute (vues par-dessus, réglages).</li>
 * </ol>
 * Une exception de {@code prepare} ou de {@code game} affiche « Disquettes illisibles » avec sa
 * raison et un bouton « Quitter ».
 *
 * <h2>Ce que fait l'activité</h2>
 * Écran toujours allumé, plein écran immersif, pause du jeu et du son quand l'activité passe en
 * arrière-plan (par {@link Game#paused}), fermeture du jeu à la destruction ({@link Game#close}),
 * Retour : ferme l'écran « Options » s'il est ouvert, sinon demande avant de quitter ; touches et
 * manettes vont au pad du kit.
 *
 * <pre>{@code
 * public final class MyGameActivity extends GameActivity<Path> {
 *     protected Path prepare(DiskSet disks, Progress progress) throws Exception {
 *         return Extractor.install(disks, new File(getFilesDir(), "assets").toPath(), progress::step);
 *     }
 *     protected Game game(Path assets) {
 *         MyGame g = new MyGame(assets);
 *         g.onQuit(this::quit);
 *         return g;
 *     }
 *     protected Geometry geometry() {
 *         return Geometry.of(320, 256);
 *     }
 * }
 * }</pre>
 *
 * @param <T> ce que la préparation donne au jeu (dossier des données, disquettes lues…)
 */
public abstract class GameActivity<T> extends Activity {

    private static final String TAG = "kit";
    private static final long MESSAGE_DELAY_MS = 300;

    /** Étapes de la préparation, affichées sous le message ; appelable depuis n'importe quel fil. */
    public interface Progress {
        void step(String text);
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private TextView message;
    private GameScreen screen;
    private Game game;
    private boolean resumed;

    // ------------------------------------------------------------------ ce que fournit le portage

    /**
     * Prépare les données du jeu à partir des disquettes, sur un fil de travail ; peut être rapide
     * si le travail a déjà été fait à un lancement précédent.
     */
    protected abstract T prepare(DiskSet disks, Progress progress) throws Exception;

    /** Crée le jeu, sur le fil de l'interface. */
    protected abstract Game game(T prepared) throws Exception;

    /** Taille de l'image du jeu et forme de ses pixels. */
    protected abstract Geometry geometry();

    /** Vrai si l'on peut jouer avec ces disquettes ; par défaut, s'il y en a au moins une. */
    protected boolean ready(DiskSet disks) {
        return !disks.isEmpty();
    }

    /** Boutons du pad tactile ; par défaut un seul bouton FIRE. */
    protected List<TouchKey> touchKeys() {
        return List.of(TouchKey.action(Button.FIRE, "FIRE"));
    }

    /**
     * Touches d'un clavier physique, en plus des flèches et de Ctrl liées par le kit. Par défaut :
     * Espace et Entrée tirent, Échap envoie START, P envoie SELECT.
     */
    protected void bindKeys(PadInput input) {
        input.bind(KeyEvent.KEYCODE_SPACE, Button.FIRE).bind(KeyEvent.KEYCODE_ENTER, Button.FIRE)
                .bind(KeyEvent.KEYCODE_ESCAPE, Button.START).bind(KeyEvent.KEYCODE_P, Button.SELECT);
    }

    /** L'écran du jeu est en place (vues à ajouter par-dessus avec {@link #root()}, clavier…). */
    protected void started(GameScreen screen) {
    }

    /** Le joueur a renoncé à quitter (bouton « Annuler » de Retour). */
    protected void quitCancelled() {
    }

    // ------------------------------------------------------------------ pour le portage

    /** Quitte le jeu ; appelable depuis n'importe quel fil (menu « Quitter » du jeu). */
    public final void quit() {
        runOnUiThread(this::finishAndRemoveTask);
    }

    /** L'écran du jeu, null avant le jeu. */
    protected final GameScreen screen() {
        return screen;
    }

    /** Le jeu, null avant {@link #game}. */
    protected final Game currentGame() {
        return game;
    }

    /** La vue racine, où ajouter des vues par-dessus le jeu. */
    protected final FrameLayout root() {
        return root;
    }

    // ------------------------------------------------------------------ déroulé

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            // le geste Retour (Android 13+) n'appelle plus onBackPressed
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }
        DiskSet disks = PortDisks.get(this);
        if (!ready(disks)) {
            startActivity(new Intent(this, PortLauncherActivity.class));
            finish();
            return;
        }
        Runnable showMessage = this::showMessage;
        ui.postDelayed(showMessage, MESSAGE_DELAY_MS);
        Progress progress = text -> ui.post(() -> {
            showMessage();
            message.setText(getString(R.string.kit_game_preparing_step, text));
        });
        new Thread(() -> {
            try {
                T prepared = prepare(disks, progress);
                ui.post(() -> {
                    ui.removeCallbacks(showMessage);
                    play(prepared);
                });
            } catch (Exception | Error e) {
                Log.e(TAG, "préparation du jeu", e);
                ui.post(() -> {
                    ui.removeCallbacks(showMessage);
                    unreadable(e);
                });
            }
        }, "kit-prepare").start();
    }

    private void showMessage() {
        if (message != null || screen != null) {
            return;
        }
        message = new TextView(this);
        message.setText(R.string.kit_game_preparing);
        message.setTextSize(18);
        message.setGravity(Gravity.CENTER);
        root.addView(message);
    }

    private void play(T prepared) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        try {
            game = game(prepared);
        } catch (Exception | Error e) {
            Log.e(TAG, "démarrage du jeu", e);
            unreadable(e);
            return;
        }
        root.removeAllViews();
        message = null;
        screen = new GameScreen(this, game, geometry(), touchKeys());
        bindKeys(screen.input());
        root.addView(screen.view());
        if (!resumed) {
            screen.onPause();
        }
        started(screen);
        immersive();
    }

    private void unreadable(Throwable e) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        String why = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        new AlertDialog.Builder(this).setTitle(R.string.kit_game_unreadable).setMessage(why)
                .setPositiveButton(R.string.kit_game_quit, (d, w) -> finishAndRemoveTask())
                .setCancelable(false).show();
    }

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void onPause() {
        resumed = false;
        if (screen != null) {
            screen.onPause();                  // le jeu attend, le son se tait (Game.paused)
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (screen != null) {
            screen.onResume();
        }
        immersive();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (game != null) {
            game.close();
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) {
            immersive();
        }
    }

    @SuppressWarnings("deprecation") // la seule façon commune à Android 8 et aux suivants
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // ------------------------------------------------------------------ Retour, clavier, manettes

    /** Retour d'Android 8 à 12 ; à partir de 13, le rappel enregistré dans {@link #onCreate}. */
    @Override
    @SuppressWarnings("deprecation")
    @SuppressLint("GestureBackNavigation") // seulement avant Android 13, voir onCreate
    public void onBackPressed() {
        back();
    }

    /** Retour : ferme l'écran « Options » s'il est ouvert, sinon demande avant de quitter. */
    private void back() {
        if (screen != null && screen.onBack()) {
            return;
        }
        new AlertDialog.Builder(this).setMessage(R.string.kit_game_quit_question)
                .setPositiveButton(R.string.kit_game_quit, (d, w) -> finishAndRemoveTask())
                .setNegativeButton(R.string.kit_game_cancel, (d, w) -> quitCancelled())
                .show();
    }

    /**
     * Touches et boutons de manette : à l'écran « Options » s'il est ouvert, sinon au pad du kit ;
     * une touche non liée (dont Retour) suit son chemin habituel.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        return screen != null && screen.onKey(e) || super.dispatchKeyEvent(e);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        return screen != null && screen.onMotion(e) || super.dispatchGenericMotionEvent(e);
    }
}
