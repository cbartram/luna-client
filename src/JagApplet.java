// Decompiled by Jad v1.5.8f. Copyright 2001 Pavel Kouznetsov.
// Jad home page: http://www.kpdus.com/jad.html
// Decompiler options: packimports(3) 

import javax.swing.*;
import java.applet.Applet;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.AlphaComposite;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

@SuppressWarnings("serial")
public class JagApplet extends Applet implements Runnable, MouseListener, MouseMotionListener, MouseWheelListener,
		KeyListener, FocusListener, WindowListener {

	public JagFrame frame;

	/** Smallest drawable area allowed for the resizable window (the fixed-mode size). */
	public static final int MIN_CONTENT_WIDTH = 765, MIN_CONTENT_HEIGHT = 503;

	/** Whether this build can change the {@link WindowMode}. The browser page has its own fullscreen button. */
	public static final boolean WINDOW_MODES = true;

	/**
	 * Target rendering rate. Game updates always run at their original 50 Hz.
	 */
	public static final int TARGET_FPS = luna.ClientConfiguration.get().integer("targetFps", 1, 1000);
	private volatile int targetFps = TARGET_FPS;
	private volatile long stopDeadlineNanos;
	private volatile boolean minimized;
	private Thread scheduledRenderThread;

	/**
	 * Latest drawable size reported by the AWT thread when the frame was resized, or -1 if no resize is pending.
	 * The game thread reads these (see client.checkSize) so buffers are only rebuilt on the game thread.
	 */
	public volatile int resizedWidth = -1, resizedHeight = -1;

	/**
	 * How many pixels the game draws for each unit of the window, see {@link DisplayScale}. {@link DisplayScale#NONE}
	 * leaves the enlarging to AWT. Changed on the game thread only.
	 */
	private volatile double pixelScale = DisplayScale.NONE;

	public int width;
	public int height;
	/**
	 * Everything the game draws goes to this Graphics, which belongs to the back buffer, not to the screen.
	 * The back buffer is copied to the window once per frame by presentBackBuffer().
	 */
	public volatile Graphics graphics;

	/** Graphics of the window itself, only used by presentBackBuffer(). */
	private volatile Graphics screenGraphics;
	private volatile BufferedImage backBuffer;
	private final Object presentLock = new Object();
	private BufferedImage presentationBuffer;
	private BufferedImage pendingFrameSource;
	private AsyncFrame pendingAsyncFrame;
	private BufferedImage spareBackBuffer;
	private Graphics spareGraphics;
	private long presentationGeneration;
	private long pendingPresentationGeneration;
	private final Object asyncPresentLock = new Object();
	private AsyncFrame asyncPresentFrame;
	private boolean asyncPresentBusy;
	private volatile boolean asyncPresenterStopped;
	private Thread asyncPresenterThread;
	private int completedAsyncPresentations;
	private long lastAsyncPresentation;

	/**
	 * A completed image tied to the window layout that produced it.
	 *
	 * @author lare96
	 */
	private record AsyncFrame(BufferedImage image, long generation) {}

	public int mouseX;
	public int mouseY;
	/**
	 * Where the mouse is in the pixels the game draws, without the interface scale. Captured by AWT, sampled by the game
	 * thread before input and drawing.
	 */
	public volatile int screenMouseX;
	public volatile int screenMouseY;
	public int screenClickX;
	public int screenClickY;
	/** Wheel movement from AWT not yet applied by the game thread, in {@link MouseWheel} units. */
	private final java.util.concurrent.atomic.AtomicInteger pendingWheelUnits = new java.util.concurrent.atomic.AtomicInteger();
	/** Part of a wheel unit carried to the next wheel event, so fine trackpad movement adds up. AWT thread only. */
	private double wheelFraction;
	/** Whether the middle mouse button is down, for {@link CameraDrag}. Written by AWT. */
	private volatile boolean middleHeld;
	/** Middle button presses the game thread has not seen yet. */
	private final java.util.concurrent.atomic.AtomicInteger middlePresses = new java.util.concurrent.atomic.AtomicInteger();
	/** Units of the window dragged with the middle button down that the game thread has not applied yet. */
	private final java.util.concurrent.atomic.AtomicInteger pendingDragX = new java.util.concurrent.atomic.AtomicInteger();
	private final java.util.concurrent.atomic.AtomicInteger pendingDragY = new java.util.concurrent.atomic.AtomicInteger();
	/** Where the last middle button event was, in units of the window. AWT thread only. */
	private int middleX, middleY;
	/** Alt+Enter presses the game thread has not handled yet. */
	private final java.util.concurrent.atomic.AtomicInteger windowModeToggles = new java.util.concurrent.atomic.AtomicInteger();
	/** Whether Enter is still held after an Alt+Enter, and when the last Alt+Enter event came. AWT thread only. */
	private boolean altEnterHeld;
	private long lastAltEnter;
	/**
	 * A held key repeats about 30 times a second. A release can be lost while the window is shown again, so after a
	 * pause this long an Alt+Enter counts as a new press even without one.
	 */
	private static final long ALT_ENTER_REPEAT_MILLIS = 1000L;
	public int keyStatus[];
	/** Set on a queued key that the keyboard repeats because it is held down. Key chars are all below it. */
	static final int KEY_REPEAT = 1 << 16;
	public int inputBuffer[];
	/** Whether the key {@link #readCharFromChatbox} returned last is a repeat of a held key. */
	boolean keyRepeated;
	/** Held state indexed by AWT key code, so it is not affected by shift or caps lock. */
	public boolean keyCodeHeld[];

	public boolean aBoolean2;
	public boolean aBoolean3;
	public int anInt5;
	public volatile int gameState;
	public int delayTime;
	public int minDelay;
	public long otims[];
	public int fps;
	public boolean aBoolean11;
	public JagImageProducer imageProducer;
	public boolean clearBackground;
	public volatile boolean awtFocus;
	public int anInt20;
	public int anInt21;
	private final MouseButtonQueue mouseButtons = new MouseButtonQueue();
	private MouseButtonQueue.Transition sampledMouseButton;

	public int anInt28;
	public int anInt29;
	public int anInt30;
	public long aLong31;
	public int anInt34;
	public int anInt35;

	public JagApplet() {
		aBoolean2 = false;
		aBoolean3 = false;
		aBoolean11 = false;
		delayTime = 20;
		minDelay = 1;
		otims = new long[10];
		clearBackground = true;
		awtFocus = true;
		keyStatus = new int[128];
		inputBuffer = new int[128];
		keyCodeHeld = new boolean[256];
	}

	/**
	 * Resizes / reconfigures the existing frame instead of disposing it and creating a new one.
	 * The width and height fields keep the classic game size (765x503), which the login screen is laid out for.
	 */
	public void rebuildFrame(int width, int height, boolean resizable) {
		drainAsyncPresentation();
		invalidateFramePresentation();
		if (frame == null) {
			frame = new JagFrame(width, height, this, resizable);
			frame.addWindowListener(this);
			installFrameResizeListener();
			addInputListeners();
		} else {
			frame.setResizable(resizable);
			frame.setContentSize(width, height);
		}
		frame.setMinimumContentSize(MIN_CONTENT_WIDTH, MIN_CONTENT_HEIGHT);
		// discard resize events from before this rebuild; the size we just set is the current one
		resizedWidth = resizedHeight = -1;
		screenGraphics = luna.ClientStartup.hidden() ? null : frame.getGraphics();
		ensureBackBuffer();
	}

	/** The {@link WindowMode} the window is in. */
	public int windowMode() {
		return frame != null ? frame.windowMode() : WindowMode.WINDOWED;
	}

	/** True when a resize of the window is a new windowed size to remember, not a maximised or screen filling one. */
	public boolean keepsWindowedSize() {
		return frame == null || frame.isNormalWindow();
	}

	/** Whether the windowed window is maximised, or will be when it returns from a screen filling mode. */
	public boolean windowMaximized() {
		return frame != null && frame.isMaximized();
	}

	/** Maximises or restores the windowed window, or the window it returns to from a screen filling mode. */
	public void setWindowMaximized(boolean maximized) {
		if (frame != null) frame.setMaximized(maximized);
	}

	/**
	 * Switches the window to one of the {@link WindowMode} modes. The game carries on in the same window; the next
	 * {@link client#checkSize} lays it out for the new size.
	 *
	 * @param width  the drawable width the window takes if it returns to the windowed mode
	 * @param height the drawable height the window takes if it returns to the windowed mode
	 */
	public void changeWindowMode(int mode, int width, int height) {
		if (frame == null || frame.windowMode() == mode) return;
		drainAsyncPresentation();
		invalidateFramePresentation();
		frame.setWindowMode(mode, width, height);
		Graphics output = luna.ClientStartup.hidden() ? null : frame.getGraphics();
		synchronized (presentLock) {
			// the window was shown again, and between borderless and fullscreen its size does not change, so no resize
			// event brings the new window's graphics
			resizedWidth = frame.getContentWidth();
			resizedHeight = frame.getContentHeight();
			presentationGeneration++;
			screenGraphics = output;
		}
		clearBackground = true;
		needsUIRedraw();
	}

	/**
	 * Makes sure there is a back buffer matching the drawable area of the window. Called at the start of every
	 * frame on the game thread. A new buffer is blank, so everything is flagged to be drawn again.
	 */
	public void ensureBackBuffer() {
		int w = getContentWidth();
		int h = getContentHeight();
		if (w <= 0 || h <= 0) {
			w = width;
			h = height;
		}
		BufferedImage old = backBuffer;
		if (old != null && old.getWidth() == w && old.getHeight() == h
				&& (screenGraphics != null || luna.ClientStartup.hidden())) {
			return;
		}
		drainAsyncPresentation();
		synchronized (presentLock) {
			if (screenGraphics == null && !luna.ClientStartup.hidden()) {
				screenGraphics = getParentComponent().getGraphics();
			}
			w = getContentWidth();
			h = getContentHeight();
			if (w <= 0 || h <= 0) {
				w = width;
				h = height;
			}
			old = backBuffer;
			if (old != null && old.getWidth() == w && old.getHeight() == h) {
				return;
			}
			// the old Graphics is not disposed: other threads may still be drawing with it
			BufferedImage buffer = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics g = buffer.createGraphics();
			backBuffer = buffer;
			graphics = g;
			spareBackBuffer = null;
			spareGraphics = null;
			pendingAsyncFrame = null;
			presentationGeneration++;
			if (old != null) {
				needsUIRedraw();
			}
		}
	}

	/**
	 * Returns whether rendering may swap between two full-window back buffers for async presentation.
	 */
	protected boolean supportsAsyncBufferSwap() {
		return false;
	}

	/**
	 * Copies the back buffer to the window. This is the only place the game output reaches the screen.
	 */
	public void presentBackBuffer() {
		if (Thread.currentThread() == scheduledRenderThread) {
			return;
		}
		drainAsyncPresentation();
		synchronized (presentLock) {
			if (Thread.currentThread() == scheduledRenderThread) {
				return;
			}
			presentationGeneration++;
			presentFrame(backBuffer);
		}
	}

	private boolean presentFrameSync(BufferedImage buffer) {
		drainAsyncPresentation();
		return presentFrame(buffer);
	}

	private void submitAsyncPresentation() {
		if (luna.ClientStartup.hidden() || asyncPresenterStopped) {
			return;
		}
		drainAsyncPresentation();
		AsyncFrame completed = swapBackBuffers();
		if (completed != null) {
			submitBufferAsync(completed);
		}
	}

	private AsyncFrame swapBackBuffers() {
		synchronized (presentLock) {
			BufferedImage completed = backBuffer;
			if (completed == null) {
				return null;
			}
			if (spareBackBuffer == null || spareBackBuffer.getWidth() != completed.getWidth()
					|| spareBackBuffer.getHeight() != completed.getHeight()) {
				spareBackBuffer = new BufferedImage(completed.getWidth(), completed.getHeight(), BufferedImage.TYPE_INT_RGB);
				spareGraphics = spareBackBuffer.createGraphics();
			}
			BufferedImage next = spareBackBuffer;
			Graphics nextGraphics = spareGraphics;
			spareBackBuffer = completed;
			spareGraphics = graphics;
			backBuffer = next;
			graphics = nextGraphics;
			return new AsyncFrame(completed, presentationGeneration);
		}
	}

	private void submitBufferAsync(AsyncFrame completed) {
		if (luna.ClientStartup.hidden()) {
			return;
		}
		ensureAsyncPresenterStarted();
		synchronized (asyncPresentLock) {
			boolean interrupted = false;
			while (asyncPresentBusy && !asyncPresenterStopped) {
				try {
					asyncPresentLock.wait();
				} catch (InterruptedException exception) {
					interrupted = true;
				}
			}
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
			if (asyncPresenterStopped) {
				return;
			}
			asyncPresentFrame = completed;
			asyncPresentBusy = true;
			asyncPresentLock.notifyAll();
		}
	}

	private void ensureAsyncPresenterStarted() {
		synchronized (asyncPresentLock) {
			if (asyncPresenterThread != null || asyncPresenterStopped) {
				return;
			}
			Thread thread = new Thread(this::asyncPresenterLoop, "Luna presenter");
			thread.setDaemon(true);
			thread.setPriority(Thread.NORM_PRIORITY);
			asyncPresenterThread = thread;
			thread.start();
		}
	}

	private void asyncPresenterLoop() {
		while (true) {
			AsyncFrame frame;
			synchronized (asyncPresentLock) {
				while (asyncPresentFrame == null && !asyncPresenterStopped) {
					try {
						asyncPresentLock.wait();
					} catch (InterruptedException ignored) {
					}
				}
				if (asyncPresenterStopped) {
					return;
				}
				frame = asyncPresentFrame;
				asyncPresentFrame = null;
			}
			boolean presented = false;
			try {
				synchronized (presentLock) {
					BufferedImage image = frame.image();
					if (!asyncPresenterStopped && frame.generation() == presentationGeneration
							&& (resizedWidth <= 0 || inPixels(resizedWidth) == image.getWidth())
							&& (resizedHeight <= 0 || inPixels(resizedHeight) == image.getHeight())) {
						presented = presentFrame(image, false);
					}
				}
			} catch (Throwable exception) {
				exception.printStackTrace();
			} finally {
				synchronized (asyncPresentLock) {
					if (presented) {
						completedAsyncPresentations++;
						lastAsyncPresentation = System.nanoTime();
					}
					asyncPresentBusy = false;
					asyncPresentLock.notifyAll();
				}
			}
		}
	}

	private void recordAsyncPresentations(FrameScheduler scheduler) {
		synchronized (asyncPresentLock) {
			if (completedAsyncPresentations != 0) {
				scheduler.recordPresentations(lastAsyncPresentation, completedAsyncPresentations);
				completedAsyncPresentations = 0;
			}
		}
	}

	private void drainAsyncPresentation() {
		synchronized (asyncPresentLock) {
			boolean interrupted = false;
			while (asyncPresentBusy && !asyncPresenterStopped) {
				try {
					asyncPresentLock.wait();
				} catch (InterruptedException exception) {
					interrupted = true;
				}
			}
			if (interrupted) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private void shutdownAsyncPresentation() {
		Thread presenter;
		synchronized (asyncPresentLock) {
			asyncPresenterStopped = true;
			asyncPresentFrame = null;
			asyncPresentBusy = false;
			presenter = asyncPresenterThread;
			asyncPresentLock.notifyAll();
		}
		if (presenter != null && presenter != Thread.currentThread()) {
			try {
				presenter.join(2000L);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private boolean presentFrame(BufferedImage buffer) {
		return presentFrame(buffer, true);
	}

	private boolean presentFrame(BufferedImage buffer, boolean notifyStartup) {
		synchronized (presentLock) {
			if (luna.ClientStartup.hidden()) return false;
			if (screenGraphics == null) screenGraphics = getParentComponent().getGraphics();
			Graphics screen = screenGraphics;
			if (buffer != null && screen != null) {
				long started = ClientPerformance.begin(ClientPerformance.PRESENT);
				float alpha = luna.ClientStartup.presentationAlpha();
				boolean presented;
				try {
					if (alpha < 1f || pixelScale != DisplayScale.NONE) {
						Graphics2D output = (Graphics2D) screen.create();
						try {
							if (pixelScale != DisplayScale.NONE) DisplayScale.removeFrom(output);
							if (alpha < 1f) {
								output.setColor(Color.BLACK);
								output.fillRect(0, 0, buffer.getWidth(), buffer.getHeight());
								output.setComposite(AlphaComposite.SrcOver.derive(alpha));
							}
							presented = output.drawImage(buffer, 0, 0, null);
						} finally {
							output.dispose();
						}
					} else {
						presented = screen.drawImage(buffer, 0, 0, null);
					}
				} finally {
					ClientPerformance.end(ClientPerformance.PRESENT, started);
				}
				if (presented) {
					ClientPerformance.presented();
					if (notifyStartup && alpha >= 1f) framePresented();
				}
				return presented;
			}
			return false;
		}
	}

	/**
	 * Runs after a complete frame reaches a visible window at full opacity.
	 */
	protected void framePresented() {
	}

	/**
	 * Runs after a complete back buffer is drawn, including while a launcher keeps the window hidden.
	 */
	protected void frameRendered() {
	}

	/**
	 * Refreshes the visible window after its launcher's splash has finished.
	 */
	public final void startupRevealed() {
		drainAsyncPresentation();
		if (frame != null) screenGraphics = frame.getGraphics();
		clearBackground = true;
		needsUIRedraw();
	}

	/**
	 * Freezes the completed pixels so game updates can safely draw loading progress before presentation.
	 */
	private boolean queueFrame() {
		if (supportsAsyncBufferSwap()) {
			drainAsyncPresentation();
			AsyncFrame completed;
			synchronized (presentLock) {
				if (backBuffer == null || screenGraphics == null && !luna.ClientStartup.hidden()) {
					return false;
				}
			}
			completed = swapBackBuffers();
			if (completed == null) {
				return false;
			}
			synchronized (presentLock) {
				pendingAsyncFrame = completed;
				pendingFrameSource = backBuffer;
				pendingPresentationGeneration = completed.generation();
				return true;
			}
		}
		synchronized (presentLock) {
			BufferedImage source = backBuffer;
			if (source == null || screenGraphics == null && !luna.ClientStartup.hidden())
				return false;
			if (presentationBuffer == null || presentationBuffer.getWidth() != source.getWidth()
					|| presentationBuffer.getHeight() != source.getHeight())
				presentationBuffer = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
			int[] sourcePixels = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
			int[] presentationPixels = ((DataBufferInt) presentationBuffer.getRaster().getDataBuffer()).getData();
			long started = ClientPerformance.begin(ClientPerformance.FRAMEBUFFER_COPY);
			System.arraycopy(sourcePixels, 0, presentationPixels, 0, sourcePixels.length);
			ClientPerformance.end(ClientPerformance.FRAMEBUFFER_COPY, started);
			pendingAsyncFrame = null;
			pendingFrameSource = source;
			pendingPresentationGeneration = presentationGeneration;
			return true;
		}
	}

	/**
	 * Discards snapshots invalidated by a resize or an immediate loading-screen presentation.
	 */
	private boolean queuedFrameIsValid() {
		synchronized (presentLock) {
			return pendingFrameSource != null && pendingFrameSource == backBuffer
					&& pendingPresentationGeneration == presentationGeneration
					&& (resizedWidth <= 0 || inPixels(resizedWidth) == pendingFrameSource.getWidth())
					&& (resizedHeight <= 0 || inPixels(resizedHeight) == pendingFrameSource.getHeight());
		}
	}

	private void discardQueuedFrame() {
		synchronized (presentLock) {
			pendingFrameSource = null;
			pendingAsyncFrame = null;
		}
	}

	/**
	 * Invalidates a queued image when its layout changes without replacing the back buffer.
	 */
	protected final void invalidateFramePresentation() {
		synchronized (presentLock) {
			presentationGeneration++;
		}
	}

	private boolean presentQueuedFrame() {
		AsyncFrame asyncCandidate = null;
		boolean drainSync = false;
		synchronized (presentLock) {
			if (pendingAsyncFrame != null) {
				if (!queuedFrameIsValid()) {
					pendingAsyncFrame = null;
					pendingFrameSource = null;
					return false;
				}
				asyncCandidate = pendingAsyncFrame;
				pendingAsyncFrame = null;
				pendingFrameSource = null;
			} else if (queuedFrameIsValid()) {
				drainSync = true;
			}
		}
		if (asyncCandidate != null) {
			submitBufferAsync(asyncCandidate);
			return false;
		}
		if (!drainSync) {
			synchronized (presentLock) {
				pendingFrameSource = null;
			}
			return false;
		}
		drainAsyncPresentation();
		synchronized (presentLock) {
			boolean presented = queuedFrameIsValid() && presentFrame(presentationBuffer);
			pendingFrameSource = null;
			return presented;
		}
	}

	private void addInputListeners() {
		getParentComponent().setFocusTraversalKeysEnabled(false);
		getParentComponent().addMouseListener(this);
		getParentComponent().addMouseMotionListener(this);
		getParentComponent().addMouseWheelListener(this);
		getParentComponent().addKeyListener(this);
		getParentComponent().addFocusListener(this);
	}

	/**
	 * The drawable area of the frame changes whenever it is resized, maximised or restored. The cached Graphics
	 * has a fixed clip, so it must be fetched again, and everything has to be repainted.
	 */
	private void installFrameResizeListener() {
		frame.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				Graphics output = luna.ClientStartup.hidden() ? null : frame.getGraphics();
				synchronized (presentLock) {
					resizedWidth = frame.getContentWidth();
					resizedHeight = frame.getContentHeight();
					presentationGeneration++;
					screenGraphics = output;
				}
				clearBackground = true;
				needsUIRedraw();
			}
		});
	}

	/**
	 * Width of the drawable area of the window, excluding borders and title bar, in the pixels the game draws.
	 */
	public int getContentWidth() {
		return inPixels(getWindowContentWidth());
	}

	/**
	 * Height of the drawable area of the window, excluding borders and title bar, in the pixels the game draws.
	 */
	public int getContentHeight() {
		return inPixels(getWindowContentHeight());
	}

	/** Width of the same area in the units of the window. The two differ only with a {@link #pixelScale}. */
	int getWindowContentWidth() {
		return frame != null ? frame.getContentWidth() : getParentComponent().getWidth();
	}

	/** Height of the same area in the units of the window. */
	int getWindowContentHeight() {
		return frame != null ? frame.getContentHeight() : getParentComponent().getHeight();
	}

	/** The pixels the game draws for a width or height of the window. */
	int inPixels(int length) {
		return DisplayScale.pixels(length, pixelScale);
	}

	double pixelScale() {
		return pixelScale;
	}

	/** The scaling of the screen the window is on, which changes when it is moved to another one. */
	double displayScale() {
		return frame == null ? DisplayScale.NONE : DisplayScale.of(frame.getGraphicsConfiguration());
	}

	/**
	 * Changes how many pixels the game draws for each unit of the window. The caller has to lay the game out again. The
	 * mouse counts as outside of the window until it moves, because its last position is in the pixels of before.
	 */
	void setPixelScale(double scale) {
		if (scale == pixelScale) return;
		drainAsyncPresentation();
		Graphics output = frame == null || luna.ClientStartup.hidden() ? screenGraphics : frame.getGraphics();
		synchronized (presentLock) {
			presentationGeneration++;
			pixelScale = scale;
			screenGraphics = output;
		}
		screenMouseX = screenMouseY = -1;
		ensureBackBuffer();
	}

	/**
	 * Where the origin of the game is inside the drawable area. Mouse positions are reported relative to it.
	 * Overridden when the game is drawn centred in the window (the login screen in the resizable mode).
	 */
	public int inputOffsetX() {
		return 0;
	}

	public int inputOffsetY() {
		return 0;
	}

	private int insetLeft() {
		return frame != null ? frame.getInsets().left : 0;
	}

	private int insetTop() {
		return frame != null ? frame.getInsets().top : 0;
	}

	/** Where the mouse is in the game, in the pixels the game draws. */
	private int gameX(MouseEvent mouseevent) {
		return DisplayScale.pixelAt(mouseevent.getX() - insetLeft(), getWindowContentWidth(), pixelScale) - inputOffsetX();
	}

	private int gameY(MouseEvent mouseevent) {
		return DisplayScale.pixelAt(mouseevent.getY() - insetTop(), getWindowContentHeight(), pixelScale) - inputOffsetY();
	}

	/** A mouse position of the game in units of the window, which is what the server is told whatever the scaling. */
	int windowX(int x) {
		return DisplayScale.unitAt(x, getWindowContentWidth(), pixelScale);
	}

	int windowY(int y) {
		return DisplayScale.unitAt(y, getWindowContentHeight(), pixelScale);
	}

	public void start(int _width, int _height) {
		width = _width;
		height = _height;
		frame = new JagFrame(width, height, this, false);
		screenGraphics = luna.ClientStartup.hidden() ? null : getParentComponent().getGraphics();
		ensureBackBuffer();
		imageProducer = new JagImageProducer(width, height, getParentComponent());
		startThread(this, Thread.MIN_PRIORITY);
	}

	public void run() {
		addInputListeners();
		if (frame != null) {
			frame.addWindowListener(this);
			installFrameResizeListener();
		}
		drawLoadingText(0, "Loading...");
		load();
		int scheduledFps = getEffectiveFramerate();
		FrameScheduler scheduler = new FrameScheduler(System.nanoTime(), scheduledFps);

		while (gameState >= 0) {
			NativePerformance.poll(this, this instanceof client game && game.isLoggedIn);
			long performanceLoopStarted = ClientPerformance.loopStarted();
			long now = System.nanoTime();
			long stopDeadline = stopDeadlineNanos;
			if (gameState > 0 && stopDeadline != 0L && now - stopDeadline >= 0) {
				exit(aBoolean2);
				return;
			}
			int effectiveFps = getEffectiveFramerate();
			ClientPerformance.observeTargetFps(effectiveFps);
			if (effectiveFps != scheduledFps) {
				scheduledFps = effectiveFps;
				discardQueuedFrame();
				scheduler.setTargetFps(scheduledFps, now);
			}
			int updates = scheduler.pendingUpdates(now);
			long updateStarted = ClientPerformance.begin(ClientPerformance.UPDATE);
			for (int update = 0; update < updates && gameState >= 0; update++) {
				sampleMouseButtons();
				updateMouseInput();
				applyMouseWheel();
				applyCameraDrag();
				applyWindowModeToggle();
				method7((byte) -111);
				sampledMouseButton = null;
				anInt34 = anInt35;
			}
			ClientPerformance.end(ClientPerformance.UPDATE, updateStarted);
			ClientPerformance.updated(updates);
			if (gameState < 0) {
				break;
			}
			long frameStart = System.nanoTime();
			if (pendingFrameSource != null && !queuedFrameIsValid()) {
				discardQueuedFrame();
				scheduler.frameCancelled(frameStart);
			}
			if (scheduler.isRenderDue(frameStart)) {
				long performanceFrameStarted = ClientPerformance.frameStarted();
				scheduler.frameStarted(frameStart);
				ensureBackBuffer();
				updateMouseInput();
				renderScheduledFrame();
				ClientPerformance.frameRendered(performanceFrameStarted);
				long renderFinished = System.nanoTime();
				if (scheduler.presentationDeadlineReached(renderFinished)) {
					scheduler.frameRendered(renderFinished);
					boolean presented = false;
					if (supportsAsyncBufferSwap()) {
						submitAsyncPresentation();
					} else {
						presented = presentFrameSync(backBuffer);
					}
					recordAsyncPresentations(scheduler);
					scheduler.frameCompleted(System.nanoTime(), presented);
				} else if (queueFrame()) {
					scheduler.frameRendered(System.nanoTime());
				} else {
					scheduler.frameRendered(System.nanoTime());
					scheduler.frameCompleted(System.nanoTime(), false);
				}
			}
			long presentationTime = System.nanoTime();
			if (scheduler.isPresentationDue(presentationTime)) {
				boolean presented = presentQueuedFrame();
				recordAsyncPresentations(scheduler);
				scheduler.frameCompleted(System.nanoTime(), presented);
			}
			recordAsyncPresentations(scheduler);
			fps = scheduler.getFramesPerSecond();
			if (aBoolean11) {
				System.out.println("fps:" + fps + " target:" + scheduledFps + " updates:" + updates);
				aBoolean11 = false;
			}
			ClientPerformance.loopFinished(performanceLoopStarted);
			long waitNanos = scheduler.nanosUntilWork(System.nanoTime());
			if (waitNanos > 0) {
				try {
					Thread.sleep(waitNanos / 1_000_000L, (int) (waitNanos % 1_000_000L));
				} catch (InterruptedException _ex) {
					// Check lifecycle state again when a pending sleep is interrupted.
				}
			}
		}
		if (gameState == -1)
			exit(aBoolean2);
	}

	/**
	 * Leaves presentation to the scheduler while drawing one completed frame.
	 */
	private void renderScheduledFrame() {
		scheduledRenderThread = Thread.currentThread();
		try {
			repaintGame();
			frameRendered();
		} finally {
			scheduledRenderThread = null;
		}
	}

	public void exit(boolean flag) {
		gameState = -2;
		shutdownAsyncPresentation();
		cleanupShutdown();
		if (flag)
			return;
		if (frame != null) {
			try {
				Thread.sleep(1000L);
			} catch (Exception _ex) {
			}
			try {
				System.exit(0);
				return;
			} catch (Throwable _ex) {
			}
		}
	}

	public void setFramerate(int newFramerate) {
		if (newFramerate < 1 || newFramerate > 1000) {
			throw new IllegalArgumentException("Frame rate must be between 1 and 1000");
		}
		targetFps = newFramerate;
	}

	/**
	 * Reduces rendering while the window is inactive without changing the game update rate.
	 */
	protected int getEffectiveFramerate() {
		if (minimized) {
			return 1;
		}
		return awtFocus ? targetFps : Math.min(targetFps, 10);
	}

	@Override
	public void start() {
		if (gameState >= 0) {
			stopDeadlineNanos = 0L;
			gameState = 0;
		}
	}

	@Override
	public void stop() {
		if (gameState >= 0) {
			stopDeadlineNanos = System.nanoTime() + 4_000_000_000L;
			gameState = 1;
		}
	}

	@Override
	public void destroy() {
		gameState = -1;
		try {
			Thread.sleep(10000L);
		} catch (Exception _ex) {
		}
		if (gameState == -1)
			exit(aBoolean2);
	}

	@Override
	public void update(Graphics g) {
		if (screenGraphics == null)
			screenGraphics = g;
		clearBackground = true;
		needsUIRedraw();
	}

	@Override
	public void paint(Graphics g) {
		if (screenGraphics == null)
			screenGraphics = g;
		clearBackground = true;
		needsUIRedraw();
	}

	public void mousePressed(MouseEvent mouseevent) {
		int x = gameX(mouseevent);
		int y = gameY(mouseevent);
		anInt20 = 0;
		if (SwingUtilities.isMiddleMouseButton(mouseevent)) {
			// the middle button only drives the camera: it never clicks, so a held left or right button is untouched
			middleX = mouseevent.getX();
			middleY = mouseevent.getY();
			middleHeld = true;
			middlePresses.incrementAndGet();
			return;
		}
		screenMouseX = x;
		screenMouseY = y;
		if (SwingUtilities.isRightMouseButton(mouseevent)) {
			mouseButtons.press(2, x, y, System.currentTimeMillis());
		} else if (SwingUtilities.isLeftMouseButton(mouseevent)) {
			mouseButtons.press(1, x, y, System.currentTimeMillis());
		}
	}

	public void mouseReleased(MouseEvent mouseevent) {
		int x = gameX(mouseevent);
		int y = gameY(mouseevent);
		anInt20 = 0;
		if (SwingUtilities.isMiddleMouseButton(mouseevent)) {
			middleHeld = false;
			return;
		}
		screenMouseX = x;
		screenMouseY = y;
		if (SwingUtilities.isRightMouseButton(mouseevent)) {
			mouseButtons.release(2, x, y, System.currentTimeMillis());
		} else if (SwingUtilities.isLeftMouseButton(mouseevent)) {
			mouseButtons.release(1, x, y, System.currentTimeMillis());
		}
	}

	public void mouseClicked(MouseEvent mouseevent) {
	}

	public void mouseEntered(MouseEvent mouseevent) {
	}

	public void mouseExited(MouseEvent mouseevent) {
		anInt20 = 0;
		screenMouseX = -1;
		screenMouseY = -1;
	}

	public void mouseDragged(MouseEvent mouseevent) {
		anInt20 = 0;
		screenMouseX = gameX(mouseevent);
		screenMouseY = gameY(mouseevent);
		if (middleHeld) {
			pendingDragX.addAndGet(mouseevent.getX() - middleX);
			pendingDragY.addAndGet(mouseevent.getY() - middleY);
			middleX = mouseevent.getX();
			middleY = mouseevent.getY();
		}
	}

	public void mouseMoved(MouseEvent mouseevent) {
		anInt20 = 0;
		screenMouseX = gameX(mouseevent);
		screenMouseY = gameY(mouseevent);
	}

	public void mouseWheelMoved(MouseWheelEvent mouseevent) {
		anInt20 = 0;
		wheelFraction += mouseevent.getPreciseWheelRotation() * MouseWheel.UNITS_PER_NOTCH;
		int units = (int) wheelFraction;
		wheelFraction -= units;
		if (units != 0)
			pendingWheelUnits.addAndGet(units);
	}

	/**
	 * Hands wheel movement from AWT to the game, on the game thread, after the mouse position has been sampled.
	 */
	private void applyMouseWheel() {
		int units = pendingWheelUnits.getAndSet(0);
		if (units != 0 && this instanceof client game)
			game.mouseWheel.scroll(game, units);
	}

	/**
	 * Hands middle button drags from AWT to the camera, on the game thread, after the mouse position has been sampled
	 * so a new drag can check what is under the mouse.
	 */
	private void applyCameraDrag() {
		boolean pressed = middlePresses.getAndSet(0) > 0;
		boolean held = middleHeld;
		int dx = pendingDragX.getAndSet(0);
		int dy = pendingDragY.getAndSet(0);
		if (this instanceof client game)
			game.cameraDrag.input(game, pressed, held, dx, dy);
	}

	/** Hands Alt+Enter from AWT to the game thread, which owns the window mode. */
	private void applyWindowModeToggle() {
		if (windowModeToggles.getAndSet(0) > 0 && this instanceof client game)
			game.toggleFullScreen();
	}

	/**
	 * Samples one button edge per game update, retaining every press and release coordinate.
	 */
	void sampleMouseButtons() {
		sampledMouseButton = mouseButtons.poll();
		anInt28 = 0;
		if (sampledMouseButton == null) return;
		if (sampledMouseButton.cancelled()) {
			anInt21 = 0;
			if (this instanceof client game) game.cancelMouseItemDrag();
			return;
		}
		anInt21 = sampledMouseButton.button();
		if (anInt21 != 0) {
			anInt28 = anInt21;
			screenClickX = sampledMouseButton.x();
			screenClickY = sampledMouseButton.y();
			aLong31 = sampledMouseButton.time();
		}
	}

	/**
	 * Samples physical input without changing the fixed-mode coordinate system.
	 */
	protected void updateMouseInput() {
		mouseX = sampledMouseButton == null ? screenMouseX : sampledMouseButton.x();
		mouseY = sampledMouseButton == null ? screenMouseY : sampledMouseButton.y();
		anInt29 = screenClickX;
		anInt30 = screenClickY;
	}

	public void keyPressed(KeyEvent keyevent) {
		anInt20 = 0;
		int keycode = keyevent.getKeyCode();
		if (keycode == KeyEvent.VK_ENTER && keyevent.isAltDown()) {
			// Alt+Enter switches between the windowed mode and a screen filling one; the game never sees it
			long when = keyevent.getWhen();
			if (!altEnterHeld || when - lastAltEnter > ALT_ENTER_REPEAT_MILLIS)
				windowModeToggles.incrementAndGet();
			altEnterHeld = true;
			lastAltEnter = when;
			keyevent.consume();
			return;
		}
		boolean repeated = false;
		if (keycode >= 0 && keycode < keyCodeHeld.length) {
			repeated = keyCodeHeld[keycode];
			keyCodeHeld[keycode] = true;
		}
		int keychar = keyevent.getKeyChar();
		if (keychar < 30)
			keychar = 0;
		if (keycode == 37)
			keychar = 1;
		if (keycode == 39)
			keychar = 2;
		if (keycode == 38)
			keychar = 3;
		if (keycode == 40)
			keychar = 4;
		if (keycode == 17)
			keychar = 5;
		if (keycode == 8)
			keychar = 8;
		if (keycode == 127)
			keychar = 8;
		if (keycode == 9)
			keychar = 9;
		if (keycode == 10)
			keychar = 10;
		if (keycode == 27)
			keychar = 27;
		if (keycode >= 112 && keycode <= 123)
			keychar = (1008 + keycode) - 112;
		if (keycode == 36)
			keychar = 1000;
		if (keycode == 35)
			keychar = 1001;
		if (keycode == 33)
			keychar = 1002;
		if (keycode == 34)
			keychar = 1003;
		if (keychar > 0 && keychar < 128)
			keyStatus[keychar] = 1;
		if (keychar > 4) {
			inputBuffer[anInt35] = repeated ? keychar | KEY_REPEAT : keychar;
			anInt35 = anInt35 + 1 & 0x7f;
		}
	}

	public void keyReleased(KeyEvent keyevent) {
		anInt20 = 0;
		int i = keyevent.getKeyCode();
		if (i == KeyEvent.VK_ENTER)
			altEnterHeld = false;
		if (i >= 0 && i < keyCodeHeld.length)
			keyCodeHeld[i] = false;
		char c = keyevent.getKeyChar();
		if (c < '\036')
			c = '\0';
		if (i == 37)
			c = '\001';
		if (i == 39)
			c = '\002';
		if (i == 38)
			c = '\003';
		if (i == 40)
			c = '\004';
		if (i == 17)
			c = '\005';
		if (i == 8)
			c = '\b';
		if (i == 127)
			c = '\b';
		if (i == 9)
			c = '\t';
		if (i == 10)
			c = '\n';
		if (i == 27)
			c = '\033';
		if (c > 0 && c < '\200')
			keyStatus[c] = 0;
	}

	public void keyTyped(KeyEvent keyevent) {
	}

	public int readCharFromChatbox() {
		int j = -1;
		if (anInt35 != anInt34) {
			j = inputBuffer[anInt34];
			anInt34 = anInt34 + 1 & 0x7f;
			keyRepeated = (j & KEY_REPEAT) != 0;
			j &= ~KEY_REPEAT;
		}
		return j;
	}

	public void focusGained(FocusEvent focusevent) {
		awtFocus = true;
		clearBackground = true;
		needsUIRedraw();
	}

	public void focusLost(FocusEvent focusevent) {
		mouseButtons.cancel();
		awtFocus = false;
		// a release that happens in another window never arrives
		middleHeld = false;
		for (int i = 0; i < 128; i++)
			keyStatus[i] = 0;
		for (int i = 0; i < keyCodeHeld.length; i++)
			keyCodeHeld[i] = false;
	}

	public void windowActivated(WindowEvent windowevent) {
		focusGained(null);
	}

	public void windowClosed(WindowEvent windowevent) {
	}

	public void windowClosing(WindowEvent windowevent) {
		System.out.println("LUNA_CLIENT_WINDOW_CLOSING");
		System.out.flush();
		destroy();
	}

	public void windowDeactivated(WindowEvent windowevent) {
		focusLost(null);
	}

	public void windowDeiconified(WindowEvent windowevent) {
		minimized = false;
		clearBackground = true;
		needsUIRedraw();
	}

	public void windowIconified(WindowEvent windowevent) {
		minimized = true;
	}

	public void windowOpened(WindowEvent windowevent) {
	}

	public void load() {
	}

	public void method7(byte byte0) {
		if (byte0 != -111)
			anInt5 = -400;
	}

	public void cleanupShutdown() {
	}

	public void repaintGame() {
	}

	public void needsUIRedraw() {}

	public Component getParentComponent() {
		if (frame != null)
			return frame;
		else
			return this;
	}

	public void startThread(Runnable runnable, int priority) {
		Thread thread = new Thread(runnable);
		thread.setPriority(priority);
		thread.start();
	}

	protected void clientUpdateRequired() {
	}

	public void drawLoadingText(int percent, String text) {
		ensureBackBuffer();
		Font font = new Font("Helvetica", 1, 13);
		FontMetrics fontmetrics = getParentComponent().getFontMetrics(font);
		Font font1 = new Font("Helvetica", 0, 13);
		getParentComponent().getFontMetrics(font1);
		if (clearBackground) {
			graphics.setColor(Color.black);
			graphics.fillRect(0, 0, width, height);
			clearBackground = false;
		}
		Color color = new Color(140, 17, 17);
		int j = height / 2 - 18;
		graphics.setColor(color);
		graphics.drawRect(width / 2 - 152, j, 304, 34);
		graphics.fillRect(width / 2 - 150, j + 2, percent * 3, 30);
		graphics.setColor(Color.black);
		graphics.fillRect((width / 2 - 150) + percent * 3, j + 2, 300 - percent * 3, 30);
		graphics.setFont(font);
		graphics.setColor(Color.white);
		graphics.drawString(text, (width - fontmetrics.stringWidth(text)) / 2, j + 22);
		presentBackBuffer();
	}
}
