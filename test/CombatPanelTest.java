import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the combat options panel: with the bootstrap cache present, what it reads from every attack style tab, where
 * its buttons are and what it draws. Without the cache only the button faces are checked. An appearance update that
 * changes the local player's combat level asks for the side panel to be redrawn.
 */
public final class CombatPanelTest {
    private static final int WIDTH = 190, HEIGHT = 261;
    private static final int UNARMED = 5855, SCIMITAR = 2423, SCIMITAR_NAME = 2426, SCIMITAR_BAR = 7599, STAFF = 328;
    /** The names of each tab's styles in the order of their varp values, as the server's weapon data has them. */
    private static final Map<Integer, List<String>> TABS = Map.ofEntries(
            Map.entry(STAFF, List.of("Bash", "Pound", "Focus - Block")),
            Map.entry(425, List.of("Pound", "Pummel", "Block")),
            Map.entry(776, List.of("Reap", "Chop", "Jab", "Block")),
            Map.entry(1698, List.of("Chop", "Hack", "Smash", "Block")),
            Map.entry(1749, List.of("Accurate", "Rapid", "Longrange")),
            Map.entry(1764, List.of("Accurate", "Rapid", "Longrange")),
            Map.entry(2276, List.of("Stab", "Lunge", "Slash", "Block")),
            Map.entry(SCIMITAR, List.of("Chop", "Slash", "Lunge", "Block")),
            Map.entry(3796, List.of("Pound", "Pummel", "Spike", "Block")),
            Map.entry(4446, List.of("Accurate", "Rapid", "Longrange")),
            Map.entry(4679, List.of("Lunge", "Swipe", "Pound", "Block")),
            Map.entry(4705, List.of("Chop", "Slash", "Smash", "Block")),
            Map.entry(5570, List.of("Spike", "Impale", "Smash", "Block")),
            Map.entry(7762, List.of("Chop", "Slash", "Lunge", "Block")),
            Map.entry(8460, List.of("Jab", "Swipe", "Fend")),
            Map.entry(UNARMED, List.of("Punch", "Kick", "Block")),
            Map.entry(12290, List.of("Flick", "Lash", "Deflect")));
    /** The autocast spell lists, the controls tab and the magic tab, none of which chooses an attack style. */
    private static final int[] OTHER_INTERFACES = {1829, 1689, 12050, 147, 1151};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            Player previousPlayer = client.thisPlayer;
            try {
                faces();
                cacheTabs();
                combatLevelRedraw();
            } finally {
                JagInterface.interfaces = previousInterfaces;
                client.thisPlayer = previousPlayer;
            }
            System.out.println("CombatPanelTest passed");
        }
    }

    /** A resized face keeps its border on all sides and repeats only what is inside it. */
    private static void faces() {
        RgbSprite face = new RgbSprite(68, 32);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 68; x++) {
                boolean border = x < 2 || y < 2 || x >= 66 || y >= 30;
                face.pixels_1489[x + y * 68] = border ? 0x100000 + Math.min(x, 67 - x) : 0x200000 + x;
            }
        }
        for (int[] size : new int[][] {{71, 47}, {150, 44}, {150, 28}, {71, 32}, {71, 50}}) {
            RgbSprite sized = CombatPanel.resized(face, size[0], size[1]);
            check(sized.width_1490 == size[0] && sized.height_1491 == size[1], "the face has the wanted size");
            for (int y = 0; y < size[1]; y++) {
                for (int x = 0; x < size[0]; x++) {
                    boolean border = x < 2 || y < 2 || x >= size[0] - 2 || y >= size[1] - 2;
                    check(sized.pixels_1489[x + y * size[0]] >> 20 == (border ? 1 : 2),
                            "the border of a " + size[0] + "x" + size[1] + " face is two pixels wide at " + x + "," + y);
                }
            }
        }
    }

    private static void cacheTabs() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("CombatPanelTest: no data/bootstrap cache, skipped the cache checks");
            return;
        }
        JagFont small, medium, title;
        IndexedSprite combatIcon, spellbookIcon;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            Archive titles = new Archive(store.get(1)), media = new Archive(store.get(4));
            small = new JagFont(titles, "p11_full", false);
            medium = new JagFont(titles, "p12_full", false);
            title = new JagFont(titles, "q8_full", true);
            combatIcon = new IndexedSprite(media, "sideicons", 0);
            spellbookIcon = new IndexedSprite(media, "sideicons", 6);
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), media);
        }
        CombatPanel.Look look = new CombatPanel.Look();
        look.small = small;
        look.medium = medium;
        look.title = title;
        look.combatIcon = combatIcon;
        look.spellbookIcon = spellbookIcon;

        for (Map.Entry<Integer, List<String>> tab : TABS.entrySet()) tab(tab.getKey(), tab.getValue(), small);
        for (int id : OTHER_INTERFACES)
            check(CombatPanel.of(JagInterface.forId(id)) == null, "interface " + id + " is drawn as it is");
        check(CombatPanel.of(null) == null, "no interface, no panel");
        details();
        weaponName();
        staff();
        drawing(look);
        reparsed();
    }

    /** Every tab gives its styles in order, each with an icon and a label that fits, and its buttons do not overlap. */
    private static void tab(int id, List<String> names, JagFont font) {
        CombatPanel panel = CombatPanel.of(JagInterface.forId(id));
        check(panel != null, "tab " + id + " is an attack style tab");
        List<String> found = new ArrayList<>();
        Set<Integer> buttons = new HashSet<>();
        for (int style = 0; style < panel.styles().size(); style++) {
            CombatPanel.Style read = panel.styles().get(style);
            found.add(read.name());
            buttons.add(read.button());
            check(read.value() == style, "style " + style + " of tab " + id + " stands for varp value " + read.value());
            check(read.icon() != null && read.icon().width_1494 == 34 && read.icon().height_1495 == 24,
                    read.name() + " of tab " + id + " has its icon");
            check(JagInterface.forId(read.button()).anInt289 == 5 && panel.widget(style) == read.button(),
                    read.name() + " of tab " + id + " clicks the tab's own button");
            check(panel.option(style).equals(read.name()), "the menu names the style");
            check(font.method472((byte) 35, read.name()) <= panel.bounds(style).width, read.name() + " fits its button");
            String last = read.details().get(read.details().size() - 1);
            check(last.endsWith(" XP)"), read.name() + " of tab " + id + " says what experience it gives: " + last);
        }
        check(found.equals(names), "the styles of tab " + id + ": " + found);
        check(buttons.size() == names.size(), "each style of tab " + id + " has a button of its own");
        check(panel.hasAutocast() == (id == STAFF), "only a staff has the autocast buttons, tab " + id);

        List<Rectangle> places = new ArrayList<>();
        for (int element = 0; element < CombatPanel.COUNT; element++) {
            Rectangle bounds = panel.bounds(element);
            if (bounds == null) continue;
            check(new Rectangle(WIDTH, HEIGHT).contains(bounds), "element " + element + " is inside the side panel");
            for (Rectangle other : places) check(!other.intersects(bounds), "element " + element + " overlaps none");
            places.add(bounds);
            check(panel.elementAt(bounds.x, bounds.y) == element
                            && panel.elementAt(bounds.x + bounds.width - 1, bounds.y + bounds.height - 1) == element,
                    "element " + element + " of tab " + id + " is found at its corners");
        }
        check(panel.bounds(CombatPanel.AUTO_RETALIATE) != null, "tab " + id + " has the auto retaliate button");
        check(panel.elementAt(1, 1) == CombatPanel.NONE && panel.elementAt(95, 60) == CombatPanel.NONE,
                "nothing is found beside and between the buttons");
    }

    private static void details() {
        CombatPanel scimitar = CombatPanel.of(JagInterface.forId(SCIMITAR));
        check(Arrays.equals(scimitar.tooltip(0, 0), new String[] {"(Accurate)", "(Slash)", "(Attack XP)"}),
                "a melee style's tooltip has its stance, bonus and experience");
        check(Arrays.equals(scimitar.tooltip(2, 0), new String[] {"(Controlled)", "(Stab)", "(Shared XP)"}),
                "a controlled style shares its experience");
        CombatPanel bow = CombatPanel.of(JagInterface.forId(1764));
        check(Arrays.equals(bow.tooltip(1, 0), new String[] {"(Ranged XP)"})
                        && Arrays.equals(bow.tooltip(2, 0), new String[] {"(Ranged XP)", "(Defence XP)"}),
                "ranged styles give ranged experience, longrange defence too");
        check(bow.tooltip(3, 0) == null && bow.tooltip(CombatPanel.AUTO_RETALIATE, 0) == null
                && bow.tooltip(CombatPanel.NONE, 0) == null, "nothing else on the tab has a tooltip");
    }

    private static void weaponName() {
        CombatPanel panel = CombatPanel.of(JagInterface.forId(SCIMITAR));
        check(panel.weaponName().isEmpty(), "no name shows before the server sends one");
        JagInterface.forId(SCIMITAR_NAME).aString230 = " Dragon scimitar";
        check(panel.weaponName().equals("Dragon scimitar"), "the name is centred without the server's leading space");
    }

    /** The spell buttons click the staff tab's own widgets, and the chosen spell is found in the spellbook. */
    private static void staff() {
        CombatPanel panel = CombatPanel.of(JagInterface.forId(STAFF));
        check(panel.widget(CombatPanel.AUTOCAST) == 349 && panel.widget(CombatPanel.CHOOSE_SPELL) == 353
                && panel.widget(CombatPanel.AUTO_RETALIATE) == -1, "the staff tab's buttons");
        check(panel.tooltip(CombatPanel.AUTOCAST, 1)[0].equals("No spell chosen") && panel.spellName(1) == null,
                "autocasting without a spell says so");
        JagInterface.forId(352).aString230 = "Fire blast";
        check(panel.tooltip(CombatPanel.AUTOCAST, 2)[0].equals("Fire blast"), "the chosen spell is the tooltip");
        JagInterface spell = CombatPanel.findSpell(JagInterface.forId(1151), panel.spellName(3));
        check(spell != null && spell.aString211.equalsIgnoreCase("fire blast"), "the spell is found in the spellbook");
        check(CombatPanel.findSpell(JagInterface.forId(12855), "Ice barrage") != null
                && CombatPanel.findSpell(JagInterface.forId(12855), "Fire blast") == null, "each book has its own spells");
    }

    private static void drawing(CombatPanel.Look look) {
        CombatPanel panel = CombatPanel.of(JagInterface.forId(SCIMITAR));
        CombatPanel.State state = new CombatPanel.State();
        state.combatLevel = 87;
        state.style = 1;
        state.autoRetaliate = true;
        state.specialEnergy = 50;
        JagInterface.forId(SCIMITAR_BAR).aBoolean219 = true;
        check(!panel.specialShown() && panel.bounds(CombatPanel.SPECIAL_ATTACK) == null
                && panel.elementAt(95, 218) == CombatPanel.NONE, "a weapon without a special attack has no bar");
        int[] pixels = draw(panel, state, look);
        for (int style = 0; style < 4; style++)
            check(isRed(pixels, panel.bounds(style)) == (style == 1), "only the chosen style is red, style " + style);
        Rectangle retaliate = panel.bounds(CombatPanel.AUTO_RETALIATE);
        check(isRed(pixels, retaliate), "auto retaliate is red while it is on");
        check(pixels[95 + 218 * WIDTH] == 0, "nothing is drawn where the special bar would be");

        state.autoRetaliate = false;
        JagInterface.forId(SCIMITAR_BAR).aBoolean219 = false;
        int[] off = draw(panel, state, look);
        check(!isRed(off, retaliate), "auto retaliate is grey while it is off");
        check(panel.elementAt(95, 218) == CombatPanel.SPECIAL_ATTACK
                && panel.option(CombatPanel.SPECIAL_ATTACK).equals("Use @gre@Special Attack")
                && panel.widget(CombatPanel.SPECIAL_ATTACK) == 7587, "the special bar clicks the tab's own button");
        // the first row of the bar, above its text
        int row = 213 * WIDTH;
        check(off[24 + row] == CombatPanel.BAR_FILLED && off[94 + row] == CombatPanel.BAR_FILLED
                && off[96 + row] == CombatPanel.BAR_EMPTY && off[165 + row] == CombatPanel.BAR_EMPTY,
                "half the energy fills half the bar");
        check(count(off, CombatPanel.SPECIAL_TEXT) > 0 && count(off, CombatPanel.SPECIAL_ACTIVE_TEXT) == 0,
                "the bar's text is dark while the special attack is off");
        state.specialActive = true;
        check(count(draw(panel, state, look), CombatPanel.SPECIAL_ACTIVE_TEXT) > 0, "and yellow while it is on");
        state.specialEnergy = 0;
        check(count(draw(panel, state, look), CombatPanel.BAR_FILLED) == 0, "an empty bar has no filled part");

        state.combatLevel = 88;
        int[] higher = draw(panel, state, look);
        state.combatLevel = 87;
        check(!Arrays.equals(higher, draw(panel, state, look)), "the combat level is drawn");

        draw(CombatPanel.of(JagInterface.forId(STAFF)), state, look);
        draw(CombatPanel.of(JagInterface.forId(UNARMED)), state, look);
    }

    /** The client clears an interface's widgets when it closes it and parses them again; the panel follows. */
    private static void reparsed() {
        CombatPanel before = CombatPanel.of(JagInterface.forId(SCIMITAR));
        check(before == CombatPanel.of(JagInterface.forId(SCIMITAR)), "an open tab is read once");
        JagInterface.method200(SCIMITAR);
        CombatPanel after = CombatPanel.of(JagInterface.forId(SCIMITAR));
        check(after != before && after.styles().size() == 4 && !after.specialShown(),
                "a tab that was closed is read again, with its special bar hidden");
    }

    /** A real appearance block for the local player asks for a side panel redraw only when the level changes. */
    private static void combatLevelRedraw() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.cachedAppearances = new JagBuffer[2048];
        Player local = new Player();
        Player other = new Player();
        client.thisPlayer = local;

        game.parsePlayerBlock(2047, local, 4, appearanceBlock(87));
        check(local.anInt1753 == 87 && game.aBoolean1181, "a new combat level redraws the side panel");

        game.aBoolean1181 = false;
        game.parsePlayerBlock(2047, local, 4, appearanceBlock(87));
        check(!game.aBoolean1181, "an appearance update at the same level does not");

        game.parsePlayerBlock(5, other, 4, appearanceBlock(90));
        check(other.anInt1753 == 90 && !game.aBoolean1181, "another player's level change does not");

        game.parsePlayerBlock(2047, local, 4, appearanceBlock(88));
        check(local.anInt1753 == 88 && game.aBoolean1181, "gaining a combat level redraws the side panel");
    }

    /** An appearance update block as the player update packet carries it: its length, then its bytes reversed. */
    private static JagBuffer appearanceBlock(int combatLevel) {
        JagBuffer appearance = new JagBuffer(new byte[64]);
        appearance.putByte(0); // gender
        appearance.putByte(-1); // skull
        appearance.putByte(-1); // prayer icon
        for (int slot = 0; slot < 12; slot++) appearance.putByte(0);
        for (int colour = 0; colour < 5; colour++) appearance.putByte(0);
        for (int animation = 0; animation < 7; animation++) appearance.putShort(65535);
        appearance.putLong(StringUtils.encodeBase37("zezima"));
        appearance.putByte(combatLevel);
        appearance.putShort(0); // skill total
        int length = appearance.position;
        byte[] block = new byte[length + 1];
        block[0] = (byte) length;
        for (int i = 0; i < length; i++) block[1 + i] = appearance.buffer[length - 1 - i];
        return new JagBuffer(block);
    }

    private static int[] draw(CombatPanel panel, CombatPanel.State state, CombatPanel.Look look) {
        int[] pixels = new int[WIDTH * HEIGHT];
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        panel.draw(state, look);
        return pixels;
    }

    /** True if a button shows the red face, by a spot of stone in its top right corner that no icon covers. */
    private static boolean isRed(int[] pixels, Rectangle bounds) {
        int colour = pixels[bounds.x + bounds.width - 8 + (bounds.y + 7) * WIDTH];
        check(colour != 0, "the button has a face");
        return (colour >> 16 & 0xff) > 2 * (colour >> 8 & 0xff);
    }

    private static int count(int[] pixels, int colour) {
        int count = 0;
        for (int pixel : pixels) if (pixel == colour) count++;
        return count;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
