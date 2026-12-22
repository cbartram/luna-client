import java.util.Objects;

/**
 * Verifies that the game loop receives all mouse button edges in order.
 *
 * @author lare96
 */
public final class MouseButtonQueueTest {
    public static void main(String[] args) {
        MouseButtonQueue queue = new MouseButtonQueue();
        queue.press(1, 20, 30, 10);
        queue.release(1, 21, 32, 11);
        queue.press(1, 50, 60, 12);
        queue.release(1, 51, 61, 13);
        check(queue.poll(), new MouseButtonQueue.Transition(1, 20, 30, 10));
        check(queue.poll(), new MouseButtonQueue.Transition(0, 21, 32, 11));
        check(queue.poll(), new MouseButtonQueue.Transition(1, 50, 60, 12));
        check(queue.poll(), new MouseButtonQueue.Transition(0, 51, 61, 13));
        if (queue.poll() != null) throw new AssertionError("Unexpected extra input");
        queue.press(1, 20, 30, 14);
        queue.cancel();
        if (!queue.poll().cancelled() || queue.poll() != null) {
            throw new AssertionError("Focus loss must discard queued presses");
        }
        System.out.println("MouseButtonQueueTest passed");
    }

    private static void check(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected);
    }
}
