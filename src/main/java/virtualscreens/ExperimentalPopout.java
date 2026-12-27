package virtualscreens;

import arc.util.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * REALLY experimental optional OS-level popout window using Swing.
 * Disabled by default; never crashes headless or restricted environments.
 */
public class ExperimentalPopout {
    private JFrame frame;
    private JLabel infoLabel;
    private boolean failed = false;

    public boolean isOpen() {
        return frame != null && frame.isVisible();
    }

    public void update(VirtualScreenWindow window) {
        if (failed || window == null) return;
        try {
            if (GraphicsEnvironment.isHeadless()) {
                failed = true;
                Log.warn("[VirtualScreener] Experimental system popout disabled (headless environment).");
                return;
            }
            if (frame == null) {
                SwingUtilities.invokeLater(() -> {
                    frame = new JFrame("Virtual Screener (Experimental)");
                    frame.setSize(360, 220);
                    frame.setAlwaysOnTop(true);
                    frame.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
                    infoLabel = new JLabel("Experimental OS popout active", SwingConstants.CENTER);
                    frame.add(infoLabel);
                    frame.setVisible(true);
                });
                return;
            }
            String text = String.format(
                    "<html><center><b>Cam %d</b><br>World: (%.0f, %.0f)<br>Zoom: %.2fx<br><i>In-game PiP shows live GPU FBO</i></center></html>",
                    window.getScreenId() + 1, window.getCamX(), window.getCamY(), window.getZoom()
            );
            SwingUtilities.invokeLater(() -> {
                if (infoLabel != null) {
                    infoLabel.setText(text);
                }
                if (frame != null && !frame.isVisible()) {
                    frame.setVisible(true);
                }
            });
            // Placeholder to keep BufferedImage import clean if extended later.
            if (false) {
                new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            }
        } catch (Throwable t) {
            failed = true;
            Log.err("[VirtualScreener] Experimental popout failed; disabling.", t);
        }
    }

    public void close() {
        if (frame != null) {
            try {
                SwingUtilities.invokeLater(() -> {
                    if (frame != null) {
                        frame.dispose();
                        frame = null;
                        infoLabel = null;
                    }
                });
            } catch (Throwable ignored) {
                frame = null;
                infoLabel = null;
            }
        }
    }
}
