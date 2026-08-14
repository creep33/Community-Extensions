package com.creep33.burpcem.ui;

import com.creep33.burpcem.store.FilePreferenceStore;
import com.creep33.burpcem.store.Settings;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Settings for the manager itself. */
final class SettingsDialog extends JDialog {

    private final Settings settings;

    private final JTextField installDirField = new JTextField(32);
    private final JPasswordField tokenField = new JPasswordField(32);
    private final JCheckBox checkOnStartup = new JCheckBox("Check for updates when Burp starts");
    private final JCheckBox selfManage =
            new JCheckBox("Let this extension install and update itself from its own releases");
    private final JCheckBox includePrereleases = new JCheckBox("Consider prereleases for new installs");
    private final JSpinner maxDownload = new JSpinner(new SpinnerNumberModel(200, 1, 4096, 10));
    private final JSpinner retained = new JSpinner(new SpinnerNumberModel(3, 1, 20, 1));
    private final JTextField proxyHost = new JTextField(18);
    private final JTextField proxyPort = new JTextField(6);

    private boolean saved;

    private SettingsDialog(Window owner, Settings settings) {
        super(owner, "Community Extensions settings", ModalityType.APPLICATION_MODAL);
        this.settings = settings;
        buildUi();
        load();
        pack();
        setLocationRelativeTo(owner);
    }

    /** @return true when the user saved changes */
    static boolean show(Component parent, Settings settings) {
        Window owner = parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent);
        SettingsDialog dialog = new SettingsDialog(owner, settings);
        dialog.setVisible(true);
        return dialog.saved;
    }

    private void buildUi() {
        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;

        JButton browse = new JButton("Browse");
        browse.addActionListener(event -> chooseDirectory());
        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("Install directory:"), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        content.add(installDirField, gbc);
        gbc.gridx = 2;
        gbc.weightx = 0;
        content.add(browse, gbc);
        row++;

        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        content.add(note("Changing this takes effect the next time the extension loads.", 1), gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("GitHub token:"), gbc);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        content.add(tokenField, gbc);
        gbc.gridwidth = 1;
        row++;

        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        // Plain text on purpose: HTML in a JLabel renders inconsistently across
        // look-and-feels, and showed up as literal markup under Burp's theme.
        content.add(note("Optional. Raises the API rate limit from 60 to 5000 requests an hour,"
                + " and allows private repositories.\n"
                + "Stored in CLEAR TEXT in " + FilePreferenceStore.defaultFile() + "."
                + " Use a fine-grained, read-only token.", 3), gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 1;
        gbc.gridy = row++;
        gbc.gridwidth = 2;
        content.add(checkOnStartup, gbc);
        gbc.gridx = 1;
        gbc.gridy = row++;
        content.add(includePrereleases, gbc);
        gbc.gridx = 1;
        gbc.gridy = row++;
        content.add(selfManage, gbc);
        gbc.gridx = 1;
        gbc.gridy = row++;
        content.add(note("On first load it installs itself from creep33/Community-Extensions and drops"
                + " the entry you added by hand, so later releases arrive as ordinary updates.\n"
                + "Nothing else is touched, and the jar you added is left on disk.", 2), gbc);
        gbc.gridwidth = 1;

        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("Maximum download size (MB):"), gbc);
        gbc.gridx = 1;
        content.add(maxDownload, gbc);
        row++;

        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("Versions kept for rollback:"), gbc);
        gbc.gridx = 1;
        content.add(retained, gbc);
        row++;

        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("Outbound proxy (optional):"), gbc);
        gbc.gridx = 1;
        content.add(inlineRow(proxyHost, new JLabel("port"), proxyPort), gbc);
        row++;

        JButton save = new JButton("Save");
        save.addActionListener(event -> save());
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(event -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(save);

        setLayout(new BorderLayout());
        add(content, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
    }

    /**
     * Lays components out left to right with no leading gap.
     *
     * <p>{@code FlowLayout} indents its first component by one {@code hgap},
     * which is enough to push a field out of line with the ones above it.
     * {@code BoxLayout} does not.</p>
     */
    static JPanel inlineRow(Component... components) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        for (int i = 0; i < components.length; i++) {
            if (i > 0) {
                panel.add(Box.createHorizontalStrut(6));
            }
            panel.add(components[i]);
        }
        panel.add(Box.createHorizontalGlue());
        return panel;
    }

    /** Wrapping explanatory text that keeps the dialog a sensible shape. */
    static JTextArea note(String text, int rows) {
        JTextArea area = new JTextArea(text, rows, 52);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(null);
        area.setFont(UiFonts.smaller(area.getFont()));
        return area;
    }

    private void load() {
        installDirField.setText(settings.installRoot().toString());
        tokenField.setText(settings.githubToken());
        checkOnStartup.setSelected(settings.checkOnStartup());
        includePrereleases.setSelected(settings.includePrereleases());
        selfManage.setSelected(settings.selfManage());
        maxDownload.setValue(settings.maxDownloadMb());
        retained.setValue(settings.retainedVersions());
        proxyHost.setText(settings.proxyHost());
        proxyPort.setText(settings.proxyPort() > 0 ? Integer.toString(settings.proxyPort()) : "");
    }

    private void chooseDirectory() {
        JFileChooser chooser = new JFileChooser(installDirField.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            installDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void save() {
        String dir = installDirField.getText().trim();
        if (!dir.isEmpty()) {
            try {
                Path path = Paths.get(dir);
                settings.setInstallRoot(path);
            } catch (RuntimeException e) {
                Ui.error(this, "Invalid path", "That install directory is not a usable path: " + e.getMessage());
                return;
            }
        }
        settings.setGithubToken(new String(tokenField.getPassword()));
        settings.setCheckOnStartup(checkOnStartup.isSelected());
        settings.setIncludePrereleases(includePrereleases.isSelected());
        settings.setSelfManage(selfManage.isSelected());
        settings.setMaxDownloadMb((Integer) maxDownload.getValue());
        settings.setRetainedVersions((Integer) retained.getValue());

        String host = proxyHost.getText().trim();
        int port = 0;
        String rawPort = proxyPort.getText().trim();
        if (!rawPort.isEmpty()) {
            try {
                port = Integer.parseInt(rawPort);
            } catch (NumberFormatException e) {
                Ui.error(this, "Invalid port", "The proxy port must be a number between 1 and 65535.");
                return;
            }
        }
        settings.setProxy(host, port);

        saved = true;
        dispose();
    }
}
