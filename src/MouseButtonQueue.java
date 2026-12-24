import java.util.ArrayDeque;

/**
 * Transfers discrete mouse button transitions to the game loop in input order.
 *
 * @author lare96
 */
final class MouseButtonQueue {
    record Transition(int button, int x, int y, long time) {
        boolean cancelled() { return button == -1; }
    }

    private final ArrayDeque<Transition> transitions = new ArrayDeque<>();
    private int pressedButton;

    synchronized void press(int button, int x, int y, long time) {
        if (pressedButton != 0) return;
        pressedButton = button;
        transitions.addLast(new Transition(button, x, y, time));
    }

    synchronized void release(int button, int x, int y, long time) {
        if (pressedButton != button || pressedButton == 0) return;
        pressedButton = 0;
        transitions.addLast(new Transition(0, x, y, time));
    }

    synchronized void cancel() {
        transitions.clear();
        pressedButton = 0;
        transitions.addLast(new Transition(-1, -1, -1, 0));
    }

    synchronized Transition poll() {
        return transitions.pollFirst();
    }
}
