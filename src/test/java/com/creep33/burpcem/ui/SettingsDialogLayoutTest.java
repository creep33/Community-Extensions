package com.creep33.burpcem.ui;

import org.junit.jupiter.api.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.FlowLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The proxy field sat a few pixels right of every field above it. The cause was
 * {@link FlowLayout} indenting its first component by one {@code hgap}; these
 * pin down that the replacement does not.
 */
class SettingsDialogLayoutTest {

    private static JPanel laidOut(JPanel panel) {
        panel.setSize(400, 30);
        panel.doLayout();
        return panel;
    }

    @Test
    void theFirstComponentOfARowStartsAtTheLeftEdge() {
        JTextField first = new JTextField(10);
        JPanel row = laidOut(SettingsDialog.inlineRow(first, new JLabel("port"), new JTextField(4)));

        assertEquals(0, first.getX(),
                "a field in a row must line up with fields placed directly in the grid");
    }

    @Test
    void flowLayoutIsTheThingBeingAvoided() {
        // Documents why inlineRow exists: this is the layout that caused the bug.
        JTextField first = new JTextField(10);
        JPanel flow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        flow.add(first);
        laidOut(flow);

        assertTrue(first.getX() > 0,
                "if FlowLayout ever stops indenting, inlineRow can go away");
    }

    @Test
    void componentsKeepTheirOrderAndAreSpacedApart() {
        JTextField host = new JTextField(10);
        JLabel port = new JLabel("port");
        JTextField number = new JTextField(4);
        laidOut(SettingsDialog.inlineRow(host, port, number));

        assertTrue(host.getX() < port.getX(), "order must be preserved");
        assertTrue(port.getX() < number.getX());
        assertTrue(port.getX() >= host.getX() + host.getWidth(),
                "components must not overlap");
    }

    @Test
    void explanatoryTextWrapsAndCarriesNoMarkup() {
        // HTML in a JLabel showed up as literal markup under Burp's theme, so
        // these notes are plain text in a wrapping area instead.
        JTextArea note = SettingsDialog.note("Optional. Raises the API rate limit.\nStored in clear text.", 2);

        assertFalse(note.getText().contains("<"), "no markup may leak into the visible text");
        assertTrue(note.getLineWrap());
        assertTrue(note.getWrapStyleWord());
        assertFalse(note.isEditable());
        assertEquals(2, note.getRows());
    }
}
