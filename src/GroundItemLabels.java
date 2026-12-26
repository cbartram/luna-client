import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The names of the items on the ground, drawn over the game world and under the interface.
 * <p>
 * The same items of a tile share one line, with their amount when it is more than one. The lines of a tile are stacked
 * with the most valuable on top. A line's value is the amount times the value the item has in the cache, which is the
 * only price the client knows; a note has the value of its item and a coin is worth one. The value picks the colour and
 * can hide the line.
 * <p>
 * The lines of a tile are worked out when its pile or a setting changes, not for each frame.
 *
 * @author cbartram
 */
final class GroundItemLabels {
    /** The most items a tile names. A line under them counts the rest. */
    static final int MAX_LINES = 6;
    /** The most lines of a frame. The nearest piles get them, so a crowded floor does not slow the frames down. */
    static final int MAX_FRAME_LINES = 250;
    /** The most an amount can be in the server's ground item packets, so a pile of this many may be larger. */
    static final int LARGEST_SENT_AMOUNT = 0xffff;
    static final int COINS = 995;
    /** The values of the choices for the lowest value that is shown, in the order of their names. */
    static final int[] MINIMUM_VALUES = {0, 10, 100, 1_000, 5_000, 10_000, 20_000, 50_000, 100_000, 1_000_000};
    /** The choices for the colours, and the lowest value of each colour after white for each of them. */
    static final String[] COLOUR_MODES = {"Standard", "Low", "Off"};
    static final int[][] TIERS = {{20_000, 100_000, 1_000_000, 10_000_000}, {1_000, 10_000, 50_000, 100_000}, {}};
    static final int WHITE = 0xffffff;
    /** The colours of the tiers: blue, green, orange and pink. */
    static final int[] TIER_COLOURS = {0x66b2ff, 0x99ff99, 0xff9600, 0xff66b2};
    static final int LINE_HEIGHT = 12;
    /** How far above the ground, or above a table that holds the items, the lowest line is. 128 units are a tile. */
    private static final int LIFT = 20;
    private static final int SCENE = 104;

    /** A line of a label. */
    record Line(String text, int colour) {
    }

    /** What the lines of a pile depend on, besides the pile. */
    private record Style(int minimum, boolean values, int colours, boolean modernModels) {
    }

    /** A pile that is in view: where its lowest line goes and how far it is from the camera. */
    private record Placed(List<Line> lines, int x, int y, double depth) {
    }

    private final client game;
    /** Keyed by the pile's list, which moves with its tile when the scene is loaded around another place. */
    private final Map<LinkedList, List<Line>> piles = new WeakHashMap<>();
    private final WorldProjection camera = new WorldProjection();
    private final List<Placed> placed = new ArrayList<>();
    private Style style;

    GroundItemLabels(client game) {
        this.game = game;
    }

    /** Forgets the lines of a pile whose items changed. */
    void changed(LinkedList pile) {
        piles.remove(pile);
    }

    /**
     * Draws the labels of the player's plane through the drawing area that {@link client#bindOverheads} set up.
     *
     * @param radius  how many tiles from the camera the world is drawn
     * @param highest the highest plane the world view draws, above the player's when roofs are drawn
     */
    void draw(JagFont font, int radius, int highest) {
        ClientSettings settings = client.settings;
        if (!settings.groundItemLabels || game.groundItems == null) return;
        Style wanted = new Style(settings.groundItemMinValue, settings.groundItemValues, settings.groundItemColours,
                settings.modernModels);
        if (!wanted.equals(style)) {
            style = wanted;
            piles.clear();
        }
        camera.set(game.anInt1216, game.anInt1217, game.anInt1218, game.anInt1219, game.anInt1220,
                ThreeDimensionalCanvas.halfParentWidth, ThreeDimensionalCanvas.halfParentHeight,
                SceneGraph.viewportProjectionScale());
        collect(radius, highest);
        // the near ones last, so that they are on top
        placed.sort(Comparator.comparingDouble(Placed::depth).reversed());
        int from = placed.size();
        for (int lines = 0; from > 0 && lines + placed.get(from - 1).lines.size() <= MAX_FRAME_LINES; from--)
            lines += placed.get(from - 1).lines.size();
        for (Placed label : placed.subList(from, placed.size())) {
            int y = label.y;
            // the last line is the lowest
            for (int index = label.lines.size() - 1; index >= 0; index--, y -= LINE_HEIGHT) {
                Line line = label.lines.get(index);
                font.drawString(line.text, line.colour, label.x - font.method473(line.text, (byte) -53) / 2, y, true,
                        false);
            }
        }
        placed.clear();
    }

    private void collect(int radius, int highest) {
        int plane = game.plane;
        int width = ThreeDimensionalCanvas.halfParentWidth * 2, height = ThreeDimensionalCanvas.halfParentHeight * 2;
        int lastX = Math.min(SCENE - 1, camera.cameraTileX() + radius);
        int lastY = Math.min(SCENE - 1, camera.cameraTileY() + radius);
        for (int x = Math.max(0, camera.cameraTileX() - radius); x <= lastX; x++) {
            for (int y = Math.max(0, camera.cameraTileY() - radius); y <= lastY; y++) {
                LinkedList pile = game.groundItems[plane][x][y];
                if (pile == null || highest > plane && (game.aByteArrayArrayArray1125[plane][x][y] & 4) != 0)
                    continue;
                int unitX = x * 128 + 64, unitY = y * 128 + 64;
                Tile tile = game.sceneGraph.tiles[plane][x][y];
                int table = tile == null || tile.aClass10_1406 == null ? 0 : tile.aClass10_1406.anInt180;
                if (!camera.look(unitX, game.getFloorDrawHeight(unitY, unitX, plane) - table - LIFT, unitY)) continue;
                double screenX = camera.screenX(), screenY = camera.screenY();
                // a wide name can reach into the view from a little outside it
                if (screenX < -100 || screenX > width + 100 || screenY < 0
                        || screenY > height + (MAX_LINES + 1) * LINE_HEIGHT) continue;
                List<Line> lines = piles.computeIfAbsent(pile, this::lines);
                if (!lines.isEmpty())
                    placed.add(new Placed(lines, game.overheadX((int) Math.round(screenX)),
                            game.overheadY((int) Math.round(screenY)), camera.depth()));
            }
        }
    }

    /** The lines of a pile from the top one down. */
    List<Line> lines(LinkedList pile) {
        record Stack(String name, int id, long amount, boolean more, long value) {
        }
        Map<Integer, long[]> amounts = new LinkedHashMap<>();
        for (GroundItem item = (GroundItem) pile.first(); item != null; item = (GroundItem) pile.next()) {
            long[] total = amounts.computeIfAbsent(item.id, id -> new long[2]);
            total[0] += Math.max(1, item.amount);
            if (item.amount >= LARGEST_SENT_AMOUNT) total[1] = 1;
        }
        List<Stack> stacks = new ArrayList<>();
        amounts.forEach((id, total) -> {
            ItemDefinition definition = ItemDefinition.forId(id);
            if (definition.name == null) return;
            long value = total[0] * (id == COINS ? 1 : Math.max(0, definition.value));
            if (value >= style.minimum)
                stacks.add(new Stack(definition.name, id, total[0], total[1] != 0, value));
        });
        stacks.sort(Comparator.comparingLong(Stack::value).reversed().thenComparing(Stack::name)
                .thenComparingInt(Stack::id));
        List<Line> lines = new ArrayList<>();
        for (Stack stack : stacks.subList(0, Math.min(MAX_LINES, stacks.size()))) {
            String text = stack.name;
            String more = stack.more ? "+" : "";
            if (stack.amount > 1) text += " (" + shortNumber(stack.amount) + more + ")";
            // what coins are worth is their amount, which is there already
            if (style.values && stack.id != COINS) text += " (" + shortNumber(stack.value) + more + " gp)";
            lines.add(new Line(text, colour(stack.value, style.colours)));
        }
        if (stacks.size() > MAX_LINES) lines.add(new Line("+" + (stacks.size() - MAX_LINES) + " more", WHITE));
        return lines;
    }

    /** A number as short as the client writes it on a stack: whole below 100K, then thousands and millions. */
    static String shortNumber(long number) {
        if (number < 100_000) return String.format(java.util.Locale.ROOT, "%,d", number);
        return number < 10_000_000 ? number / 1_000 + "K" : number / 1_000_000 + "M";
    }

    /** One of the round numbers of the settings, in the largest unit it is a whole number of. */
    static String threshold(int number) {
        if (number >= 1_000_000) return number / 1_000_000 + "M";
        return number >= 1_000 ? number / 1_000 + "K" : String.valueOf(number);
    }

    static int colour(long value, int mode) {
        int[] tiers = TIERS[mode];
        for (int tier = tiers.length - 1; tier >= 0; tier--) {
            if (value >= tiers[tier]) return TIER_COLOURS[tier];
        }
        return WHITE;
    }

    /** What the settings page says about where the values come from and what the chosen colours mean. */
    static String explanation(int mode) {
        String text = "A value is the item's value in the game, times the amount. It is not a market price.";
        int[] tiers = TIERS[mode];
        if (tiers.length == 0) return text;
        return text + " Blue from " + threshold(tiers[0]) + ", green from " + threshold(tiers[1]) + ", orange from "
                + threshold(tiers[2]) + " and pink from " + threshold(tiers[3]) + ".";
    }
}
