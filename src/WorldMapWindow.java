import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The world map in its own resizable desktop window, which keeps working while the game is played.
 * <p>
 * The window has its own {@link WorldMapView} over the shared region cache. Its mouse events are queued and handled on
 * the game thread in {@link #update}, which also draws the next picture; the window's own thread only shows the last
 * finished picture. The browser build has its own copy of this class, which cannot open windows.
 */
final class WorldMapWindow {
    private static final int PRESS = 0, RELEASE = 1, DRAG = 2, MOVE = 3, WHEEL = 4;
    private static final int DEFAULT_WIDTH = 800, DEFAULT_HEIGHT = 600;

    private final WorldMapView view;
    private final Frame frame;
    private final Canvas canvas;
    private final ConcurrentLinkedQueue<int[]> events = new ConcurrentLinkedQueue<>();
    private final Object lock = new Object();
    private final Font labelFont = new Font(Font.SANS_SERIF, Font.BOLD, 12);
    private final Font smallFont = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    private volatile boolean closed, focused;
    private volatile int canvasWidth = DEFAULT_WIDTH, canvasHeight = DEFAULT_HEIGHT;
    private BufferedImage drawing, shown;
    private String drawnState = "";

    /** True where windows can be opened: the desktop, unless it runs headless. */
    static boolean supported() {
        return !GraphicsEnvironment.isHeadless();
    }

    WorldMapWindow(WorldMapView.Area[] areas, int zoom) {
        view = new WorldMapView(areas, false);
        view.setZoom(zoom);
        view.resize(DEFAULT_WIDTH, DEFAULT_HEIGHT);
        canvas = new Canvas() {
            @Override
            public void paint(Graphics graphics) {
                synchronized (lock) {
                    if (shown != null) graphics.drawImage(shown, 0, 0, null);
                }
            }

            @Override
            public void update(Graphics graphics) {
                paint(graphics);
            }
        };
        canvas.setPreferredSize(new Dimension(DEFAULT_WIDTH, DEFAULT_HEIGHT));
        canvas.setBackground(Color.BLACK);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1) events.add(new int[] {PRESS, event.getX(), event.getY()});
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1) events.add(new int[] {RELEASE, event.getX(), event.getY()});
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                events.add(new int[] {DRAG, event.getX(), event.getY()});
            }

            @Override
            public void mouseMoved(MouseEvent event) {
                events.add(new int[] {MOVE, event.getX(), event.getY()});
            }

            @Override
            public void mouseExited(MouseEvent event) {
                events.add(new int[] {MOVE, -1, -1});
            }

            @Override
            public void mouseWheelMoved(MouseWheelEvent event) {
                int units = (int) Math.round(event.getPreciseWheelRotation() * MouseWheel.UNITS_PER_NOTCH);
                if (units != 0) events.add(new int[] {WHEEL, event.getX(), event.getY(), units});
            }
        };
        canvas.addMouseListener(mouse);
        canvas.addMouseMotionListener(mouse);
        canvas.addMouseWheelListener(mouse);
        canvas.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                canvasWidth = Math.max(1, canvas.getWidth());
                canvasHeight = Math.max(1, canvas.getHeight());
            }
        });
        frame = new Frame("World Map");
        frame.add(canvas);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                closed = true;
                focused = false;
                frame.dispose();
            }
        });
        frame.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(WindowEvent event) {
                focused = true;
            }

            @Override
            public void windowLostFocus(WindowEvent event) {
                focused = false;
            }
        });
        frame.pack();
        frame.setMinimumSize(new Dimension(320, 240));
        frame.setLocationByPlatform(true);
        EventQueue.invokeLater(() -> frame.setVisible(true));
    }

    boolean isOpen() {
        return !closed;
    }

    /** True while the window has the keyboard focus, so the game keeps its full frame rate behind it. */
    boolean focused() {
        return focused;
    }

    void toFront() {
        EventQueue.invokeLater(() -> {
            frame.setState(Frame.NORMAL);
            frame.toFront();
        });
    }

    void close() {
        closed = true;
        EventQueue.invokeLater(frame::dispose);
    }

    /** Tells the window where the player is; it centres on them while it follows them. */
    void setPlayer(double tileX, double tileY) {
        view.setPlayer(tileX, tileY);
    }

    long sourcePixels() {
        return view.sourcePixels();
    }

    /** Handles the queued input and draws the next picture when anything changed. Runs on the game thread. */
    void update(WorldMapCache cache) {
        for (int[] event; (event = events.poll()) != null; ) {
            if (event[0] == PRESS) view.press(event[1], event[2], false);
            else if (event[0] == RELEASE) view.release(event[1], event[2], false);
            else if (event[0] == DRAG) view.drag(event[1], event[2]);
            else if (event[0] == MOVE) view.hover(event[1], event[2]);
            else if (event[0] == WHEEL) view.wheel(event[3], event[1], event[2]);
        }
        int width = canvasWidth, height = canvasHeight;
        view.resize(width, height);
        int[] map = view.compose(cache);
        String state = view.centreX() + "," + view.centreY() + "," + view.zoom() + "," + view.area() + ","
                + view.hoverX() + "," + view.hoverY() + "," + view.hoveredControl(false) + "," + width + "," + height
                + "," + cache.version() + "," + view.markerX() + "," + view.markerY();
        if (state.equals(drawnState)) return;
        drawnState = state;
        if (drawing == null || drawing.getWidth() != width || drawing.getHeight() != height) {
            drawing = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        }
        int[] pixels = ((DataBufferInt) drawing.getRaster().getDataBuffer()).getData();
        System.arraycopy(map, 0, pixels, 0, width * height);
        view.drawMarker(pixels, width, height);
        view.drawControls(pixels, width, height, false);
        Graphics2D graphics = drawing.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            drawLabels(graphics, width, height);
        } finally {
            graphics.dispose();
        }
        synchronized (lock) {
            BufferedImage previous = shown;
            shown = drawing;
            drawing = previous;
        }
        canvas.repaint();
    }

    private void drawLabels(Graphics2D graphics, int width, int height) {
        int hovered = view.hoveredControl(false);
        graphics.setFont(labelFont);
        for (WorldMapView.Control control : view.controls(false)) {
            int textWidth = graphics.getFontMetrics().stringWidth(control.label);
            shadowed(graphics, control.label, control.x + (control.width - textWidth) / 2, view.labelBaseline(control),
                    control.id == hovered ? WorldMapView.LABEL_HOVER : WorldMapView.LABEL);
        }
        String zoom = view.zoomLabel();
        shadowed(graphics, zoom, view.zoomLabelX() - graphics.getFontMetrics().stringWidth(zoom) / 2,
                view.zoomLabelY(), WorldMapView.LABEL);
        graphics.setFont(smallFont);
        String tile = view.hoverTile();
        if (tile != null && view.controlAt(view.hoverX(), view.hoverY(), false) == null) {
            shadowed(graphics, tile, (width - graphics.getFontMetrics().stringWidth(tile)) / 2, height - 12, 0xffff00);
        }
        if (!view.complete()) {
            String loading = "Loading map...";
            shadowed(graphics, loading, (width - graphics.getFontMetrics().stringWidth(loading)) / 2, 20, 0xffffff);
        }
    }

    private static void shadowed(Graphics2D graphics, String text, int x, int y, int colour) {
        graphics.setColor(Color.BLACK);
        graphics.drawString(text, x + 1, y + 1);
        graphics.setColor(new Color(colour));
        graphics.drawString(text, x, y);
    }
}
