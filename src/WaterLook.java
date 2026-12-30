import java.util.Set;

/**
 * What counts as water when the GPU renderer draws detailed water, and the numbers its shaders know the kinds of water by.
 * The recorded triangles, the far ring and the {@link ShoreMap} all go by these rules, so they agree on every tile.
 */
final class WaterLook {

    /** The sea, rivers and ponds. It is the number of their texture, which is also on the water in basins and sinks. */
    static final int SEA = 1;
    /** Swamps, by the number of their texture. */
    static final int SWAMP = 25;
    /** The texture of water that drifts, which lies on the ground as scenery where the client has no floor for it. */
    static final int DRIFTING_TEXTURE = 24;
    /** The texture with drops and holes between them. Portals and fishing spots have it too. */
    static final int DROPS_TEXTURE = 17;

    /** Ground in the colour of a waterfall. It is past the last texture, as the next two are. */
    static final int FALL = 64;
    /** Drops that fall from a fountain. */
    static final int SPRAY = 65;
    /** Water that stands in something, such as a fountain or a sink. */
    static final int BASIN = 66;

    /**
     * The hue and saturation of the floors for water without a texture, as in the upper bits of an index into the palette.
     * Waterfalls have it. Hardly any other ground of the map does, and none that is not light blue.
     */
    static final int FALL_HUE = 298;
    /** How light the floor of a waterfall is by itself, out of 128. */
    static final int FALL_LIGHTNESS = 48;

    private static final int WATERFALL_COLOUR = 0x3f6181;
    /** The colours in the floor definitions that end up with {@link #FALL_HUE}. */
    private static final Set<Integer> FALL_COLOURS = Set.of(WATERFALL_COLOUR, 0x7296b7, 0x557799);

    /** The scenery with drops that lies on the ground of waterfalls. {@link #FALL} has streaks of its own instead. */
    private static final Set<Integer> DROPS_ON_FALLS = Set.of(750, 751, 752, 753);
    /** The scenery that is a tile of drifting water. */
    private static final Set<Integer> DRIFTING = Set.of(754, 10459);
    private static final Set<Integer> FOUNTAINS = Set.of(153, 879, 880, 2638, 2654, 2864, 6232, 10827, 11759, 12089, 18215);

    /** The model with drops that NPCs have as fishing spots. Whirlpools, and the spots in lava and caves, have others. */
    private static final int FISHING_SPOT_MODEL = 1491;
    /** The fishing spots that are scenery with that model. */
    private static final Set<Integer> FISHING_SPOTS = Set.of(2026, 8986, 10087, 10088, 10089);

    private WaterLook() {
    }

    static boolean isGround(int texture) {
        return texture == SEA || texture == SWAMP;
    }

    /** @param colour an index into the palette, as the corners of the ground have it. */
    static boolean isFall(int colour) {
        return colour >> 7 == FALL_HUE;
    }

    /** The shade that water in the colour of a waterfall gets from the light on it, darker as it grows. */
    static int fallShade(int colour) {
        return 127 - Math.min(127, (colour & 127) * 128 / FALL_LIGHTNESS);
    }

    /** Whether a floor is one of water, on its own or as the overlay of a tile. */
    static boolean isWater(TileDefinition floor) {
        return isGround(floor.anInt317) || floor.anInt317 < 0 && FALL_COLOURS.contains(floor.anInt316);
    }

    static boolean isWaterfall(TileDefinition floor) {
        return floor.anInt317 < 0 && floor.anInt316 == WATERFALL_COLOUR;
    }

    static boolean isDrifting(int objectId) {
        return DRIFTING.contains(objectId);
    }

    /** Whether the {@link #DROPS_TEXTURE} of an object is {@link #SPRAY}. */
    static boolean isFountain(int objectId) {
        return FOUNTAINS.contains(objectId);
    }

    /** Whether the {@link #DROPS_TEXTURE} of an object is left out. */
    static boolean isDropsOnFall(int objectId) {
        return DROPS_ON_FALLS.contains(objectId);
    }

    /** Whether something in the scene is a fishing spot, which is splashes on the water it lies in. */
    static boolean isFishingSpot(Entity entity, int objectId) {
        if (!(entity instanceof Npc npc)) return FISHING_SPOTS.contains(objectId);
        int[] models = npc.def == null ? null : npc.def.anIntArray626;
        return models != null && models.length == 1 && models[0] == FISHING_SPOT_MODEL;
    }
}
