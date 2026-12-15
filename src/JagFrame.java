// Decompiled by Jad v1.5.8f. Copyright 2001 Pavel Kouznetsov.
// Jad home page: http://www.kpdus.com/jad.html
// Decompiler options: packimports(3)

import luna.ClientConfiguration;

import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.lang.reflect.InvocationTargetException;

@SuppressWarnings("serial")
public class JagFrame extends Frame {

	public JagApplet applet;
	/** One of the {@link WindowMode} modes. Changed on the AWT event thread only. */
	private volatile int windowMode = WindowMode.WINDOWED;
	/** The outer bounds of the window the last time it was windowed and neither maximised nor minimised. */
	private volatile Rectangle normalBounds;
	/** Whether the window was maximised when it last left the windowed mode. */
	private volatile boolean windowedMaximized;
	/** The screen the window covers in exclusive fullscreen, or null. */
	private GraphicsDevice fullScreenDevice;
	/** False while a launcher keeps the window hidden. A window mode chosen until then is applied when it is shown. */
	private volatile boolean revealed;

	public JagFrame(int width, int height, JagApplet applet, boolean resizable) {
		this.applet = applet;
		setTitle(ClientConfiguration.get().string("clientName"));
		setResizable(resizable);
		// create the native peer first so the real window insets are known
		addNotify();
		setContentSize(width, height);
		addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				rememberNormalBounds();
			}

			@Override
			public void componentMoved(ComponentEvent e) {
				rememberNormalBounds();
			}
		});
		luna.ClientStartup.showWhenReady(() -> {
			revealed = true;
			showInMode();
			toFront();
			applet.startupRevealed();
		});
	}

	/**
	 * Sizes the window so that the drawable area (inside the borders and title bar) is width x height, or as close to
	 * it as the screen the window is on allows.
	 */
	public void setContentSize(int width, int height) {
		Insets insets = getInsets();
		Rectangle screen = screenBounds(screen());
		setSize(Math.min(width + insets.left + insets.right, screen.width),
				Math.min(height + insets.top + insets.bottom, screen.height));
	}

	/**
	 * Sets the smallest allowed drawable area (inside the borders and title bar).
	 */
	public void setMinimumContentSize(int width, int height) {
		Insets insets = getInsets();
		setMinimumSize(new java.awt.Dimension(width + insets.left + insets.right, height + insets.top + insets.bottom));
	}

	public int getContentWidth() {
		Insets insets = getInsets();
		return getWidth() - insets.left - insets.right;
	}

	public int getContentHeight() {
		Insets insets = getInsets();
		return getHeight() - insets.top - insets.bottom;
	}

	/** The {@link WindowMode} the window is in. */
	public int windowMode() {
		return windowMode;
	}

	/** True while the window is windowed and neither maximised nor minimised, so its size is the one to save. */
	public boolean isNormalWindow() {
		return windowMode == WindowMode.WINDOWED && getExtendedState() == NORMAL;
	}

	/**
	 * Whether the windowed window is maximised (also while it is minimised). While the window covers a screen, whether it
	 * was maximised when it left the windowed mode, which it will be again when it returns.
	 */
	public boolean isMaximized() {
		if (windowMode != WindowMode.WINDOWED) return windowedMaximized;
		return (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
	}

	/** Maximises or restores the windowed window, or remembers the choice for the next return to the windowed mode. */
	public void setMaximized(boolean maximized) {
		if (windowMode != WindowMode.WINDOWED) {
			windowedMaximized = maximized;
			return;
		}
		setExtendedState(maximized ? MAXIMIZED_BOTH : NORMAL);
	}

	/**
	 * Switches to one of the {@link WindowMode} modes on the AWT event thread, and waits for it. Decorations can only
	 * change while the window has no native peer, so the window is disposed and shown again. It is the same window, with
	 * the same listeners, so input and the game carry on.
	 *
	 * @param width  the drawable width the window takes if it returns to the windowed mode
	 * @param height the drawable height the window takes if it returns to the windowed mode
	 */
	public void setWindowMode(int mode, int width, int height) {
		if (mode < WindowMode.WINDOWED || mode > WindowMode.FULLSCREEN)
			throw new IllegalArgumentException("unknown window mode " + mode);
		if (EventQueue.isDispatchThread()) {
			applyWindowMode(mode, width, height);
			return;
		}
		try {
			EventQueue.invokeAndWait(() -> applyWindowMode(mode, width, height));
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		} catch (InvocationTargetException exception) {
			throw new IllegalStateException("Unable to change the window mode", exception.getCause());
		}
	}

	private void applyWindowMode(int mode, int width, int height) {
		if (mode == windowMode) return;
		GraphicsDevice device = fullScreenDevice != null ? fullScreenDevice : screen();
		if (windowMode == WindowMode.WINDOWED) {
			windowedMaximized = (getExtendedState() & MAXIMIZED_BOTH) == MAXIMIZED_BOTH;
			rememberNormalBounds();
		}
		if (fullScreenDevice != null) {
			if (fullScreenDevice.getFullScreenWindow() == this) fullScreenDevice.setFullScreenWindow(null);
			fullScreenDevice = null;
		}
		windowMode = mode;
		boolean undecorated = WindowMode.coversScreen(mode);
		if (isUndecorated() != undecorated) {
			dispose();
			setUndecorated(undecorated);
		}
		setExtendedState(NORMAL);
		if (mode == WindowMode.WINDOWED) {
			// the decorated insets are only known with a native peer
			if (!isDisplayable()) addNotify();
			Insets insets = getInsets();
			setBounds(windowedBounds(normalBounds, width + insets.left + insets.right,
					height + insets.top + insets.bottom,
					screenBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()),
					screenBounds(device)));
			if (windowedMaximized) setExtendedState(MAXIMIZED_BOTH);
		} else {
			setBounds(screenBounds(device));
			if (mode == WindowMode.FULLSCREEN) fullScreenDevice = device;
		}
		if (revealed) {
			showInMode();
			toFront();
			requestFocus();
		}
	}

	/** Shows the window, in exclusive fullscreen if that is its mode, or else borderless if the screen refuses it. */
	private void showInMode() {
		if (fullScreenDevice != null) {
			try {
				fullScreenDevice.setFullScreenWindow(this);
				return;
			} catch (RuntimeException failure) {
				System.err.println("Exclusive fullscreen failed, using a borderless window instead: " + failure);
				fullScreenDevice = null;
				windowMode = WindowMode.BORDERLESS;
			}
		}
		setVisible(true);
	}

	private void rememberNormalBounds() {
		if (windowMode == WindowMode.WINDOWED && getExtendedState() == NORMAL && isShowing())
			normalBounds = getBounds();
	}

	/** The screen that holds the centre of the window, or else the one the window overlaps most. */
	private GraphicsDevice screen() {
		GraphicsEnvironment environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
		GraphicsDevice[] devices = environment.getScreenDevices();
		int index = screenIndex(getBounds(), screenBounds(devices));
		if (index >= 0) return devices[index];
		GraphicsConfiguration configuration = getGraphicsConfiguration();
		return configuration != null ? configuration.getDevice() : environment.getDefaultScreenDevice();
	}

	private static Rectangle[] screenBounds(GraphicsDevice[] devices) {
		Rectangle[] bounds = new Rectangle[devices.length];
		for (int index = 0; index < devices.length; index++) bounds[index] = screenBounds(devices[index]);
		return bounds;
	}

	private static Rectangle screenBounds(GraphicsDevice device) {
		return device.getDefaultConfiguration().getBounds();
	}

	/**
	 * The index of the screen that holds the centre of the window, or else of the one the window overlaps most, or -1
	 * when the window is on none of them.
	 */
	static int screenIndex(Rectangle window, Rectangle[] screens) {
		int centreX = window.x + window.width / 2;
		int centreY = window.y + window.height / 2;
		for (int index = 0; index < screens.length; index++) {
			if (screens[index].contains(centreX, centreY)) return index;
		}
		int best = -1;
		long bestArea = 0;
		for (int index = 0; index < screens.length; index++) {
			Rectangle overlap = screens[index].intersection(window);
			long area = overlap.isEmpty() ? 0 : (long) overlap.width * overlap.height;
			if (area > bestArea) {
				best = index;
				bestArea = area;
			}
		}
		return best;
	}

	/**
	 * Where a window of the given outer size goes when it returns to the windowed mode: back at its earlier place while
	 * that is still on a screen, otherwise centred on the screen it covered. It is never larger than its screen, and a
	 * side that had to shrink lines up with the screen's edges.
	 *
	 * @param previous the window's earlier outer bounds, or null when it was never windowed
	 * @param screen   the screen the window covered
	 */
	static Rectangle windowedBounds(Rectangle previous, int width, int height, Rectangle[] screens, Rectangle screen) {
		if (previous != null) {
			int index = screenIndex(new Rectangle(previous.x, previous.y, width, height), screens);
			if (index >= 0) {
				Rectangle target = screens[index];
				return new Rectangle(width > target.width ? target.x : previous.x,
						height > target.height ? target.y : previous.y, Math.min(width, target.width),
						Math.min(height, target.height));
			}
		}
		width = Math.min(width, screen.width);
		height = Math.min(height, screen.height);
		return new Rectangle(screen.x + (screen.width - width) / 2, screen.y + (screen.height - height) / 2, width,
				height);
	}

	@Override
	public Graphics getGraphics() {
		Graphics g = super.getGraphics();
		if (g == null) {
			return null;
		}
		Insets insets = getInsets();
		g.translate(insets.left, insets.top);
		g.setClip(0, 0, getContentWidth(), getContentHeight());
		return g;
	}

	@Override
	public void update(Graphics g) {
		applet.update(g);
	}

	@Override
	public void paint(Graphics g) {
		applet.paint(g);
	}
}
