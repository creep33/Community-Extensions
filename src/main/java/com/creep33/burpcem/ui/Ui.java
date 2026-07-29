package com.creep33.burpcem.ui;

import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.net.URI;

/** Small Swing helpers shared by the manager UI. */
final class Ui {

    private Ui() {
    }

    static void onEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    static void error(Component parent, String title, String message) {
        onEdt(() -> JOptionPane.showMessageDialog(parent, wrap(message), title, JOptionPane.ERROR_MESSAGE));
    }

    static void info(Component parent, String title, String message) {
        onEdt(() -> JOptionPane.showMessageDialog(parent, wrap(message), title, JOptionPane.INFORMATION_MESSAGE));
    }

    static boolean confirm(Component parent, String title, String message) {
        int answer = JOptionPane.showConfirmDialog(parent, wrap(message), title,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        return answer == JOptionPane.YES_OPTION;
    }

    /** Long messages go in a scrollable, read-only area rather than a wide dialog. */
    static JComponent wrap(String message) {
        JTextArea area = new JTextArea(message);
        area.setEditable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(null);
        area.setColumns(60);
        area.setRows(Math.min(20, Math.max(3, message.length() / 70 + message.split("\n").length)));
        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setPreferredSize(new Dimension(560, Math.min(360, area.getRows() * 20 + 20)));
        return scroll;
    }

    static void openInBrowser(Component parent, String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            } else {
                info(parent, "Open in browser", url);
            }
        } catch (Exception e) {
            info(parent, "Open in browser", url);
        }
    }
}
