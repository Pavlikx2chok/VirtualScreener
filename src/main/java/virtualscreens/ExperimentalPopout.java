package virtualscreens;

import arc.Core;
import arc.util.Log;
import arc.util.OS;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.IntBuffer;

/**
 * Experimental: shows one camera in its own desktop window, using Swing.
 *
 * <p>Swing code runs on the Swing thread and everything else on the game thread. Input goes back to the
 * game through {@link Core#app}. Images go through two buffers, so neither thread waits for the other.
 */
public class ExperimentalPopout {
    /** What the desktop window tells its camera. Always called on the game thread. */
    public interface Listener {
        /** The view was dragged by this many pixels, with y pointing up. */
        void panned(float dx, float dy);

        void zoomed(boolean in);

        void closed();
    }

    private static boolean failed = false;

    private final Listener listener;

    // Swing thread only.
    private JFrame frame;
    private View view;
    private BufferedImage shown;

    /** Filled by the game while {@link #painting} is false, and owned by Swing while it is true. */
    private BufferedImage next;
    private volatile boolean painting = false;
    private volatile int viewWidth, viewHeight;
    private volatile boolean disposed = false;

    /** Whether desktop windows can be opened on this system. */
    public static boolean isSupported() {
        // On macOS, Swing and the game both need the main thread and would lock up.
        return !failed && !OS.isMac && !GraphicsEnvironment.isHeadless();
    }

    public ExperimentalPopout(String title, int width, int height, Listener listener) {
        this.listener = listener;
        this.viewWidth = width;
        this.viewHeight = height;
        onSwingThread(() -> open(title, width, height));
    }

    /** View size in real pixels. */
    public int getViewWidth() {
        return viewWidth;
    }

    public int getViewHeight() {
        return viewHeight;
    }

    /** Whether the last image has been painted, so a new one can be given to {@link #showImage}. */
    public boolean isReady() {
        return !painting;
    }

    /** Copies a camera image into the window. Pixels are RGBA with the bottom row first, as OpenGL reads them. */
    public void showImage(IntBuffer pixels, int width, int height, String title) {
        if (painting) return;
        if (next == null || next.getWidth() != width || next.getHeight() != height) {
            // The same layout as OpenGL's RGBA read as little-endian integers, so rows can be copied directly.
            next = new BufferedImage(width, height, BufferedImage.TYPE_INT_BGR);
        }
        int[] target = ((DataBufferInt) next.getRaster().getDataBuffer()).getData();
        for (int y = 0; y < height; y++) {
            pixels.get(y * width, target, (height - 1 - y) * width, width);
        }
        painting = true;
        onSwingThread(() -> {
            try {
                if (frame == null) return;
                BufferedImage previous = shown;
                shown = next;
                next = previous;
                if (!title.equals(frame.getTitle())) frame.setTitle(title);
                view.paintImmediately(0, 0, view.getWidth(), view.getHeight());
            } finally {
                painting = false;
            }
        });
    }

    public void setShown(boolean shown) {
        onSwingThread(() -> {
            if (frame != null) frame.setVisible(shown);
        });
    }

    public void dispose() {
        disposed = true;
        onSwingThread(() -> {
            if (frame != null) frame.dispose();
            frame = null;
        });
    }

    private void open(String title, int width, int height) {
        if (disposed) return;
        view = new View();
        frame = new JFrame(title);
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onGameThread(listener::closed);
            }
        });
        view.setPreferredSize(new Dimension(width, height));
        frame.add(view);
        frame.pack();
        frame.setMinimumSize(new Dimension(240, 180));
        frame.setLocationByPlatform(true);
        frame.setAlwaysOnTop(true);
        // Keep typing in the game when a camera opens.
        frame.setAutoRequestFocus(false);
        frame.setVisible(true);
    }

    private void onGameThread(Runnable run) {
        Core.app.post(() -> {
            if (!disposed) run.run();
        });
    }

    private void onSwingThread(Runnable run) {
        SwingUtilities.invokeLater(() -> {
            try {
                run.run();
            } catch (Throwable t) {
                if (failed) return;
                failed = true;
                Log.err("[VirtualScreener] Desktop windows failed; showing cameras in the game instead.", t);
                onGameThread(listener::closed);
            }
        });
    }

    /** Draws the camera image and turns mouse input into camera movement. */
    private class View extends JPanel {
        private int lastX, lastY;

        View() {
            setBackground(Color.BLACK);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    lastX = e.getX();
                    lastY = e.getY();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    float scale = pixelScale();
                    float dx = (e.getX() - lastX) * scale, dy = (lastY - e.getY()) * scale;
                    lastX = e.getX();
                    lastY = e.getY();
                    onGameThread(() -> listener.panned(dx, dy));
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    double amount = e.getPreciseWheelRotation();
                    if (amount != 0) onGameThread(() -> listener.zoomed(amount < 0));
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }

        /** Real pixels per Swing pixel, above 1 on high-density displays. */
        private float pixelScale() {
            return getGraphicsConfiguration() == null ? 1f
                    : (float) getGraphicsConfiguration().getDefaultTransform().getScaleX();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            viewWidth = Math.round(getWidth() * pixelScale());
            viewHeight = Math.round(getHeight() * pixelScale());
            ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (shown != null) g.drawImage(shown, 0, 0, getWidth(), getHeight(), null);
        }
    }
}
