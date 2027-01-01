import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks the pictures of newer items: how far they are tilted, without which they look squashed, and that a stack shows
 * how large it is.
 */
public final class ItemPictureTest {

    private static final int ANGLERFISH = 8040, ANGLERFISH_NOTE = 8041, NEITIZNOT_SHIELD = 8018, CRAWS_BOW = 8120, RUNITE_BOLTS = 8030,
            REVENANT_ETHER = 8127;

    public static void main(String[] args) throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("ItemPictureTest: no data/bootstrap cache, skipped");
            return;
        }
        try (RandomAccessFile file = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            ItemDefinition.unpack(new Archive(new FileStore(1, FileStore.MOST_BYTES, file, index).get(2)));
        }
        tilt(ANGLERFISH, "Blighted anglerfish", 295);
        tilt(NEITIZNOT_SHIELD, "Neitiznot shield", 28);
        tilt(CRAWS_BOW, "Craw's bow", 835);
        check(ItemDefinition.forId(ANGLERFISH_NOTE).notedInfoId == ANGLERFISH, "the note shows the anglerfish");
        stacks(RUNITE_BOLTS, "Runite bolts");
        stacks(REVENANT_ETHER, "Revenant ether");
        check(ItemDefinition.forId(ANGLERFISH).stackIds == null, "an anglerfish has no stacks");
        System.out.println("ItemPictureTest passed");
    }

    /** Two to five pieces, and five for every larger stack, each with a picture of its own. */
    private static void stacks(int id, String name) {
        ItemDefinition item = ItemDefinition.forId(id);
        int[] pictures = item.stackIds, amounts = item.stackAmounts;
        int single = item.modelId;
        check(name.equals(item.name) && pictures != null, name + " has stacks");
        Set<Integer> models = new HashSet<>(Set.of(single));
        for (int stack = 0; stack < pictures.length; stack++) {
            check(amounts[stack] == (stack < 4 ? stack + 2 : 0), name + " has a stack of " + amounts[stack]);
            if (stack < 4) check(models.add(ItemDefinition.forId(pictures[stack]).modelId), name + " shows a stack twice");
        }
    }

    private static void tilt(int id, String name, int tilt) {
        ItemDefinition item = ItemDefinition.forId(id);
        check(name.equals(item.name) && item.anInt339 == tilt, name + " is " + item.name + " with a tilt of " + item.anInt339);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
