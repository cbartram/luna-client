import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Checks the combat level in the attack style tabs: with the bootstrap cache present, the sixteen "Choose Attack
 * Style" lines and the staff tab's label read the local player's combat level, nothing else changes, and the labels
 * survive the client parsing an interface again. Without the cache the helper is checked on made up widgets. An
 * appearance update that changes the local player's combat level asks for the side panel to be redrawn.
 */
public final class CombatLevelLabelsTest {
    private static final int UNARMED_TAB = 5855, UNARMED_LABEL = 5858, UNARMED_WEAPON_NAME = 5857;
    /** A widget the 377 cache ships with the text {@code Combat Lvl: %1} already, outside the attack style tabs. */
    private static final int NATIVE_LABEL = 3983;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            Player previousPlayer = client.thisPlayer;
            try {
                helper();
                cacheLabels();
                combatLevelRedraw();
            } finally {
                JagInterface.interfaces = previousInterfaces;
                client.thisPlayer = previousPlayer;
            }
            System.out.println("CombatLevelLabelsTest passed");
        }
    }

    private static void helper() {
        JagInterface line = text(429, CombatLevelLabels.ATTACK_STYLE_TEXT);
        CombatLevelLabels.apply(line);
        check(CombatLevelLabels.TEXT.equals(line.aString230) && isCombatLevelScript(line.anIntArrayArray234)
                && line.anIntArray273 == null, "an attack style line becomes a combat level label");

        JagInterface other = text(429, "Something else");
        CombatLevelLabels.apply(other);
        check("Something else".equals(other.aString230) && other.anIntArrayArray234 == null,
                "a widget with another text is left alone");

        JagInterface unrelated = text(430, CombatLevelLabels.ATTACK_STYLE_TEXT);
        CombatLevelLabels.apply(unrelated);
        check(CombatLevelLabels.ATTACK_STYLE_TEXT.equals(unrelated.aString230) && unrelated.anIntArrayArray234 == null,
                "an unlisted widget is left alone");

        JagInterface notText = text(429, CombatLevelLabels.ATTACK_STYLE_TEXT);
        notText.type = 5;
        CombatLevelLabels.apply(notText);
        check(CombatLevelLabels.ATTACK_STYLE_TEXT.equals(notText.aString230), "a widget that is not text is left alone");

        JagInterface first = text(780, CombatLevelLabels.ATTACK_STYLE_TEXT);
        JagInterface second = text(1702, CombatLevelLabels.ATTACK_STYLE_TEXT);
        CombatLevelLabels.apply(first);
        CombatLevelLabels.apply(second);
        check(first.anIntArrayArray234 != second.anIntArrayArray234, "each label has its own script");
    }

    /** With the bootstrap cache present, every tab of the real cache. */
    private static void cacheLabels() throws Exception {
        Path cache = bootstrapCache();
        if (cache == null) {
            System.out.println("CombatLevelLabelsTest: no data/bootstrap cache, skipped the cache check");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, 0x927c0, data, index);
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), new Archive(store.get(4)));
        }
        for (int id : CombatLevelLabels.ATTACK_STYLE_LINES) {
            JagInterface line = JagInterface.forId(id);
            check(line.type == 4 && CombatLevelLabels.TEXT.equals(line.aString230)
                            && isCombatLevelScript(line.anIntArrayArray234) && line.anIntArray273 == null,
                    "line " + id + " of tab " + line.anInt248 + " shows the combat level");
            check(childIndex(JagInterface.forId(line.anInt248), id) >= 0, "line " + id + " is drawn by its tab");
        }
        JagInterface staff = JagInterface.forId(CombatLevelLabels.STAFF_LEVEL);
        check(CombatLevelLabels.TEXT.equals(staff.aString230) && isCombatLevelScript(staff.anIntArrayArray234)
                && staff.anInt240 == 0xcc0000, "the staff tab's label keeps its script and colour, with the new text");
        check(JagInterface.forId(CombatLevelLabels.STAFF_ATTACK_STYLE_LINE).aString230.isEmpty(),
                "the staff tab no longer says Choose Attack Style");

        java.util.Set<Integer> patched = new java.util.HashSet<>();
        for (int id : CombatLevelLabels.ATTACK_STYLE_LINES) patched.add(id);
        patched.add(CombatLevelLabels.STAFF_LEVEL);
        java.util.List<Integer> otherLabels = new java.util.ArrayList<>();
        for (int id = 0; id < JagInterface.interfaces.length; id++) {
            if (JagInterface.data[id] == null) continue;
            JagInterface widget = JagInterface.forId(id);
            if (widget == null || widget.aString230 == null) continue;
            check(!widget.aString230.contains(CombatLevelLabels.ATTACK_STYLE_TEXT),
                    "widget " + id + " of interface " + widget.anInt248 + " still says Choose Attack Style");
            if (CombatLevelLabels.TEXT.equals(widget.aString230) && !patched.contains(id)) otherLabels.add(id);
        }
        // one widget of the cache already has this exact label and script, and the patch leaves it alone
        check(otherLabels.equals(java.util.List.of(NATIVE_LABEL)), "the only other label is the cache's own "
                + NATIVE_LABEL + ", found " + otherLabels);
        check("%1".equals(JagInterface.forId(UNARMED_WEAPON_NAME).aString230)
                        && JagInterface.forId(UNARMED_WEAPON_NAME).anIntArrayArray234 == null,
                "the weapon name line under which the label sits is untouched");

        // the client clears an interface's children when it closes it, then parses them again
        JagInterface.method200(UNARMED_TAB);
        check(JagInterface.interfaces[UNARMED_LABEL] == null, "closing the tab cleared its label");
        check(CombatLevelLabels.TEXT.equals(JagInterface.forId(UNARMED_LABEL).aString230)
                        && isCombatLevelScript(JagInterface.forId(UNARMED_LABEL).anIntArrayArray234),
                "the label parsed again still shows the combat level");

        client game = (client) unsafe().allocateInstance(client.class);
        client.thisPlayer = new Player();
        client.thisPlayer.anInt1753 = 87;
        check(game.method129(3, 0, JagInterface.forId(UNARMED_LABEL)) == 87,
                "the label's script reads the local player's combat level");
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

    private static boolean isCombatLevelScript(int[][] scripts) {
        return scripts != null && scripts.length == 1
                && Arrays.equals(scripts[0], new int[] {CombatLevelLabels.COMBAT_LEVEL_OP, 0});
    }

    private static JagInterface text(int id, String text) {
        JagInterface widget = new JagInterface();
        widget.id = id;
        widget.type = 4;
        widget.aString230 = text;
        return widget;
    }

    private static int childIndex(JagInterface parent, int childId) {
        for (int i = 0; parent.anIntArray258 != null && i < parent.anIntArray258.length; i++) {
            if (parent.anIntArray258[i] == childId) return i;
        }
        return -1;
    }

    private static Path bootstrapCache() {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        return Files.exists(cache.resolve("main_file_cache.dat")) ? cache : null;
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
