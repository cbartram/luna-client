import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import luna.ClientConfigurationFixture;

/**
 * Verifies what detailed water is made from, without a GPU: the distances to land, how open the water is, the shores of
 * the real map, when a {@link ShoreMap} is made, and that the picture of the waves has no seam.
 */
public final class WaterTest {

    /** Chunks with a river and a coast: Lumbridge, Musa Point, Catherby and the swamp south of Lumbridge. */
    private static final int[][] PLACES = {{404, 405}, {365, 396}, {355, 428}, {401, 393}};
    private static final int SCENE_SIDE = 104;
    /** Above Baxtorian Falls, the pool at their foot, and the sea of the Fishing Trawler. */
    private static final int[] FALLS = {2505, 3466};
    private static final int[] POOL = {2511, 3460};
    private static final int[] TRAWLER = {2030, 4840};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            distances();
            lifecycle();
            ripples();
            if (FarSceneCache.exists()) {
                realMap();
                looks();
            } else System.out.println("The real map skipped, there is no cache");
        }
        System.out.println("WaterTest passed");
    }

    /** Every distance is the one to the closest land of all, found by trying all of it. */
    private static void distances() {
        Random random = new Random(1);
        int side = 90;
        int furthest = ShoreMap.REACH * ShoreMap.CELLS;
        for (int lands : new int[] {0, 1, 3, 40, 2000}) {
            byte[] cells = new byte[side * side];
            for (int cell = 0; cell < cells.length; cell++)
                cells[cell] = random.nextInt(9) == 0 ? ShoreMap.UNKNOWN : ShoreMap.WATER;
            List<int[]> land = new ArrayList<>();
            for (int count = 0; count < lands; count++) {
                int x = random.nextInt(side);
                int y = random.nextInt(side);
                cells[y * side + x] = ShoreMap.LAND;
                land.add(new int[] {x, y});
            }
            ByteBuffer found = ShoreMap.distances(cells, side);
            check(found.remaining() == side * side, "there is one distance for each cell");
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    double closest = Double.MAX_VALUE;
                    for (int[] at : land) closest = Math.min(closest, Math.hypot(at[0] - x, at[1] - y));
                    double expected = 255 * Math.min(1, Math.max(0, closest - 0.5) / furthest);
                    int value = found.get(y * side + x) & 0xff;
                    check(Math.abs(value - expected) <= 0.5001, "with " + lands + " times land the distance at " + x + "," + y
                            + " is " + value + " instead of " + expected);
                }
            }
        }
        System.out.println("Distances: right for no land, one cell, a few and many");
    }

    private static void lifecycle() {
        List<Integer> made = new ArrayList<>();
        WaterShores shores = new WaterShores(padding -> {
            made.add(padding);
            return null;
        });
        check(shores.ready(0) && shores.ready(0) && made.equals(List.of(0)), "one map is enough for a scene");
        check(shores.ready(100) && made.equals(List.of(0, FarRingLifecycle.padding(100))), "a ring needs a larger one");
        check(shores.ready(60) && shores.ready(0) && made.size() == 2, "a smaller ring fits into it");
        shores.drop();
        check(shores.ready(0) && made.size() == 3, "a new scene needs a new one");
        int[] tries = new int[1];
        WaterShores full = new WaterShores(padding -> {
            tries[0]++;
            throw new OutOfMemoryError("made up by WaterTest");
        });
        check(!full.ready(0) && !full.ready(100) && tries[0] == 1, "no memory for a map leaves the water its texture");
    }

    /** The step across the edge is no larger than the steps inside, for all four values of a texel. */
    private static void ripples() {
        ByteBuffer texels = WaterRipples.paint();
        int side = WaterRipples.SIDE;
        check(texels.remaining() == 4 * side * side && texels.equals(WaterRipples.paint()), "the picture is always the same");
        for (int channel = 0; channel < 4; channel++) {
            int inside = 0;
            int across = 0;
            int lowest = 255;
            int highest = 0;
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    int value = texel(texels, x, y, channel);
                    lowest = Math.min(lowest, value);
                    highest = Math.max(highest, value);
                    int step = Math.max(Math.abs(value - texel(texels, x + 1, y, channel)),
                            Math.abs(value - texel(texels, x, y + 1, channel)));
                    if (x == side - 1 || y == side - 1) across = Math.max(across, step);
                    else inside = Math.max(inside, step);
                }
            }
            check(across <= inside, "value " + channel + " jumps by " + across + " at the edge and by " + inside + " inside");
            // Both slopes are scaled alike, and the waves are less steep to the north than to the east.
            check(highest - lowest > (channel == 1 ? 110 : 180),
                    "value " + channel + " uses its range: " + lowest + " to " + highest);
        }
        crests(texels);
    }

    /** The light falls on waves with crests. If slopes change as fast as they are steep, the water looks dented. */
    private static void crests(ByteBuffer texels) {
        int side = WaterRipples.SIDE;
        double east = 0;
        double north = 0;
        double change = 0;
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int slope = texel(texels, x, y, 0) - 128;
                east += slope * slope;
                north += Math.pow(texel(texels, x, y, 1) - 128, 2);
                change += Math.pow(texel(texels, x + 1, y, 0) - 128 - slope, 2);
            }
        }
        double rough = Math.sqrt(change / east);
        check(rough < 0.2, "the slopes change slowly: " + rough);
        check(east > 1.5 * north, "the waves run to the east: " + east / north);
        System.out.printf("Waves: %.3f rough, %.1f times as steep to the east%n", rough, east / north);
    }

    /** Every plain tile of land has its own colour, water has one near land only, and a map without a scene has none. */
    private static void banks(SceneGraph scene, ShoreMap without, ShoreMap map, int baseX, int baseY) {
        check(without.banks() == null, "without a scene there are no colours");
        ByteBuffer banks = map.banks();
        int side = BankColours.TILES * ShoreMap.CELLS;
        check(banks.remaining() == 4 * side * side, "there is a colour for each place");
        int shore = 0;
        for (int x = 1; x < SCENE_SIDE - 1; x++) {
            for (int y = 1; y < SCENE_SIDE - 1; y++) {
                Tile tile = scene.tiles[0][x][y];
                if (tile == null || tile.aClass50_Sub3_1419 != null || tile.class3 == null) continue;
                String name = "tile " + (baseX + x) + "," + (baseY + y);
                // The place to the south west of the middle, whose colour is known if the tile has one.
                int texel = 4 * ((y * ShoreMap.CELLS + 1) * side + x * ShoreMap.CELLS + 1);
                boolean known = banks.get(texel + 3) != 0;
                double distance = map.distance(baseX + x + 0.5, baseY + y + 0.5);
                if (distance > 0) {
                    check(!known || distance < 3, name + " is " + distance + " tiles from land and has a colour");
                    if (known) shore++;
                    continue;
                }
                ScenegraphMember3 ground = tile.class3;
                if (ground.anInt99 != -1 || ground.anInt95 == 0xbc614e || ground.anInt97 == 0xbc614e) continue;
                check(known, name + " has a colour");
                // The places next to the south west and the north east corner, which are mostly in the colour of that corner.
                int last = ShoreMap.CELLS - 1;
                corner(banks, 4 * (y * ShoreMap.CELLS * side + x * ShoreMap.CELLS), ground.anInt95, ground, name);
                corner(banks, 4 * ((y * ShoreMap.CELLS + last) * side + x * ShoreMap.CELLS + last), ground.anInt97, ground,
                        name);
            }
        }
        check(shore > 30, "the colours go on below the water: " + shore);
    }

    private static void corner(ByteBuffer banks, int texel, int corner, ScenegraphMember3 ground, String name) {
        int[] palette = ThreeDimensionalCanvas.anIntArray1548;
        for (int channel = 0; channel < 3; channel++) {
            int shift = 16 - 8 * channel;
            double expected = 0.75 * (palette[corner & 0xffff] >> shift & 0xff)
                    + 0.125 * (palette[ground.anInt96 & 0xffff] >> shift & 0xff)
                    + 0.125 * (palette[ground.anInt98 & 0xffff] >> shift & 0xff);
            int stored = banks.get(texel + channel) & 0xff;
            check(Math.abs(stored - expected) <= 1.5, name + " is " + stored + " and not " + expected);
        }
    }

    private static int texel(ByteBuffer texels, int x, int y, int channel) {
        int side = WaterRipples.SIDE;
        return texels.get(4 * ((y & side - 1) * side + (x & side - 1)) + channel) & 0xff;
    }

    /**
     * The map files and the scene the client builds from them agree on what is water, a river is less open than the sea,
     * and the end of the map is no shore.
     */
    private static void realMap() throws Exception {
        try (FarSceneCache cache = FarSceneCache.open()) {
            for (int[] place : PLACES) {
                cache.loadRegion(place[0], place[1]);
                int baseX = (place[0] - 6) * 8;
                int baseY = (place[1] - 6) * 8;
                SceneGraph scene = cache.game.sceneGraph;
                ShoreMap map = ShoreMap.ofMap(cache.files(), place[0], place[1], 0, null);
                ShoreMap ofClient = cache.game.buildShores(0);
                check(ofClient.baseX() == map.baseX() && ofClient.baseY() == map.baseY()
                        && ofClient.distances().equals(map.distances()), "the client makes the same one for its scene");
                int water = 0;
                int land = 0;
                for (int x = 1; x < SCENE_SIDE - 1; x++) {
                    for (int y = 1; y < SCENE_SIDE - 1; y++) {
                        Tile tile = scene.tiles[0][x][y];
                        if (tile != null && tile.aClass50_Sub3_1419 != null) tile = tile.aClass50_Sub3_1419;
                        if (tile == null || tile.class3 == null || scene.tiles[1][x][y] != null) continue;
                        boolean expected = WaterLook.isGround(tile.class3.anInt99)
                                || tile.class3.anInt99 == -1 && WaterLook.isFall(tile.class3.anInt97);
                        double distance = map.distance(baseX + x + 0.5, baseY + y + 0.5);
                        check(distance > 0 == expected, "tile " + (baseX + x) + "," + (baseY + y) + " is "
                                + (expected ? "water" : "land") + " and " + distance + " tiles from land");
                        if (expected) water++;
                        else land++;
                    }
                }
                check(water > 300 && land > 300, "the place has both: " + water + ", " + land);
                banks(scene, map, ofClient, baseX, baseY);
                ShoreMap ofScene = ShoreMap.ofScene(scene, baseX, baseY);
                int apart = 0;
                for (int x = 20; x < SCENE_SIDE - 20; x++)
                    for (int y = 20; y < SCENE_SIDE - 20; y++)
                        if (Math.abs(ofScene.distance(baseX + x + 0.5, baseY + y + 0.5)
                                - map.distance(baseX + x + 0.5, baseY + y + 0.5)) > 1.5) apart++;
                check(apart < 40, "the shores of the scene alone are about the same, but not on " + apart + " tiles");
                System.out.println("Shores at " + baseX + "," + baseY + ": " + water + " tiles of water and " + land
                        + " of land as in the scene, " + apart + " differ without the map around it");
            }
            FarSceneFiles files = cache.files();
            ShoreMap river = ShoreMap.ofMap(files, 404, 405, 0, null);
            ShoreMap sea = ShoreMap.ofMap(files, 361, 403, 88, null);
            check(river.openness(3239, 3246) < 0.4, "the Lum is a river: " + river.openness(3239, 3246));
            check(sea.openness(2890, 3225) > 0.95 && sea.distance(2890.5, 3225.5) == ShoreMap.REACH,
                    "west of Karamja is open sea: " + sea.openness(2890, 3225));
            ShoreMap falls = ShoreMap.ofMap(files, FALLS[0] >> 3, FALLS[1] >> 3, 0, null);
            check(falls.distance(FALLS[0] + 0.5, FALLS[1] + 0.5) > 0, "a waterfall is no land");
            check(falls.churn(FALLS[0], FALLS[1]) > 0.5 && falls.churn(POOL[0], POOL[1]) > 0.1
                    && falls.churn(POOL[0], POOL[1] - 12) == 0, "it churns the water around it and not further away: "
                    + falls.churn(FALLS[0], FALLS[1]) + ", " + falls.churn(POOL[0], POOL[1]));
            ShoreMap trawler = ShoreMap.ofMap(files, TRAWLER[0] >> 3, TRAWLER[1] >> 3, 0, null);
            check(trawler.distance(TRAWLER[0] + 0.5, TRAWLER[1] + 0.5) > 3, "the sea of the trawler is scenery: "
                    + trawler.distance(TRAWLER[0] + 0.5, TRAWLER[1] + 0.5));
            // Nothing is known this far west of the map.
            ShoreMap nowhere = ShoreMap.ofMap(files, 40, 400, 0, null);
            check(nowhere.distance(320, 3200) == ShoreMap.REACH && nowhere.openness(320, 3200) == 1, "the end is no shore");
        }
    }

    /** The numbers and colours that {@link WaterLook} goes by are those of the cache. */
    private static void looks() throws Exception {
        try (FarSceneCache cache = FarSceneCache.open()) {
            int falls = 0;
            for (int floor = 0; floor < TileDefinition.tileCount; floor++) {
                TileDefinition definition = TileDefinition.tiles[floor];
                boolean pink = definition.anInt316 == 0xff00ff;
                boolean hue = definition.anInt317 < 0 && !pink && WaterLook.isFall(paletteIndex(definition));
                check(hue == (WaterLook.isWater(definition) && definition.anInt317 < 0), "floor " + floor + ", "
                        + definition.aString315 + ", has the hue of falls: " + hue);
                if (WaterLook.isWaterfall(definition)) falls++;
                if ("waterfallblue".equals(definition.aString315))
                    check(WaterLook.isWaterfall(definition) && (paletteIndex(definition) & 127) == WaterLook.FALL_LIGHTNESS,
                            "the floor of waterfalls is known");
                if ("water".equals(definition.aString315) || "gungywater".equals(definition.aString315))
                    check(WaterLook.isGround(definition.anInt317), definition.aString315 + " is known");
            }
            check(falls == 1, "there is one floor for waterfalls: " + falls);
            FarSceneFiles files = cache.files();
            int fountains = 0;
            for (int id = 0; id < ObjectDefinition.count; id++) {
                boolean spot = WaterLook.isFishingSpot(null, id);
                if (!WaterLook.isFountain(id) && !WaterLook.isDropsOnFall(id) && !WaterLook.isDrifting(id) && !spot)
                    continue;
                files.loadModelHeaders(placementOf(id));
                ObjectDefinition definition = ObjectDefinition.forId(id);
                int wanted = WaterLook.isDrifting(id) ? WaterLook.DRIFTING_TEXTURE : WaterLook.DROPS_TEXTURE;
                boolean found = false;
                for (int part : definition.anIntArray763) {
                    Model model = Model.forId(part & 0xffff);
                    if (model == null || model.faceRenderTypes == null) continue;
                    for (int face = 0; face < model.faceCount; face++)
                        found |= (model.faceRenderTypes[face] & 2) != 0 && model.colors[face] == wanted;
                }
                check(found, "object " + id + ", " + definition.name + ", has texture " + wanted);
                check(!spot || definition.name.toLowerCase().contains("fishing spot"), id + " is a " + definition.name);
                if (!WaterLook.isFountain(id)) continue;
                fountains++;
                check(definition.name.toLowerCase().contains("fountain"), "object " + id + " is a " + definition.name);
            }
            check(fountains == 11, "all fountains exist: " + fountains);
            fishingNpcs();
        }
    }

    /** The NPCs that the water shows as splashes are fishing spots, and those with another model keep it. */
    private static void fishingNpcs() {
        int spots = 0;
        Npc npc = new Npc();
        check(!WaterLook.isFishingSpot(npc, -1), "an NPC that is not there is no fishing spot");
        for (int id = 0; id < NpcDefinition.length; id++) {
            npc.def = NpcDefinition.forId(id);
            if (!WaterLook.isFishingSpot(npc, -1)) continue;
            spots++;
            check("Fishing spot".equals(npc.def.name), "NPC " + id + " is a " + npc.def.name);
        }
        check(spots >= 55, "the fishing spots are known: " + spots);
        for (int id : new int[] {309, 312, 316, 334, 1174, 1236, 3848}) {
            npc.def = NpcDefinition.forId(id);
            check(WaterLook.isFishingSpot(npc, -1), "NPC " + id + " is a fishing spot");
        }
        // a whirlpool, a spot in lava and one in the caves of Lumbridge
        for (int id : new int[] {403, 800, 2067}) {
            npc.def = NpcDefinition.forId(id);
            check(!WaterLook.isFishingSpot(npc, -1), "NPC " + id + " keeps its model");
        }
        GpuCamera camera = new GpuCamera();
        for (int spot = 0; spot < GpuCamera.MOST_FISHING_SPOTS; spot++)
            check(camera.addFishingSpot(spot * 128, -64), "there is room for spot " + spot);
        check(!camera.addFishingSpot(0, 0) && camera.fishingSpotCount == GpuCamera.MOST_FISHING_SPOTS,
                "a spot too many is not taken");
        check(camera.fishingSpots[3] == 1 && camera.fishingSpots[4] == -0.5f, "their places are in tiles");
    }

    /** An object file with one object, in the format of {@code Region.method179}. */
    private static byte[] placementOf(int id) {
        java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
        int step = id + 1;
        if (step < 128) file.write(step);
        else {
            file.write(step + 32768 >> 8);
            file.write(step + 32768);
        }
        file.writeBytes(new byte[] {1, 40, 0, 0});
        return file.toByteArray();
    }

    /** The colour of a floor in full light, as {@code Region.method177} packs it. */
    private static int paletteIndex(TileDefinition floor) throws ReflectiveOperationException {
        Region region = new Region(new int[4][SCENE_SIDE + 1][SCENE_SIDE + 1], 14290, new byte[4][SCENE_SIDE][SCENE_SIDE],
                SCENE_SIDE, SCENE_SIDE);
        java.lang.reflect.Method pack = Region.class.getDeclaredMethod("method177", int.class, int.class, int.class);
        pack.setAccessible(true);
        return (Integer) pack.invoke(region, floor.anInt320, floor.anInt321, floor.anInt322);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
