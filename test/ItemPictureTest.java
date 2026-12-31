import java.io.RandomAccessFile;
import java.nio.file.Path;

/** Checks that newer items keep how far they are tilted in their picture, without which they look squashed. */
public final class ItemPictureTest {

    private static final int ANGLERFISH = 8040, ANGLERFISH_NOTE = 8041, NEITIZNOT_SHIELD = 8018, CRAWS_BOW = 8120;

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
        System.out.println("ItemPictureTest passed");
    }

    private static void tilt(int id, String name, int tilt) {
        ItemDefinition item = ItemDefinition.forId(id);
        check(name.equals(item.name) && item.anInt339 == tilt, name + " is " + item.name + " with a tilt of " + item.anInt339);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
