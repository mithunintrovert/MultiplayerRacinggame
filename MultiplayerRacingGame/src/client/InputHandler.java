package client;

import model.PlayerInput;

import javax.swing.AbstractAction;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Captures keyboard racing controls (Arrow keys and WASD) using Swing InputMap/ActionMap.
 *
 * <p>Using {@link JComponent#WHEN_IN_FOCUSED_WINDOW} key bindings ensures controls
 * stay responsive even if child HUD components temporarily hold focus.
 */
public class InputHandler {

    private final AtomicLong sequenceCounter = new AtomicLong(1);
    private volatile boolean up;
    private volatile boolean down;
    private volatile boolean left;
    private volatile boolean right;

    /**
     * Binds keyboard press/release actions to the given Swing component.
     */
    public void attachTo(JComponent component) {
        InputMap inputMap = component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = component.getActionMap();

        bindKey(inputMap, actionMap, KeyEvent.VK_UP, "UP", () -> up = true, () -> up = false);
        bindKey(inputMap, actionMap, KeyEvent.VK_W, "W", () -> up = true, () -> up = false);

        bindKey(inputMap, actionMap, KeyEvent.VK_DOWN, "DOWN", () -> down = true, () -> down = false);
        bindKey(inputMap, actionMap, KeyEvent.VK_S, "S", () -> down = true, () -> down = false);

        bindKey(inputMap, actionMap, KeyEvent.VK_LEFT, "LEFT", () -> left = true, () -> left = false);
        bindKey(inputMap, actionMap, KeyEvent.VK_A, "A", () -> left = true, () -> left = false);

        bindKey(inputMap, actionMap, KeyEvent.VK_RIGHT, "RIGHT", () -> right = true, () -> right = false);
        bindKey(inputMap, actionMap, KeyEvent.VK_D, "D", () -> right = true, () -> right = false);
    }

    private void bindKey(InputMap inputMap, ActionMap actionMap, int keyCode, String name,
                         Runnable onPress, Runnable onRelease) {
        String pressKey = "press_" + name;
        String releaseKey = "release_" + name;

        inputMap.put(KeyStroke.getKeyStroke(keyCode, 0, false), pressKey);
        inputMap.put(KeyStroke.getKeyStroke(keyCode, 0, true), releaseKey);

        actionMap.put(pressKey, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onPress.run();
            }
        });
        actionMap.put(releaseKey, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onRelease.run();
            }
        });
    }

    /**
     * Clears all active key states (e.g., when leaving the race screen).
     */
    public void reset() {
        up = false;
        down = false;
        left = false;
        right = false;
    }

    /**
     * Captures an immutable snapshot of current key states with an incrementing sequence number.
     */
    public PlayerInput snapshot() {
        return new PlayerInput(up, down, left, right, sequenceCounter.getAndIncrement());
    }

    public boolean isUp() {
        return up;
    }

    public boolean isDown() {
        return down;
    }

    public boolean isLeft() {
        return left;
    }

    public boolean isRight() {
        return right;
    }
}
