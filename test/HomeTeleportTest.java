import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks Home Teleport in both spellbooks. With the bootstrap cache: it is the first spell, every other spell keeps its
 * order one place further, no spells overlap or leave the spellbook, the tooltip shows on hover and its text fits, the
 * menu clicks the server's virtual button, and all of that survives the client parsing an interface again. Without the
 * cache it checks that other widgets, and a cache without spellbooks, are left alone.
 */
public final class HomeTeleportTest {

    private static final int VARROCK = 1164, WIND_STRIKE = 1152, SMOKE_RUSH = 12939, REGULAR_COUNT = 60;
    private static final int PANEL_WIDTH = 190, PANEL_HEIGHT = 261, BACKGROUND = 0x123456;
    /** The menu action of a widget that is clicked. */
    private static final int CLICK = 352;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] interfaces = JagInterface.interfaces;
            byte[][] data = JagInterface.data;
            try {
                otherCaches();
                Path cache = InterfaceKeysTest.bootstrapCache();
                if (cache == null) {
                    System.out.println("HomeTeleportTest: no data/bootstrap cache, skipped the cache checks");
                } else {
                    cacheChecks(cache);
                }
            } finally {
                JagInterface.interfaces = interfaces;
                JagInterface.data = data;
            }
            System.out.println("HomeTeleportTest passed");
        }
    }

    private static void otherCaches() {
        JagInterface.interfaces = new JagInterface[100];
        JagInterface.data = new byte[100][];
        HomeTeleport.install();
        check(JagInterface.data.length == 100, "a cache without spellbooks gets no spell");

        JagInterface book = layer(HomeTeleport.REGULAR_SPELLS, new int[][] {{1, 0, 0}, {2, 24, 0}});
        HomeTeleport.apply(book);
        check(book.anIntArray258.length == 2, "without the spell's widgets the spellbook stays as it is");

        JagInterface.data = new byte[HomeTeleport.DESCRIPTION + 1][];
        JagInterface.data[HomeTeleport.BUTTON] = new byte[0];
        JagInterface other = layer(147, new int[][] {{1, 0, 0}});
        HomeTeleport.apply(other);
        check(other.anIntArray258.length == 1, "an interface that is no spellbook is left alone");

        JagInterface small = layer(HomeTeleport.ANCIENT_SPELLBOOK, new int[][] {{1, 0, 0}});
        HomeTeleport.apply(small);
        check(small.anIntArray258.length == 1, "an ancient spellbook with other spells is left alone");

        JagInterface full = layer(HomeTeleport.REGULAR_SPELLS, new int[][] {{1, 120, 0}, {2, 144, 0}});
        HomeTeleport.apply(full);
        check(full.anIntArray258.length == 2 && full.anIntArray232[0] == 120, "a full last row has no room for another spell");

        HomeTeleport.apply(book);
        check(Arrays.equals(book.anIntArray258, new int[] {1, 2, HomeTeleport.BUTTON})
                && Arrays.equals(book.anIntArray232, new int[] {24, 48, 0}), "the spells move along by one place");
    }

    private static void cacheChecks(Path cache) throws Exception {
        JagFont[] fonts;
        try (RandomAccessFile file = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, file, index);
            Archive title = new Archive(store.get(1));
            fonts = new JagFont[] {new JagFont(title, "p11_full", false), new JagFont(title, "p12_full", false),
                    new JagFont(title, "b12_full", false), new JagFont(title, "q8_full", true)};
            JagInterface.unpack(-845, fonts, new Archive(store.get(3)), new Archive(store.get(4)));
            // The login tells the server the widgets of the cache, not those that the client adds behind them.
            check(JagInterface.cacheCount == new JagBuffer(new Archive(store.get(3)).get("data")).getShort()
                            && JagInterface.cacheCount < JagInterface.interfaces.length,
                    "the cache has " + JagInterface.cacheCount + " widgets");
        }
        for (int round = 0; round < 2; round++) {
            spellbook(HomeTeleport.REGULAR_SPELLS, REGULAR_COUNT, WIND_STRIKE);
            spellbook(HomeTeleport.ANCIENT_SPELLBOOK, HomeTeleport.ANCIENT_SPELL_COUNT, SMOKE_RUSH);
            spell(fonts);
            // the client clears an interface's children when it closes it, then parses them again
            JagInterface.method200(HomeTeleport.REGULAR_SPELLBOOK);
            JagInterface.method200(HomeTeleport.ANCIENT_SPELLBOOK);
            check(JagInterface.interfaces[HomeTeleport.BUTTON] == null, "closing the spellbook cleared the spell");
        }
        client(HomeTeleport.REGULAR_SPELLBOOK, 1, 11);
        client(HomeTeleport.ANCIENT_SPELLBOOK, 19, HomeTeleport.ANCIENT_ROWS_Y);
    }

    /** The spell comes first, and the cache's spells follow in the cache's order. */
    private static void spellbook(int id, int count, int second) {
        JagInterface layer = JagInterface.forId(id);
        List<Integer> spells = spells(layer);
        check(spells.size() == count + 1, "spellbook " + id + " has " + spells.size() + " spells");
        check(spells.get(0) == HomeTeleport.BUTTON && spells.get(1) == second,
                "Home Teleport is first in spellbook " + id + ", then " + spells.get(1));
        byte[] saved = JagInterface.data[HomeTeleport.BUTTON];
        JagInterface.data[HomeTeleport.BUTTON] = null;
        JagInterface.interfaces[id] = null;
        List<Integer> cached = spells(JagInterface.forId(id));
        JagInterface.data[HomeTeleport.BUTTON] = saved;
        JagInterface.interfaces[id] = null;
        check(cached.size() == count && cached.equals(spells.subList(1, spells.size())),
                "the other spells of " + id + " keep their order");

        layer = JagInterface.forId(id);
        Map<Integer, Rectangle> boxes = new HashMap<>();
        int bottom = id == HomeTeleport.REGULAR_SPELLS ? layer.anInt285 : tooltipBoxTop(layer);
        int width = id == HomeTeleport.REGULAR_SPELLS ? layer.width : PANEL_WIDTH;
        for (int child = 0; child < layer.anIntArray258.length; child++) {
            if (!spells.contains(layer.anIntArray258[child])) continue;
            Rectangle box = new Rectangle(layer.anIntArray232[child], layer.anIntArray276[child],
                    HomeTeleport.ICON_SIZE, HomeTeleport.ICON_SIZE);
            check(box.x >= 0 && box.y >= 0 && box.x + box.width <= width && box.y + box.height <= bottom,
                    "spell " + layer.anIntArray258[child] + " is inside its spellbook, at " + box);
            for (Map.Entry<Integer, Rectangle> other : boxes.entrySet()) {
                check(!box.intersects(other.getValue()),
                        "spells " + layer.anIntArray258[child] + " and " + other.getKey() + " do not overlap");
            }
            boxes.put(layer.anIntArray258[child], box);
        }
    }

    /** The ancient spellbook's tooltips have a frame, whose border is the first child of the first layer. */
    private static int tooltipBoxTop(JagInterface book) {
        JagInterface frame = JagInterface.forId(book.anIntArray258[0]);
        check(frame.type == 0 && !frame.aBoolean219, "the first child is the frame of the tooltips");
        return book.anIntArray276[0] + frame.anIntArray276[0];
    }

    private static void spell(JagFont[] fonts) {
        JagInterface spell = JagInterface.forId(HomeTeleport.BUTTON);
        JagInterface varrock = JagInterface.forId(VARROCK);
        check(spell.type == varrock.type && spell.anInt289 == varrock.anInt289 && spell.width == varrock.width
                && spell.height == varrock.height && spell.anInt248 == varrock.anInt248, "it is a widget like the other teleports");
        check(spell.anInt254 == HomeTeleport.TOOLTIP && spell.anIntArray273 == null, "with a tooltip and without requirements");
        check(spell.tooltip.equals("Cast @gre@Home teleport"), "its menu row says " + spell.tooltip);
        RgbSprite icon = spell.aClass50_Sub1_Sub1_Sub1_212;
        check(icon != null && HomeTeleport.ICON.equals(icon.archiveName + "," + icon.archiveIndex)
                && icon.width_1494 == HomeTeleport.ICON_SIZE, "its icon is " + HomeTeleport.ICON);

        JagInterface tooltip = JagInterface.forId(HomeTeleport.TOOLTIP);
        check(tooltip.type == 0 && tooltip.aBoolean219, "the tooltip is hidden until the spell is under the mouse");
        for (int root : new int[] {HomeTeleport.REGULAR_SPELLBOOK, HomeTeleport.ANCIENT_SPELLBOOK}) {
            check(Arrays.stream(JagInterface.forId(root).anIntArray258).filter(id -> id == HomeTeleport.TOOLTIP).count() == 1,
                    "spellbook " + root + " holds the tooltip once");
        }
        JagInterface cachedTitle = JagInterface.forId(JagInterface.forId(varrock.anInt254).anIntArray258[0]);
        JagInterface cachedText = JagInterface.forId(JagInterface.forId(varrock.anInt254).anIntArray258[1]);
        sameStyle(JagInterface.forId(HomeTeleport.TITLE), cachedTitle);
        sameStyle(JagInterface.forId(HomeTeleport.DESCRIPTION), cachedText);
        for (int id : new int[] {HomeTeleport.TITLE, HomeTeleport.DESCRIPTION}) {
            JagInterface text = JagInterface.forId(id);
            for (String line : text.aString230.split("\\\\n")) {
                int width = text.aClass50_Sub1_Sub1_Sub2_237.method473(line, (byte) -53);
                check(width > 0 && width <= text.width, "\"" + line + "\" fits, " + width + " of " + text.width);
            }
        }
        check(Arrays.asList(fonts).contains(JagInterface.forId(HomeTeleport.TITLE).aClass50_Sub1_Sub1_Sub2_237), "real fonts");
    }

    private static void sameStyle(JagInterface text, JagInterface cached) {
        check(text.type == 4 && text.anInt240 == cached.anInt240 && text.aBoolean272 == cached.aBoolean272
                && text.aBoolean247 == cached.aBoolean247 && text.width == cached.width
                && text.aClass50_Sub1_Sub1_Sub2_237 == cached.aClass50_Sub1_Sub1_Sub2_237,
                "widget " + text.id + " looks like the cache's " + cached.id);
    }

    /** The client draws the icon, offers the spell under the mouse, and shows the tooltip while it is hovered. */
    private static void client(int root, int x, int y) throws Exception {
        client game = newClient();
        JagInterface book = JagInterface.forId(root);
        int[] plain = draw(game, book);
        check(count(plain, x, y, 20, 20) > 200, "spellbook " + root + " draws the icon");

        game.rightClickOptions = new String[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anInt915 = 0;
        game.method66(0, book, 1, 0, 0, x + 10, 23658, y + 10);
        check(game.anInt1183 == 1 && game.anIntArray981[0] == CLICK && game.anIntArray980[0] == HomeTeleport.BUTTON,
                "spellbook " + root + " offers the spell under the mouse");
        check(game.anInt915 == HomeTeleport.TOOLTIP, "and hovers its tooltip");

        game.currentlyHovered1302 = HomeTeleport.TOOLTIP;
        int[] hovered = draw(game, book);
        int changed = 0;
        for (int i = 0; i < plain.length; i++) {
            if (plain[i] == hovered[i]) continue;
            changed++;
            check(i / PANEL_WIDTH >= 184, "only the tooltip changes, not row " + i / PANEL_WIDTH);
        }
        check(changed > 300, "the tooltip of spellbook " + root + " shows, " + changed + " pixels");
    }

    private static int[] draw(client game, JagInterface book) {
        int[] pixels = new int[PANEL_WIDTH * PANEL_HEIGHT];
        Arrays.fill(pixels, BACKGROUND);
        Drawable.putPixels(PANEL_WIDTH, PANEL_HEIGHT, pixels);
        game.drawInterface(0, 0, book, 0, 8);
        return pixels;
    }

    private static int count(int[] pixels, int left, int top, int width, int height) {
        int drawn = 0;
        for (int y = top; y < top + height; y++) {
            for (int x = left; x < left + width; x++) {
                if (pixels[x + y * PANEL_WIDTH] != BACKGROUND) drawn++;
            }
        }
        return drawn;
    }

    /** The sprites of a layer that can be clicked, in reading order. */
    private static List<Integer> spells(JagInterface layer) {
        List<Integer> children = new ArrayList<>();
        for (int child = 0; child < layer.anIntArray258.length; child++) {
            if (JagInterface.forId(layer.anIntArray258[child]).type == 5) children.add(child);
        }
        children.sort(Comparator.<Integer>comparingInt(child -> layer.anIntArray276[child])
                .thenComparingInt(child -> layer.anIntArray232[child]));
        return new ArrayList<>(children.stream().map(child -> layer.anIntArray258[child]).toList());
    }

    private static JagInterface layer(int id, int[][] children) {
        JagInterface layer = new JagInterface();
        layer.id = id;
        layer.anIntArray258 = Arrays.stream(children).mapToInt(child -> child[0]).toArray();
        layer.anIntArray232 = Arrays.stream(children).mapToInt(child -> child[1]).toArray();
        layer.anIntArray276 = Arrays.stream(children).mapToInt(child -> child[2]).toArray();
        return layer;
    }

    /** A client allocated without its constructor, which needs a window, with what drawing an interface reads. */
    private static client newClient() throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(client.class);
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.walkableInterfaceId = game.anInt1053 = game.openInterfaceID = -1;
        game.currentlyHovered1302 = game.anInt1280 = game.anInt1106 = -1;
        set(game, "modernSprites", new ModernSprites());
        set(game, "bankTabs", new BankTabs());
        // the arrows of the regular spellbook's scrollbar
        game.aClass50_Sub1_Sub1_Sub3_1095 = game.aClass50_Sub1_Sub1_Sub3_1096 =
                new IndexedSprite(16, 16, 0, 0, 16, 16, new byte[16 * 16], new int[1]);
        return game;
    }

    private static void set(client game, String name, Object value) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(game, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
