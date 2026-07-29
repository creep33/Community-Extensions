package com.creep33.burpcem.ui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.border.Border;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;

/**
 * Draws the cell separators itself instead of relying on the table's grid.
 *
 * <p>Burp's theme paints alternating row backgrounds, and its grid colour
 * matches one of them — so the separators vanish on every other row. Painting a
 * border per cell, in a colour derived from the table's own foreground and
 * background, keeps them visible on both.</p>
 */
final class GridLineRenderer implements TableCellRenderer {

    private final TableCellRenderer delegate;
    private final Border line;

    private GridLineRenderer(TableCellRenderer delegate, Color colour) {
        this.delegate = delegate;
        this.line = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 1, colour),
                BorderFactory.createEmptyBorder(0, 4, 0, 4));
    }

    /**
     * Wraps whatever renderers a table already uses, so this works whether the
     * look and feel supplies its own or not.
     */
    static void install(JTable table) {
        Color colour = separatorColour(table);
        // The table's own grid is switched off: two mechanisms drawing lines
        // would double them up on the rows where the theme's grid does show.
        table.setShowGrid(false);
        table.setIntercellSpacing(new java.awt.Dimension(0, 0));

        for (Class<?> type : new Class<?>[]{Object.class, String.class, Boolean.class, Number.class}) {
            TableCellRenderer existing = table.getDefaultRenderer(type);
            if (existing != null && !(existing instanceof GridLineRenderer)) {
                table.setDefaultRenderer(type, new GridLineRenderer(existing, colour));
            }
        }
    }

    /**
     * A colour that contrasts with both the base row and the alternating one.
     * Derived from the theme rather than hard-coded, so it survives a switch
     * between Burp's light and dark themes.
     */
    static Color separatorColour(JTable table) {
        Color background = table.getBackground();
        Color foreground = table.getForeground();
        if (background == null || foreground == null) {
            return Color.GRAY;
        }
        return blend(background, foreground, 0.3f);
    }

    static Color blend(Color from, Color to, float amount) {
        float clamped = Math.max(0f, Math.min(1f, amount));
        return new Color(
                Math.round(from.getRed() + (to.getRed() - from.getRed()) * clamped),
                Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * clamped),
                Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * clamped));
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                   boolean focused, int row, int column) {
        Component component = delegate.getTableCellRendererComponent(
                table, value, selected, focused, row, column);
        if (component instanceof JComponent) {
            // The delegate resets its own border on every call, so this replaces
            // rather than accumulates.
            ((JComponent) component).setBorder(line);
        }
        return component;
    }
}
