import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks the world map: decoding terrain, painting regions by the minimap's rules, the underlay blend across region
 * borders, the region cache's bounds, and the view's position, zoom, drag, controls and input ownership. With the
 * bootstrap cache present it also decodes the real map index and renders a real region.
 */
public final class WorldMapTest {
    private static final int GREEN = 0x00ff00, BLUE = 0x0000ff, RED = 0xff0000, GREY = 0x808080;
    /** Floor ids are one more than the floor index: 1 green, 2 blue, 3 red, 4 grey. */
    private static final WorldMapFloors FLOORS = WorldMapFloors.of(new int[] {GREEN, BLUE, RED, GREY}, null, null);
    private static final WorldMapPalette PALETTE = new WorldMapPalette();

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            terrainDecoding();
            floorColours();
            underlayAndShapes();
            bridgesAndHiddenTiles();
            blendWindowAcrossBorders();
            wallsAndScenery();
            spritesAcrossBorders();
            cacheBounds();
            viewGeometry();
            viewInput();
            viewComposition();
            buttonLayout();
            inputOwnership();
            realCache();
            System.out.println("WorldMapTest passed");
        }
    }

    private static void terrainDecoding() {
        Terrain terrain = new Terrain();
        terrain.tile(0, 10, 20).underlay(3).overlay(5, 2, 1).flags(0x8);
        terrain.tile(1, 5, 5).flags(0x2).height(12);
        terrain.tile(0, 63, 63).underlay(4);
        WorldMapTerrain decoded = WorldMapTerrain.decode(terrain.bytes());
        check(decoded.underlay(0, 10, 20) == 3 && decoded.overlay(0, 10, 20) == 5, "floors decode at their tile");
        check(decoded.shape(0, 10, 20) == 2 && decoded.rotation(0, 10, 20) == 1, "the overlay keeps its shape and turn");
        check(decoded.flags(0, 10, 20) == 0x8 && decoded.flags(0, 10, 21) == 0, "flags decode at their tile only");
        check(decoded.bridge(5, 5) && !decoded.bridge(5, 6), "a plane 1 flag 0x2 marks a bridge");
        check(decoded.underlay(0, 63, 63) == 4, "a height byte does not put the tiles after it out of step");
        byte[] cut = Arrays.copyOf(terrain.bytes(), 2000);
        WorldMapTerrain truncated = WorldMapTerrain.decode(cut);
        check(truncated.underlay(0, 10, 20) == 3, "a cut short file keeps the tiles read before the cut");
        check(WorldMapTerrain.decode(null).underlay(0, 0, 0) == 0, "a missing file is an empty region");
    }

    private static void floorColours() {
        // floor 0 is an overlay drawn in the minimap colour of opcode 7, floor 1 a textured one
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0);
        out.write(2);
        out.write(1);
        writeTriByte(out, 0xff00ff);
        out.write(7);
        writeTriByte(out, 0x336699);
        out.write(0);
        out.write(2);
        out.write(17);
        out.write(6);
        for (char c : "tiles".toCharArray()) out.write(c);
        out.write(10);
        out.write(0);
        // an unknown opcode is passed over, as TileDefinition does, and the colour after it still counts
        out.write(9);
        out.write(1);
        writeTriByte(out, 0x804020);
        out.write(0);
        byte[] bytes = out.toByteArray();
        bytes[1] = 3;
        WorldMapFloors floors = WorldMapFloors.decode(bytes);
        int[] map = WorldMapFloors.hsl(0x336699);
        check(floors.count() == 3 && floors.overlayHsl(0) == WorldMapFloors.pack(map[0], map[1], map[2]),
                "an overlay with a minimap colour shows that colour, not its own");
        check(floors.texture(1) == 17 && floors.texture(0) == -1, "a texture is kept for its average colour");
        int[] brown = WorldMapFloors.hsl(0x804020);
        check(floors.overlayHsl(2) == WorldMapFloors.pack(brown[0], brown[1], brown[2]),
                "a colour after an unknown opcode is read");

        // packed colour: 6 bits hue, 3 bits saturation, 7 bits lightness
        int black = PALETTE.rgb(0), white = PALETTE.rgb(127), grey = PALETTE.rgb(64);
        check(black == 1, "the darkest colour is black, kept off 0, which means nothing drawn: " + Integer.toHexString(black));
        check(channels(white, 0xd0) && !channels(grey, 0xd0) && channels(grey, 0x30), "lightness runs from black to white");
        int red = PALETTE.rgb(7 << 7 | 64), green = PALETTE.rgb((21 << 3 | 7) << 7 | 64);
        check((red >> 16 & 0xff) > (red >> 8 & 0xff) + 60 && (green >> 8 & 0xff) > (green >> 16 & 0xff) + 60,
                "hue 0 is red and hue 21 of 64 is green: " + Integer.toHexString(red) + ", " + Integer.toHexString(green));
        check(new WorldMapPalette().rgb(9000) == PALETTE.rgb(9000), "two palettes agree, as nothing is random");
        check(new WorldMapPalette(0.6).rgb(64) > PALETTE.rgb(64), "a lower brightness value is brighter");
        int average = PALETTE.textureColour(new int[] {0, 0xffffff, 0xffffff});
        check(channels(average, 0x80) && !channels(average, 0xf0), "a texture averages its palette, the see-through "
                + "entry included: " + Integer.toHexString(average));
    }

    /** True if every channel of a colour is at least the given value. */
    private static boolean channels(int rgb, int least) {
        return (rgb >> 16 & 0xff) >= least && (rgb >> 8 & 0xff) >= least && (rgb & 0xff) >= least;
    }

    private static int blended(int floorIndex) {
        int hue = FLOORS.blendHue(floorIndex) * 256 / FLOORS.blendWeight(floorIndex) & 0xff;
        return PALETTE.rgb(WorldMapRenderer.shade(WorldMapFloors.pack(hue, FLOORS.blendSaturation(floorIndex),
                FLOORS.blendLightness(floorIndex))));
    }

    private static int overlay(int floorIndex) {
        return PALETTE.rgb(WorldMapRenderer.shade(FLOORS.overlayHsl(floorIndex)));
    }

    private static int pixel(int[] image, int tileX, int tileY, int column, int row) {
        return image[tileX * 4 + column + ((63 - tileY) * 4 + row) * WorldMapRenderer.SIZE];
    }

    private static int[] render(WorldMapTerrain[] area, byte[] locs, WorldMapRenderer.Scenery scenery,
                                IndexedSprite[] mapscenes) {
        int[] image = new int[WorldMapRenderer.SIZE * WorldMapRenderer.SIZE];
        new WorldMapRenderer(FLOORS, PALETTE, scenery, mapscenes, null).render(area, locs, 0, image);
        return image;
    }

    private static WorldMapTerrain[] alone(Terrain terrain) {
        WorldMapTerrain[] area = new WorldMapTerrain[9];
        area[4] = WorldMapTerrain.decode(terrain.bytes());
        return area;
    }

    private static void underlayAndShapes() {
        Terrain terrain = new Terrain();
        for (int x = 0; x < 64; x++) for (int y = 0; y < 64; y++) terrain.tile(0, x, y).underlay(1);
        terrain.tile(0, 10, 20).overlay(2, 1, 0);
        terrain.tile(0, 12, 20).overlay(2, 1, 1);
        terrain.tile(0, 14, 20).overlay(3, 0, 0);
        int[] image = render(alone(terrain), null, new Scenery(), null);
        int green = blended(0), blue = overlay(1);
        check(pixel(image, 30, 30, 0, 0) == green && pixel(image, 30, 30, 3, 3) == green,
                "a plain underlay fills its tile with the blended colour");
        // shape 1 uses mask 2: the lower left triangle, rows top to bottom 1000, 1100, 1110, 1111
        check(pixel(image, 10, 20, 0, 0) == blue && pixel(image, 10, 20, 1, 0) == green
                        && pixel(image, 10, 20, 1, 1) == blue && pixel(image, 10, 20, 3, 2) == green
                        && pixel(image, 10, 20, 3, 3) == blue,
                "a shaped overlay covers its mask and leaves the underlay beside it");
        // a quarter turn takes the mask through SceneGraph.anIntArrayArray505[1]
        check(pixel(image, 12, 20, 0, 0) == blue && pixel(image, 12, 20, 3, 0) == blue
                        && pixel(image, 12, 20, 3, 1) == green && pixel(image, 12, 20, 0, 3) == blue,
                "a turned overlay turns its mask");
        check(pixel(image, 14, 20, 0, 0) == overlay(2) && pixel(image, 14, 20, 3, 3) == overlay(2),
                "a whole tile overlay fills its tile");

        Terrain bare = new Terrain();
        bare.tile(0, 5, 5).overlay(2, 1, 0);
        int[] bareImage = render(alone(bare), null, new Scenery(), null);
        check(pixel(bareImage, 5, 5, 0, 0) == blue && pixel(bareImage, 5, 5, 1, 0) == 0,
                "without an underlay only the overlay's mask is drawn");
        check(pixel(bareImage, 6, 6, 0, 0) == 0, "a tile without floors stays empty");
    }

    private static void bridgesAndHiddenTiles() {
        Terrain terrain = new Terrain();
        terrain.tile(0, 30, 30).overlay(3, 0, 0);
        terrain.tile(1, 30, 30).overlay(2, 0, 0).flags(0x2);
        terrain.tile(0, 31, 30).overlay(3, 0, 0);
        terrain.tile(1, 31, 30).overlay(2, 0, 0);
        terrain.tile(0, 32, 30).overlay(3, 0, 0).flags(0x10);
        terrain.tile(0, 33, 30).overlay(3, 0, 0);
        terrain.tile(1, 33, 30).overlay(2, 1, 0).flags(0x8);
        int[] image = render(alone(terrain), null, new Scenery(), null);
        check(pixel(image, 30, 30, 1, 1) == overlay(1), "a bridge tile shows the floor of plane 1");
        check(pixel(image, 31, 30, 1, 1) == overlay(2), "plane 1 is hidden where there is no bridge");
        check(pixel(image, 32, 30, 1, 1) == 0, "a tile flagged 0x10 is not drawn, as on the minimap");
        check(pixel(image, 33, 30, 0, 0) == overlay(1) && pixel(image, 33, 30, 1, 0) == overlay(2),
                "a plane 1 tile flagged 0x8 is drawn over the ground, its mask over the floor below");
    }

    private static void blendWindowAcrossBorders() {
        Terrain middle = new Terrain(), west = new Terrain(), east = new Terrain();
        for (int x = 0; x < 64; x++) {
            for (int y = 0; y < 64; y++) {
                middle.tile(0, x, y).underlay(1);
                west.tile(0, x, y).underlay(3);
                east.tile(0, x, y).underlay(3);
            }
        }
        WorldMapTerrain[] area = new WorldMapTerrain[9];
        area[4] = WorldMapTerrain.decode(middle.bytes());
        int[] aloneImage = render(area, null, new Scenery(), null);
        check(pixel(aloneImage, 0, 32, 0, 0) == blended(0), "without neighbours the border blends only its region");
        area[3] = WorldMapTerrain.decode(west.bytes());
        area[5] = WorldMapTerrain.decode(east.bytes());
        int[] image = render(area, null, new Scenery(), null);
        int green = blended(0);
        // the blend window of tile x runs from x - 4 to x + 5, as in Region.method167
        check(pixel(image, 3, 32, 0, 0) != green && pixel(image, 4, 32, 0, 0) == green,
                "the west neighbour reaches four tiles in");
        check(pixel(image, 59, 32, 0, 0) != green && pixel(image, 58, 32, 0, 0) == green,
                "the east neighbour reaches five tiles in");
        check(pixel(image, 0, 32, 0, 0) != pixel(aloneImage, 0, 32, 0, 0), "the border blends into its neighbour");
    }

    private static void wallsAndScenery() {
        Terrain terrain = new Terrain();
        terrain.tile(1, 40, 40).flags(0x2);
        Scenery scenery = new Scenery();
        scenery.usable.add(2);
        scenery.mapscenes.put(6, 0);
        scenery.mapscenes.put(7, 0);
        IndexedSprite sprite = new IndexedSprite(4, 4, 0, 0, 4, 4, filled(16, (byte) 1), new int[] {0, 0x123456});
        Locs locs = new Locs();
        locs.add(1, 10, 10, 0, 0, 0);
        locs.add(2, 12, 10, 0, 0, 1);
        locs.add(3, 14, 10, 0, 2, 0);
        locs.add(4, 16, 10, 0, 9, 0);
        locs.add(5, 18, 10, 0, 3, 2);
        locs.add(6, 20, 10, 0, 22, 0);
        locs.add(7, 22, 10, 0, 0, 0);
        locs.add(1, 24, 10, 1, 0, 0);
        locs.add(1, 40, 40, 1, 0, 0);
        int[] image = render(alone(terrain), locs.bytes(), scenery, new IndexedSprite[] {sprite});
        for (int row = 0; row < 4; row++) {
            check(pixel(image, 10, 10, 0, row) == WorldMapRenderer.WALL, "a wall facing west lines the west edge");
            check(pixel(image, 14, 10, 0, row) == WorldMapRenderer.WALL && pixel(image, 14, 10, row, 0) == WorldMapRenderer.WALL,
                    "a corner wall lines its side and the next side clockwise");
            check(pixel(image, 16, 10, row, 3 - row) == WorldMapRenderer.WALL, "a diagonal wall runs south west to north east");
        }
        check(pixel(image, 10, 10, 1, 0) == 0, "a wall draws only its edge");
        check(pixel(image, 12, 10, 1, 0) == WorldMapRenderer.USABLE_WALL && pixel(image, 12, 10, 1, 1) == 0,
                "a wall with options, such as a door, is red along its north edge");
        check(pixel(image, 18, 10, 3, 3) == WorldMapRenderer.WALL && pixel(image, 18, 10, 0, 0) == 0,
                "a corner post marks one corner");
        check(pixel(image, 20, 10, 0, 0) == 0x123456 && pixel(image, 20, 10, 3, 3) == 0x123456,
                "a map scenery sprite is drawn over its tile");
        check(pixel(image, 22, 10, 0, 1) == 0x123456 && pixel(image, 22, 10, 1, 1) == 0x123456,
                "a wall with a map scenery sprite draws the sprite instead of a line");
        check(pixel(image, 24, 10, 0, 1) == 0, "scenery upstairs is not drawn on the ground");
        check(pixel(image, 40, 40, 0, 1) == WorldMapRenderer.WALL, "scenery on a bridge is drawn on the ground");
    }

    /** An 8 pixel sprite on a region's edge tile reaches 2 pixels into the next region, which draws that part. */
    private static void spritesAcrossBorders() {
        Scenery scenery = new Scenery();
        scenery.mapscenes.put(6, 0);
        IndexedSprite wide = new IndexedSprite(8, 8, 0, 0, 8, 8, filled(64, (byte) 1), new int[] {0, 0xabcdef});
        Locs west = new Locs(), middle = new Locs(), east = new Locs();
        west.add(6, 63, 30, 0, 22, 0);
        middle.add(6, 63, 40, 0, 22, 0);
        east.add(6, 0, 20, 0, 22, 0);
        WorldMapTerrain[] area = new WorldMapTerrain[9];
        for (int index = 0; index < 9; index++) area[index] = WorldMapTerrain.empty();
        byte[][] locs = new byte[9][];
        locs[3] = west.bytes();
        locs[4] = middle.bytes();
        locs[5] = east.bytes();
        int[] image = new int[WorldMapRenderer.SIZE * WorldMapRenderer.SIZE];
        new WorldMapRenderer(FLOORS, PALETTE, scenery, new IndexedSprite[] {wide}, null).render(area, locs, 0, image);
        // the west sprite covers pixels -6 to 1 of the region, its rows 130 to 137
        check(image[131 * 256] == 0xabcdef && image[1 + 131 * 256] == 0xabcdef && image[2 + 131 * 256] == 0,
                "the west neighbour's sprite reaches over the border");
        check(image[250 + (63 - 40) * 4 * 256] == 0xabcdef && image[255 + (63 - 40) * 4 * 256] == 0xabcdef,
                "the region's own sprite on its edge is drawn up to the border");
        check(image[254 + (63 - 20) * 4 * 256] == 0xabcdef && image[253 + (63 - 20) * 4 * 256] == 0,
                "the east neighbour's sprite reaches 2 pixels in");
        int[] alone = render(area, locs[4], scenery, new IndexedSprite[] {wide});
        check(alone[131 * 256] == 0, "without the neighbours' files nothing reaches over the border");
    }

    private static void cacheBounds() {
        FakeSource source = new FakeSource();
        for (int x = 10; x < 60; x++) source.regions.add(x << 8 | 50);
        WorldMapCache cache = new WorldMapCache(source, new WorldMapRenderer(FLOORS, PALETTE, new Scenery(), null, null));
        check(cache.image(9, 50, 256, 0) == WorldMapCache.ABSENT, "a region without map data is absent at once");
        check(cache.image(10, 50, 256, 5) == null && cache.image(11, 50, 256, 1) == null && cache.queuedCount() == 2,
                "a region not rendered yet is queued");
        cache.renderQueued(0);
        check(cache.image(11, 50, 256, 0) != null && cache.image(10, 50, 256, 0) == null,
                "the nearest queued region renders first, and the rest wait to be asked for again");
        for (int round = 0; round < 3; round++) {
            for (int x = 10; x < 60; x++) cache.image(x, 50, 256, x);
            while (cache.queuedCount() > 0) {
                cache.renderQueued(Long.MAX_VALUE);
                check(cache.pixels() <= cache.capacity(), "the cache never holds more pixels than its size");
            }
        }
        check(cache.capacity() == WorldMapCache.MINIMUM_PIXELS && cache.pixels() <= WorldMapCache.MINIMUM_PIXELS,
                "50 full regions do not fit the smallest cache, so the oldest were dropped");
        check(cache.terrainCount() <= WorldMapCache.TERRAIN_CAPACITY
                        && cache.objectFileCount() <= WorldMapCache.TERRAIN_CAPACITY,
                "decoded terrain and object files are bounded too");
        int[] small = null;
        cache.image(20, 50, 96, 0);
        cache.renderQueued(0);
        small = cache.image(20, 50, 96, 0);
        check(small != null && small.length == 96 * 96, "a region shrinks to the size a zoom needs");
        cache.setCapacity(1);
        check(cache.capacity() == WorldMapCache.MINIMUM_PIXELS && cache.pixels() <= cache.capacity(),
                "the size never drops below the smallest");

        int[] wall = new int[256 * 256];
        for (int y = 0; y < 256; y++) wall[3 + y * 256] = 0xffffff;
        int[] shrunk = WorldMapCache.shrink(wall, 256, 192);
        check((shrunk[2] & 0xff) > 0 || (shrunk[1] & 0xff) > 0 || (shrunk[3] & 0xff) > 0,
                "a one pixel wall fades rather than vanishes when a region shrinks");
    }

    private static WorldMapView.Area[] areas() {
        return WorldMapView.areas(new int[] {50 << 8 | 50, 40 << 8 | 40, 59 << 8 | 62, 50 << 8 | 150, 36 << 8 | 70});
    }

    private static void viewGeometry() {
        WorldMapView.Area[] areas = areas();
        check(areas.length == 3 && areas[0].name.equals("Surface") && areas[1].name.equals("Underground")
                        && areas[2].name.equals("Special areas"),
                "the regions make the surface, underground and special areas maps");
        check(areas[0].minX == 40 * 64 && areas[0].maxY == 63 * 64 && areas[1].minY == 150 * 64,
                "each map is bounded by its regions");
        WorldMapView view = new WorldMapView(areas, true);
        view.resize(765, 503);
        view.centreOn(3200, 3200);
        for (int zoom = 0; zoom < WorldMapView.ZOOMS.length; zoom++) {
            view.setZoom(zoom);
            for (double[] tile : new double[][] {{3200.5, 3200.5}, {3123.25, 3301.75}, {3290, 3111}}) {
                int x = (int) Math.floor(view.screenX(tile[0])), y = (int) Math.floor(view.screenY(tile[1]));
                double tolerance = 1 / WorldMapView.ZOOMS[zoom];
                check(Math.abs(view.tileX(x) - tile[0]) <= tolerance && Math.abs(view.tileY(y) - tile[1]) <= tolerance,
                        "a tile drawn on screen reads back as the same tile at " + WorldMapView.ZOOM_PERCENTS[zoom] + "%");
            }
            check(view.screenY(3201) < view.screenY(3200), "north is up");
        }
        view.centreOn(100, 99999);
        check(view.centreX() == areas[0].minX && view.centreY() == areas[0].maxY,
                "the view stays on its map: " + view.centreX() + "," + view.centreY());

        view.setPlayer(3222.5, 3218.5);
        view.focus();
        check(view.markerX() == (int) Math.round(view.screenX(3222.5)) && view.markerX() == 765 / 2 + 1
                        && view.following(),
                "focusing centres the marker on the player");
        view.setPlayer(3222.5, 9618.5);
        check(view.area() == 1 && view.centreY() == 9618.5, "following the player opens the underground map with them");
        view.centreOn(3000, 3000);
        view.setPlayer(3010, 3010);
        check(view.centreX() == 3000, "a view that stopped following stays where it is");
        check(WorldMapView.regionSize(0) == 96 && WorldMapView.regionSize(2) == 192 && WorldMapView.regionSize(4) == 256
                        && WorldMapView.enlargement(4) == 2 && WorldMapView.enlargement(3) == 1,
                "each zoom draws from whole pixel regions");
    }

    private static void viewInput() {
        WorldMapView view = new WorldMapView(areas(), true);
        view.resize(765, 503);
        view.setPlayer(3200, 3200);
        view.focus();
        view.setZoom(WorldMapView.DEFAULT_ZOOM);
        view.press(300, 300, true);
        view.drag(302, 301);
        check(view.centreX() == 3200 && view.following(), "a press that barely moves is not a drag");
        view.drag(340, 300);
        double perTile = view.pixelsPerTile();
        check(Math.abs(view.centreX() - (3200 - 40 / perTile)) < 1e-9 && !view.following(), "dragging pans the map");
        view.drag(340, 340);
        check(Math.abs(view.centreY() - (3200 + 40 / perTile)) < 1e-9, "dragging down shows more of the north");
        check(view.release(340, 340, true) == -1, "a drag is not a click");

        // the browser reports a pointer that left the canvas as (-1, -1) while the button stays held
        view.press(300, 300, true);
        view.drag(320, 300);
        double before = view.centreX();
        view.drag(-1, -1);
        check(view.centreX() == before, "a pointer that left the canvas does not pan the map");
        view.drag(600, 300);
        check(view.centreX() == before, "the drag picks up where the pointer comes back, without a jump");
        view.drag(610, 300);
        check(Math.abs(view.centreX() - (before - 10 / view.pixelsPerTile())) < 1e-9, "and pans from there");
        view.release(610, 300, true);

        double anchorX = view.tileX(100), anchorY = view.tileY(400);
        view.wheel(-MouseWheel.UNITS_PER_NOTCH, 100, 400);
        check(view.zoom() == WorldMapView.DEFAULT_ZOOM + 1, "the wheel turned up zooms in");
        check(Math.abs(view.tileX(100) - anchorX) <= 1 / view.pixelsPerTile()
                        && Math.abs(view.tileY(400) - anchorY) <= 1 / view.pixelsPerTile(),
                "zooming keeps the tile under the mouse in place");
        view.wheel(40, 100, 400);
        view.wheel(40, 100, 400);
        check(view.zoom() == WorldMapView.DEFAULT_ZOOM + 1, "less than a notch does nothing yet");
        view.wheel(40, 100, 400);
        check(view.zoom() == WorldMapView.DEFAULT_ZOOM, "small wheel steps add up to a notch");
        for (int notch = 0; notch < 10; notch++) view.wheel(MouseWheel.UNITS_PER_NOTCH, 100, 400);
        check(view.zoom() == 0, "the zoom stops at 37%");

        WorldMapView.Control zoomIn = find(view, WorldMapView.ZOOM_IN), area = find(view, WorldMapView.AREA);
        view.press(zoomIn.x + 2, zoomIn.y + 2, true);
        check(view.release(zoomIn.x + 3, zoomIn.y + 3, true) == WorldMapView.ZOOM_IN && view.zoom() == 1,
                "clicking + zooms in");
        view.press(zoomIn.x + 2, zoomIn.y + 2, true);
        check(view.release(400, 300, true) == -1 && view.zoom() == 1, "a press dragged off a button is no click");
        view.centreOn(3230, 3230);
        view.press(area.x + 5, area.y + 5, true);
        check(view.release(area.x + 5, area.y + 5, true) == WorldMapView.AREA && view.area() == 1
                        && view.centreX() == 3230 && view.centreY() == 3230 + 6400,
                "the map button switches to the dungeons under the same spot");
        WorldMapView.Control close = find(view, WorldMapView.CLOSE);
        view.press(close.x + 5, close.y + 5, true);
        check(view.release(close.x + 5, close.y + 5, true) == WorldMapView.CLOSE, "the close button reports itself");
        check(view.controlAt(1, 1, true) == null, "the corner outside the controls is map");
        check(new WorldMapView(areas(), false).controls(true).stream().noneMatch(c -> c.id == WorldMapView.CLOSE
                || c.id == WorldMapView.POP_OUT), "the pop out window has no close or pop out button of its own");
        check(view.controls(false).stream().noneMatch(c -> c.id == WorldMapView.POP_OUT),
                "without windows there is no pop out button");

        view.setPlayer(3200.5, 3200.5);
        view.centreOn(3190, 3190);
        int markerX = view.markerX(), markerY = view.markerY();
        view.press(markerX, markerY - 5, true);
        view.release(markerX, markerY - 5, true);
        check(view.following() && view.centreX() == 3200.5, "clicking the marker focuses the player");
    }

    private static WorldMapView.Control find(WorldMapView view, int id) {
        for (WorldMapView.Control control : view.controls(true)) if (control.id == id) return control;
        throw new AssertionError("no control " + id);
    }

    private static void viewComposition() {
        FakeSource source = new FakeSource();
        source.regions.add(50 << 8 | 50);
        source.regions.add(51 << 8 | 50);
        Terrain red = new Terrain();
        for (int x = 0; x < 64; x++) for (int y = 0; y < 64; y++) red.tile(0, x, y).overlay(3, 0, 0);
        source.terrains.put(50 << 8 | 50, red.bytes());
        WorldMapCache cache = new WorldMapCache(source, new WorldMapRenderer(FLOORS, PALETTE, new Scenery(), null, null));
        WorldMapView view = new WorldMapView(WorldMapView.areas(new int[] {50 << 8 | 50, 51 << 8 | 50}), true);
        view.resize(200, 100);
        for (int zoom = 0; zoom < WorldMapView.ZOOMS.length; zoom++) {
            view.setZoom(zoom);
            view.centreOn(50 * 64 + 32, 50 * 64 + 32);
            int[] pixels = view.compose(cache);
            // 200% enlarges the regions 100% already rendered
            check(zoom == 4 || !view.complete(), "a fresh view waits for its regions");
            while (cache.queuedCount() > 0) {
                cache.renderQueued(Long.MAX_VALUE);
                pixels = view.compose(cache);
            }
            check(view.complete(), "the view completes once its regions are rendered");
            check(pixels[100 + 50 * 200] == overlay(2), "the region under the middle is drawn there at "
                    + WorldMapView.ZOOM_PERCENTS[zoom] + "%");
            int east = (int) Math.ceil(view.screenX(51 * 64 + 1));
            if (east < 200) {
                check(pixels[east + 50 * 200] == 0, "an empty region beside it is drawn empty");
            }
        }
        view.setZoom(WorldMapView.DEFAULT_ZOOM);
        int[] marker = new int[200 * 100];
        view.setPlayer(50 * 64 + 32.5, 50 * 64 + 32.5);
        view.drawMarker(marker, 200, 100);
        check(marker[view.markerX() + view.markerY() * 200] != 0 && marker[view.markerX() + (view.markerY() - 8) * 200] != 0,
                "the marker is drawn with its tip on the player");
        check(marker[view.markerX() + (view.markerY() + 3) * 200] == 0, "nothing of the marker is below its tip");
    }

    private static void buttonLayout() {
        MinimapButton button = MinimapButton.WORLD_MAP;
        Rectangle box = button.bounds();
        check(box.x >= 0 && box.y >= 0 && box.x + box.width <= ClientLayout.MINIMAP_WIDTH
                        && box.y + box.height <= ClientLayout.MINIMAP_HEIGHT,
                "the world map button sits inside the minimap panel");
        int hits = 0, overMap = 0;
        double nearest = Double.MAX_VALUE;
        for (int y = box.y; y < box.y + box.height; y++) {
            for (int x = box.x; x < box.x + box.width; x++) {
                if (!button.contains(x, y)) continue;
                hits++;
                if (ResizableMinimap.containsMap(x, y)) overMap++;
                nearest = Math.min(nearest, Math.hypot(x - 98, y - 80));
                check(!MinimapButton.XP_DROPS.contains(x, y), "the buttons do not overlap");
                check(StatusOrbs.orbAt(x, y, false) == -1 && StatusOrbs.orbAt(x, y, true) == -1,
                        "the button never covers an orb");
            }
        }
        check(hits > 500, "the button has a usable hit area");
        // like the newer game's orb it overlaps the round map's rim (radius 73 around 98,80), but none of the map inside
        check(overMap > 0 && nearest >= 68, "the button covers only the outer rim of the round minimap: "
                + overMap + " pixels, " + nearest + " from its middle");
        for (boolean orbs : new boolean[] {false, true}) {
            ClientLayout fixed = ClientLayout.create(false, 765, 503, orbs);
            check(fixed.orbs.contains(fixed.worldMapButton) && fixed.orbs.contains(fixed.xpButton),
                    "the fixed orb area holds both buttons");
            check(!fixed.worldMapButton.intersects(fixed.viewport) && !fixed.orbs.intersects(fixed.viewport)
                            && !fixed.orbs.intersects(fixed.tabIconsTop),
                    "the fixed buttons stay clear of the game view and the tabs");
            for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1920, 1080}}) {
                ClientLayout layout = ClientLayout.create(true, size[0], size[1], orbs);
                ResizableUi ui = new ResizableUi(layout, size[0], size[1]);
                int x = layout.worldMapButton.x + button.size / 2, y = layout.worldMapButton.y + button.size / 2;
                check(layout.isOverWorldMapButton(x, y) && layout.isOverPanel(x, y) && !layout.isInViewport(x, y)
                                && ui.panelAt(x, y) == ResizableUi.ORBS,
                        "the resizable button takes input with the orb panel at " + size[0] + "x" + size[1]);
                check(!layout.orbs.intersects(layout.inventoryBlock),
                        "the orb area stays above the inventory at " + size[0] + "x" + size[1]);
                check(ui.panelAt(layout.minimap.x + 98, layout.minimap.y + 80) == ResizableUi.MINIMAP,
                        "the minimap under the grown orb area still takes its own input");
            }
        }
    }

    /** With the map open, the wheel zooms the map and the middle button does not turn the camera. */
    private static void inputOwnership() throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(client.class);
        game.layout = ClientLayout.create(false, 765, 503);
        game.isLoggedIn = true;
        game.anInt1053 = -1;
        game.anInt1169 = -1;
        game.mouseX = 260;
        game.mouseY = 170;
        FakeSource source = new FakeSource();
        source.regions.add(50 << 8 | 50);
        WorldMap map = new WorldMap(new WorldMapCache(source,
                new WorldMapRenderer(FLOORS, PALETTE, new Scenery(), null, null)), areas());
        game.worldMap = map;
        map.view().resize(765, 503);
        map.update(3200.5, 3200.5);
        map.open();
        check(game.worldMapOpen() && map.view().centreX() == 3200.5, "the map opens on the player");
        int cameraZoom = SceneGraph.getCameraZoom();
        new MouseWheel().scroll(game, -MouseWheel.UNITS_PER_NOTCH);
        check(map.view().zoom() == WorldMapView.DEFAULT_ZOOM + 1 && SceneGraph.getCameraZoom() == cameraZoom,
                "the wheel zooms the open map, not the camera");
        boolean middle = client.settings.middleMouseCamera;
        client.settings.middleMouseCamera = true;
        try {
            check(!CameraDrag.canStart(game), "the middle button does not turn the camera behind the map");
        } finally {
            client.settings.middleMouseCamera = middle;
        }
        map.mouse(1, 300, 300, 1, 300, 300, true);
        map.mouse(0, 0, 0, 1, 360, 300, true);
        map.mouse(0, 0, 0, 0, 360, 300, true);
        check(!map.view().following(), "dragging the open map pans it");
        WorldMapView.Control close = find(map.view(), WorldMapView.CLOSE);
        map.mouse(1, close.x + 4, close.y + 4, 0, close.x + 4, close.y + 4, true);
        check(!game.worldMapOpen(), "the close button closes the map");
        check(map.ctrlMPressed(true, true) && !map.ctrlMPressed(true, true) && !map.ctrlMPressed(false, true)
                        && map.ctrlMPressed(true, true),
                "Ctrl+M counts once per press");
        game.worldMap = null;
        check(!game.worldMapOpen(), "a client without a map never shows one");
    }

    /** With the bootstrap cache: the real map index, and a real region rendered with walls and scenery. */
    private static void realCache() throws Exception {
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.idx4"))) cache = Path.of("data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.idx4"))) {
            System.out.println("WorldMapTest: no data/bootstrap cache, skipped the real cache checks");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index0 = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r");
             RandomAccessFile index4 = new RandomAccessFile(cache.resolve("main_file_cache.idx4").toFile(), "r")) {
            FileStore archives = new FileStore(1, FileStore.MOST_BYTES, data, index0);
            FileStore maps = new FileStore(5, FileStore.MOST_BYTES, data, index4);
            Archive config = new Archive(archives.get(2));
            Archive versionList = new Archive(archives.get(5));
            byte[] mapIndex = versionList.get("map_index");
            JagBuffer buffer = new JagBuffer(mapIndex);
            Map<Integer, int[]> files = new HashMap<>();
            List<Integer> ids = new ArrayList<>();
            for (int entry = 0; entry < mapIndex.length / 7; entry++) {
                int id = buffer.getShort(), terrain = buffer.getShort(), locs = buffer.getShort();
                buffer.getByte();
                files.put(id, new int[] {terrain, locs});
                ids.add(id);
            }
            int surface = 0;
            for (int id : ids) if (WorldMapView.band(id & 0xff) == 0) surface++;
            check(ids.size() >= 660 && surface >= 347, "the map index lists 660 regions or more, 347 on the surface: "
                    + ids.size() + ", " + surface);
            ObjectDefinition.unpack(config);
            WorldMapFloors floors = WorldMapFloors.decode(config.get("flo.dat"));
            check(floors.count() >= 174, "flo.dat holds 174 floors or more: " + floors.count());
            // Lumbridge castle, region 50,50
            int[] lumbridge = files.get(50 << 8 | 50);
            byte[] terrainFile = WorldMap.unzip(maps.get(lumbridge[0]));
            byte[] locFile = WorldMap.unzip(maps.get(lumbridge[1]));
            check(terrainFile != null && locFile != null, "the region's files unzip");
            WorldMapTerrain terrain = WorldMapTerrain.decode(terrainFile);
            WorldMapTerrain[] area = new WorldMapTerrain[9];
            area[4] = terrain;
            int[] image = new int[WorldMapRenderer.SIZE * WorldMapRenderer.SIZE];
            WorldMapRenderer.Scenery scenery = new WorldMapRenderer.Scenery() {
                public int mapscene(int id) { return ObjectDefinition.forId(id).anInt795; }
                public boolean usable(int id) { return ObjectDefinition.forId(id).aBoolean759; }
                public int width(int id) { return ObjectDefinition.forId(id).anInt801; }
                public int length(int id) { return ObjectDefinition.forId(id).anInt775; }
            };
            Archive media = new Archive(archives.get(4));
            Set<Integer> icons = new HashSet<>();
            for (int id = 0; id < ObjectDefinition.count; id++) {
                int icon = ObjectDefinition.forId(id).anInt806;
                if (icon >= 0 && icons.add(icon)) {
                    RgbSprite picture = new RgbSprite(media, "mapfunction", icon);
                    check(picture.width_1490 > 0 && picture.height_1491 > 0, "minimap icon " + icon + " has a picture");
                }
            }
            check(icons.contains(5) && icons.contains(19), "banks and altars are marked on the minimap");
            IndexedSprite[] mapscenes = new IndexedSprite[WorldMap.MAPSCENES];
            for (int index = 0; index < mapscenes.length; index++) mapscenes[index] = new IndexedSprite(media, "mapscene", index);
            ThreeDimensionalCanvas.unpackTextures(new Archive(archives.get(6)));
            WorldMapPalette palette = new WorldMapPalette();
            int[] textureColours = new int[ThreeDimensionalCanvas.textures.length];
            for (int texture = 0; texture < textureColours.length; texture++) {
                if (ThreeDimensionalCanvas.textures[texture] != null)
                    textureColours[texture] = palette.textureColour(ThreeDimensionalCanvas.textures[texture].pixelColours_1517);
            }
            new WorldMapRenderer(floors, palette, scenery, mapscenes, textureColours).render(area, locFile, 0, image);
            int empty = 0, walls = 0, doors = 0, sprites = 0;
            Set<Integer> spriteColours = new HashSet<>();
            for (IndexedSprite sprite : mapscenes) {
                for (int index = 1; index < sprite.pixelColours_1517.length; index++) spriteColours.add(sprite.pixelColours_1517[index]);
            }
            for (int pixel : image) {
                if (pixel == 0) empty++;
                if (pixel == WorldMapRenderer.WALL) walls++;
                if (pixel == WorldMapRenderer.USABLE_WALL) doors++;
                if (spriteColours.contains(pixel)) sprites++;
            }
            check(empty < image.length / 20, "Lumbridge is almost all floor: " + empty + " empty pixels");
            check(walls > 500 && doors > 10, "Lumbridge has walls and doors: " + walls + ", " + doors);
            check(sprites > 200, "Lumbridge's trees and other map scenery are drawn: " + sprites + " pixels");
            int[] untextured = new int[image.length];
            new WorldMapRenderer(floors, palette, scenery, mapscenes, null).render(area, locFile, 0, untextured);
            int grey = 0, greyTextured = 0;
            for (int index = 0; index < image.length; index++) {
                if (untextured[index] == 0x707070) grey++;
                if (image[index] == 0x707070) greyTextured++;
            }
            check(grey > 500 && greyTextured == 0, "the river is drawn in its texture's colour: " + grey + ", " + greyTextured);
            int[] again = new int[image.length];
            new WorldMapRenderer(floors, new WorldMapPalette(), scenery, mapscenes, textureColours).render(area, locFile, 0, again);
            check(Arrays.equals(image, again), "a region paints the same every time");
        }
    }

    private static byte[] filled(int length, byte value) {
        byte[] bytes = new byte[length];
        Arrays.fill(bytes, value);
        return bytes;
    }

    private static void writeTriByte(ByteArrayOutputStream out, int value) {
        out.write(value >> 16);
        out.write(value >> 8);
        out.write(value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Builds a terrain file: the opcodes of chosen tiles, every other tile ending at once. */
    private static final class Terrain {
        private final Map<Integer, Tile> tiles = new HashMap<>();

        Tile tile(int plane, int x, int y) {
            return tiles.computeIfAbsent((plane * 64 + x) * 64 + y, key -> new Tile());
        }

        byte[] bytes() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int plane = 0; plane < 4; plane++) {
                for (int x = 0; x < 64; x++) {
                    for (int y = 0; y < 64; y++) {
                        Tile tile = tiles.get((plane * 64 + x) * 64 + y);
                        if (tile == null) {
                            out.write(0);
                            continue;
                        }
                        if (tile.flags != 0) out.write(49 + tile.flags);
                        if (tile.overlay != 0) {
                            out.write(2 + tile.shape * 4 + tile.rotation);
                            out.write(tile.overlay);
                        }
                        if (tile.underlay != 0) out.write(81 + tile.underlay);
                        if (tile.height >= 0) {
                            out.write(1);
                            out.write(tile.height);
                        } else {
                            out.write(0);
                        }
                    }
                }
            }
            return out.toByteArray();
        }
    }

    private static final class Tile {
        int underlay, overlay, shape, rotation, flags, height = -1;

        Tile underlay(int floor) {
            underlay = floor;
            return this;
        }

        Tile overlay(int floor, int shape, int rotation) {
            overlay = floor;
            this.shape = shape;
            this.rotation = rotation;
            return this;
        }

        Tile flags(int flags) {
            this.flags = flags;
            return this;
        }

        Tile height(int height) {
            this.height = height;
            return this;
        }
    }

    /** Builds an object file: placements grouped by object id, each with its packed tile and its type and turn. */
    private static final class Locs {
        private final List<int[]> placements = new ArrayList<>();

        void add(int id, int x, int y, int plane, int type, int rotation) {
            placements.add(new int[] {id, plane << 12 | x << 6 | y, type << 2 | rotation});
        }

        byte[] bytes() {
            placements.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int lastId = -1;
            for (int index = 0; index < placements.size(); ) {
                int id = placements.get(index)[0];
                smart(out, id - lastId);
                lastId = id;
                int lastPosition = 0;
                for (; index < placements.size() && placements.get(index)[0] == id; index++) {
                    int[] placement = placements.get(index);
                    smart(out, placement[1] - lastPosition + 1);
                    lastPosition = placement[1];
                    out.write(placement[2]);
                }
                smart(out, 0);
            }
            smart(out, 0);
            return out.toByteArray();
        }

        private static void smart(ByteArrayOutputStream out, int value) {
            if (value < 128) {
                out.write(value);
            } else {
                out.write(value >> 8 | 0x80);
                out.write(value);
            }
        }
    }

    private static final class Scenery implements WorldMapRenderer.Scenery {
        final Set<Integer> usable = new HashSet<>();
        final Map<Integer, Integer> mapscenes = new HashMap<>();

        public int mapscene(int id) {
            return mapscenes.getOrDefault(id, -1);
        }

        public boolean usable(int id) {
            return usable.contains(id);
        }

        public int width(int id) {
            return 1;
        }

        public int length(int id) {
            return 1;
        }
    }

    private static final class FakeSource implements WorldMapCache.Source {
        final Set<Integer> regions = new HashSet<>();
        final Map<Integer, byte[]> terrains = new HashMap<>();

        public boolean exists(int regionX, int regionY) {
            return regions.contains(regionX << 8 | regionY);
        }

        public byte[] terrain(int regionX, int regionY) {
            return terrains.get(regionX << 8 | regionY);
        }

        public byte[] locs(int regionX, int regionY) {
            return null;
        }
    }
}
