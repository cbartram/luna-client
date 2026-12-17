import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One view of the world map: where it looks, how far it is zoomed, and the pixels it shows.
 * <p>
 * The view is centred on a world position in tiles (x east, y north) and shows {@link #ZOOMS} pixels per tile, north
 * up. A drag pans it, the mouse wheel zooms it about the mouse, and its controls switch the map, zoom, focus the
 * player and close or pop it out. Everything here runs on the game thread; the frontends ({@link WorldMap} in the game
 * and {@link WorldMapWindow} on the desktop) only feed it input and draw its labels.
 */
final class WorldMapView {
    /**
     * The zoom steps of the newer game's world map in pixels per tile: 37%, 50%, 75%, 100% and 200%. The newer game's
     * 37% is 1.48 pixels; 1.5 keeps a region a whole 96 pixels, so the regions line up and the map draws by copying.
     */
    static final double[] ZOOMS = {1.5, 2, 3, 4, 8};
    static final int[] ZOOM_PERCENTS = {37, 50, 75, 100, 200};
    static final int DEFAULT_ZOOM = 3;
    /** World y counted from the north edge of the map index's range, 256 regions of 64 tiles. */
    static final int NORTH_EDGE = 256 * WorldMapTerrain.SIZE;
    /** How far a press may move before it is a drag rather than a click. */
    static final int CLICK_SLOP = 3;

    /** The controls drawn over the map. */
    static final int AREA = 0, ZOOM_OUT = 1, ZOOM_IN = 2, FOCUS = 3, POP_OUT = 4, CLOSE = 5;
    static final int BUTTON_HEIGHT = 20;
    private static final int MARGIN = 6;

    /** One of the maps the selector switches between, by the tiles it covers. */
    static final class Area {
        final String name;
        final int minX, minY, maxX, maxY;

        Area(String name, int minX, int minY, int maxX, int maxY) {
            this.name = name;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
        }

        boolean contains(double x, double y) {
            return x >= minX && x < maxX && y >= minY && y < maxY;
        }
    }

    /** A control: where it is and what it shows. */
    static final class Control {
        final int id, x, y, width, height;
        final String label;

        Control(int id, int x, int y, int width, int height, String label) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.label = label;
        }

        boolean contains(int px, int py) {
            return px >= x && py >= y && px < x + width && py < y + height;
        }
    }

    /** The regions north of this y (in region units) up to {@link #UNDERGROUND} hold special areas such as Zanaris. */
    static final int SPECIAL = 64;
    /** Dungeons lie 6400 tiles (100 regions) north of the ground above them. */
    static final int UNDERGROUND = 100;
    static final String[] AREA_NAMES = {"Surface", "Underground", "Special areas"};

    private final Area[] areas;
    private final boolean inGame;
    private int area;
    private double centreX, centreY;
    private int zoom = DEFAULT_ZOOM;
    private boolean follow = true;
    private double playerX = Double.NaN, playerY = Double.NaN;
    private int width, height;

    private int pressedControl = -1;
    private boolean pressed, dragging, pointerLost;
    private int pressX, pressY, lastX, lastY;
    private int hoverX = -1, hoverY = -1;
    private int wheelRemainder;

    private int[] pixels = new int[0];
    private int[] scratch = new int[0];
    private boolean complete;
    private int composedVersion = -1;
    private String composedState = "";

    /**
     * @param inGame true for the view drawn in the client, which has the close and pop out controls
     */
    WorldMapView(Area[] areas, boolean inGame) {
        this.areas = areas.length == 0 ? new Area[] {new Area(AREA_NAMES[0], 0, 0, NORTH_EDGE, NORTH_EDGE)} : areas;
        this.inGame = inGame;
        Area first = this.areas[0];
        centreX = (first.minX + first.maxX) / 2.0;
        centreY = (first.minY + first.maxY) / 2.0;
    }

    /**
     * The maps of the regions the map index lists: the surface, the dungeons below it, and the special areas, each
     * bounded by its regions. A band without regions is left out.
     *
     * @param regionIds region ids, {@code (x << 8) + y}
     */
    static Area[] areas(int[] regionIds) {
        int[][] bounds = new int[3][];
        for (int id : regionIds) {
            int regionX = id >> 8 & 0xff, regionY = id & 0xff;
            int band = band(regionY);
            int[] b = bounds[band];
            if (b == null) bounds[band] = new int[] {regionX, regionY, regionX, regionY};
            else {
                b[0] = Math.min(b[0], regionX);
                b[1] = Math.min(b[1], regionY);
                b[2] = Math.max(b[2], regionX);
                b[3] = Math.max(b[3], regionY);
            }
        }
        List<Area> list = new ArrayList<>();
        for (int band = 0; band < 3; band++) {
            int[] b = bounds[band];
            if (b == null) continue;
            int size = WorldMapTerrain.SIZE;
            list.add(new Area(AREA_NAMES[band], b[0] * size, b[1] * size, (b[2] + 1) * size, (b[3] + 1) * size));
        }
        return list.toArray(new Area[0]);
    }

    /** The band of a region row: 0 the surface, 1 underground, 2 special areas. */
    static int band(int regionY) {
        return regionY >= UNDERGROUND ? 1 : regionY >= SPECIAL ? 2 : 0;
    }

    Area[] areas() {
        return areas;
    }

    int area() {
        return area;
    }

    double centreX() {
        return centreX;
    }

    double centreY() {
        return centreY;
    }

    int zoom() {
        return zoom;
    }

    double pixelsPerTile() {
        return ZOOMS[zoom];
    }

    boolean following() {
        return follow;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    void resize(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
    }

    /** The area that holds a world position, or -1. */
    int areaOf(double x, double y) {
        for (int index = 0; index < areas.length; index++) {
            if (areas[index].contains(x, y)) return index;
        }
        return -1;
    }

    /**
     * Tells the view where the player is, or NaN when unknown. While the view follows the player it centres on them,
     * switching to the map they are on.
     */
    void setPlayer(double x, double y) {
        playerX = x;
        playerY = y;
        if (follow) focus();
    }

    /** Centres on the player and follows them, switching to the map they are on. */
    void focus() {
        follow = true;
        if (Double.isNaN(playerX)) return;
        int playerArea = areaOf(playerX, playerY);
        if (playerArea != -1) area = playerArea;
        centreX = playerX;
        centreY = playerY;
        clamp();
    }

    /** Centres on a world position without following the player. */
    void centreOn(double x, double y) {
        follow = false;
        int found = areaOf(x, y);
        if (found != -1) area = found;
        centreX = x;
        centreY = y;
        clamp();
    }

    void setZoom(int zoom) {
        this.zoom = Math.max(0, Math.min(ZOOMS.length - 1, zoom));
    }

    /** Switches to the next map. The surface and the dungeons under it keep the same spot; others open centred. */
    void nextArea() {
        if (areas.length < 2) return;
        Area from = areas[area];
        int next = (area + 1) % areas.length;
        Area to = areas[next];
        int fromBand = band((int) Math.floor(from.minY / (double) WorldMapTerrain.SIZE));
        int toBand = band((int) Math.floor(to.minY / (double) WorldMapTerrain.SIZE));
        double shift = UNDERGROUND * WorldMapTerrain.SIZE;
        if (fromBand == 0 && toBand == 1) centreY += shift;
        else if (fromBand == 1 && toBand == 0) centreY -= shift;
        else {
            centreX = (to.minX + to.maxX) / 2.0;
            centreY = (to.minY + to.maxY) / 2.0;
        }
        area = next;
        follow = false;
        clamp();
    }

    /** Keeps the centre on the current map. */
    void clamp() {
        Area current = areas[area];
        centreX = Math.max(current.minX, Math.min(current.maxX, centreX));
        centreY = Math.max(current.minY, Math.min(current.maxY, centreY));
    }

    /** The world x shown at the middle of a screen column. */
    double tileX(int screenX) {
        return centreX + (screenX + 0.5 - width / 2.0) / pixelsPerTile();
    }

    /** The world y shown at the middle of a screen row. */
    double tileY(int screenY) {
        return centreY - (screenY + 0.5 - height / 2.0) / pixelsPerTile();
    }

    /** The screen column of a world x. */
    double screenX(double tileX) {
        return (tileX - centreX) * pixelsPerTile() + width / 2.0;
    }

    /** The screen row of a world y. */
    double screenY(double tileY) {
        return (centreY - tileY) * pixelsPerTile() + height / 2.0;
    }

    /** Pans by a mouse movement, which stops following the player. */
    void pan(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        centreX -= dx / pixelsPerTile();
        centreY += dy / pixelsPerTile();
        follow = false;
        clamp();
    }

    /**
     * Zooms by mouse wheel movement, keeping the tile under the mouse in place.
     *
     * @param units hundredths of a notch, positive towards the player, which zooms out
     */
    void wheel(int units, int x, int y) {
        wheelRemainder += units;
        int notches = wheelRemainder / MouseWheel.UNITS_PER_NOTCH;
        wheelRemainder -= notches * MouseWheel.UNITS_PER_NOTCH;
        if (notches != 0) zoomAt(zoom - notches, x, y);
    }

    /** Changes the zoom keeping the tile under a screen position where it is. */
    void zoomAt(int newZoom, int x, int y) {
        newZoom = Math.max(0, Math.min(ZOOMS.length - 1, newZoom));
        if (newZoom == zoom) return;
        double anchorX = tileX(x), anchorY = tileY(y);
        zoom = newZoom;
        if (follow && !Double.isNaN(playerX)) {
            // zooming while following keeps the player in the middle
            focus();
            return;
        }
        centreX = anchorX - (x + 0.5 - width / 2.0) / pixelsPerTile();
        centreY = anchorY + (y + 0.5 - height / 2.0) / pixelsPerTile();
        clamp();
    }

    /** The controls at the current size. */
    List<Control> controls(boolean popOutSupported) {
        List<Control> list = new ArrayList<>();
        int bottom = height - MARGIN - BUTTON_HEIGHT;
        list.add(new Control(AREA, MARGIN, MARGIN, 120, BUTTON_HEIGHT, areas[area].name));
        list.add(new Control(ZOOM_OUT, MARGIN, bottom, BUTTON_HEIGHT, BUTTON_HEIGHT, "-"));
        list.add(new Control(ZOOM_IN, MARGIN + BUTTON_HEIGHT + 48, bottom, BUTTON_HEIGHT, BUTTON_HEIGHT, "+"));
        list.add(new Control(FOCUS, MARGIN + 2 * BUTTON_HEIGHT + 52, bottom, 56, BUTTON_HEIGHT, "Focus"));
        if (inGame) {
            list.add(new Control(CLOSE, width - MARGIN - BUTTON_HEIGHT, MARGIN, BUTTON_HEIGHT, BUTTON_HEIGHT, "X"));
            if (popOutSupported) {
                list.add(new Control(POP_OUT, width - MARGIN - 64, bottom, 64, BUTTON_HEIGHT, "Pop out"));
            }
        }
        return list;
    }

    /** Where the zoom percentage is written, between the zoom buttons: its centre x and its baseline y. */
    int zoomLabelX() {
        return MARGIN + BUTTON_HEIGHT + 24;
    }

    int labelBaseline(Control control) {
        return control.y + 14;
    }

    int zoomLabelY() {
        return height - MARGIN - BUTTON_HEIGHT + 14;
    }

    String zoomLabel() {
        return ZOOM_PERCENTS[zoom] + "%";
    }

    Control controlAt(int x, int y, boolean popOutSupported) {
        for (Control control : controls(popOutSupported)) {
            if (control.contains(x, y)) return control;
        }
        return null;
    }

    /** The control under the mouse, for highlighting, or -1. */
    int hoveredControl(boolean popOutSupported) {
        if (dragging || hoverX < 0) return -1;
        Control control = controlAt(hoverX, hoverY, popOutSupported);
        return control == null ? -1 : control.id;
    }

    void hover(int x, int y) {
        hoverX = x;
        hoverY = y;
    }

    int hoverX() {
        return hoverX;
    }

    int hoverY() {
        return hoverY;
    }

    /** A mouse button went down: on a control it is held for a click, elsewhere it starts a drag. */
    void press(int x, int y, boolean popOutSupported) {
        Control control = controlAt(x, y, popOutSupported);
        pressed = true;
        dragging = false;
        pointerLost = false;
        pressedControl = control == null ? -1 : control.id;
        pressX = lastX = x;
        pressY = lastY = y;
    }

    /**
     * The mouse moved with the button held. The browser reports a pointer that left the canvas as (-1, -1) while the
     * button stays held; that is no movement, and the drag picks up again from wherever the pointer comes back.
     */
    void drag(int x, int y) {
        hover(x, y);
        if (x == -1 && y == -1) {
            pointerLost = true;
            return;
        }
        if (!pressed || pressedControl != -1) return;
        if (pointerLost) {
            pointerLost = false;
            lastX = x;
            lastY = y;
            return;
        }
        if (!dragging && Math.abs(x - pressX) <= CLICK_SLOP && Math.abs(y - pressY) <= CLICK_SLOP) return;
        dragging = true;
        pan(x - lastX, y - lastY);
        lastX = x;
        lastY = y;
    }

    /**
     * The mouse button went up.
     *
     * @return the control clicked, which the view has already acted on unless it is {@link #CLOSE} or
     * {@link #POP_OUT}, or -1
     */
    int release(int x, int y, boolean popOutSupported) {
        if (!pressed) return -1;
        pressed = false;
        boolean wasDragging = dragging;
        dragging = false;
        if (pressedControl != -1) {
            Control control = controlAt(x, y, popOutSupported);
            int clicked = control != null && control.id == pressedControl ? control.id : -1;
            pressedControl = -1;
            if (clicked != -1) use(clicked);
            return clicked;
        }
        if (!wasDragging && overMarker(x, y)) focus();
        return -1;
    }

    boolean dragging() {
        return dragging;
    }

    private void use(int control) {
        if (control == AREA) nextArea();
        else if (control == ZOOM_OUT) zoomAt(zoom - 1, width / 2, height / 2);
        else if (control == ZOOM_IN) zoomAt(zoom + 1, width / 2, height / 2);
        else if (control == FOCUS) focus();
    }

    /** The screen column of the marker's tip, or {@link Integer#MIN_VALUE} while the player is unknown. */
    int markerX() {
        return Double.isNaN(playerX) ? Integer.MIN_VALUE : (int) Math.round(screenX(playerX));
    }

    /** The screen row of the marker's tip, or {@link Integer#MIN_VALUE} while the player is unknown. */
    int markerY() {
        return Double.isNaN(playerY) ? Integer.MIN_VALUE : (int) Math.round(screenY(playerY));
    }

    /** True if a screen position is on the "you are here" marker. */
    boolean overMarker(int x, int y) {
        if (Double.isNaN(playerX) || areaOf(playerX, playerY) != area) return false;
        double markerX = screenX(playerX), markerY = screenY(playerY);
        return x >= markerX - 7 && x <= markerX + 7 && y >= markerY - 18 && y <= markerY + 2;
    }

    /**
     * Draws the map into the view's pixels when anything changed since the last time: where it looks, its size, or
     * a region the last drawing missed has been rendered since.
     *
     * @return the pixels, {@link #width} by {@link #height}
     */
    int[] compose(WorldMapCache cache) {
        String state = centreX + "," + centreY + "," + zoom + "," + area + "," + width + "," + height;
        boolean changed = !state.equals(composedState) || pixels.length != width * height;
        if (!changed && (complete || cache.version() == composedVersion)) return pixels;
        composedState = state;
        composedVersion = cache.version();
        if (pixels.length != width * height) pixels = new int[width * height];
        int size = regionSize(zoom);
        int enlarge = enlargement(zoom);
        // the region pixel under the middle of the top left screen pixel, counting rows from the north edge down
        double perPixel = size / (double) WorldMapTerrain.SIZE;
        int left = (int) Math.floor(centreX * perPixel - width / 2.0 / enlarge + 0.5 / enlarge);
        int top = (int) Math.floor((NORTH_EDGE - centreY) * perPixel - height / 2.0 / enlarge + 0.5 / enlarge);
        if (enlarge == 1) {
            complete = gather(cache, size, left, top, width, height, pixels);
        } else {
            int sourceWidth = (width + enlarge - 1) / enlarge + 1, sourceHeight = (height + enlarge - 1) / enlarge + 1;
            if (scratch.length < sourceWidth * sourceHeight) scratch = new int[sourceWidth * sourceHeight];
            complete = gather(cache, size, left, top, sourceWidth, sourceHeight, scratch);
            for (int y = 0; y < height; y++) {
                int row = (y / enlarge) * sourceWidth, target = y * width;
                for (int x = 0; x < width; x++) pixels[target + x] = scratch[row + x / enlarge];
            }
        }
        return pixels;
    }

    /** The size of the region images a zoom draws from: 64 times its pixels per tile, at most the full 256. */
    static int regionSize(int zoom) {
        return (int) Math.min(WorldMapRenderer.SIZE, Math.round(ZOOMS[zoom] * WorldMapTerrain.SIZE));
    }

    /** How many screen pixels a region image pixel takes along each axis at a zoom: 2 at 200%, otherwise 1. */
    static int enlargement(int zoom) {
        return (int) Math.round(ZOOMS[zoom] * WorldMapTerrain.SIZE / regionSize(zoom));
    }

    /** True if the last drawing had every region in sight. */
    boolean complete() {
        return complete;
    }

    /** How many region image pixels the view can show at once, whole regions counted, for the cache's size. */
    long sourcePixels() {
        int size = regionSize(zoom), enlarge = enlargement(zoom);
        long across = (long) Math.ceil(width / (double) enlarge / size) + 2;
        long down = (long) Math.ceil(height / (double) enlarge / size) + 2;
        return across * down * size * size;
    }

    /** Copies the regions under a rectangle of region image pixels into a buffer of the rectangle's width. */
    private boolean gather(WorldMapCache cache, int size, int left, int top, int areaWidth, int areaHeight, int[] into) {
        int regionRows = NORTH_EDGE / WorldMapTerrain.SIZE;
        boolean all = true;
        int firstColumn = Math.floorDiv(left, size), lastColumn = Math.floorDiv(left + areaWidth - 1, size);
        int firstRow = Math.floorDiv(top, size), lastRow = Math.floorDiv(top + areaHeight - 1, size);
        for (int row = firstRow; row <= lastRow; row++) {
            int regionY = regionRows - 1 - row;
            int rowTop = Math.max(top, row * size), rowBottom = Math.min(top + areaHeight, (row + 1) * size);
            for (int column = firstColumn; column <= lastColumn; column++) {
                int columnLeft = Math.max(left, column * size);
                int columnRight = Math.min(left + areaWidth, (column + 1) * size);
                double distance = Math.hypot(column * WorldMapTerrain.SIZE + 32 - centreX,
                        regionY * WorldMapTerrain.SIZE + 32 - centreY);
                int[] image = cache.image(column, regionY, size, distance);
                if (image == null) all = false;
                for (int y = rowTop; y < rowBottom; y++) {
                    int target = (y - top) * areaWidth + (columnLeft - left);
                    if (image == null || image.length == 0) {
                        Arrays.fill(into, target, target + columnRight - columnLeft, 0);
                    } else {
                        int sourceIndex = (y - row * size) * size + (columnLeft - column * size);
                        System.arraycopy(image, sourceIndex, into, target, columnRight - columnLeft);
                    }
                }
            }
        }
        return all;
    }

    /** The marker's yellow and outline colours. */
    private static final int MARKER = 0xffff00, MARKER_OUTLINE = 0x000000;

    /**
     * Draws the "you are here" marker, a yellow arrow pointing down at the player, when the player is on the map shown.
     */
    void drawMarker(int[] into, int intoWidth, int intoHeight) {
        if (Double.isNaN(playerX) || areaOf(playerX, playerY) != area) return;
        int tipX = (int) Math.round(screenX(playerX)), tipY = (int) Math.round(screenY(playerY));
        // a head that narrows from 11 pixels to the tip, under a shaft 3 wide and 6 tall, outlined in black
        fillRow(into, intoWidth, intoHeight, tipX, tipX, tipY + 1, MARKER_OUTLINE);
        for (int row = 0; row < 6; row++) {
            fillRow(into, intoWidth, intoHeight, tipX - row - 1, tipX + row + 1, tipY - row, MARKER_OUTLINE);
        }
        fillRow(into, intoWidth, intoHeight, tipX - 6, tipX + 6, tipY - 6, MARKER_OUTLINE);
        for (int row = 7; row <= 12; row++) {
            fillRow(into, intoWidth, intoHeight, tipX - 2, tipX + 2, tipY - row, MARKER_OUTLINE);
        }
        for (int row = 0; row < 6; row++) {
            fillRow(into, intoWidth, intoHeight, tipX - row, tipX + row, tipY - row, MARKER);
        }
        for (int row = 6; row < 12; row++) fillRow(into, intoWidth, intoHeight, tipX - 1, tipX + 1, tipY - row, MARKER);
    }

    private static void fillRow(int[] into, int intoWidth, int intoHeight, int fromX, int toX, int y, int colour) {
        if (y < 0 || y >= intoHeight) return;
        for (int x = Math.max(0, fromX); x <= Math.min(intoWidth - 1, toX); x++) into[x + y * intoWidth] = colour;
    }

    /** Stone colours of the controls. */
    static final int BUTTON = 0x3e3529, BUTTON_HOVER = 0x564a39, BUTTON_EDGE = 0x1d1913, BUTTON_LIGHT = 0x6b5d43;
    static final int LABEL = 0xff981f, LABEL_HOVER = 0xffffff;

    /** Draws the backgrounds of the controls and the box under the zoom percentage; the frontend adds the labels. */
    void drawControls(int[] into, int intoWidth, int intoHeight, boolean popOutSupported) {
        int hovered = hoveredControl(popOutSupported);
        for (Control control : controls(popOutSupported)) {
            box(into, intoWidth, intoHeight, control.x, control.y, control.width, control.height,
                    control.id == hovered ? BUTTON_HOVER : BUTTON);
        }
        box(into, intoWidth, intoHeight, MARGIN + BUTTON_HEIGHT + 2, height - MARGIN - BUTTON_HEIGHT, 44,
                BUTTON_HEIGHT, BUTTON_EDGE);
    }

    private static void box(int[] into, int intoWidth, int intoHeight, int x, int y, int boxWidth, int boxHeight,
                            int colour) {
        for (int row = 0; row < boxHeight; row++) {
            int py = y + row;
            if (py < 0 || py >= intoHeight) continue;
            for (int column = 0; column < boxWidth; column++) {
                int px = x + column;
                if (px < 0 || px >= intoWidth) continue;
                boolean edge = row == 0 || column == 0 || row == boxHeight - 1 || column == boxWidth - 1;
                boolean light = !edge && (row == 1 || column == 1);
                into[px + py * intoWidth] = edge ? BUTTON_EDGE : light ? BUTTON_LIGHT : colour;
            }
        }
    }

    /** The tile under the mouse as "x, y", or null when the mouse is not over the map. */
    String hoverTile() {
        if (hoverX < 0 || hoverY < 0 || hoverX >= width || hoverY >= height) return null;
        return (int) Math.floor(tileX(hoverX)) + ", " + (int) Math.floor(tileY(hoverY));
    }
}
