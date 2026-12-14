import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Composites resizable panels at their selected size and maps input back to their layout.
 *
 * @author lare96
 */
public final class ResizableUi {

    public static final int NONE = -1;
    public static final int MINIMAP = 3;
    public static final int ORBS = 4;

    /**
     * Marks a pixel that {@link #drawKeyedPixels} leaves see-through. Software drawing writes plain 24-bit colours
     * and blending drops the top byte, so only pixels nothing has drawn over keep this value.
     */
    public static final int TRANSPARENT_PIXEL = 0x01000000;

    private static final int CORNER_RADIUS = 20;
    /** True to draw the chatbox block as a plain rectangle, for chatbox art whose corners are square. */
    private static volatile boolean squareChatbox;

    public final Rectangle inventoryBounds;
    public final Rectangle chatboxBounds;
    public final Rectangle minimapBounds;
    public final Rectangle orbsBounds;

    private final Panel inventory;
    private final Panel chatbox;
    private final Panel minimap;
    private final Panel orbs;
    private final boolean statusOrbs;
    private final boolean spaciousOrbs;
    private final GameCanvasSize canvas;
    private final Map<Long, BufferedImage> pixelImages = new HashMap<>();
    private final Map<Long, BufferedImage> keyedImages = new HashMap<>();
    private boolean orbsDrawn;

    public ResizableUi(ClientLayout layout, int width, int height) {
        this(layout, GameCanvasSize.fit(width, height, 100));
    }

    ResizableUi(ClientLayout layout, GameCanvasSize canvas) {
        if (canvas.displayWidth() <= 0 || canvas.displayHeight() <= 0) {
            throw new IllegalArgumentException("Expected positive window dimensions");
        }
        this.canvas = canvas;
        inventoryBounds = canvas.displayArea(layout.inventoryBlock);
        chatboxBounds = canvas.displayArea(layout.chatboxBlock);
        minimapBounds = canvas.displayArea(layout.minimap);
        orbsBounds = canvas.displayArea(layout.orbs);
        statusOrbs = layout.statusOrbs;
        spaciousOrbs = layout.spaciousOrbs;
        inventory = new Panel(layout.inventoryBlock, inventoryBounds, CORNER_RADIUS, false, ResizableSidebar.enabled());
        chatbox = squareChatbox ? new Panel(layout.chatboxBlock, chatboxBounds)
                : new Panel(layout.chatboxBlock, chatboxBounds, CORNER_RADIUS);
        minimap = new Panel(layout.minimap, minimapBounds, 12, ResizableMinimap.enabled());
        orbs = new Panel(layout.orbs, orbsBounds);
    }

    /**
     * Draws the chatbox block of later panels as a plain rectangle instead of rounding its corners.
     */
    static void useSquareChatbox(boolean square) {
        squareChatbox = square;
    }

    /**
     * Places viewport chat immediately above the displayed chat panel.
     */
    public int privateChatY() {
        return chatboxBounds.y - 28;
    }

    /**
     * Removes the previous frame while retaining the native panel buffers.
     */
    public void beginFrame() {
        inventory.clear();
        chatbox.clear();
        minimap.clear();
        orbs.clear();
        orbsDrawn = false;
    }

    /**
     * Creates a panel graphics context accepting the existing layout's global drawing coordinates.
     * The caller disposes this context after drawing.
     */
    public Graphics2D graphicsFor(int panelCode, int alpha) {
        Panel panel = panel(panelCode);
        Graphics2D graphics = panel.image.createGraphics();
        graphics.translate(-panel.source.x, -panel.source.y);
        graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                Math.max(0, Math.min(ClientLayout.OPAQUE, alpha)) / (float) ClientLayout.OPAQUE));
        return graphics;
    }

    /**
     * Copies a native software-rendered component into its panel, reusing staging images between frames.
     */
    public void drawPixels(int[] pixels, int width, int height, Rectangle logicalArea, int panelCode, int alpha) {
        if (width <= 0 || height <= 0 || (long) width * height > pixels.length
                || logicalArea.width != width || logicalArea.height != height) {
            throw new IllegalArgumentException("Pixel data does not match the component dimensions");
        }
        long key = (long) width << 32 | height & 0xffffffffL;
        BufferedImage image = pixelImages.computeIfAbsent(key,
                ignored -> new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB));
        int[] stagingPixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        System.arraycopy(pixels, 0, stagingPixels, 0, width * height);
        Graphics2D graphics = graphicsFor(panelCode, alpha);
        try {
            graphics.drawImage(image, logicalArea.x, logicalArea.y, null);
        } finally {
            graphics.dispose();
        }
    }

    /**
     * Copies a native component into its panel like {@link #drawPixels}, except that pixels holding
     * {@link #TRANSPARENT_PIXEL} stay see-through, so the game view shows between the drawn parts.
     */
    public void drawKeyedPixels(int[] pixels, int width, int height, Rectangle logicalArea, int panelCode, int alpha) {
        if (width <= 0 || height <= 0 || (long) width * height > pixels.length
                || logicalArea.width != width || logicalArea.height != height) {
            throw new IllegalArgumentException("Pixel data does not match the component dimensions");
        }
        long key = (long) width << 32 | height & 0xffffffffL;
        BufferedImage image = keyedImages.computeIfAbsent(key,
                ignored -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
        int[] stagingPixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int index = 0; index < width * height; index++) {
            int pixel = pixels[index];
            stagingPixels[index] = pixel == TRANSPARENT_PIXEL ? 0 : 0xff000000 | pixel;
        }
        Graphics2D graphics = graphicsFor(panelCode, alpha);
        try {
            graphics.drawImage(image, logicalArea.x, logicalArea.y, null);
        } finally {
            graphics.dispose();
        }
        if (panelCode == ORBS) orbsDrawn = true;
    }

    /**
     * Presents each panel as a single image so its artwork, text and border scale together.
     */
    public void present(Graphics2D target) {
        Graphics2D graphics = (Graphics2D) target.create();
        try {
            graphics.setComposite(AlphaComposite.SrcOver);
            chatbox.present(graphics);
            inventory.present(graphics);
            minimap.present(graphics);
            if (orbsDrawn) orbs.present(graphics);
        } finally {
            graphics.dispose();
        }
    }

    /**
     * Identifies the displayed panel beneath a screen coordinate, keeping its full control rectangle reserved.
     */
    public int panelAt(int screenX, int screenY) {
        int x = canvas.renderX(screenX), y = canvas.renderY(screenY);
        if (inventoryBounds.contains(screenX, screenY) && (!ResizableSidebar.enabled()
                || ResizableSidebar.contains(x - inventory.source.x, y - inventory.source.y))) return ClientLayout.AREA_INVENTORY;
        if (chatboxBounds.contains(screenX, screenY)) return ClientLayout.AREA_CHATBOX;
        if (statusOrbs && orbsBounds.contains(screenX, screenY)
                && StatusOrbs.contains(x - minimap.source.x, y - minimap.source.y, spaciousOrbs)) return ORBS;
        if (minimapBounds.contains(screenX, screenY)
                && (!ResizableMinimap.enabled() || ResizableMinimap.contains(x - minimap.source.x, y - minimap.source.y))) return MINIMAP;
        return NONE;
    }

    /**
     * Maps native input according to its owning drag or menu before considering the panel under the pointer.
     */
    public Point mapInput(int screenX, int screenY, int dragArea, boolean menuActive, int menuArea) {
        if (screenX == -1 && screenY == -1) return new Point(-1, -1);
        int area = dragArea != NONE ? dragArea : menuActive ? menuArea : panelAt(screenX, screenY);
        return toLogical(screenX, screenY, area);
    }

    /**
     * Converts screen input to native layout coordinates, including positions outside a dragged panel.
     */
    public Point toLogical(int screenX, int screenY, int panelCode) {
        if (panelCode != NONE && panelCode != ClientLayout.AREA_VIEWPORT) panel(panelCode);
        return new Point(canvas.renderX(screenX), canvas.renderY(screenY));
    }

    /**
     * Converts a native coordinate to its screen position.
     */
    public Point toScreen(int logicalX, int logicalY, int panelCode) {
        if (panelCode != NONE && panelCode != ClientLayout.AREA_VIEWPORT) panel(panelCode);
        return new Point(canvas.displayX(logicalX), canvas.displayY(logicalY));
    }

    private Panel panel(int code) {
        if (code == ClientLayout.AREA_INVENTORY) return inventory;
        if (code == ClientLayout.AREA_CHATBOX) return chatbox;
        if (code == MINIMAP) return minimap;
        if (code == ORBS) return orbs;
        throw new IllegalArgumentException("Unknown panel: " + code);
    }

    /**
     * Retains one native panel and a reusable rounded presentation buffer.
     *
     * @author lare96
     */
    private static final class Panel {
        private final Rectangle source;
        private final Rectangle destination;
        private final BufferedImage image;
        private final BufferedImage mask;
        private final BufferedImage rounded;
        private final InterfaceImageScaler scaler;
        private final int[] imagePixels;
        private final int[] previousPixels;
        private boolean compositeReady;
        private final boolean circularMinimap;

        private Panel(Rectangle source, Rectangle destination, int topLeftRadius) {
            this(source, destination, topLeftRadius, false);
        }

        /** A panel without a mask: only the transparency of what is drawn into it shapes it. */
        private Panel(Rectangle source, Rectangle destination) {
            this(source, destination, 0, false, false, false);
        }

        private Panel(Rectangle source, Rectangle destination, int topLeftRadius, boolean circularMinimap) {
            this(source, destination, topLeftRadius, circularMinimap, false);
        }

        private Panel(Rectangle source, Rectangle destination, int topLeftRadius, boolean circularMinimap, boolean cutSidebar) {
            this(source, destination, topLeftRadius, circularMinimap, cutSidebar, true);
        }

        private Panel(Rectangle source, Rectangle destination, int topLeftRadius, boolean circularMinimap, boolean cutSidebar,
                      boolean masked) {
            this.source = new Rectangle(source);
            this.destination = destination;
            this.circularMinimap = circularMinimap;
            image = new BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB);
            rounded = new BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB);
            mask = new BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB);
            boolean enlarged = destination.width != source.width || destination.height != source.height;
            scaler = enlarged ? new InterfaceImageScaler(source.width, source.height, destination.width, destination.height, true) : null;
            imagePixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            previousPixels = new int[imagePixels.length];
            if (!masked) {
                Graphics2D graphics = mask.createGraphics();
                try {
                    graphics.setColor(java.awt.Color.WHITE);
                    graphics.fillRect(0, 0, source.width, source.height);
                } finally {
                    graphics.dispose();
                }
                return;
            }
            Graphics2D graphics = mask.createGraphics();
            try {
                if (!cutSidebar) {
                    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                }
                graphics.setColor(java.awt.Color.WHITE);
                Area outline = circularMinimap
                        ? ResizableMinimap.outline()
                        : cutSidebar ? ResizableSidebar.outline()
                        : new Area(new RoundRectangle2D.Double(0, 0, source.width, source.height,
                                CORNER_RADIUS * 2, CORNER_RADIUS * 2));
                if (circularMinimap) {
                    // The desktop outline includes the compass.
                } else if (!cutSidebar && topLeftRadius != CORNER_RADIUS) {
                    // The minimap's 33x33 compass needs a tighter top-left curve.
                    Area cornerBounds = new Area(new Rectangle(0, 0, CORNER_RADIUS, CORNER_RADIUS));
                    outline.subtract(cornerBounds);
                    Area corner = new Area(new RoundRectangle2D.Double(0, 0,
                            CORNER_RADIUS * 2, CORNER_RADIUS * 2, topLeftRadius * 2, topLeftRadius * 2));
                    corner.intersect(cornerBounds);
                    outline.add(corner);
                }
                graphics.fill(outline);
            } finally {
                graphics.dispose();
            }
        }

        private void clear() {
            Arrays.fill(imagePixels, 0);
        }

        private void present(Graphics2D target) {
            if (!compositeReady || !Arrays.equals(previousPixels, imagePixels)) {
                applyMask();
                if (scaler != null) {
                    scaler.scale(rounded);
                }
                System.arraycopy(imagePixels, 0, previousPixels, 0, imagePixels.length);
                compositeReady = true;
            }
            target.drawImage(scaler == null ? rounded : scaler.image(), destination.x, destination.y, null);
        }

        private void applyMask() {
            Graphics2D graphics = rounded.createGraphics();
            try {
                graphics.setComposite(AlphaComposite.Src);
                graphics.drawImage(image, 0, 0, null);
                graphics.setComposite(AlphaComposite.DstIn);
                graphics.drawImage(mask, 0, 0, null);
                if (circularMinimap) {
                    graphics.setComposite(AlphaComposite.SrcOver);
                    ResizableMinimap.drawBorder(graphics);
                }
            } finally {
                graphics.dispose();
            }
        }
    }
}
