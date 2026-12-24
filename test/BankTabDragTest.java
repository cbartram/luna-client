import luna.ClientConfigurationFixture;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Clicks and drags items of a bank with tabs through the client's mouse queue, against the interfaces of the bootstrap
 * cache, and reads back the packets it sends.
 */
public final class BankTabDragTest {
    private static final int BANK = 5292, BANK_INVENTORY = 5063;
    private static final int ARRANGE = 123, WITHDRAW_ONE = 3;
    /** The first of twelve runes in the bank: four in each of two tabs, and four in no tab. */
    private static final int FIRST_ITEM = 554, ITEMS = 12, TAB_SIZE = 4;

    public static void main(String[] args) throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("BankTabDragTest: no data/bootstrap cache, skipped");
            return;
        }
        try (var config = ClientConfigurationFixture.install();
             var data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             var index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            client.settings = new ClientSettings();
            FileStore store = new FileStore(1, 10_000_000, data, index);
            ItemDefinition.unpack(new Archive(store.get(2)));
            JagInterface.unpack(-845, null, new Archive(store.get(3)), new Archive(store.get(4)));
            for (int scale : new int[] {0, 100}) {
                for (int scrolled : new int[] {0, 20}) {
                    dropOnTheTabRow(scale, scrolled);
                }
                clickDuringABankUpdate(scale);
                dragDuringABankUpdate(scale);
            }
        }
        System.out.println("BankTabDragTest passed");
    }

    /** The lowest pixels of the tab row are within reach of the top row of items, more so in a scrolled bank. */
    private static void dropOnTheTabRow(int scale, int scrolled) {
        Bank bank = new Bank(scale);
        JagInterface.forId(BankTabs.BANK_SCROLL).anInt231 = scrolled;
        Point item = bank.over(0);
        Point origin = bank.game.layout.modalOrigin(512, 334);
        Point tab = null;
        for (int y = item.y; y > item.y - 40 && tab == null; y--) {
            for (int x = item.x; x < item.x + 32 && tab == null; x++) {
                bank.hover(x, y);
                if (bank.game.bankTabOver(origin) != -1) tab = new Point(x, y);
            }
        }
        check(tab != null, "the tab row is right above the first item");
        int target = bank.game.bankTabs.target(bank.game.bankTabOver(origin));
        bank.drag(item, tab, false);
        int[] packet = bank.only(ARRANGE);
        check(from(packet) == TAB_SIZE && to(packet) == BankTabs.TAB_TARGET + target,
                "an item dropped on a tab moves there, scale " + scale + ", scrolled " + scrolled);
    }

    /** A bank update puts the bank's own arrays back in the grid until the next frame. */
    private static void clickDuringABankUpdate(int scale) {
        Bank bank = new Bank(scale);
        Point item = bank.over(1);
        bank.drag(item, item, true);
        int[] packet = bank.only(WITHDRAW_ONE);
        check((packet[5] << 8 | packet[6]) == TAB_SIZE + 1, "a click withdraws from the slot behind the tab's view");
    }

    private static void dragDuringABankUpdate(int scale) {
        Bank bank = new Bank(scale);
        bank.drag(bank.over(0), bank.over(1), true);
        int[] packet = bank.only(ARRANGE);
        check(from(packet) == TAB_SIZE && to(packet) == TAB_SIZE + 1, "a drag inside a tab names the bank's slots");
        bank.game.bankTabs.restoreView();
        int[] ids = JagInterface.forId(BankTabs.BANK_ITEMS).itemIds;
        check(ids[TAB_SIZE] == FIRST_ITEM + TAB_SIZE + 2 && ids[TAB_SIZE + 1] == FIRST_ITEM + TAB_SIZE + 1,
                "and swaps the two items in the bank's own arrays");
    }

    private static int to(int[] packet) {
        return packet[1] - 128 & 0xff | packet[2] << 8;
    }

    private static int from(int[] packet) {
        return packet[6] | packet[7] << 8;
    }

    /** An open bank that shows its second tab. */
    private static final class Bank {
        /** The bank before this one, whose changes to the shared interfaces have to be undone first. */
        private static Bank previous;
        private final PublicInventoryClickReplay.Game game;
        private final Packets packets = new Packets();

        private Bank(int scale) {
            if (previous != null) previous.game.bankTabs.reset();
            previous = this;
            JagInterface grid = JagInterface.forId(BankTabs.BANK_ITEMS);
            java.util.Arrays.fill(grid.itemIds, 0);
            java.util.Arrays.fill(grid.itemAmounts, 0);
            for (int slot = 0; slot < ITEMS; slot++) {
                grid.itemIds[slot] = FIRST_ITEM + slot + 1;
                grid.itemAmounts[slot] = 100;
            }
            JagInterface.forId(BankTabs.BANK_SCROLL).anInt231 = 0;
            game = new PublicInventoryClickReplay.Game(scale);
            game.outBuffer = packets;
            game.anInt1169 = BANK;
            game.anInt1089 = BANK_INVENTORY;
            game.bankTabs.readLayout(0, TAB_SIZE);
            game.bankTabs.readLayout(1, TAB_SIZE);
            game.prepareBank();
            game.bankTabs.select(2);
            game.prepareBank();
        }

        private void hover(int x, int y) {
            game.mouseX = x;
            game.mouseY = y;
        }

        /** The first pixel, from the top, that shows a slot of the grid. */
        private Point over(int slot) {
            Rectangle view = game.layout.viewport;
            for (int y = view.y; y < view.y + view.height; y++) {
                for (int x = view.x; x < view.x + view.width; x += 8) {
                    hover(x, y);
                    game.generateContextOptions(-521);
                    if (game.anInt1064 == BankTabs.BANK_ITEMS && game.anInt1063 == slot) return new Point(x, y);
                }
            }
            throw new AssertionError("slot " + slot + " is not on the screen");
        }

        private void drag(Point from, Point to, boolean bankUpdate) {
            game.press(from.x, from.y);
            game.step();
            game.pointer(to.x, to.y);
            game.advance(6);
            if (bankUpdate) game.bankTabs.restoreView();
            game.release(to.x, to.y);
            game.step();
            game.prepareBank();
        }

        /** The bytes of the one item packet that was sent, which has to have this opcode. */
        private int[] only(int opcode) {
            List<Integer> sent = packets.starts.stream()
                    .filter(start -> packets.at(start) == ARRANGE || packets.at(start) == WITHDRAW_ONE).toList();
            check(sent.size() == 1 && packets.at(sent.get(0)) == opcode,
                    "expected only packet " + opcode + ", sent " + packets.starts.stream().map(packets::at).toList());
            int[] packet = new int[8];
            for (int i = 0; i < packet.length; i++) packet[i] = packets.at(sent.get(0) + i);
            return packet;
        }
    }

    private static final class Packets extends JagBuffer {
        private final List<Integer> starts = new ArrayList<>();

        private Packets() {
            super(new byte[65536]);
        }

        @Override
        public void putOpcode(int opcode) {
            starts.add(position);
            putByte(opcode);
        }

        private int at(int index) {
            return buffer[index] & 0xff;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
