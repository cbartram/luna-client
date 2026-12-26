import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks the equipment tab's "View items kept on death" and "View guide prices" buttons: where they are, when they are
 * shown, their hit areas, and their drawing with the 377 and the newer art. With the bootstrap cache it also checks
 * that they cover none of the tab's slots, item slots or bonus texts.
 */
public final class EquipmentButtonsTest {

    private static final int WIDTH = 190, HEIGHT = 261;
    private static final int FACE = 0x4a3f30, HOVERED_FACE = 0x5c4f3c;
    private static final int SIZE = EquipmentButtons.SIZE, TOP = EquipmentButtons.TOP;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            geometry();
            hitTests();
            shown();
            drawing();
            modernDrawing();
            JagInterface[] previous = JagInterface.interfaces;
            try {
                cacheChecks();
            } finally {
                JagInterface.interfaces = previous;
            }
            System.out.println("EquipmentButtonsTest passed");
        }
    }

    /**
     * Both buttons sit inside the side panel in one row at its top, guide prices left of items kept on death as in the
     * newer game, each as wide as the 377 slots and over a column of them (x 22 and 134).
     */
    private static void geometry() {
        for (int button = 0; button < EquipmentButtons.COUNT; button++) {
            int left = EquipmentButtons.left(button);
            check(left >= 0 && left + SIZE <= WIDTH && TOP >= 0 && TOP + SIZE <= HEIGHT,
                    "button " + button + " is inside the side panel");
        }
        check(EquipmentButtons.left(EquipmentButtons.GUIDE_PRICES) == 22
                        && EquipmentButtons.left(EquipmentButtons.ITEMS_KEPT_ON_DEATH) == 134,
                "the buttons sit over the left and right columns of slots");
        check(EquipmentButtons.left(EquipmentButtons.GUIDE_PRICES) + SIZE
                        < EquipmentButtons.left(EquipmentButtons.ITEMS_KEPT_ON_DEATH),
                "guide prices is left of items kept on death, and they do not touch");
        check(SIZE % 9 == 0, "the newer border's 9 pixel pieces tile the button exactly");
        check(EquipmentButtons.VIRTUAL_BUTTONS[EquipmentButtons.ITEMS_KEPT_ON_DEATH] == 20050
                        && EquipmentButtons.VIRTUAL_BUTTONS[EquipmentButtons.GUIDE_PRICES] == 20051,
                "the virtual buttons are the ones the server handles");
    }

    private static void hitTests() {
        for (int button = 0; button < EquipmentButtons.COUNT; button++) {
            int left = EquipmentButtons.left(button), right = left + SIZE - 1, bottom = TOP + SIZE - 1;
            check(EquipmentButtons.at(left, TOP) == button && EquipmentButtons.at(right, bottom) == button,
                    "button " + button + " is hit at its corners");
            check(EquipmentButtons.at(left - 1, TOP) == -1 && EquipmentButtons.at(right + 1, bottom) == -1
                            && EquipmentButtons.at(left, TOP - 1) == -1 && EquipmentButtons.at(left, bottom + 1) == -1,
                    "and not past them");
        }
        check(EquipmentButtons.at(WIDTH / 2, TOP + 10) == -1, "the helmet slot between them is no button");
    }

    private static void shown() {
        int[] tabs = new int[15];
        java.util.Arrays.fill(tabs, -1);
        tabs[EquipmentButtons.EQUIPMENT_TAB] = EquipmentButtons.EQUIPMENT_INTERFACE;
        check(EquipmentButtons.shown(EquipmentButtons.EQUIPMENT_TAB, -1, tabs), "shown on the equipment tab");
        check(!EquipmentButtons.shown(3, -1, tabs), "not on another tab");
        check(!EquipmentButtons.shown(EquipmentButtons.EQUIPMENT_TAB, 3213, tabs),
                "not while an interface covers the side panel");
        check(!EquipmentButtons.shown(EquipmentButtons.EQUIPMENT_TAB, -1, null), "not before the tabs are known");
        tabs[EquipmentButtons.EQUIPMENT_TAB] = 1;
        check(!EquipmentButtons.shown(EquipmentButtons.EQUIPMENT_TAB, -1, tabs),
                "not over another interface the server puts in the tab");
    }

    /**
     * The 377 look: bevelled boxes in the bank buttons' colours, the hovered one lighter, the skull centred by the box
     * it was drawn in, and the coins drawn as a 32 pixel item sprite whatever its stack amount field holds.
     */
    private static void drawing() {
        int[] pixels = new int[WIDTH * HEIGHT];
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        EquipmentButtons.draw(EquipmentButtons.GUIDE_PRICES, null, null);
        check(pixel(pixels, EquipmentButtons.ITEMS_KEPT_ON_DEATH, 3, 3) == FACE, "a button is drawn plain");
        check(pixel(pixels, EquipmentButtons.GUIDE_PRICES, 3, 3) == HOVERED_FACE, "the hovered one is lighter");
        check(pixels[(TOP - 1) * WIDTH + EquipmentButtons.left(EquipmentButtons.GUIDE_PRICES) + 3] == 0,
                "nothing is drawn above the buttons");

        java.util.Arrays.fill(pixels, 0);
        RgbSprite skull = new RgbSprite(10, 8);
        java.util.Arrays.fill(skull.pixels_1489, 0xeeeeee);
        skull.width_1494 = 20;
        skull.height_1495 = 20;
        skull.attrib_492 = 5;
        skull.attrib_1493 = 6;
        RgbSprite coins = new RgbSprite(32, 32);
        java.util.Arrays.fill(coins.pixels_1489, 0xddaa00);
        // ItemDefinition.method221 keeps the stack amount there
        coins.height_1495 = EquipmentButtons.COINS_ICON_AMOUNT;
        RgbSprite[] icons = new RgbSprite[EquipmentButtons.COUNT];
        icons[EquipmentButtons.ITEMS_KEPT_ON_DEATH] = skull;
        icons[EquipmentButtons.GUIDE_PRICES] = coins;
        EquipmentButtons.draw(-1, icons, null);
        int skullLeft = (SIZE - 20) / 2 + 5, skullTop = (SIZE - 20) / 2 + 6;
        check(pixel(pixels, EquipmentButtons.ITEMS_KEPT_ON_DEATH, skullLeft, skullTop) == 0xeeeeee
                        && pixel(pixels, EquipmentButtons.ITEMS_KEPT_ON_DEATH, skullLeft + 9, skullTop + 7) == 0xeeeeee
                        && pixel(pixels, EquipmentButtons.ITEMS_KEPT_ON_DEATH, skullLeft - 1, skullTop) == FACE,
                "the skull is centred by its box");
        check(pixel(pixels, EquipmentButtons.GUIDE_PRICES, 2, 2) == 0xddaa00
                        && pixel(pixels, EquipmentButtons.GUIDE_PRICES, 33, 33) == 0xddaa00
                        && pixel(pixels, EquipmentButtons.GUIDE_PRICES, 34, 20) != 0xddaa00,
                "the coins fill the middle 32 pixels");
        EquipmentButtons.draw(-1, new RgbSprite[EquipmentButtons.COUNT], null);
        EquipmentButtons.draw(-1, null, null);
    }

    /**
     * The newer art: the eight border pieces at the corners and tiled along the edges, the hovered pieces and a dark
     * fill while hovered, and each button's icon centred.
     */
    private static void modernDrawing() {
        int[] pixels = new int[WIDTH * HEIGHT];
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        RgbSprite[] art = new RgbSprite[EquipmentButtons.ART_COUNT];
        // corners 9x9, the left and top edges 3 pixels thick at the outer side, the right and bottom ones offset by 6
        int[][] shapes = {{9, 9, 0, 0}, {9, 9, 0, 0}, {9, 9, 0, 0}, {9, 9, 0, 0}, {3, 9, 0, 0}, {9, 3, 0, 0},
                {3, 9, 6, 0}, {9, 3, 0, 6}};
        for (int sprite = 0; sprite < EquipmentButtons.ART_ICONS; sprite++) {
            int[] shape = shapes[sprite % EquipmentButtons.BORDER_PIECES];
            art[sprite] = piece(shape[0], shape[1], 9, shape[2], shape[3], 0x0f0000 * (sprite + 1) + 0x10);
        }
        for (int icon = 0; icon < EquipmentButtons.COUNT; icon++) {
            art[EquipmentButtons.ART_ICONS + icon] = piece(10, 10, 32, 11, 11, 0x00ff00 + icon);
        }
        EquipmentButtons.draw(EquipmentButtons.ITEMS_KEPT_ON_DEATH, null, art);
        for (int button = 0; button < EquipmentButtons.COUNT; button++) {
            int first = button == EquipmentButtons.ITEMS_KEPT_ON_DEATH ? EquipmentButtons.ART_HOVERED_BORDER
                    : EquipmentButtons.ART_BORDER;
            String which = "button " + button + (first == EquipmentButtons.ART_BORDER ? "" : " (hovered)");
            check(pixel(pixels, button, 0, 0) == colour(art, first) && pixel(pixels, button, 35, 0) == colour(art, first + 1)
                            && pixel(pixels, button, 0, 35) == colour(art, first + 2)
                            && pixel(pixels, button, 35, 35) == colour(art, first + 3),
                    which + " has the four corners");
            for (int along : new int[] {9, 17, 18, 26}) {
                check(pixel(pixels, button, 0, along) == colour(art, first + 4)
                                && pixel(pixels, button, along, 0) == colour(art, first + 5)
                                && pixel(pixels, button, 35, along) == colour(art, first + 6)
                                && pixel(pixels, button, along, 35) == colour(art, first + 7),
                        which + " has its edges tiled at " + along);
            }
            check(pixel(pixels, button, 33, 20) == colour(art, first + 6) && pixel(pixels, button, 32, 20) != colour(art, first + 6),
                    which + " has its right edge three pixels thick, against the side");
            check(pixel(pixels, button, 13, 13) == colour(art, EquipmentButtons.ART_ICONS + button)
                            && pixel(pixels, button, 22, 22) == colour(art, EquipmentButtons.ART_ICONS + button),
                    which + " has its own icon, centred");
            boolean filled = pixel(pixels, button, 12, 5) != 0;
            check(filled == (button == EquipmentButtons.ITEMS_KEPT_ON_DEATH), which + " is darkened only while hovered");
        }
    }

    /**
     * With the bootstrap cache: the equipment tab is interface 1644, and the buttons overlap none of its slot sprites,
     * item slots or the bonuses below them.
     */
    private static void cacheChecks() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("EquipmentButtonsTest: no data/bootstrap cache, skipped the cache checks");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            JagInterface.interfaces = null;
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), new Archive(store.get(4)));
        }
        JagInterface tab = JagInterface.forId(EquipmentButtons.EQUIPMENT_INTERFACE);
        List<Rectangle> taken = new ArrayList<>();
        collect(tab, 0, 0, taken);
        int slots = 0;
        for (Rectangle area : taken) {
            for (int button = 0; button < EquipmentButtons.COUNT; button++) {
                Rectangle box = new Rectangle(EquipmentButtons.left(button), TOP, SIZE, SIZE);
                boolean apart = area.x >= box.x + box.width || box.x >= area.x + area.width
                        || area.y >= box.y + box.height || box.y >= area.y + area.height;
                check(apart, "button " + button + " leaves the tab's " + area + " free");
            }
            if (area.width == 32) slots++;
        }
        check(slots == 15 && taken.size() > 30, "the tab's 15 item slots and its slot art were all checked: " + taken.size());
    }

    /** Adds the area of every visible widget of an interface but its containers, and each slot of an item container. */
    private static void collect(JagInterface parent, int x, int y, List<Rectangle> taken) {
        if (parent.anIntArray258 == null) return;
        for (int child = 0; child < parent.anIntArray258.length; child++) {
            JagInterface widget = JagInterface.forId(parent.anIntArray258[child]);
            int left = x + parent.anIntArray232[child], top = y + parent.anIntArray276[child];
            if (widget.type == 0) {
                collect(widget, left, top - widget.anInt231, taken);
            } else if (widget.type == 2) {
                int slot = 0;
                for (int row = 0; row < widget.height; row++) {
                    for (int column = 0; column < widget.width; column++, slot++) {
                        int slotX = left + column * (32 + widget.anInt263), slotY = top + row * (32 + widget.anInt244);
                        if (slot < 20) {
                            slotX += widget.anIntArray221[slot];
                            slotY += widget.anIntArray213[slot];
                        }
                        taken.add(new Rectangle(slotX, slotY, 32, 32));
                    }
                }
            } else {
                taken.add(new Rectangle(left, top, widget.width, widget.height));
            }
        }
    }

    /** A sprite of one colour, drawn in a square box at an offset within it. */
    private static RgbSprite piece(int width, int height, int box, int offsetX, int offsetY, int colour) {
        RgbSprite sprite = new RgbSprite(width, height);
        java.util.Arrays.fill(sprite.pixels_1489, colour);
        sprite.width_1494 = box;
        sprite.height_1495 = box;
        sprite.attrib_492 = offsetX;
        sprite.attrib_1493 = offsetY;
        return sprite;
    }

    private static int colour(RgbSprite[] art, int sprite) {
        return art[sprite].pixels_1489[0];
    }

    /** The pixel at a point of a button, relative to its top left corner. */
    private static int pixel(int[] pixels, int button, int x, int y) {
        return pixels[(TOP + y) * WIDTH + EquipmentButtons.left(button) + x];
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
