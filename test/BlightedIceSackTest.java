import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Checks what the client shows of the ancient spellbook. With the bootstrap cache: an ice spell lights up for a sack
 * where the server says that it works, and for nothing less, in the spellbook and in the autocast list, also after the
 * client parsed the interface again, while the other spells still need their runes. Without the cache: the magic tab has
 * the icon of the spellbook that is open in it, in both kinds of art.
 */
public final class BlightedIceSackTest {

    private static final int[] LEVELS = {58, 70, 82, 94};
    private static final int BLOOD_RUSH = 12901, SMOKE_RUSH = 12939;
    private static final int DEATH_RUNE = 560, CHAOS_RUNE = 562, WATER_RUNE = 555, STAFF_OF_WATER = 1383;
    private static final int EQUIPMENT = 1688, MAGIC = 6, MAGIC_TAB = 6;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] interfaces = JagInterface.interfaces;
            byte[][] data = JagInterface.data;
            try {
                check(BlightedIceSack.WORKS_HERE_VARP != ExchangeSearch.VARP
                        && BlightedIceSack.WORKS_HERE_VARP != OptionsPages.VIAL_SMASH_VARP
                        && BlightedIceSack.WORKS_HERE_VARP != BankButtons.QUANTITY_VARP
                        && BlightedIceSack.WORKS_HERE_VARP != BankAmounts.LAST_X_VARP, "the sack has a varp of its own");
                tabIcon();
                Path cache = InterfaceKeysTest.bootstrapCache();
                if (cache == null) {
                    System.out.println("BlightedIceSackTest: no data/bootstrap cache, skipped the cache checks");
                } else {
                    cacheChecks(cache);
                }
            } finally {
                JagInterface.interfaces = interfaces;
                JagInterface.data = data;
            }
            System.out.println("BlightedIceSackTest passed");
        }
    }

    private static void tabIcon() throws Exception {
        client game = newClient();
        IndexedSprite[] icons = new IndexedSprite[13];
        for (int tab = 0; tab < icons.length; tab++) icons[tab] = icon(0xbeb61c, 0xb56200, 0xececd7, 0x0c0b0a);
        IndexedSprite ancient = client.ancientMagicIcon(icons[MAGIC_TAB]);
        check(ancient.pixels_1516 == icons[MAGIC_TAB].pixels_1516, "the ancient icon has the shape of the magic icon");
        check(ancient.pixelColours_1517[1] == 0xb050f0, "its star is purple");
        check(Arrays.equals(Arrays.copyOfRange(ancient.pixelColours_1517, 2, 5), new int[] {0xb56200, 0xececd7, 0x0c0b0a}),
                "the rest of the book keeps its colours");
        check(icons[MAGIC_TAB].pixelColours_1517[1] == 0xbeb61c, "the ordinary icon keeps its star");
        game.aClass50_Sub1_Sub1_Sub3Array976 = icons;
        set(client.class, game, "ancientMagicIcon", ancient);
        tabIcons(game, icons, ancient);

        ModernSprites modern = new ModernSprites();
        IndexedSprite[] newer = new IndexedSprite[ModernSprites.TABS];
        for (int tab = 0; tab < newer.length; tab++) newer[tab] = icon(tab);
        IndexedSprite purpleBook = icon(0x503080);
        set(client.class, game, "modernSprites", modern);
        set(ModernSprites.class, modern, "active", true);
        System.arraycopy(newer, 0, (IndexedSprite[]) get(modern, "tabIcons"), 0, newer.length);
        set(ModernSprites.class, modern, "ancientMagicIcon", purpleBook);
        tabIcons(game, newer, purpleBook);
        set(ModernSprites.class, modern, "ancientMagicIcon", null);
        game.anIntArray1081[MAGIC_TAB] = HomeTeleport.ANCIENT_SPELLBOOK;
        check(game.tabIcon(MAGIC_TAB) == newer[MAGIC_TAB], "a newer cache without the purple book shows the ordinary one");
    }

    private static void tabIcons(client game, IndexedSprite[] ordinary, IndexedSprite ancient) {
        game.anIntArray1081 = new int[15];
        game.anIntArray1081[MAGIC_TAB] = HomeTeleport.REGULAR_SPELLBOOK;
        check(game.tabIcon(MAGIC_TAB) == ordinary[MAGIC_TAB], "the regular spellbook has the ordinary icon");
        game.anIntArray1081[MAGIC_TAB] = HomeTeleport.ANCIENT_SPELLBOOK;
        check(game.tabIcon(MAGIC_TAB) == ancient, "the ancient spellbook has its own icon");
        check(game.tabIcon(MAGIC_TAB - 1) == ordinary[MAGIC_TAB - 1], "and the other tabs keep theirs");
        game.anIntArray1081[MAGIC_TAB] = HomeTeleport.REGULAR_SPELLBOOK;
        check(game.tabIcon(MAGIC_TAB) == ordinary[MAGIC_TAB], "switching back brings the ordinary icon back");
    }

    private static void cacheChecks(Path cache) throws Exception {
        try (RandomAccessFile file = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, file, index);
            ItemDefinition.unpack(new Archive(store.get(2)));
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), new Archive(store.get(4)));
        }
        check("Blighted ancient ice sack".equals(ItemDefinition.forId(BlightedIceSack.ITEM).name), "the sack is item 8050");

        client game = newClient();
        game.memberServer = true;
        game.localVarps = new int[2000];
        game.anIntArray1029 = new int[Skills.anInt700];
        for (int round = 0; round < 2; round++) {
            for (int book = 0; book < 2; book++) {
                int[] spells = book == 0 ? BlightedIceSack.SPELLS : BlightedIceSack.AUTOCAST_SPELLS;
                for (int index = 0; index < spells.length; index++) iceSpell(game, spells[index], LEVELS[index]);
            }
            otherSpells(game);
            // the client clears an interface's children when it closes it, then parses them again
            JagInterface.method200(HomeTeleport.ANCIENT_SPELLBOOK);
            JagInterface.method200(1689);
            check(JagInterface.interfaces[BlightedIceSack.SPELLS[0]] == null, "closing the spellbook cleared the spell");
        }
    }

    private static void iceSpell(client game, int id, int level) {
        JagInterface spell = JagInterface.forId(id);
        JagInterface title = JagInterface.forId(JagInterface.forId(spell.anInt254).anIntArray258[book(id) ? 0 : 1]);
        check(title.aString230.startsWith("Level " + level + " : Ice "), "widget " + id + " is " + title.aString230);

        carry(game, level, 0);
        check(!lit(game, id), "nothing lights " + title.aString230);
        carry(game, level, 1);
        check(!lit(game, id), "nor does the Wilderness alone");
        carry(game, level, 1, BlightedIceSack.ITEM, 1);
        check(lit(game, id), "one sack where it works lights " + title.aString230);
        carry(game, level - 1, 1, BlightedIceSack.ITEM, 1);
        check(!lit(game, id), "but not below its level");
        carry(game, level, 0, BlightedIceSack.ITEM, 1);
        check(!lit(game, id), "nor where it does not work");
        carry(game, level, 1, DEATH_RUNE, 1000, CHAOS_RUNE, 1000, WATER_RUNE, 1000, 565, 1000);
        check(lit(game, id), "runes light it as before");
        carry(game, level, 0, DEATH_RUNE, 1000, CHAOS_RUNE, 1000, WATER_RUNE, 1000, 565, 1000);
        check(lit(game, id), "everywhere");
        carry(game, level, 1, BlightedIceSack.ITEM, 40_000_000, WATER_RUNE, 1_000_000_000);
        JagInterface.forId(EQUIPMENT).itemIds[3] = STAFF_OF_WATER + 1;
        check(lit(game, id), "a sack, a staff and a billion runes do not overflow");
    }

    /** Whether a widget belongs to the spellbook, whose tooltips have no border widget before the title. */
    private static boolean book(int id) {
        return id > 12800 && id < 13000;
    }

    private static void otherSpells(client game) {
        carry(game, 99, 1, BlightedIceSack.ITEM, 5);
        for (int id : JagInterface.forId(HomeTeleport.ANCIENT_SPELLBOOK).anIntArray258) {
            JagInterface spell = JagInterface.forId(id);
            if (spell.type != 5 || spell.anIntArrayArray234 == null) continue;
            boolean ice = Arrays.stream(BlightedIceSack.SPELLS).anyMatch(other -> other == id);
            check(lit(game, id) == ice, "a sack lights the ice spells only, not " + spell.aString211);
        }
        check(JagInterface.forId(SMOKE_RUSH).aString211.equals("Smoke Rush")
                && JagInterface.forId(BLOOD_RUSH).aString211.equals("Blood Rush"), "the book has other spells");
    }

    private static boolean lit(client game, int id) {
        return game.method95(JagInterface.forId(id), -693);
    }

    /** Fills the inventory with pairs of an item and its amount, and empties the equipment. */
    private static void carry(client game, int magic, int worksHere, int... items) {
        game.anIntArray1029[MAGIC] = magic;
        game.localVarps[BlightedIceSack.WORKS_HERE_VARP] = worksHere;
        JagInterface inventory = JagInterface.forId(BlightedIceSack.INVENTORY), equipment = JagInterface.forId(EQUIPMENT);
        Arrays.fill(inventory.itemIds, 0);
        Arrays.fill(inventory.itemAmounts, 0);
        Arrays.fill(equipment.itemIds, 0);
        for (int index = 0; index < items.length; index += 2) {
            inventory.itemIds[index / 2] = items[index] + 1;
            inventory.itemAmounts[index / 2] = items[index + 1];
        }
    }

    private static IndexedSprite icon(int... colours) {
        int[] palette = new int[colours.length + 1];
        System.arraycopy(colours, 0, palette, 1, colours.length);
        return new IndexedSprite(24, 24, 0, 0, 1, 1, new byte[] {1}, palette);
    }

    private static client newClient() throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(client.class);
        set(client.class, game, "modernSprites", new ModernSprites());
        return game;
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Class<?> type, Object owner, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
