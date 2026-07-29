package com.creep33.burpcem.ui;

import org.junit.jupiter.api.Test;

import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.Color;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The separators disappeared on alternating rows because Burp's grid colour
 * matches one of its two row backgrounds. These pin down that the replacement
 * colour contrasts with both, in either theme.
 */
class GridLineRendererTest {

    private static JTable tableWith(Color background, Color foreground) {
        JTable table = new JTable(new DefaultTableModel(1, 2));
        table.setBackground(background);
        table.setForeground(foreground);
        return table;
    }

    private static double distance(Color a, Color b) {
        return Math.sqrt(Math.pow(a.getRed() - b.getRed(), 2)
                + Math.pow(a.getGreen() - b.getGreen(), 2)
                + Math.pow(a.getBlue() - b.getBlue(), 2));
    }

    @Test
    void theSeparatorContrastsWithBothRowColoursInALightTheme() {
        Color background = new Color(0xFF, 0xFF, 0xFF);
        Color alternate = new Color(0xF2, 0xF2, 0xF2);   // the striped row
        Color separator = GridLineRenderer.separatorColour(tableWith(background, Color.BLACK));

        assertTrue(distance(separator, background) > 40, "must show on the plain row");
        assertTrue(distance(separator, alternate) > 40, "must show on the striped row too");
    }

    @Test
    void theSeparatorContrastsWithBothRowColoursInADarkTheme() {
        Color background = new Color(0x28, 0x2C, 0x34);
        Color alternate = new Color(0x2F, 0x33, 0x3B);
        Color separator = GridLineRenderer.separatorColour(
                tableWith(background, new Color(0xE6, 0xE6, 0xE6)));

        assertTrue(distance(separator, background) > 40);
        assertTrue(distance(separator, alternate) > 40);
    }

    @Test
    void theSeparatorIsNeverTheBackgroundItself() {
        // The original bug in one line: a grid colour equal to a row colour.
        Color background = new Color(0x28, 0x2C, 0x34);
        assertNotEquals(background,
                GridLineRenderer.separatorColour(tableWith(background, Color.WHITE)));
    }

    @Test
    void blendMovesTowardsTheTargetProportionally() {
        Color from = Color.BLACK;
        Color to = Color.WHITE;

        assertTrue(GridLineRenderer.blend(from, to, 0f).equals(from));
        assertTrue(GridLineRenderer.blend(from, to, 1f).equals(to));
        assertTrue(distance(GridLineRenderer.blend(from, to, 0.5f), from) > 100);
    }

    @Test
    void installIsIdempotentSoRepeatedThemingDoesNotStackRenderers() {
        JTable table = tableWith(Color.WHITE, Color.BLACK);

        GridLineRenderer.install(table);
        Object first = table.getDefaultRenderer(Object.class);
        GridLineRenderer.install(table);
        Object second = table.getDefaultRenderer(Object.class);

        assertTrue(first == second, "wrapping an already-wrapped renderer would nest borders");
        assertTrue(first instanceof GridLineRenderer);
    }
}
