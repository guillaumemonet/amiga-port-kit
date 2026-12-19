package fr.eloane.kit.display.desktop;

import static org.lwjgl.glfw.GLFW.*;

import fr.eloane.kit.display.Button;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.glfw.GLFWGamepadState;

/**
 * Les manettes branchées, lues par GLFW (base de correspondances SDL intégrée : Xbox,
 * PlayStation, Switch Pro, 8BitDo… sont reconnues sans réglage). Toutes les manettes tiennent
 * la même manette logique.
 */
final class Gamepads {

    private static final float DEAD_ZONE = 0.35f;

    private final GLFWGamepadState state = GLFWGamepadState.create();
    private final List<String> seen = new ArrayList<>();

    /** Boutons tenus sur toutes les manettes. À appeler sur le fil principal. */
    int poll() {
        int bits = 0;
        for (int jid = GLFW_JOYSTICK_1; jid <= GLFW_JOYSTICK_LAST; jid++) {
            if (!glfwJoystickIsGamepad(jid) || !glfwGetGamepadState(jid, state)) {
                continue;
            }
            String name = glfwGetGamepadName(jid);
            if (name != null && !seen.contains(name)) {
                seen.add(name);
                System.out.println("Gamepad: " + name);
            }
            bits |= Button.directions(state.axes(GLFW_GAMEPAD_AXIS_LEFT_X), state.axes(GLFW_GAMEPAD_AXIS_LEFT_Y),
                    DEAD_ZONE);
            bits |= held(GLFW_GAMEPAD_BUTTON_DPAD_UP, Button.UP) | held(GLFW_GAMEPAD_BUTTON_DPAD_DOWN, Button.DOWN)
                    | held(GLFW_GAMEPAD_BUTTON_DPAD_LEFT, Button.LEFT) | held(GLFW_GAMEPAD_BUTTON_DPAD_RIGHT, Button.RIGHT)
                    | held(GLFW_GAMEPAD_BUTTON_A, Button.FIRE) | held(GLFW_GAMEPAD_BUTTON_B, Button.FIRE2)
                    | held(GLFW_GAMEPAD_BUTTON_X, Button.X) | held(GLFW_GAMEPAD_BUTTON_Y, Button.Y)
                    | held(GLFW_GAMEPAD_BUTTON_START, Button.START) | held(GLFW_GAMEPAD_BUTTON_BACK, Button.SELECT)
                    | held(GLFW_GAMEPAD_BUTTON_LEFT_BUMPER, Button.L) | held(GLFW_GAMEPAD_BUTTON_RIGHT_BUMPER, Button.R);
            // gâchettes analogiques : comme les boutons du dessus
            if (state.axes(GLFW_GAMEPAD_AXIS_LEFT_TRIGGER) > 0.5f) {
                bits |= Button.L.bit();
            }
            if (state.axes(GLFW_GAMEPAD_AXIS_RIGHT_TRIGGER) > 0.5f) {
                bits |= Button.R.bit();
            }
        }
        return bits;
    }

    private int held(int glfwButton, Button b) {
        return state.buttons(glfwButton) == GLFW_PRESS ? b.bit() : 0;
    }
}
