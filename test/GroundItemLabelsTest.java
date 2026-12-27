import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * Checks the names of the items on the ground: their text, amounts, colours, order and limits, when they are worked out
 * again, where they are drawn and which piles get none, and their settings.
 *
 * @author cbartram
 */
public final class GroundItemLabelsTest {
    private static final int WIDTH = 512, HEIGHT = 334, GROUND = 0x204020;
    private static final int BONES = 526, SCIMITAR = 1333, WHIP = 4151, PARTYHAT = 1038, COINS = 995;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            ClientSettings previousSettings = client.settings;
            Player previousPlayer = client.thisPlayer;
            ItemDefinition[] previousItems = ItemDefinition.cache;
            int previousX = ThreeDimensionalCanvas.halfParentWidth, previousY = ThreeDimensionalCanvas.halfParentHeight;
            int[] previousOffsets = ThreeDimensionalCanvas.lineOffsets;
            try {
                client.settings = new ClientSettings();
                ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
                defineItems();
                numbersAndColours();
                text();
                orderAndLimits();
                recomputed();
                drawing();
                crowd();
                neighbours();
                turning();
                fullAmounts();
                settingsRows(fixture);
            } finally {
                client.settings = previousSettings;
                client.thisPlayer = previousPlayer;
                ItemDefinition.cache = previousItems;
                ThreeDimensionalCanvas.halfParentWidth = previousX;
                ThreeDimensionalCanvas.halfParentHeight = previousY;
                ThreeDimensionalCanvas.lineOffsets = previousOffsets;
            }
            System.out.println("GroundItemLabelsTest passed");
        }
    }

    /** As many definitions as the client keeps, so that none is read from a cache. */
    private static void defineItems() {
        String[] names = {"Bones", "Rune scimitar", "Abyssal whip", "Red partyhat", "Coins", "Rune scimitar", "Ashes",
                "Bread", "Clay", "Dye"};
        int[] ids = {BONES, SCIMITAR, WHIP, PARTYHAT, COINS, SCIMITAR + 1, 592, 2309, 434, 1763};
        int[] values = {1, 25_600, 120_001, 1, 1, 25_600, 2, 12, 3, 5};
        ItemDefinition.cache = new ItemDefinition[10];
        for (int index = 0; index < 10; index++) {
            ItemDefinition item = ItemDefinition.cache[index] = new ItemDefinition();
            item.id = ids[index];
            item.name = names[index];
            item.value = values[index];
        }
    }

    private static void numbersAndColours() {
        long[] numbers = {1, 1_234, 99_999, 100_000, 9_999_999, 10_000_000};
        String[] written = {"1", "1,234", "99,999", "100K", "9999K", "10M"};
        for (int index = 0; index < numbers.length; index++) {
            equal(written[index], GroundItemLabels.shortNumber(numbers[index]), "number " + numbers[index]);
        }
        long[] values = {19_999, 20_000, 100_000, 1_000_000, 10_000_000};
        int[] colours = {0xffffff, 0x66b2ff, 0x99ff99, 0xff9600, 0xff66b2};
        for (int index = 0; index < values.length; index++) {
            equal(colours[index], GroundItemLabels.colour(values[index], 0), "standard colour of " + values[index]);
            equal(0xffffff, GroundItemLabels.colour(values[index], 2), "no colour of " + values[index]);
        }
        equal(0xffffff, GroundItemLabels.colour(999, 1), "the low tiers start at 1K");
        equal(0x66b2ff, GroundItemLabels.colour(1_000, 1), "1K in the low tiers");
        equal(0xff66b2, GroundItemLabels.colour(100_000, 1), "100K in the low tiers");
    }

    private static void text() throws Exception {
        client game = newClient();
        equal(List.of("Bones"), texts(game, BONES, 1), "one item");
        equal(List.of("Bones (3)"), texts(game, BONES, 1, BONES, 1, BONES, 1), "the same items share a line");
        equal(List.of("Coins (1,234)"), texts(game, COINS, 1_234), "coins");
        equal(List.of("Coins (65,535+)"), texts(game, COINS, 65_535), "the most the server can send");
        client.settings.groundItemValues = true;
        game = newClient();
        equal(List.of("Coins (1,234)"), texts(game, COINS, 1_234), "coins do not repeat their value");
        equal(List.of("Rune scimitar (25,600 gp)"), texts(game, SCIMITAR, 1), "value behind the name");
        equal(List.of("Bones (7) (7 gp)"), texts(game, BONES, 7), "the value of a stack");
        client.settings.groundItemValues = false;
    }

    private static void orderAndLimits() throws Exception {
        client game = newClient();
        // a stack is worth its amount times the value, so the coins beat the scimitar
        equal(List.of("Abyssal whip", "Coins (30,000)", "Rune scimitar", "Bones"),
                texts(game, BONES, 1, SCIMITAR, 1, COINS, 30_000, WHIP, 1), "the most valuable is on top");
        equal(List.of("Bones", "Red partyhat"), texts(game, PARTYHAT, 1, BONES, 1), "equal values go by name");
        equal(texts(game, PARTYHAT, 1, BONES, 1), texts(game, BONES, 1, PARTYHAT, 1), "and not by the drop");
        List<GroundItemLabels.Line> lines = lines(game, BONES, 1, SCIMITAR, 1, WHIP, 1, PARTYHAT, 1, COINS, 5, 592, 1,
                2309, 1, 434, 1);
        equal(GroundItemLabels.MAX_LINES + 1, lines.size(), "a tile has a limit");
        equal("+2 more", lines.get(GroundItemLabels.MAX_LINES).text(), "the rest is counted");
        equal(0x99ff99, lines.get(0).colour(), "the whip's colour");
        client.settings.groundItemMinValue = 20_000;
        game = newClient();
        equal(List.of("Abyssal whip", "Rune scimitar"), texts(game, BONES, 1, SCIMITAR, 1, WHIP, 1, COINS, 19_999),
                "the lowest value that is shown");
        equal(List.of("Coins (20,000)"), texts(game, COINS, 20_000), "the lowest value itself is shown");
        equal(List.of(), texts(game, BONES, 1), "a pile without a line");
        client.settings.groundItemMinValue = 0;
    }

    /** The lines are kept until the client changes the pile or a setting changes. */
    private static void recomputed() throws Exception {
        client game = newClient();
        put(game, 0, 50, 52, BONES, 1);
        int[] one = frame(game, 25, null);
        LinkedList pile = game.groundItems[0][50][52];
        pile.addLast(item(WHIP, 1));
        check(Arrays.equals(one, frame(game, 25, null)), "a pile is not read again for every frame");
        game.method26(50, 52);
        int[] two = frame(game, 25, null);
        check(!Arrays.equals(one, two), "a changed pile is read again");
        client.settings.groundItemMinValue = 100;
        int[] few = frame(game, 25, null);
        check(!Arrays.equals(two, few), "a changed setting is applied at once");
        client.settings.groundItemMinValue = 0;
        check(Arrays.equals(two, frame(game, 25, null)), "and so is changing it back");
    }

    private static void drawing() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("GroundItemLabelsTest: no data/bootstrap cache, skipped the drawing checks");
            return;
        }
        JagFont font = font(cache);
        client game = newClient();
        check(untouched(frame(game, 25, font)), "nothing on the ground");
        put(game, 0, 50, 52, BONES, 1);
        int[] shown = frame(game, 25, font);
        int[] box = box(shown);
        game.calcEntityScreenPos(50 * 128 + 64, 20, 52 * 128 + 64, -214);
        check(Math.abs((box[0] + box[2]) / 2 - game.anInt932) <= 2 && box[3] <= game.anInt933 + 3
                && box[3] > game.anInt933 - 12, "the name is over the item: " + Arrays.toString(box));

        put(game, 0, 50, 52, WHIP, 1);
        int[] stacked = box(frame(game, 25, font));
        check(stacked[1] <= box[1] - GroundItemLabels.LINE_HEIGHT + 1 && Math.abs(stacked[3] - box[3]) <= 3,
                "a second line goes above");

        client.settings.groundItemLabels = false;
        check(untouched(frame(game, 25, font)), "turned off");
        client.settings.groundItemLabels = true;
        game.plane = 1;
        check(untouched(frame(game, 25, font)), "items of another plane");
        game.plane = 0;
        check(untouched(frame(game, 1, font)), "beyond what is drawn");
        game.aByteArrayArrayArray1125[0][50][52] = 4;
        check(untouched(frame(game, 25, font)), "under a roof that is drawn");
        check(!untouched(frame(game, 25, 0, font)), "under a roof that is left out");
        game.aByteArrayArrayArray1125[0][50][52] = 0;

        game.anInt1220 = 1024;
        check(untouched(frame(game, 25, font)), "behind the camera");
        lookAt(game, 0);

        int[] flat = box(frame(game, 25, font));
        game.sceneGraph.tiles[0][50][52].aClass10_1406.anInt180 = 100;
        check(box(frame(game, 25, font))[3] < flat[3] - 10, "on a table the name is higher");
        game.sceneGraph.tiles[0][50][52].aClass10_1406.anInt180 = 0;
        // a bridge: the tile has the heights of the plane above
        game.aByteArrayArrayArray1125[1][50][52] = 2;
        for (int x = 50; x <= 51; x++)
            for (int y = 52; y <= 53; y++) game.intGroundArray[1][x][y] = -200;
        check(box(frame(game, 25, font))[3] < flat[3] - 20, "on a bridge the name is higher");
        game.aByteArrayArrayArray1125[1][50][52] = 0;

        // a window that is twice the size of what is drawn for it: the name is where the item is, and as large
        int[] small = box(frame(game, 25, font));
        InterfaceRaster scaled = new InterfaceRaster(new GameCanvasSize(WIDTH * 2, HEIGHT * 2, WIDTH, HEIGHT));
        Field overheads = client.class.getDeclaredField("overheadRaster");
        overheads.setAccessible(true);
        overheads.set(game, scaled);
        ThreeDimensionalCanvas.init3D(WIDTH * 2, HEIGHT * 2);
        int[] pixels = new int[WIDTH * 2 * HEIGHT * 2];
        Arrays.fill(pixels, GROUND);
        scaled.bind(pixels);
        game.groundItemLabels().draw(font, 25, 3);
        Drawable.putPixels(1, 1, new int[1]);
        int[] big = box(pixels, WIDTH * 2);
        check(Math.abs((big[2] - big[0]) - 2 * (small[2] - small[0])) <= 4, "the text is scaled with the interface");
        overheads.set(game, null);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
    }

    /** A frame has a limit on its lines, which the nearest piles get. */
    private static void crowd() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) return;
        JagFont font = font(cache);
        int width = 2000, height = 1400, columns = 25, rows = 12;
        ThreeDimensionalCanvas.init3D(width, height);
        client game = newClient();
        for (int x = 0; x < columns; x++)
            for (int y = 0; y < rows; y++) put(game, 0, 38 + x, 45 + y, BONES, 1);
        int[] all = new int[width * height], nearest = new int[width * height];
        Drawable.putPixels(width, height, all);
        game.groundItemLabels().draw(font, 25, 3);
        // the two rows that are farthest away
        int beyond = columns * rows - GroundItemLabels.MAX_FRAME_LINES;
        for (int x = 0; x < columns; x++)
            for (int y = rows - beyond / columns; y < rows; y++) game.groundItems[0][38 + x][45 + y] = null;
        Drawable.putPixels(width, height, nearest);
        game.groundItemLabels().draw(font, 25, 3);
        Drawable.putPixels(1, 1, new int[1]);
        check(Arrays.equals(all, nearest), "the farthest piles are left out");
        check(Arrays.stream(all).anyMatch(pixel -> pixel != 0), "the others are drawn");
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
    }

    /** The names of piles side by side do not cover each other, and a lone pile's name stays where the pile is. */
    private static void neighbours() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) return;
        JagFont font = font(cache);
        client game = newClient();
        put(game, 0, 50, 52, WHIP, 1);
        frame(game, 25, font);
        Rectangle alone = game.groundItemLabels().drawn().get(0);
        put(game, 0, 51, 52, PARTYHAT, 1);
        frame(game, 25, font);
        List<Rectangle> two = game.groundItemLabels().drawn();
        check(two.contains(alone), "one of two keeps its place: " + two);
        apart(two, 2, "two piles side by side");

        game = newClient();
        for (int x = 48; x < 53; x++)
            for (int y = 49; y < 54; y++) {
                put(game, 0, x, y, WHIP, 1);
                put(game, 0, x, y, COINS, 1_000);
            }
        frame(game, 25, font);
        List<Rectangle> block = game.groundItemLabels().drawn();
        apart(block, 25, "a block of piles");
        for (int again = 0; again < 3; again++) {
            frame(game, 25, font);
            equal(block, game.groundItemLabels().drawn(), "nothing moves while the camera stands still");
        }
    }

    /** While the camera turns, the names stay apart, and turning there and back does not make them change places. */
    private static void turning() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) return;
        JagFont font = font(cache);
        client game = newClient();
        for (int x = 48; x < 53; x++)
            for (int y = 49; y < 54; y++) put(game, 0, x, y, (x + y) % 2 == 0 ? WHIP : BONES, 1);
        for (int yaw = 0; yaw < 2048; yaw += 16) {
            lookAt(game, yaw);
            frame(game, 25, font);
            apart(game.groundItemLabels().drawn(), 25, "turned to " + yaw);
            lookAt(game, yaw + 2 & 2047);
            frame(game, 25, font);
            lookAt(game, yaw);
            frame(game, 25, font);
            List<Rectangle> here = game.groundItemLabels().drawn();
            lookAt(game, yaw + 2 & 2047);
            frame(game, 25, font);
            lookAt(game, yaw);
            frame(game, 25, font);
            equal(here, game.groundItemLabels().drawn(), "no flicker at " + yaw);
        }
    }

    private static void apart(List<Rectangle> labels, int count, String what) {
        equal(count, labels.size(), what + ", labels");
        for (int first = 0; first < labels.size(); first++)
            for (int second = first + 1; second < labels.size(); second++)
                check(!labels.get(first).intersects(labels.get(second)),
                        what + ": " + labels.get(first) + " covers " + labels.get(second));
    }

    /** The packets with four byte amounts, which the server sends for stacks of 65,535 and more. */
    private static void fullAmounts() throws Exception {
        client game = newClient();
        game.placementX = 48;
        game.placementY = 48;
        // coins as 107 sends them to a client that has not said that it reads more
        put(game, 0, 50, 52, COINS, 65_535);
        equal(List.of("Coins (65,535+)"), texts(game.groundItemLabels(), game.groundItems[0][50][52]),
                "a capped stack");
        int offset = 2 << 4 | 4;
        packet(game, 12, out -> {
            out.putByte(offset);
            out.putShort(COINS);
            out.putInt(65_535);
            out.putInt(100_000);
        });
        equal(List.of("Coins (100K)"), texts(game.groundItemLabels(), game.groundItems[0][50][52]),
                "the true amount");
        packet(game, 12, out -> {
            out.putByte(offset);
            out.putShort(COINS);
            out.putInt(100_000);
            out.putInt(70_000);
        });
        equal(70_000, ((GroundItem) game.groundItems[0][50][52].first()).amount, "a change of a large stack");

        // one stack of exactly the limit and a larger one, both added in the two byte form
        game.groundItems[0][50][52] = null;
        put(game, 0, 50, 52, COINS, 65_535);
        put(game, 0, 50, 52, COINS, 65_535);
        for (int amount : new int[] {65_535, 100_000}) {
            packet(game, 12, out -> {
                out.putByte(offset);
                out.putShort(COINS);
                out.putInt(65_535);
                out.putInt(amount);
            });
        }
        equal(List.of("Coins (165K)"), texts(game.groundItemLabels(), game.groundItems[0][50][52]),
                "each of two capped stacks gets its own amount");

        game.groundItems[0][50][52] = null;
        packet(game, 11, out -> {
            out.putShort(COINS);
            out.putByte(-offset);
            out.putInt(65_535);
        });
        equal(List.of("Coins (65,535)"), texts(game.groundItemLabels(), game.groundItems[0][50][52]),
                "exactly the limit");
        game.groundItems[0][50][52] = null;
        packet(game, 11, out -> {
            out.putShort(COINS);
            out.putByte(-offset);
            out.putInt(Integer.MAX_VALUE);
        });
        equal(Integer.MAX_VALUE, ((GroundItem) game.groundItems[0][50][52].first()).amount, "the largest stack");
    }

    private static List<String> texts(GroundItemLabels labels, LinkedList pile) {
        labels.draw(null, 0, 0);
        return labels.lines(pile).stream().map(GroundItemLabels.Line::text).toList();
    }

    private static void packet(client game, int opcode, java.util.function.Consumer<JagBuffer> body) {
        JagBuffer buffer = new JagBuffer(new byte[64]);
        body.accept(buffer);
        buffer.position = 0;
        game.parsePlacementPacket(buffer, opcode);
    }

    private static void settingsRows(ClientConfigurationFixture fixture) throws Exception {
        check(client.settings.groundItemLabels && client.settings.groundItemMinValue == 0
                && !client.settings.groundItemValues && client.settings.groundItemColours == 0, "the defaults");
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Overlays");
        panel.use(OptionsRows.button(panel, "Ground items"), false);
        panel.use(OptionsRows.element(panel, "Item names", 0), false);
        panel.use(OptionsRows.element(panel, "Show values", 0), false);
        panel.use(OptionsRows.element(panel, "Value colours", OptionsPanel.NEXT), false);
        game.setGroundItemMinValue(5_000);
        ClientSettings loaded = ClientSettings.load();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check(!loaded.groundItemLabels && loaded.groundItemValues && loaded.groundItemColours == 1
                && loaded.groundItemMinValue == 5_000, "the settings are saved and read back");
        equal("5000", saved.getProperty("groundItemMinValue"), "the saved value");
        client.settings = new ClientSettings();
    }

    private static List<GroundItemLabels.Line> lines(client game, int... items) {
        LinkedList pile = new LinkedList();
        for (int index = 0; index < items.length; index += 2) pile.addLast(item(items[index], items[index + 1]));
        // a frame takes over the settings, as in the game
        game.groundItemLabels().draw(null, 0, 0);
        return game.groundItemLabels().lines(pile);
    }

    private static List<String> texts(client game, int... items) {
        return lines(game, items).stream().map(GroundItemLabels.Line::text).toList();
    }

    private static GroundItem item(int id, int amount) {
        GroundItem item = new GroundItem();
        item.id = id;
        item.amount = amount;
        return item;
    }

    private static void put(client game, int plane, int x, int y, int id, int amount) {
        if (game.groundItems[plane][x][y] == null) game.groundItems[plane][x][y] = new LinkedList();
        game.groundItems[plane][x][y].addLast(item(id, amount));
        game.method26(x, y);
    }

    private static int[] frame(client game, int radius, JagFont font) throws Exception {
        return frame(game, radius, 3, font);
    }

    /** A frame of bare ground with the labels on it. Without a font only the piles' lines are kept and compared. */
    private static int[] frame(client game, int radius, int highest, JagFont font) throws Exception {
        int[] pixels = new int[WIDTH * HEIGHT];
        Arrays.fill(pixels, GROUND);
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        if (font == null) {
            Path cache = InterfaceKeysTest.bootstrapCache();
            if (cache == null) return pixels;
            font = font(cache);
        }
        game.groundItemLabels().draw(font, radius, highest);
        return pixels;
    }

    private static JagFont font(Path cache) throws Exception {
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            return new JagFont(new Archive(new FileStore(1, FileStore.MOST_BYTES, data, index).get(1)), "p11_full",
                    false);
        }
    }

    private static boolean untouched(int[] pixels) {
        return Arrays.stream(pixels).allMatch(pixel -> pixel == GROUND);
    }

    private static int[] box(int[] pixels) {
        return box(pixels, WIDTH);
    }

    /** The left, top, right and bottom of what was drawn. */
    private static int[] box(int[] pixels, int width) {
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1};
        for (int index = 0; index < pixels.length; index++) {
            if (pixels[index] == GROUND) continue;
            box[0] = Math.min(box[0], index % width);
            box[1] = Math.min(box[1], index / width);
            box[2] = Math.max(box[2], index % width);
            box[3] = Math.max(box[3], index / width);
        }
        check(box[2] >= 0, "something is drawn");
        return box;
    }

    /** Looks at the tile of the player, 50 50, from above and south of it. */
    private static void lookAt(client game, int yaw) {
        int pitch = 256, distance = 600 + pitch * 3;
        int flat = distance * ThreeDimensionalCanvas.cosineTable[pitch] >> 16;
        game.anInt1216 = 50 * 128 + 64 + (flat * ThreeDimensionalCanvas.sineTable[yaw] >> 16);
        game.anInt1217 = -50 - (distance * ThreeDimensionalCanvas.sineTable[pitch] >> 16);
        game.anInt1218 = 50 * 128 + 64 - (flat * ThreeDimensionalCanvas.cosineTable[yaw] >> 16);
        game.anInt1219 = pitch;
        game.anInt1220 = yaw;
    }

    private static client newClient() throws Exception {
        Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) theUnsafe.get(null)).allocateInstance(client.class);
        game.groundItems = new LinkedList[4][104][104];
        game.aByteArrayArrayArray1125 = new byte[4][104][104];
        game.intGroundArray = new int[4][105][105];
        game.sceneGraph = new SceneGraph(game.intGroundArray, 104, 4, 104, (byte) 5);
        client.thisPlayer = new Player();
        lookAt(game, 0);
        return game;
    }

    private static void equal(Object expected, Object actual, String what) {
        check(expected.equals(actual), what + ": expected " + expected + ", not " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
