package virtualscreens;

import arc.Core;
import arc.util.Log;
import arc.util.OS;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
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
import java.util.List;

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

        void pinClicked();

        /** Answered with {@link #showPlayers} when a player has to be chosen. */
        void followClicked();

        void playerChosen(int playerId);

        /** Asks to start the cameras again after a drawing error. */
        void retryClicked();
    }

    /** A row in the list of players to follow. */
    public record PlayerRow(int id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** What the toolbar shows. Follow is left out while it is not available, and retry unless cameras have stopped. */
    public record ToolbarState(boolean pinned, boolean following, boolean followAvailable, boolean stopped) {
    }

    private static boolean failed = false;

    private final Listener listener;

    // Swing thread only.
    private JFrame frame;
    private View view;
    private BufferedImage shown;
    private JToggleButton pinButton, followButton, retryButton;
    private JPopupMenu playerMenu;
    private ToolbarState toolbar = new ToolbarState(false, false, false, false);

    /** The last state sent to the toolbar. Game thread only. */
    private ToolbarState sentToolbar;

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

    /** Updates the toolbar if anything changed, so it can be called every frame. */
    public void setToolbar(ToolbarState state) {
        if (state.equals(sentToolbar)) return;
        sentToolbar = state;
        onSwingThread(() -> {
            toolbar = state;
            applyToolbar();
        });
    }

    /** Opens the list of players under the follow button. */
    public void showPlayers(List<PlayerRow> players) {
        onSwingThread(() -> {
            if (frame == null || !frame.isShowing() || !toolbar.followAvailable()) return;
            JList<PlayerRow> list = new JList<>(players.toArray(new PlayerRow[0]));
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setVisibleRowCount(Math.min(10, players.size()));
            list.setCellRenderer(new PlainRenderer());
            JPopupMenu menu = new JPopupMenu();
            // Lets the list reach past the edge of a small window.
            menu.setLightWeightPopupEnabled(false);
            menu.add(new JScrollPane(list));
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    PlayerRow row = list.getSelectedValue();
                    menu.setVisible(false);
                    if (row != null) onGameThread(() -> listener.playerChosen(row.id()));
                }
            });
            closePlayerMenu();
            playerMenu = menu;
            menu.show(followButton, 0, followButton.getHeight());
        });
    }

    private void closePlayerMenu() {
        if (playerMenu != null) playerMenu.setVisible(false);
        playerMenu = null;
    }

    private void applyToolbar() {
        if (frame == null) return;
        pinButton.setSelected(toolbar.pinned());
        pinButton.setToolTipText(text(toolbar.pinned() ? "virtualscreens.unpin" : "virtualscreens.pin"));
        followButton.setSelected(toolbar.following());
        followButton.setToolTipText(text(toolbar.following() ? "virtualscreens.unfollow" : "virtualscreens.follow"));
        followButton.setVisible(toolbar.followAvailable());
        if (!toolbar.followAvailable()) closePlayerMenu();
        retryButton.setSelected(false);
        retryButton.setVisible(toolbar.stopped());
        view.repaint();
    }

    private static String text(String key) {
        return Core.bundle.get(key);
    }

    private JToggleButton toolbarButton(String key, Runnable onClick) {
        JToggleButton button = new JToggleButton(text(key));
        button.setFocusable(false);
        button.addActionListener(e -> {
            // The game decides what is pressed, so undo Swing's own change until it answers.
            applyToolbar();
            onGameThread(onClick);
        });
        return button;
    }

    public void setShown(boolean shown) {
        onSwingThread(() -> {
            if (frame != null) frame.setVisible(shown);
        });
    }

    public void dispose() {
        disposed = true;
        onSwingThread(() -> {
            closePlayerMenu();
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
        pinButton = toolbarButton("virtualscreens.toolbar.pin", listener::pinClicked);
        followButton = toolbarButton("virtualscreens.toolbar.follow", listener::followClicked);
        retryButton = toolbarButton("virtualscreens.retry", listener::retryClicked);
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 3));
        bar.add(pinButton);
        bar.add(followButton);
        bar.add(retryButton);
        applyToolbar();
        frame.add(bar, BorderLayout.NORTH);
        frame.add(view, BorderLayout.CENTER);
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

    /** Shows player names as plain text. Swing would otherwise run names that start with an HTML tag as HTML. */
    private static class PlainRenderer extends DefaultListCellRenderer {
        PlainRenderer() {
            putClientProperty("html.disable", Boolean.TRUE);
        }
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
            if (toolbar.stopped()) {
                // An old image could be taken for a live one.
                String message = text("virtualscreens.stopped");
                g.setColor(Color.WHITE);
                g.drawString(message, (getWidth() - g.getFontMetrics().stringWidth(message)) / 2, getHeight() / 2);
            } else if (shown != null) g.drawImage(shown, 0, 0, getWidth(), getHeight(), null);
        }
    }
}
