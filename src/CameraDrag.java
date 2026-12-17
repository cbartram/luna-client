import java.awt.Point;

/**
 * Turns and tilts the camera while the middle mouse button is held and dragged over the game view, as the newer game's
 * "Middle mouse button controls the camera" setting does.
 * <p>
 * Like the newer game, the drag sets the same camera speeds the arrow keys set ({@code anInt1253} for the yaw and
 * {@code anInt1254} for the pitch), so the turn eases in and out and keeps the pitch limits of the arrow keys. The
 * speed is twice the distance between the mouse and an anchor that moves halfway to the mouse every game update, which
 * turns the camera by about {@link #UNITS_PER_PIXEL} units for every pixel dragged. Dragging right turns the camera the
 * way the left arrow key does, and dragging down raises it the way the up arrow key does.
 * <p>
 * Movement is counted in unscaled screen pixels, so the feel does not change with the interface scale. Everything here
 * runs on the game thread; the applets only collect the movement.
 */
final class CameraDrag {

    /** About how many camera units one dragged pixel turns: 2048 yaw units make a full turn. */
    static final int UNITS_PER_PIXEL = 2;

    private boolean dragging;
    /** Pixels between the mouse and the anchor, on each axis. */
    private int remainingX, remainingY;

    /**
     * Applies the middle button input gathered since the last game update, before the camera moves.
     *
     * @param game    the client
     * @param pressed whether the middle button went down since the last update
     * @param held    whether the middle button is down now
     * @param dx      screen pixels moved right while it was down
     * @param dy      screen pixels moved down while it was down
     */
    void input(client game, boolean pressed, boolean held, int dx, int dy) {
        if (pressed) {
            dragging = canStart(game);
            remainingX = 0;
            remainingY = 0;
        }
        if (dragging) {
            remainingX += dx;
            remainingY += dy;
        }
        if (!held) {
            dragging = false;
        }
    }

    /** True while a drag that started over the game view turns the camera. */
    boolean dragging() {
        return dragging;
    }

    /**
     * Sets the camera speeds for this game update, after the arrow keys set theirs, so a drag wins over a held key as
     * in the newer game. Does nothing unless a drag is under way; the speeds then slow down as they do after a key is
     * let go.
     */
    void steer(client game) {
        if (!dragging) {
            return;
        }
        game.anInt1253 = yawSpeed(remainingX);
        game.anInt1254 = pitchSpeed(remainingY);
        if (remainingX != 0 || remainingY != 0) {
            // tell the server about the new angle, as turning with the arrow keys does
            game.aBoolean1265 = true;
        }
        remainingX = follow(remainingX);
        remainingY = follow(remainingY);
    }

    /** The yaw speed for a horizontal distance: dragging right lowers the yaw, as the left arrow key does. */
    static int yawSpeed(int remaining) {
        return -remaining * UNITS_PER_PIXEL;
    }

    /** The pitch speed for a vertical distance: dragging down raises the camera, as the up arrow key does. */
    static int pitchSpeed(int remaining) {
        return remaining * UNITS_PER_PIXEL;
    }

    /** The distance left after the anchor moves halfway to the mouse. */
    static int follow(int remaining) {
        return remaining / 2;
    }

    /**
     * True if a middle press at the mouse may start a drag: the setting is on, the player is in the game, no menu is
     * open, and the mouse is over the game view itself, not over a panel, an orb or an interface open in the view.
     */
    static boolean canStart(client game) {
        ClientLayout layout = game.layout;
        if (!client.settings.middleMouseCamera || !game.isLoggedIn || layout == null || game.isContextMenuActive
                || game.anInt1053 != -1 || game.worldMapOpen()) {
            return false;
        }
        int x = game.mouseX, y = game.mouseY;
        if (!layout.isInViewport(x, y, game.chatClickThrough()) || layout.isOverStatusOrb(x, y)) {
            return false;
        }
        if (game.anInt1169 != -1 && JagInterface.interfaces != null && game.anInt1169 < JagInterface.interfaces.length) {
            JagInterface modal = JagInterface.forId(game.anInt1169);
            if (modal != null) {
                Point origin = layout.modalOrigin(modal.width, modal.height);
                int left = layout.viewport.x + origin.x, top = layout.viewport.y + origin.y;
                if (x >= left && y >= top && x < left + game.interfaceWidth(modal)
                        && y < top + game.interfaceHeight(modal)) {
                    return false;
                }
            }
        }
        return true;
    }
}
