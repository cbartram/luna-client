import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A courtyard with the game's textures for the fixtures that compare pictures: a floor of textured and of Gouraud shaded
 * tiles, a wall, railings and trees that are textures with holes, posts and ropes as thin as a pixel, and flat and
 * transparent faces in front of and behind all of those.
 *
 * <p>It uses the fillers as {@code SceneGraph} and {@code Model} do, so it can be drawn in software and recorded for the
 * GPU. {@link ThreeDimensionalCanvas#projectionScale} and the size of the view are whatever is set at the time.</p>
 */
final class GlScene {

    private static final int FLAT = -1;
    private static final int GOURAUD = -2;

    /** How far the camera is above the floor, and how far it looks down. */
    private static final int CAMERA_HEIGHT = 420;
    private static final double PITCH = 0.3;

    private static final int WALL = 2;
    private static final int LADDER = 7;
    private static final int LEAVES = 8;
    private static final int RAILINGS = 12;
    private static final int WOOD = 16;
    private static final int WATER = 24;
    private static final int COBWEB = 26;
    private static final int PINE = 30;
    private static final int AUTUMN_LEAVES = 33;
    private static final int LAVA = 40;
    private static final int TILES = 43;
    private static final int COBBLES = 46;

    private final List<Quad> floor = new ArrayList<>();
    private final List<Quad> objects = new ArrayList<>();

    /**
     * Four corners in camera space. The texture is (0, 0) at the first, (1, 0) at the second and (0, 1) at the last.
     *
     * @param texture a texture id, {@link #FLAT} or {@link #GOURAUD}.
     * @param colour the colour of a flat face, or the palette index of hue and saturation of a Gouraud shaded one.
     * @param light the shade of each corner for a texture, or its lightness.
     */
    private record Quad(int[] x, int[] y, int[] z, int texture, int colour, int[] light, int transparency) {

        int depth() {
            return z[0] + z[1] + z[2] + z[3];
        }

        void draw() {
            for (int corner = 0; corner < 4; corner++) if (z[corner] < 50) return;
            ThreeDimensionalCanvas.anInt1531 = transparency;
            triangle(0, 1, 3);
            triangle(2, 3, 1);
        }

        private void triangle(int a, int b, int c) {
            int xA = screenX(a);
            int xB = screenX(b);
            int xC = screenX(c);
            ThreeDimensionalCanvas.hClip = Math.min(xA, Math.min(xB, xC)) < 0
                    || Math.max(xA, Math.max(xB, xC)) > Drawable.lastPixelX;
            if (texture == FLAT)
                ThreeDimensionalCanvas.flatTriangle(screenY(a), screenY(b), screenY(c), xA, xB, xC, colour);
            else if (texture == GOURAUD)
                ThreeDimensionalCanvas.gouraudTriangle(screenY(a), screenY(b), screenY(c), xA, xB, xC, colour + light[a],
                        colour + light[b], colour + light[c]);
            else
                ThreeDimensionalCanvas.textureTriangle(screenY(a), screenY(b), screenY(c), xA, xB, xC, light[a], light[b],
                        light[c], x[0], x[1], x[3], y[0], y[1], y[3], z[0], z[1], z[3], texture);
        }

        private int screenX(int corner) {
            return ThreeDimensionalCanvas.halfParentWidth + x[corner] * ThreeDimensionalCanvas.projectionScale / z[corner];
        }

        private int screenY(int corner) {
            return ThreeDimensionalCanvas.halfParentHeight + y[corner] * ThreeDimensionalCanvas.projectionScale / z[corner];
        }
    }

    private GlScene() {
    }

    /** The archive with the game's textures, or null without the cache that the build prepares. */
    static Archive textures() throws IOException {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) return null;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            return new Archive(new FileStore(1, FileStore.MOST_BYTES, data, index).get(6));
        }
    }

    static GlScene courtyard() {
        GlScene scene = new GlScene();
        scene.floor();
        scene.wall();
        scene.railings();
        scene.trees();
        scene.posts();
        scene.panes();
        scene.objects.sort(Comparator.comparingInt(Quad::depth).reversed());
        return scene;
    }

    void draw() {
        // Larger than the view, because anti aliasing would mix the edge of a face with the black behind it.
        ThreeDimensionalCanvas.anInt1531 = 0;
        ThreeDimensionalCanvas.hClip = true;
        ThreeDimensionalCanvas.flatTriangle(-10, -10, 6 * ThreeDimensionalCanvas.halfParentHeight, -10,
                6 * ThreeDimensionalCanvas.halfParentWidth, -10, 0x8cb4dc);
        for (Quad quad : floor) quad.draw();
        for (Quad quad : objects) quad.draw();
        ThreeDimensionalCanvas.anInt1531 = 0;
    }

    private void floor() {
        int tile = 128;
        for (int row = 15; row >= 1; row--) {
            for (int column = -14; column < 14; column++) {
                int left = column * tile;
                int near = row * tile;
                int texture = column < -6 ? WATER : column > 6 ? LAVA : column == -1 || column == 0 ? COBBLES
                        : row > 9 ? TILES : GOURAUD;
                int[] light = new int[4];
                int[][] corner = {{column, row + 1}, {column + 1, row + 1}, {column + 1, row}, {column, row}};
                for (int index = 0; index < 4; index++) {
                    double wave = Math.sin(corner[index][0] * 0.9) * Math.cos(corner[index][1] * 0.7);
                    light[index] = (int) (texture == GOURAUD ? 60 + 22 * wave : 40 + 38 * wave);
                }
                add(floor, texture, 20 << 10 | 4 << 7, light, 0, new int[][] {{left, 0, near + tile},
                        {left + tile, 0, near + tile}, {left + tile, 0, near}, {left, 0, near}});
            }
        }
    }

    private void wall() {
        for (int part = -7; part < 8; part++) {
            int left = part * 190;
            int height = part % 3 == 0 ? 420 : 300;
            upright(WALL, 0, 30 + Math.abs(part) * 8, 0, left, 2080, left + 190, 2080, 0, height);
            if (part % 3 == 0) {
                int[] light = {70, 50, 30, 90};
                add(objects, GOURAUD, 2 << 10 | 5 << 7, light, 0, new int[][] {{left + 95, 560, 2078},
                        {left + 215, 420, 2078}, {left + 95, 420, 2078}, {left - 25, 420, 2078}});
            }
        }
        upright(LADDER, 0, 20, 0, 220, 2040, 340, 2050, 0, 280);
    }

    /** With a red board behind the first, so the holes show a flat face as well as the floor and the wall. */
    private void railings() {
        for (int part = 0; part < 5; part++) {
            int left = -760 + part * 130;
            upright(RAILINGS, 0, 10 + part * 24, 0, left, 900 + part * 60, left + 130, 960 + part * 60, 0, 150);
        }
        upright(FLAT, 0xb03028, 0, 0, -740, 1010, -600, 1030, 20, 110);
        upright(COBWEB, 0, 0, 0, -330, 700, -210, 700, 60, 180);
    }

    private void trees() {
        int[][] places = {{330, 1180, LEAVES}, {620, 900, AUTUMN_LEAVES}, {480, 1500, PINE}, {-560, 1500, LEAVES}};
        for (int[] place : places) {
            int x = place[0];
            int z = place[1];
            upright(WOOD, 0, 60, 0, x - 22, z, x + 22, z, 0, 170);
            for (int side = -1; side <= 1; side += 2) {
                upright(place[2], 0, 24, 0, x, z - 2, x + side * 170, z - 20, 90, 330);
                upright(place[2], 0, 88, 0, x, z + 4, x + side * 110, z + 110, 80, 350);
            }
        }
    }

    /** Thin and slanted shapes, whose edges are the ones that need anti aliasing. */
    private void posts() {
        for (int post = 0; post < 9; post++) {
            int x = -200 + post * 62;
            int z = 640 + post * 12;
            int[] light = {110, 40, 30, 90};
            add(objects, GOURAUD, 6 << 10 | 2 << 7, light, 0, new int[][] {{x + 18, 190, z}, {x + 24, 190, z},
                    {x + 6, 0, z}, {x, 0, z}});
            if (post == 8) continue;
            add(objects, FLAT, 0xe8d9a0, light, 0, new int[][] {{x + 20, 170, z - 1}, {x + 82, 150, z + 11},
                    {x + 82, 147, z + 11}, {x + 20, 167, z - 1}});
        }
        for (int slice = 0; slice < 10; slice++) {
            double from = 2 * Math.PI * slice / 10;
            double to = 2 * Math.PI * (slice + 1) / 10;
            int light = 40 + (int) (30 * Math.sin(from));
            add(objects, GOURAUD, 44 << 10 | 6 << 7, new int[] {light, light + 10, 90, 90}, 0, new int[][] {
                    {430 + (int) (70 * Math.cos(from)), 120 + (int) (70 * Math.sin(from)), 620},
                    {430 + (int) (70 * Math.cos(to)), 120 + (int) (70 * Math.sin(to)), 620}, {430, 120, 600},
                    {430, 120, 600}});
        }
    }

    private void panes() {
        upright(FLAT, 0x3050ff, 0, 120, -700, 820, -480, 840, 10, 230);
        upright(FLAT, 0x30d060, 0, 170, -520, 1240, -300, 1250, 10, 260);
        upright(FLAT, 0xffe060, 0, 200, 250, 1000, 430, 990, 30, 260);
        add(objects, GOURAUD, 55 << 10 | 7 << 7, new int[] {90, 30, 60, 100}, 140, new int[][] {{520, 260, 780},
                {760, 240, 760}, {740, 30, 760}, {540, 10, 780}});
    }

    /** An upright face between two points on the floor, with its light getting less from top to bottom. */
    private void upright(int texture, int colour, int light, int transparency, int x1, int z1, int x2, int z2, int bottom,
            int top) {
        int dark = Math.min(127, light + 30);
        add(objects, texture, colour, new int[] {light, light, dark, dark}, transparency, new int[][] {{x1, top, z1},
                {x2, top, z2}, {x2, bottom, z2}, {x1, bottom, z1}});
    }

    /** The corners are x, the height above the floor, and the distance along it. */
    private static void add(List<Quad> quads, int texture, int colour, int[] light, int transparency, int[][] corners) {
        int[] x = new int[4];
        int[] y = new int[4];
        int[] z = new int[4];
        for (int corner = 0; corner < 4; corner++) {
            double down = CAMERA_HEIGHT - corners[corner][1];
            double far = corners[corner][2];
            x[corner] = corners[corner][0];
            y[corner] = (int) Math.round(down * Math.cos(PITCH) - far * Math.sin(PITCH));
            z[corner] = (int) Math.round(down * Math.sin(PITCH) + far * Math.cos(PITCH));
        }
        quads.add(new Quad(x, y, z, texture, colour, light, transparency));
    }
}
