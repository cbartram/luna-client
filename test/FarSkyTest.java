import java.util.Arrays;

import luna.ClientConfigurationFixture;

/**
 * Checks where the far draw distance has the player's sky colour and where a black one: for known places, and for every
 * square of the map in the real cache.
 */
public final class FarSkyTest {

    private static final int SKY = 0x87b4dc;
    private static final int TILES = 64;

    public static void main(String[] args) throws Exception {
        places();
        if (FarSceneCache.exists()) {
            try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install();
                    FarSceneCache cache = FarSceneCache.open()) {
                squares(cache.fetcher.anIntArray1346);
            }
        } else {
            System.out.println("The part of FarSkyTest with the map skipped, there is no cache");
        }
        System.out.println("FarSkyTest passed");
    }

    private static void places() {
        // Pest Control, Lumbridge, Varrock, Rellekka, Miscellania, the north end of the Wilderness and of the sea.
        for (int y : new int[] {2656, 3218, 3428, 3670, 3870, 3967, 4031, 4199})
            check(FarSky.colour(y, SKY) == SKY, "y " + y + " is above ground");
        // Zanaris, the abyss, the Fight Caves, TzHaar, the Giant Mole, the cellar of Lumbridge, Keldagrim.
        for (int y : new int[] {4200, 4352, 4445, 4832, 5088, 5170, 5184, 9616, 10200})
            check(FarSky.colour(y, SKY) == FarSky.BLACK, "y " + y + " is below ground");
        check(FarSky.colour(3218, 0) == 0, "black can be chosen above ground too");
    }

    /** The limit cuts through no square, and there are none for four squares around it. */
    private static void squares(int[] squares) {
        int[] rows = Arrays.stream(squares).map(square -> square & 0xff).toArray();
        int lastOfSurface = Arrays.stream(rows).filter(row -> row * TILES < FarSky.SURFACE_END).max().orElseThrow();
        int firstBelow = Arrays.stream(rows).filter(row -> row * TILES >= FarSky.SURFACE_END).min().orElseThrow();
        check(lastOfSurface * TILES + TILES - 1 == 4031 && firstBelow * TILES == 4352, "the surface ends at y "
                + (lastOfSurface * TILES + TILES - 1) + " and the rest starts at " + firstBelow * TILES);
        long surface = Arrays.stream(rows).filter(row -> row <= lastOfSurface).count();
        // A cache with added map squares has more than the 660 of the original one.
        check(squares.length >= 660 && surface >= 347, surface + " of " + squares.length + " squares are above ground");
        System.out.println("Of " + squares.length + " squares " + surface + " are above ground, up to y 4031, and the others"
                + " start at 4352");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
