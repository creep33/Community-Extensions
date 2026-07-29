package com.creep33.burpcem.ui;

import com.creep33.burpcem.core.ExtensionManager;
import com.creep33.burpcem.github.AssetSelector;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.install.InstallRequest;
import com.creep33.burpcem.install.ResolvedTarget;
import com.creep33.burpcem.model.AssetInfo;
import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.model.ReleaseInfo;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.model.SourceType;
import com.creep33.burpcem.util.Json;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.List;
import java.util.Optional;

/**
 * Collects a repository reference and resolves it to a concrete file to
 * install. Nothing is downloaded from this dialog: it produces a request, and
 * the caller asks for confirmation before acting on it.
 */
final class AddRepoDialog extends JDialog {

    /** What the user settled on. */
    static final class Result {
        private final InstallRequest request;
        private final ResolvedTarget target;

        Result(InstallRequest request, ResolvedTarget target) {
            this.request = request;
            this.target = target;
        }

        InstallRequest request() {
            return request;
        }

        ResolvedTarget target() {
            return target;
        }
    }

    private final ExtensionManager manager;

    private final JTextField repoField = new JTextField(32);
    private final JButton lookupButton = new JButton("Look up");

    /**
     * A text area rather than a label: GitHub's rate-limit message is a couple
     * of sentences long, and a JLabel truncates it with an ellipsis and stretches
     * the dialog instead of wrapping.
     */
    private final JTextArea statusLabel = new JTextArea(2, 52);

    private final JRadioButton releaseMode = new JRadioButton("Release asset (.jar)", true);
    private final JRadioButton fileMode = new JRadioButton("File in the repository (.py / .rb / .jar)");

    private final JComboBox<ReleaseInfo> releaseCombo = new JComboBox<>();
    private final JComboBox<AssetInfo> assetCombo = new JComboBox<>();
    private final JTextField patternField = new JTextField(28);
    private final JCheckBox prereleaseCheck = new JCheckBox("Track prereleases");

    private final JTextField branchField = new JTextField(16);
    private final JComboBox<String> fileCombo = new JComboBox<>();
    private final JButton listFilesButton = new JButton("List files");

    private final JTextField nameField = new JTextField(24);
    private final JCheckBox autoUpdateCheck =
            new JCheckBox("Install updates for this extension without asking (off by default)");

    private final JButton addButton = new JButton("Continue");

    private RepoRef repo;
    private Result result;

    private AddRepoDialog(Window owner, ExtensionManager manager) {
        super(owner, "Add extension from GitHub", ModalityType.APPLICATION_MODAL);
        this.manager = manager;
        buildUi();
        pack();
        setLocationRelativeTo(owner);
    }

    static Optional<Result> show(Component parent, ExtensionManager manager) {
        Window owner = parent == null ? null : javax.swing.SwingUtilities.getWindowAncestor(parent);
        AddRepoDialog dialog = new AddRepoDialog(owner, manager);
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.result);
    }

    // ---------------------------------------------------------------- layout

    private void buildUi() {
        JPanel content = new JPanel(new GridBagLayout());
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        int row = 0;

        gbc.gridx = 0;
        gbc.gridy = row;
        content.add(new JLabel("Repository:"), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        content.add(repoField, gbc);
        gbc.gridx = 2;
        gbc.weightx = 0;
        content.add(lookupButton, gbc);
        row++;

        gbc.gridx = 1;
        gbc.gridy = row++;
        content.add(new JLabel("owner/repo, or a full github.com URL"), gbc);

        gbc.gridx = 0;
        gbc.gridy = row++;
        gbc.gridwidth = 3;
        statusLabel.setEditable(false);
        statusLabel.setFocusable(false);
        statusLabel.setOpaque(false);
        statusLabel.setLineWrap(true);
        statusLabel.setWrapStyleWord(true);
        statusLabel.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        content.add(statusLabel, gbc);
        gbc.gridwidth = 1;

        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(releaseMode);
        modeGroup.add(fileMode);
        gbc.gridx = 0;
        gbc.gridy = row++;
        gbc.gridwidth = 3;
        content.add(releaseMode, gbc);

        gbc.gridy = row++;
        content.add(indented(labelled("Release:", releaseCombo)), gbc);
        gbc.gridy = row++;
        content.add(indented(labelled("Asset:", assetCombo)), gbc);
        gbc.gridy = row++;
        content.add(indented(labelled("Match future assets with:", patternField)), gbc);
        gbc.gridy = row++;
        content.add(indented(prereleaseCheck), gbc);

        gbc.gridy = row++;
        content.add(fileMode, gbc);
        gbc.gridy = row++;
        JPanel branchRow = new JPanel();
        branchRow.setLayout(new BoxLayout(branchRow, BoxLayout.X_AXIS));
        branchRow.add(new JLabel("Branch:"));
        branchRow.add(Box.createHorizontalStrut(6));
        branchRow.add(branchField);
        branchRow.add(Box.createHorizontalStrut(6));
        branchRow.add(listFilesButton);
        branchRow.add(Box.createHorizontalGlue());
        content.add(indented(branchRow), gbc);
        gbc.gridy = row++;
        content.add(indented(labelled("File:", fileCombo)), gbc);

        gbc.gridy = row++;
        content.add(new JLabel(" "), gbc);
        gbc.gridy = row++;
        content.add(labelled("Display name:", nameField), gbc);
        gbc.gridy = row++;
        content.add(autoUpdateCheck, gbc);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(event -> dispose());
        addButton.setEnabled(false);
        buttons.add(cancel);
        buttons.add(addButton);

        setLayout(new BorderLayout());
        add(content, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);

        releaseCombo.setPrototypeDisplayValue(null);
        assetCombo.setPreferredSize(new Dimension(320, assetCombo.getPreferredSize().height));
        fileCombo.setPreferredSize(new Dimension(320, fileCombo.getPreferredSize().height));

        lookupButton.addActionListener(event -> lookup());
        repoField.addActionListener(event -> lookup());
        releaseCombo.addActionListener(event -> onReleaseSelected());
        assetCombo.addActionListener(event -> onAssetSelected());
        releaseMode.addActionListener(event -> refreshModeState());
        fileMode.addActionListener(event -> refreshModeState());
        listFilesButton.addActionListener(event -> listFiles());
        addButton.addActionListener(event -> buildResult());

        setModeEnabled(false);
    }

    /**
     * A label and its field, left to right with no leading gap.
     *
     * <p>{@code FlowLayout} indents its first component by one {@code hgap},
     * which pushes rows out of line with each other. {@code BoxLayout} does not.</p>
     */
    private static JPanel labelled(String label, Component field) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        panel.add(new JLabel(label));
        panel.add(Box.createHorizontalStrut(6));
        panel.add(field);
        panel.add(Box.createHorizontalGlue());
        return panel;
    }

    private static JPanel indented(Component component) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(Box.createHorizontalStrut(24), BorderLayout.WEST);
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    // ---------------------------------------------------------------- actions

    private void lookup() {
        String raw = repoField.getText();
        RepoRef parsed;
        try {
            parsed = RepoRef.parse(raw);
        } catch (IllegalArgumentException e) {
            statusLabel.setText(e.getMessage());
            return;
        }
        this.repo = parsed;
        statusLabel.setText("Looking up " + parsed.slug());
        setControlsEnabled(false);

        manager.submit(() -> {
            try {
                String defaultBranch = Json.optString(manager.github().repository(parsed), "default_branch", "main");
                List<ReleaseInfo> releases = manager.github().listReleases(parsed, 30).stream()
                        .filter(release -> !release.draft())
                        .toList();
                Ui.onEdt(() -> {
                    nameField.setText(parsed.repo());
                    branchField.setText(defaultBranch);
                    releaseCombo.setModel(new DefaultComboBoxModel<>(releases.toArray(new ReleaseInfo[0])));
                    boolean hasReleases = !releases.isEmpty();
                    releaseMode.setEnabled(hasReleases);
                    if (!hasReleases) {
                        fileMode.setSelected(true);
                        statusLabel.setText(parsed.slug()
                                + " has no releases. Pick a file from the repository instead.");
                    } else {
                        releaseMode.setSelected(true);
                        statusLabel.setText("Found " + releases.size() + " release(s). "
                                + manager.github().lastRateLimit());
                    }
                    setModeEnabled(true);
                    setControlsEnabled(true);
                    onReleaseSelected();
                    refreshModeState();
                });
            } catch (GitHubException e) {
                Ui.onEdt(() -> {
                    statusLabel.setText(e.getMessage());
                    setControlsEnabled(true);
                    reportIfRateLimited(e, "Could not look up " + parsed.slug() + ".");
                });
            }
        });
    }

    /**
     * A status line is easy to miss, and "0 calls left" on its own does not say
     * whether the lookup happened. When nothing could be done, say so plainly.
     */
    private void reportIfRateLimited(GitHubException error, String whatFailed) {
        if (error.isRateLimited()) {
            Ui.error(this, "GitHub rate limit reached",
                    error.rateLimit().blockedMessage(whatFailed));
        }
    }

    private void onReleaseSelected() {
        ReleaseInfo release = (ReleaseInfo) releaseCombo.getSelectedItem();
        if (release == null) {
            assetCombo.setModel(new DefaultComboBoxModel<>());
            return;
        }
        List<AssetInfo> candidates = AssetSelector.candidates(release);
        assetCombo.setModel(new DefaultComboBoxModel<>(candidates.toArray(new AssetInfo[0])));
        if (candidates.isEmpty()) {
            statusLabel.setText("Release " + release.tagName()
                    + " has no .jar asset. Use the repository file option if this is a script extension.");
            patternField.setText("");
        } else {
            assetCombo.setSelectedIndex(0);
            onAssetSelected();
        }
        updateAddButton();
    }

    private void onAssetSelected() {
        AssetInfo asset = (AssetInfo) assetCombo.getSelectedItem();
        if (asset == null) {
            patternField.setText("");
        } else {
            patternField.setText(AssetSelector.generalizeVersion(asset.name()));
        }
        updateAddButton();
    }

    private void listFiles() {
        if (repo == null) {
            return;
        }
        String branch = branchField.getText().trim();
        if (branch.isEmpty()) {
            statusLabel.setText("Enter a branch name first");
            return;
        }
        statusLabel.setText("Listing files on " + branch);
        setControlsEnabled(false);
        manager.submit(() -> {
            try {
                List<String> files = manager.github()
                        .listRepoFiles(repo, branch, List.of(".py", ".rb", ".jar"));
                Ui.onEdt(() -> {
                    fileCombo.setModel(new DefaultComboBoxModel<>(files.toArray(new String[0])));
                    statusLabel.setText(files.isEmpty()
                            ? "No .py, .rb or .jar files found on " + branch
                            : "Found " + files.size() + " candidate file(s)");
                    setControlsEnabled(true);
                    updateAddButton();
                });
            } catch (GitHubException e) {
                Ui.onEdt(() -> {
                    statusLabel.setText(e.getMessage());
                    setControlsEnabled(true);
                    reportIfRateLimited(e, "Could not list the files on " + branch + ".");
                });
            }
        });
    }

    private void buildResult() {
        if (repo == null) {
            return;
        }
        InstallRequest request;
        if (releaseMode.isSelected()) {
            AssetInfo asset = (AssetInfo) assetCombo.getSelectedItem();
            ReleaseInfo release = (ReleaseInfo) releaseCombo.getSelectedItem();
            if (asset == null || release == null) {
                statusLabel.setText("Select a release and an asset");
                return;
            }
            request = InstallRequest.builder(repo)
                    .sourceType(SourceType.RELEASE_ASSET)
                    .displayName(nameField.getText())
                    .assetPattern(blankToNull(patternField.getText()))
                    .includePrereleases(prereleaseCheck.isSelected())
                    .extensionType(ExtensionType.JAVA)
                    .autoUpdate(autoUpdateCheck.isSelected())
                    .build();
            ResolvedTarget target = new ResolvedTarget(release.tagName(), release.tagName(),
                    asset.downloadUrl(), asset.name(), ExtensionType.JAVA, release, asset.size());
            result = new Result(request, target);
            dispose();
            return;
        }

        String file = (String) fileCombo.getSelectedItem();
        if (file == null || file.isBlank()) {
            statusLabel.setText("Pick a file from the repository");
            return;
        }
        ExtensionType type;
        try {
            type = ExtensionType.fromFileName(file);
        } catch (IllegalArgumentException e) {
            statusLabel.setText(e.getMessage());
            return;
        }
        request = InstallRequest.builder(repo)
                .sourceType(SourceType.REPO_FILE)
                .displayName(nameField.getText())
                .branch(branchField.getText().trim())
                .filePath(file)
                .extensionType(type)
                .autoUpdate(autoUpdateCheck.isSelected())
                .build();

        // The exact commit is resolved on the worker thread, so the install is
        // pinned to a SHA rather than to a branch that may move.
        setControlsEnabled(false);
        statusLabel.setText("Resolving the current commit");
        InstallRequest pending = request;
        manager.submit(() -> {
            try {
                ResolvedTarget target = manager.resolver().resolve(pending);
                Ui.onEdt(() -> {
                    result = new Result(pending, target);
                    dispose();
                });
            } catch (GitHubException e) {
                Ui.onEdt(() -> {
                    statusLabel.setText(e.getMessage());
                    setControlsEnabled(true);
                    reportIfRateLimited(e, "Could not resolve the current commit, so nothing was installed.");
                });
            } catch (AssetSelector.AmbiguousAssetException e) {
                Ui.onEdt(() -> {
                    statusLabel.setText(e.getMessage());
                    setControlsEnabled(true);
                });
            }
        });
    }

    // ---------------------------------------------------------------- state

    private void refreshModeState() {
        boolean release = releaseMode.isSelected();
        releaseCombo.setEnabled(release);
        assetCombo.setEnabled(release);
        patternField.setEnabled(release);
        prereleaseCheck.setEnabled(release);
        branchField.setEnabled(!release);
        fileCombo.setEnabled(!release);
        listFilesButton.setEnabled(!release);
        updateAddButton();
    }

    private void setModeEnabled(boolean enabled) {
        releaseMode.setEnabled(enabled && releaseCombo.getItemCount() > 0);
        fileMode.setEnabled(enabled);
        nameField.setEnabled(enabled);
        autoUpdateCheck.setEnabled(enabled);
        if (enabled) {
            refreshModeState();
        } else {
            releaseCombo.setEnabled(false);
            assetCombo.setEnabled(false);
            patternField.setEnabled(false);
            prereleaseCheck.setEnabled(false);
            branchField.setEnabled(false);
            fileCombo.setEnabled(false);
            listFilesButton.setEnabled(false);
        }
    }

    private void setControlsEnabled(boolean enabled) {
        lookupButton.setEnabled(enabled);
        repoField.setEnabled(enabled);
        addButton.setEnabled(enabled && canAdd());
        listFilesButton.setEnabled(enabled && fileMode.isSelected());
    }

    private void updateAddButton() {
        addButton.setEnabled(canAdd());
    }

    private boolean canAdd() {
        if (repo == null) {
            return false;
        }
        if (releaseMode.isSelected()) {
            return assetCombo.getSelectedItem() != null;
        }
        Object file = fileCombo.getSelectedItem();
        return file != null && !file.toString().isBlank();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
