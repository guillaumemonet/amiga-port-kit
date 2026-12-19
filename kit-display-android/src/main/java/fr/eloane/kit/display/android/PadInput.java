package fr.eloane.kit.display.android;

import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import fr.eloane.kit.display.Button;
import fr.eloane.kit.display.DisplaySettings;
import fr.eloane.kit.display.PadMixer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Clavier et manettes vers la manette logique. Par défaut : croix et flèches pour les directions,
 * A, centre de la croix et Ctrl pour le tir, B → FIRE2, X, Y, Start → START, Select → SELECT,
 * L1/L2 → L, R1/R2 → R ; {@link #bind} en ajoute.
 */
public final class PadInput {

    private static final float DEAD_ZONE = 0.35f;

    private final PadMixer pad;
    private final DisplaySettings settings;
    private final Map<Integer, Button> bindings = new HashMap<>();
    private final Set<Integer> held = new HashSet<>();
    private Runnable onPhysical = () -> { };

    public PadInput(PadMixer pad, DisplaySettings settings) {
        this.pad = pad;
        this.settings = settings;
        bind(KeyEvent.KEYCODE_DPAD_LEFT, Button.LEFT);
        bind(KeyEvent.KEYCODE_DPAD_RIGHT, Button.RIGHT);
        bind(KeyEvent.KEYCODE_DPAD_UP, Button.UP);
        bind(KeyEvent.KEYCODE_DPAD_DOWN, Button.DOWN);
        bind(KeyEvent.KEYCODE_BUTTON_A, Button.FIRE);
        bind(KeyEvent.KEYCODE_DPAD_CENTER, Button.FIRE);
        bind(KeyEvent.KEYCODE_CTRL_LEFT, Button.FIRE);
        bind(KeyEvent.KEYCODE_CTRL_RIGHT, Button.FIRE);
        bind(KeyEvent.KEYCODE_BUTTON_B, Button.FIRE2);
        bind(KeyEvent.KEYCODE_BUTTON_X, Button.X);
        bind(KeyEvent.KEYCODE_BUTTON_Y, Button.Y);
        bind(KeyEvent.KEYCODE_BUTTON_START, Button.START);
        bind(KeyEvent.KEYCODE_BUTTON_SELECT, Button.SELECT);
        bind(KeyEvent.KEYCODE_BUTTON_L1, Button.L);
        bind(KeyEvent.KEYCODE_BUTTON_L2, Button.L);
        bind(KeyEvent.KEYCODE_BUTTON_R1, Button.R);
        bind(KeyEvent.KEYCODE_BUTTON_R2, Button.R);
    }

    /** Lie une touche (code {@link KeyEvent}) à un bouton. */
    public PadInput bind(int keyCode, Button b) {
        bindings.put(keyCode, b);
        return this;
    }

    public PadInput unbind(int keyCode) {
        bindings.remove(keyCode);
        return this;
    }

    /** Appelé quand une manette ou un clavier physique sert (le pad tactile se cache). */
    public void onPhysical(Runnable r) {
        onPhysical = r;
    }

    private static boolean gamepad(InputDevice d, int source) {
        int s = d != null ? d.getSources() : source;
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    /** Une touche ; true si elle est liée à un bouton (l'activité n'a plus à la traiter). */
    public boolean onKey(KeyEvent e) {
        Button b = bindings.get(e.getKeyCode());
        if (b == null) {
            return false;
        }
        if (gamepad(e.getDevice(), e.getSource()) && !settings.gamepads()) {
            return false;
        }
        if (e.getDeviceId() != KeyCharacterMap.VIRTUAL_KEYBOARD) {
            onPhysical.run();
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            held.add(e.getKeyCode());
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            held.remove(e.getKeyCode());
        }
        int bits = 0;
        for (int k : held) {
            Button h = bindings.get(k);
            if (h != null) {
                bits |= h.bit();
            }
        }
        pad.set(PadMixer.KEYBOARD, bits);
        return true;
    }

    /** Sticks, croix analogique et gâchettes d'une manette ; true si traité. */
    public boolean onMotion(MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || e.getActionMasked() != MotionEvent.ACTION_MOVE
                || !settings.gamepads()) {
            return false;
        }
        float x = e.getAxisValue(MotionEvent.AXIS_X) + e.getAxisValue(MotionEvent.AXIS_HAT_X);
        float y = e.getAxisValue(MotionEvent.AXIS_Y) + e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        int bits = Button.directions(x, y, DEAD_ZONE);
        if (Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f) {
            bits |= Button.L.bit();
        }
        if (Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f) {
            bits |= Button.R.bit();
        }
        if (bits != 0) {
            onPhysical.run();
        }
        pad.set(PadMixer.GAMEPAD, bits);
        return true;
    }

    /** Relâche tout (pause). */
    public void releaseAll() {
        held.clear();
        pad.set(PadMixer.KEYBOARD, 0);
        pad.set(PadMixer.GAMEPAD, 0);
    }
}
