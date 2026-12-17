import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * The world map: a map of the whole world drawn from the same map files as the minimap, opened over the game from
 * the button below the minimap, with Ctrl+M or {@code ::worldmap}, and on the desktop also in its own window.
 * <p>
 * Regions are rendered on the game thread a few at a time ({@link #update}), nearest the middle of the view first, so
 * opening the map never stalls the game. Everything is read from the local cache, so the map needs nothing from the
 * server.
 */
final class WorldMap {
    /** How long region rendering may take per game update while a map is shown. */
    static final long RENDER_BUDGET_NANOS = 4_000_000L;
    /** The number of map scenery sprites the client loads. */
    static final int MAPSCENES = 72;

    private final WorldMapCache cache;
    private final WorldMapView view;
    private final WorldMapView.Area[] areas;
    private volatile WorldMapWindow window;
    private boolean open;
    private boolean ctrlMHeld;
    private double playerX = Double.NaN, playerY = Double.NaN;
    private String message;

    WorldMap(WorldMapCache cache, WorldMapView.Area[] areas) {
        this.cache = cache;
        this.areas = areas;
        this.view = new WorldMapView(areas, true);
    }

    /**
     * Builds the map from the loaded cache: the floor colours of the config archive, untinted map scenery sprites from
     * the media archive, the texture colours and the map index. Call it once the object and floor definitions,
     * textures and the map index are loaded.
     */
    static WorldMap load(client game, Archive config, Archive media) {
        WorldMapPalette palette = new WorldMapPalette();
        WorldMapFloors floors = WorldMapFloors.decode(config.get("flo.dat"));
        // the client tints its own copies of these sprites by a random amount, so the map keeps its own
        IndexedSprite[] mapscenes = new IndexedSprite[MAPSCENES];
        for (int index = 0; index < MAPSCENES; index++) mapscenes[index] = new IndexedSprite(media, "mapscene", index);
        int[] textureColours = new int[ThreeDimensionalCanvas.textures.length];
        for (int texture = 0; texture < textureColours.length; texture++) {
            IndexedSprite sprite = ThreeDimensionalCanvas.textures[texture];
            if (sprite != null) textureColours[texture] = palette.textureColour(sprite.pixelColours_1517);
        }
        WorldMapRenderer renderer = new WorldMapRenderer(floors, palette, new CacheScenery(), mapscenes, textureColours);
        CacheSource source = new CacheSource(game);
        return new WorldMap(new WorldMapCache(source, renderer), WorldMapView.areas(source.regionIds()));
    }

    /** Scenery from the object definitions. Only read on the game thread, as the definitions share one buffer. */
    private static final class CacheScenery implements WorldMapRenderer.Scenery {
        private static ObjectDefinition definition(int id) {
            return id >= 0 && id < ObjectDefinition.count ? ObjectDefinition.forId(id) : null;
        }

        public int mapscene(int id) {
            ObjectDefinition definition = definition(id);
            return definition == null ? -1 : definition.anInt795;
        }

        public boolean usable(int id) {
            ObjectDefinition definition = definition(id);
            return definition != null && definition.aBoolean759;
        }

        public int width(int id) {
            ObjectDefinition definition = definition(id);
            return definition == null ? 1 : definition.anInt801;
        }

        public int length(int id) {
            ObjectDefinition definition = definition(id);
            return definition == null ? 1 : definition.anInt775;
        }
    }

    /** Map files from the client's cache store 4, found through the map index the fetcher read. */
    private static final class CacheSource implements WorldMapCache.Source {
        private final client game;
        private final Map<Integer, int[]> files = new HashMap<>();
        private final int[] regionIds;

        CacheSource(client game) {
            this.game = game;
            OnDemandFetcher fetcher = game.fileFetcher;
            regionIds = fetcher.anIntArray1346.clone();
            for (int index = 0; index < regionIds.length; index++) {
                files.put(regionIds[index], new int[] {fetcher.anIntArray1360[index], fetcher.anIntArray1365[index]});
            }
        }

        int[] regionIds() {
            return regionIds;
        }

        public boolean exists(int regionX, int regionY) {
            return files.containsKey(regionX << 8 | regionY);
        }

        public byte[] terrain(int regionX, int regionY) {
            return read(regionX, regionY, 0);
        }

        public byte[] locs(int regionX, int regionY) {
            return read(regionX, regionY, 1);
        }

        private byte[] read(int regionX, int regionY, int kind) {
            int[] ids = files.get(regionX << 8 | regionY);
            if (ids == null || ids[kind] < 0 || game.stores == null || game.stores[4] == null) return null;
            return unzip(game.stores[4].get(ids[kind]));
        }
    }

    /** Unzips a map file. The two version bytes the cache keeps after the gzip data are ignored by the stream. */
    static byte[] unzip(byte[] data) {
        if (data == null) return null;
        try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream output = new ByteArrayOutputStream(data.length * 4);
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) != -1) output.write(chunk, 0, read);
            return output.toByteArray();
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    WorldMapView view() {
        return view;
    }

    WorldMapCache cache() {
        return cache;
    }

    boolean isOpen() {
        return open;
    }

    boolean windowOpen() {
        return window != null && window.isOpen();
    }

    /** True while the pop out window has the keyboard focus. Safe to call from any thread. */
    boolean windowFocused() {
        WorldMapWindow shown = window;
        return shown != null && shown.isOpen() && shown.focused();
    }

    /** Opens the map over the game, centred on the player and following them, on the map the player is on. */
    void open() {
        open = true;
        view.setPlayer(playerX, playerY);
        view.focus();
    }

    void close() {
        open = false;
    }

    /**
     * Opens the map in its own window on the desktop, or brings an open one to the front. The browser has no windows,
     * so there it only leaves a message, see {@link #takeMessage()}.
     */
    void popOut() {
        if (!WorldMapWindow.supported()) {
            message = "The world map can only pop out into its own window in the desktop client.";
            return;
        }
        if (windowOpen()) {
            window.toFront();
            return;
        }
        window = new WorldMapWindow(areas, view.zoom());
        window.setPlayer(playerX, playerY);
    }

    /** A message for the chatbox, once, or null. */
    String takeMessage() {
        String taken = message;
        message = null;
        return taken;
    }

    /**
     * Runs once per game update on the game thread: tells the views where the player is, updates the pop out window
     * and renders queued regions while a map is shown.
     *
     * @param tileX the player's world x with the fraction of the tile they are on, or NaN when not logged in
     */
    void update(double tileX, double tileY) {
        playerX = tileX;
        playerY = tileY;
        boolean windowShown = windowOpen();
        if (window != null && !windowShown) window = null;
        if (!open && !windowShown) {
            // a closed map keeps only the smallest cache, which makes opening it again quick
            cache.setCapacity(0);
            return;
        }
        long needed = 0;
        if (open) {
            view.setPlayer(tileX, tileY);
            needed += view.sourcePixels();
        }
        if (windowShown) {
            window.setPlayer(tileX, tileY);
            window.update(cache);
            needed += window.sourcePixels();
        }
        // each view counts whole regions plus a ring around them, so what is in sight always fits
        cache.setCapacity(needed);
        cache.renderQueued(RENDER_BUDGET_NANOS);
    }

    /**
     * True once when Ctrl and M go down together, the shortcut that opens and closes the map. The game sees Ctrl+M as
     * no character, so it is found from the held keys.
     */
    boolean ctrlMPressed(boolean ctrlHeld, boolean mHeld) {
        boolean held = ctrlHeld && mHeld;
        boolean pressed = held && !ctrlMHeld;
        ctrlMHeld = held;
        return pressed;
    }

    /**
     * Handles the game's mouse while the map is open. Presses and releases come from the game's click and held
     * button state, so nothing reaches the game behind the map.
     *
     * @param click     the click this update: 0 none, 1 left, 2 right
     * @param held      the button held: 0 none, 1 left, 2 right
     * @param popOutSupported true if the desktop window can be opened
     */
    void mouse(int click, int clickX, int clickY, int held, int mouseX, int mouseY, boolean popOutSupported) {
        view.hover(mouseX, mouseY);
        if (click == 1) view.press(clickX, clickY, popOutSupported);
        if (held == 1) view.drag(mouseX, mouseY);
        else {
            int control = view.release(mouseX, mouseY, popOutSupported);
            if (control == WorldMapView.CLOSE) close();
            else if (control == WorldMapView.POP_OUT) {
                close();
                popOut();
            }
        }
    }

    /** Zooms the open map about the mouse. */
    void scroll(int units, int mouseX, int mouseY) {
        view.wheel(units, mouseX, mouseY);
    }

    /** Text colours of the map's labels. */
    private static final int TITLE = 0xffffff, COORDINATES = 0xffff00;

    /**
     * Draws the open map, its marker and its controls into the game's drawing target, which must be the given
     * pixels.
     *
     * @param font  the font of the control labels
     * @param small the font of the tile under the mouse
     */
    void draw(int[] pixels, int width, int height, JagFont font, JagFont small, boolean popOutSupported) {
        view.resize(width, height);
        if (!view.following()) view.clamp();
        int[] map = view.compose(cache);
        System.arraycopy(map, 0, pixels, 0, width * height);
        view.drawMarker(pixels, width, height);
        view.drawControls(pixels, width, height, popOutSupported);
        int hovered = view.hoveredControl(popOutSupported);
        for (WorldMapView.Control control : view.controls(popOutSupported)) {
            int colour = control.id == hovered ? WorldMapView.LABEL_HOVER : WorldMapView.LABEL;
            font.drawString(control.label, colour, control.x + control.width / 2
                    - font.method472((byte) 35, control.label) / 2, view.labelBaseline(control), true);
        }
        String zoom = view.zoomLabel();
        font.drawString(zoom, WorldMapView.LABEL, view.zoomLabelX() - font.method472((byte) 35, zoom) / 2,
                view.zoomLabelY(), true);
        String tile = view.hoverTile();
        if (tile != null && view.controlAt(view.hoverX(), view.hoverY(), popOutSupported) == null) {
            small.drawString(tile, COORDINATES, width / 2 - small.method472((byte) 35, tile) / 2,
                    height - 12, true);
        }
        if (!view.complete()) {
            String loading = "Loading map...";
            small.drawString(loading, TITLE, width / 2 - small.method472((byte) 35, loading) / 2, 20, true);
        }
    }
}
