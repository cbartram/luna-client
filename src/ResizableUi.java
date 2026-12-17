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
    /** How far the chatbox shadow reaches past the chatbox at UI scale 100, in pixels. */
    static final int SHADOW_SPREAD = 9;
    /** How dark the chatbox shadow is under the chatbox itself, from 0 to 255. About half of it shows at the edge. */
    static final int SHADOW_ALPHA = 230;
    /** True to draw the chatbox block as a plain rectangle, for chatbox art whose corners are square. */
    private static volatile boolean squareChatbox;

    public final Rectangle inventoryBounds;
    public final Rectangle chatboxBounds;
    public final Rectangle minimapBounds;
    public final Rectangle orbsBounds;
    /** The layout's {@link ClientLayout#chatMessages}, in layout coordinates. */
    private final Rectangle chatMessages;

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
        chatMessages = new Rectangle(layout.chatMessages);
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
        drawKeyedPixels(pixels, width, height, logicalArea, panelCode, alpha, 0);
    }

    /**
     * Copies a native component into its panel like {@link #drawPixels}, except that pixels holding
     * {@link #TRANSPARENT_PIXEL} take the given colour, such as a translucent tint over the game view.
     *
     * @param keyColour the ARGB colour of the marked pixels; 0 leaves them see-through
     */
    public void drawKeyedPixels(int[] pixels, int width, int height, Rectangle logicalArea, int panelCode, int alpha,
                                int keyColour) {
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
            stagingPixels[index] = pixel == TRANSPARENT_PIXEL ? keyColour : 0xff000000 | pixel;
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
        present(target, false);
    }

    /**
     * Presents each panel as a single image so its artwork, text and border scale together.
     *
     * @param chatboxShadow true to draw a soft shadow around the chatbox onto the game view first. The shadow is
     *                      see-through, so pass true only on a frame that drew the game view under it again: on any other
     *                      frame it would darken the pixels it darkened the frame before.
     */
    public void present(Graphics2D target, boolean chatboxShadow) {
        Graphics2D graphics = (Graphics2D) target.create();
        try {
            graphics.setComposite(AlphaComposite.SrcOver);
            chatbox.present(graphics, chatboxShadow);
            inventory.present(graphics, false);
            minimap.present(graphics, false);
            if (orbsDrawn) orbs.present(graphics, false);
        } finally {
            graphics.dispose();
        }
    }

    /**
     * Identifies the displayed panel beneath a screen coordinate, keeping its full control rectangle reserved.
     */
    public int panelAt(int screenX, int screenY) {
        return panelAt(screenX, screenY, false);
    }

    /**
     * Identifies the displayed panel beneath a screen coordinate, keeping its full control rectangle reserved.
     *
     * @param chatClickThrough true to leave the chat messages of the chatbox to the game view, see
     *                         {@link ClientLayout#isOverPanel(int, int, boolean)}
     */
    public int panelAt(int screenX, int screenY, boolean chatClickThrough) {
        int x = canvas.renderX(screenX), y = canvas.renderY(screenY);
        if (inventoryBounds.contains(screenX, screenY) && (!ResizableSidebar.enabled()
                || ResizableSidebar.contains(x - inventory.source.x, y - inventory.source.y))) return ClientLayout.AREA_INVENTORY;
        if (chatboxBounds.contains(screenX, screenY) && !(chatClickThrough && chatMessages.contains(x, y)))
            return ClientLayout.AREA_CHATBOX;
        if (orbsBounds.contains(screenX, screenY)
                && (statusOrbs && StatusOrbs.contains(x - minimap.source.x, y - minimap.source.y, spaciousOrbs)
                || MinimapButton.XP_DROPS.contains(x - minimap.source.x, y - minimap.source.y)
                || MinimapButton.WORLD_MAP.contains(x - minimap.source.x, y - minimap.source.y))) return ORBS;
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

    /**
     * Spreads an alpha mask into the alpha of a soft shadow: three box blurs, which together come close to a gaussian
     * blur, over the mask padded by the spread on every side.
     *
     * @param alpha  the mask, from 0 to 255 per pixel
     * @param spread how far the shadow reaches past the mask, in pixels
     * @return the shadow alpha from 0 to 255, (width + 2 * spread) pixels wide and (height + 2 * spread) high
     */
    static int[] shadowAlpha(int[] alpha, int width, int height, int spread) {
        int paddedWidth = width + 2 * spread, paddedHeight = height + 2 * spread;
        int[] shadow = new int[paddedWidth * paddedHeight];
        for (int y = 0; y < height; y++) {
            System.arraycopy(alpha, y * width, shadow, (y + spread) * paddedWidth + spread, width);
        }
        int[] scratch = new int[shadow.length];
        // three passes reach three radii, which stays inside the padding
        int radius = Math.max(1, spread / 3);
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(shadow, scratch, paddedWidth, paddedHeight, radius, true);
            boxBlur(scratch, shadow, paddedWidth, paddedHeight, radius, false);
        }
        return shadow;
    }

    /** Averages every pixel with the pixels up to the radius before and after it along rows or columns. */
    private static void boxBlur(int[] source, int[] target, int width, int height, int radius, boolean rows) {
        int lines = rows ? height : width, length = rows ? width : height, step = rows ? 1 : width;
        int window = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int start = rows ? line * width : line;
            int sum = 0;
            for (int index = 0; index <= radius && index < length; index++) sum += source[start + index * step];
            for (int index = 0; index < length; index++) {
                target[start + index * step] = sum / window;
                int entering = index + radius + 1, leaving = index - radius;
                if (entering < length) sum += source[start + entering * step];
                if (leaving >= 0) sum -= source[start + leaving * step];
            }
        }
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
        /** How far the shadow reaches past the presented panel, in display pixels. */
        private final int shadowSpread;
        /** Counts the composites, so the shadow is only looked at again when the panel changed. */
        private int compositeCount, shadowComposite = -1;
        /**
         * The alpha of the presented panel the shadow was made from, a spare array to read the next one into, and the
         * shadow, padded by the spread.
         */
        private int[] shadowShape, nextShadowShape;
        private BufferedImage shadow;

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
            shadowSpread = Math.max(1, Math.round(SHADOW_SPREAD * destination.width / (float) source.width));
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

        private void present(Graphics2D target, boolean withShadow) {
            if (!compositeReady || !Arrays.equals(previousPixels, imagePixels)) {
                applyMask();
                if (scaler != null) {
                    scaler.scale(rounded);
                }
                System.arraycopy(imagePixels, 0, previousPixels, 0, imagePixels.length);
                compositeReady = true;
                compositeCount++;
            }
            BufferedImage shown = scaler == null ? rounded : scaler.image();
            if (withShadow) {
                if (shadowComposite != compositeCount) {
                    updateShadow(shown);
                    shadowComposite = compositeCount;
                }
                target.drawImage(shadow, destination.x - shadowSpread, destination.y - shadowSpread, null);
            }
            target.drawImage(shown, destination.x, destination.y, null);
        }

        /**
         * Makes the shadow again from the presented panel's shape, at display size so that it stays smooth at every UI
         * scale. A change of colour alone keeps the shadow, so new chat messages do not blur it again.
         */
        private void updateShadow(BufferedImage shown) {
            int width = shown.getWidth(), height = shown.getHeight();
            int[] pixels = ((DataBufferInt) shown.getRaster().getDataBuffer()).getData();
            int[] shape = nextShadowShape != null && nextShadowShape.length == width * height
                    ? nextShadowShape : new int[width * height];
            for (int index = 0; index < shape.length; index++) shape[index] = pixels[index] >>> 24;
            nextShadowShape = shape;
            if (shadow != null && Arrays.equals(shape, shadowShape)) {
                return;
            }
            nextShadowShape = shadowShape;
            shadowShape = shape;
            int[] alpha = shadowAlpha(shape, width, height, shadowSpread);
            if (shadow == null) {
                shadow = new BufferedImage(width + 2 * shadowSpread, height + 2 * shadowSpread, BufferedImage.TYPE_INT_ARGB);
            }
            int[] shadowPixels = ((DataBufferInt) shadow.getRaster().getDataBuffer()).getData();
            for (int index = 0; index < alpha.length; index++) {
                shadowPixels[index] = alpha[index] * SHADOW_ALPHA / 255 << 24;
            }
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
