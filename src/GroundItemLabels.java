import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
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
 * <p>
 * The labels of neighbouring tiles do not overlap. Each goes where its pile is on the screen, unless a label of a pile
 * that is lower on the screen is there; then it moves up above that one. Which label gives way is kept from frame to
 * frame, so that labels do not change places back and forth while the camera moves.
 *
 * @author cbartram
 */
final class GroundItemLabels {
    /** The most items a tile names. A line under them counts the rest. */
    static final int MAX_LINES = 6;
    /** The most lines of a frame. The nearest piles get them, so a crowded floor does not slow the frames down. */
    static final int MAX_FRAME_LINES = 250;
    /**
     * The most an amount can be in the two byte ground item packets. A server that knows no larger ones sends every
     * larger stack as this many.
     */
    static final int LARGEST_SENT_AMOUNT = 0xffff;
    static final int COINS = 995;
    /** The values of the choices for the lowest value that is shown, in the order of their names. */
    static final int[] MINIMUM_VALUES = {0, 10, 100, 1_000, 5_000, 10_000, 20_000, 50_000, 100_000, 1_000_000};
    /** The choices for the colours. The amounts of the last one are the player's own. */
    static final String[] COLOUR_MODES = {"Standard", "Low", "Off", "Custom"};
    static final int CUSTOM = 3;
    /** The lowest value of each colour after white, for each choice before {@link #CUSTOM}. */
    private static final int[][] TIERS = {{20_000, 100_000, 1_000_000, 10_000_000}, {1_000, 10_000, 50_000, 100_000},
            {}};
    static final int WHITE = 0xffffff;
    static final String[] TIER_NAMES = {"Blue", "Green", "Orange", "Pink"};
    /** The colours of the tiers, and the formatting codes that {@link JagFont} draws them for. */
    static final int[] TIER_COLOURS = {0x66b2ff, 0x99ff99, 0xff9600, 0xff66b2};
    static final String[] TIER_TAGS = {"@gi1@", "@gi2@", "@gi3@", "@gi4@"};
    /** The colour of an item's name in the menu when its value has none. */
    private static final String MENU_TAG = "@lre@";
    static final int LINE_HEIGHT = 12;
    /** The room between two labels that stand beside each other. */
    private static final int GAP = 2;
    /** How much further than {@link #GAP} a label that had to move stays clear, so that it does not flicker back. */
    private static final int SLACK = 6;
    /** How much lower on the screen a pile has to be than the one before it to take its place. */
    private static final int SWAP_MARGIN = LINE_HEIGHT;
    /** How far above the ground, or above a table that holds the items, the lowest line is. 128 units are a tile. */
    private static final int LIFT = 20;
    private static final int SCENE = 104;

    /** A line of a label. */
    record Line(String text, int colour) {
    }

    /** What the lines of a pile depend on, besides the pile. */
    private record Style(int minimum, boolean values, List<Integer> tiers, boolean modernModels) {
    }

    /** The label of a pile, which is kept from frame to frame while the pile is in view. */
    private static final class Label {
        /** Null until they are worked out. */
        List<Line> lines;
        int[] widths;
        int width;
        /** Where the lowest line goes when nothing is in the way. */
        int x, anchor;
        double depth;
        /** How far above {@link #anchor} the label was drawn. */
        int shift;
        /** The last frame that drew the label, -1 before the first. */
        int frame = -1;

        int bottom() {
            return anchor - shift;
        }

        int top() {
            return bottom() - lines.size() * LINE_HEIGHT;
        }
    }

    private final client game;
    /** Keyed by the pile's list, which moves with its tile when the scene is loaded around another place. */
    private final Map<LinkedList, Label> piles = new WeakHashMap<>();
    private final WorldProjection camera = new WorldProjection();
    private final List<Label> visible = new ArrayList<>();
    /** The labels of the last frame, the ones that keep their place first. */
    private final List<Label> order = new ArrayList<>();
    /** The labels of this frame that have their place, the lowest on the screen first. */
    private final List<Label> placed = new ArrayList<>();
    private Style style;
    private int frame;

    GroundItemLabels(client game) {
        this.game = game;
    }

    /** Forgets the lines of a pile whose items changed. */
    void changed(LinkedList pile) {
        Label label = piles.get(pile);
        if (label != null) label.lines = null;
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
        Style wanted = new Style(settings.groundItemMinValue, settings.groundItemValues,
                Arrays.stream(tiers(settings)).boxed().toList(), settings.modernModels);
        if (!wanted.equals(style)) {
            style = wanted;
            piles.clear();
        }
        camera.set(game.anInt1216, game.anInt1217, game.anInt1218, game.anInt1219, game.anInt1220,
                ThreeDimensionalCanvas.halfParentWidth, ThreeDimensionalCanvas.halfParentHeight,
                SceneGraph.viewportProjectionScale());
        collect(font, radius, highest);
        arrange();
        // the ones that had to give way first, so that the others are on top where their letters touch
        for (int at = order.size() - 1; at >= 0; at--) {
            Label label = order.get(at);
            int y = label.bottom();
            // the last line is the lowest
            for (int index = label.lines.size() - 1; index >= 0; index--, y -= LINE_HEIGHT) {
                Line line = label.lines.get(index);
                font.drawString(line.text, line.colour, label.x - label.widths[index] / 2, y, true, false);
            }
        }
    }

    /** Where the labels of the last frame were drawn, each as wide as its widest line. */
    List<Rectangle> drawn() {
        return order.stream()
                .map(label -> new Rectangle(label.x - label.width / 2, label.top(), label.width,
                        label.lines.size() * LINE_HEIGHT))
                .toList();
    }

    private void collect(JagFont font, int radius, int highest) {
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
                Label label = piles.computeIfAbsent(pile, key -> new Label());
                if (label.lines == null) measure(label, pile, font);
                if (label.lines.isEmpty()) continue;
                label.x = game.overheadX((int) Math.round(screenX));
                label.anchor = game.overheadY((int) Math.round(screenY));
                label.depth = camera.depth();
                visible.add(label);
            }
        }
    }

    private void measure(Label label, LinkedList pile, JagFont font) {
        label.lines = lines(pile);
        label.widths = new int[label.lines.size()];
        label.width = 0;
        for (int index = 0; index < label.widths.length; index++) {
            label.widths[index] = font.method473(label.lines.get(index).text, (byte) -53);
            label.width = Math.max(label.width, label.widths[index]);
        }
    }

    /**
     * Picks the labels of this frame and moves those that would cover another one up. The work grows with the square of
     * their number, which {@link #MAX_FRAME_LINES} bounds.
     */
    private void arrange() {
        visible.sort(Comparator.comparingDouble(label -> label.depth));
        frame++;
        int newcomers = 0;
        for (int at = 0, lines = 0; at < visible.size(); at++) {
            Label label = visible.get(at);
            lines += label.lines.size();
            if (lines > MAX_FRAME_LINES) break;
            if (label.frame != frame - 1) {
                label.shift = 0;
                visible.set(newcomers++, label);
            }
            label.frame = frame;
        }
        order.removeIf(label -> label.frame != frame);
        order.addAll(visible.subList(0, newcomers));
        visible.clear();
        // a label goes ahead of the first one that its pile is clearly lower than, so piles of about the same height
        // stay as they were
        for (int at = 1; at < order.size(); at++) {
            Label label = order.get(at);
            int to = 0;
            while (to < at && label.anchor <= order.get(to).anchor + SWAP_MARGIN) to++;
            if (to < at) {
                order.remove(at);
                order.add(to, label);
            }
        }
        for (Label label : order) place(label);
        placed.clear();
    }

    /** Puts a label at the lowest place above its pile that is free of the labels that have their places. */
    private void place(Label label) {
        int clear = label.shift > 0 ? GAP + SLACK : GAP;
        int height = label.lines.size() * LINE_HEIGHT;
        int bottom = label.anchor;
        // one pass from the lowest one up is enough, because this label only ever moves up
        for (Label other : placed) {
            if (other.top() < bottom && other.bottom() > bottom - height
                    && Math.abs(other.x - label.x) * 2 < other.width + label.width + clear * 2)
                bottom = other.top();
        }
        label.shift = label.anchor - bottom;
        int low = 0, high = placed.size();
        while (low < high) {
            int middle = (low + high) / 2;
            if (placed.get(middle).bottom() > bottom) low = middle + 1;
            else high = middle;
        }
        placed.add(low, label);
    }

    /** The lines of a pile from the top one down. */
    List<Line> lines(LinkedList pile) {
        record Stack(String name, int id, long amount, boolean more, long value) {
        }
        Map<Integer, long[]> amounts = new LinkedHashMap<>();
        for (GroundItem item = (GroundItem) pile.first(); item != null; item = (GroundItem) pile.next()) {
            long[] total = amounts.computeIfAbsent(item.id, id -> new long[2]);
            total[0] += Math.max(1, item.amount);
            // a stack of this many from a server without the larger packets may be larger
            if (item.amount == LARGEST_SENT_AMOUNT && !item.fullAmount) total[1] = 1;
        }
        int[] tiers = style.tiers.stream().mapToInt(Integer::intValue).toArray();
        List<Stack> stacks = new ArrayList<>();
        amounts.forEach((id, total) -> {
            ItemDefinition definition = ItemDefinition.forId(id);
            if (definition.name == null) return;
            long value = value(definition, id, total[0]);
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
            lines.add(new Line(text, colour(stack.value, tiers)));
        }
        if (stacks.size() > MAX_LINES) lines.add(new Line("+" + (stacks.size() - MAX_LINES) + " more", WHITE));
        return lines;
    }

    /** A number as short as the client writes it on a stack: whole below 100K, then thousands and millions. */
    static String shortNumber(long number) {
        if (number < 100_000) return String.format(java.util.Locale.ROOT, "%,d", number);
        return number < 10_000_000 ? number / 1_000 + "K" : number / 1_000_000 + "M";
    }

    /** An amount of the settings, in the largest unit it is a whole number of. */
    static String threshold(int number) {
        if (number >= 1_000_000 && number % 1_000_000 == 0) return number / 1_000_000 + "M";
        if (number >= 1_000 && number % 1_000 == 0) return number / 1_000 + "K";
        return String.format(java.util.Locale.ROOT, "%,d", number);
    }

    private static long value(ItemDefinition definition, int id, long amount) {
        return amount * (id == COINS ? 1 : Math.max(0, definition.value));
    }

    /** The lowest value of each colour after white. None when the colours are off, and 0 for a colour that is not used. */
    static int[] tiers(ClientSettings settings) {
        return settings.groundItemColours == CUSTOM ? settings.groundItemTiers.clone()
                : TIERS[settings.groundItemColours].clone();
    }

    /** The tier with the highest amount that a value reaches, or -1 for none. The amounts may be in any order. */
    private static int tier(long value, int[] tiers) {
        int reached = -1;
        for (int tier = 0; tier < tiers.length; tier++) {
            if (tiers[tier] > 0 && value >= tiers[tier] && (reached < 0 || tiers[tier] >= tiers[reached])) reached = tier;
        }
        return reached;
    }

    static int colour(long value, int[] tiers) {
        int tier = tier(value, tiers);
        return tier < 0 ? WHITE : TIER_COLOURS[tier];
    }

    /** How many of each item a pile holds. It moves the pile's place, so call it before going through the pile. */
    static Map<Integer, Long> amounts(LinkedList pile) {
        Map<Integer, Long> amounts = new HashMap<>();
        for (GroundItem item = (GroundItem) pile.first(); item != null; item = (GroundItem) pile.next()) {
            amounts.merge(item.id, (long) Math.max(1, item.amount), Long::sum);
        }
        return amounts;
    }

    /**
     * An item's name for the menu of its tile, in the colour that its label has when the settings ask for that.
     *
     * @param amount how many of the item the pile holds, which is what the label counts
     */
    static String menuName(ItemDefinition definition, int id, long amount, ClientSettings settings) {
        int tier = settings.groundItemMenuColours ? tier(value(definition, id, amount), tiers(settings)) : -1;
        return (tier < 0 ? MENU_TAG : TIER_TAGS[tier]) + definition.name;
    }

    /** What the settings page shows as the lowest value of a colour. */
    static String tierText(ClientSettings settings, int tier) {
        int[] tiers = tiers(settings);
        return tiers.length == 0 || tiers[tier] == 0 ? "Off" : TIER_TAGS[tier] + threshold(tiers[tier]);
    }

    /** What the settings page says about the values and about how to change them. */
    static final String EXPLANATION = "A value is the item's value in the game, times the amount. It is not a market "
            + "price. Click an amount to type your own, such as 50K, and press Enter. 0 turns a colour off.";
}
