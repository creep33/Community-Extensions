package com.creep33.burpcem.ui;

import com.creep33.burpcem.burp.BurpExtensionRegistry;
import com.creep33.burpcem.burp.InterpreterCheck;
import com.creep33.burpcem.core.ExtensionManager;
import com.creep33.burpcem.github.AssetSelector;
import com.creep33.burpcem.github.GitHubException;
import com.creep33.burpcem.install.FileLockedException;
import com.creep33.burpcem.install.InstallOutcome;
import com.creep33.burpcem.install.InstallRequest;
import com.creep33.burpcem.install.Installer;
import com.creep33.burpcem.install.ResolvedTarget;
import com.creep33.burpcem.install.Sha256;
import com.creep33.burpcem.install.UninstallOutcome;
import com.creep33.burpcem.install.UpdateChecker;
import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.SourceType;
import com.creep33.burpcem.model.UpdateStatus;
import com.creep33.burpcem.util.BuildInfo;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JToolBar;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.util.List;
import java.util.Optional;

/** The "Community Extensions" suite tab. */
public final class ManagerTab extends JPanel implements ExtensionManager.ChangeListener {

    private static final int MAX_LOG_LINES = 500;

    private final ExtensionManager manager;
    private final ExtensionsTableModel tableModel;
    private final JTable table;
    private final JTextArea detailArea = new JTextArea();
    private final JTextArea logArea = new JTextArea();
    private final JLabel banner = new JLabel(" ");

    /**
     * A wrapping text area rather than a label: these messages run to a couple
     * of sentences, and a JLabel would either truncate them or force the tab
     * wider. Plain text, too — HTML markup rendered literally under Burp's theme.
     */
    private final JTextArea warningBanner = new JTextArea(1, 80);

    private final JButton addButton = new JButton("Add from GitHub");
    private final JButton checkButton = new JButton("Check for updates");
    private final JButton updateButton = new JButton("Update selected");
    private final JButton updateAllButton = new JButton("Update all");
    private final JButton rollbackButton = new JButton("Roll back");
    private final JButton reinstallButton = new JButton("Reinstall");
    private final JButton uninstallButton = new JButton("Uninstall");
    private final JButton registerButton = new JButton("Register with Burp");
    private final JButton openRepoButton = new JButton("Open repository");
    private final JButton settingsButton = new JButton("Settings");

    public ManagerTab(ExtensionManager manager) {
        this.manager = manager;
        this.tableModel = new ExtensionsTableModel(manager);
        this.table = new JTable(tableModel);

        setLayout(new BorderLayout());
        add(buildToolbar(), BorderLayout.NORTH);
        add(buildBody(), BorderLayout.CENTER);

        manager.addChangeListener(this);
        onChanged();
    }

    // ---------------------------------------------------------------- layout

    private JComponent buildToolbar() {
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.add(addButton);
        toolbar.addSeparator();
        toolbar.add(checkButton);
        toolbar.add(updateButton);
        toolbar.add(updateAllButton);
        toolbar.addSeparator();
        toolbar.add(rollbackButton);
        toolbar.add(reinstallButton);
        toolbar.add(uninstallButton);
        toolbar.addSeparator();
        toolbar.add(registerButton);
        toolbar.add(openRepoButton);
        toolbar.add(settingsButton);

        addButton.addActionListener(event -> addExtension());
        checkButton.addActionListener(event -> checkForUpdates());
        updateButton.addActionListener(event -> updateSelected());
        updateAllButton.addActionListener(event -> updateAll());
        rollbackButton.addActionListener(event -> rollbackSelected());
        reinstallButton.addActionListener(event -> reinstallSelected());
        uninstallButton.addActionListener(event -> uninstallSelected());
        registerButton.addActionListener(event -> registerMissing());
        openRepoButton.addActionListener(event -> openSelectedRepo());
        settingsButton.addActionListener(event -> openSettings());

        banner.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
        warningBanner.setBorder(BorderFactory.createEmptyBorder(0, 8, 4, 8));
        warningBanner.setEditable(false);
        warningBanner.setFocusable(false);
        warningBanner.setOpaque(false);
        warningBanner.setLineWrap(true);
        warningBanner.setWrapStyleWord(true);

        JPanel banners = new JPanel(new BorderLayout());
        banners.add(banner, BorderLayout.NORTH);
        banners.add(warningBanner, BorderLayout.SOUTH);

        JPanel north = new JPanel(new BorderLayout());
        north.add(toolbar, BorderLayout.CENTER);
        north.add(banners, BorderLayout.SOUTH);
        return north;
    }

    private JComponent buildBody() {
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setAutoCreateRowSorter(true);
        GridLineRenderer.install(table);
        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showDetail();
            }
        });

        detailArea.setEditable(false);
        detailArea.setLineWrap(true);
        detailArea.setWrapStyleWord(true);
        detailArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

        JTabbedPane bottom = new JTabbedPane();
        bottom.addTab("Details", new JScrollPane(detailArea));
        bottom.addTab("Activity log", new JScrollPane(logArea));
        bottom.addTab("About", new JScrollPane(aboutArea()));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), bottom);
        split.setResizeWeight(0.6);
        split.setPreferredSize(new Dimension(900, 600));
        return split;
    }

    private JTextArea aboutArea() {
        JTextArea about = new JTextArea(
                "Community Extensions Manager " + BuildInfo.version() + "\n\n"
                        + "Installs and updates Burp extensions straight from GitHub repositories, for the ones "
                        + "that are not in the BApp Store.\n\n"
                        + "Read this before you install anything:\n\n"
                        + "  * Every extension you install runs inside Burp's JVM with no sandbox. It can read your "
                        + "proxy history — including credentials, tokens and cookies you have intercepted — read and "
                        + "write your files, and make network connections.\n"
                        + "  * Installing from an arbitrary repository means running third-party code with your "
                        + "privileges. This tool makes that convenient; it does not make it safe.\n"
                        + "  * Nothing is installed or updated without you confirming it. Updates found on startup "
                        + "are only reported.\n"
                        + "  * Downloads are restricted to GitHub hosts over HTTPS, and every redirect is checked.\n"
                        + "  * The SHA-256 of each installed file is recorded and re-verified on startup.\n\n"
                        + "How it talks to Burp, and why it is careful about it:\n\n"
                        + "  Burp offers no API to load an extension. The only route is importing a configuration "
                        + "fragment, which replaces the whole extension list with whatever it is given, and makes "
                        + "Burp reload every extension — this one included. An automatic import therefore "
                        + "re-triggers itself. Early builds got this wrong twice: one grew a user's extension list "
                        + "from 5 entries to 648, another cut it down to 1.\n\n"
                        + "  So: the list is only ever written to when you ask for it. Entries you added yourself "
                        + "are copied through field for field, never rebuilt. After every change the result is "
                        + "read back and compared against what was asked for, and if it does not match, the "
                        + "previous list is restored and further changes are blocked. A cooldown and a rate "
                        + "ceiling sit in front of all of it.\n\n"
                        + "  Each extension is installed at a fixed path, so updates and rollbacks swap the file "
                        + "without touching Burp's list at all. Uninstalling removes the entry from Burp first and "
                        + "only deletes the files once that has worked — if the list cannot be updated, nothing is "
                        + "deleted and the extension stays installed.\n\n"
                        + "Install directory: " + manager.paths().root());
        about.setEditable(false);
        about.setLineWrap(true);
        about.setWrapStyleWord(true);
        about.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        return about;
    }

    // ---------------------------------------------------------------- refresh

    @Override
    public void onChanged() {
        Ui.onEdt(() -> {
            List<InstalledExtension> rows = manager.snapshot();
            tableModel.setRows(rows);
            long updates = rows.stream().filter(e -> e.status() == UpdateStatus.UPDATE_AVAILABLE).count();
            long broken = rows.stream().filter(e -> e.status() == UpdateStatus.BROKEN).count();
            long tampered = rows.stream().filter(e -> e.status() == UpdateStatus.ASSET_CHANGED).count();

            StringBuilder text = new StringBuilder();
            text.append(rows.size()).append(" managed extension(s).");
            if (updates > 0) {
                text.append("  ").append(updates).append(" update(s) available — nothing installed automatically.");
            }
            if (broken > 0) {
                text.append("  ").append(broken).append(" broken (file missing or hash mismatch).");
            }
            if (tampered > 0) {
                text.append("  ").append(tampered).append(" with a changed asset under an unchanged tag.");
            }
            banner.setText(text.toString());
            warningBanner.setText(warningText());
            updateButtonState();
        });
    }

    private String warningText() {
        List<String> duplicates = manager.duplicates();
        if (!duplicates.isEmpty()) {
            return "Burp lists " + duplicates.size() + " managed extension(s) more than once. "
                    + "Remove the duplicates under Settings > Extensions.";
        }
        if (manager.importGuard().isTripped()) {
            return "Changes to Burp's extension list are blocked: "
                    + manager.importGuard().trippedReason() + " Use Register with Burp to clear it.";
        }
        List<String> unregistered = manager.unregistered();
        if (!unregistered.isEmpty()) {
            return "Installed but not listed in Burp: " + String.join(", ", unregistered)
                    + " - use Register with Burp.";
        }
        return " ";
    }

    /**
     * Re-applies the cell separators.
     *
     * <p>Burp's {@code applyThemeToComponent} runs after this tab is built and
     * swaps in its own renderers and colours, so the separators have to be put
     * back afterwards or they are lost.</p>
     */
    public void applyThemeTweaks() {
        Ui.onEdt(() -> GridLineRenderer.install(table));
    }

    /** Appends a line to the activity log. Safe to call from any thread. */
    public void appendLog(String line) {
        Ui.onEdt(() -> {
            logArea.append(line + System.lineSeparator());
            int lines = logArea.getLineCount();
            if (lines > MAX_LOG_LINES) {
                try {
                    int cut = logArea.getLineEndOffset(lines - MAX_LOG_LINES);
                    logArea.replaceRange("", 0, cut);
                } catch (javax.swing.text.BadLocationException ignored) {
                    // Trimming is cosmetic; keep the log as-is if the offset moved.
                }
            }
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void updateButtonState() {
        List<InstalledExtension> selected = selectedExtensions();
        boolean one = selected.size() == 1;
        boolean any = !selected.isEmpty();
        updateButton.setEnabled(any);
        rollbackButton.setEnabled(one);
        reinstallButton.setEnabled(one);
        uninstallButton.setEnabled(any);
        openRepoButton.setEnabled(one);
        updateAllButton.setEnabled(manager.snapshot().stream()
                .anyMatch(e -> e.status() == UpdateStatus.UPDATE_AVAILABLE));
        registerButton.setEnabled(!manager.unregistered().isEmpty() || manager.importGuard().isTripped());
    }

    private void showDetail() {
        updateButtonState();
        List<InstalledExtension> selected = selectedExtensions();
        if (selected.size() != 1) {
            detailArea.setText("");
            return;
        }
        InstalledExtension extension = selected.get(0);
        StringBuilder text = new StringBuilder();
        text.append(extension.displayName()).append('\n');
        text.append("Repository:   ").append(extension.repoRef().htmlUrl()).append('\n');
        text.append("Source:       ").append(extension.sourceType() == SourceType.RELEASE_ASSET
                ? "release asset" + (extension.assetPattern() == null ? "" : " matching " + extension.assetPattern())
                : "file " + extension.repoFilePath() + " on branch " + extension.trackedBranch()).append('\n');
        text.append("Type:         ").append(extension.extensionType().burpValue()).append('\n');
        text.append("Installed:    ").append(extension.installedVersion())
                .append(" (ref ").append(extension.installedRef()).append(")\n");
        text.append("Latest known: ").append(extension.latestKnownVersion()).append('\n');
        text.append("SHA-256:      ").append(Sha256.forDisplay(extension.sha256())).append('\n');
        text.append("Burp loads:   ").append(extension.installedPath()).append('\n');
        text.append("Installed at: ").append(extension.installedAt()).append('\n');
        text.append("Last checked: ").append(extension.lastCheckedAt()).append('\n');
        text.append("Status:       ").append(extension.status().label()).append('\n');
        if (extension.statusDetail() != null) {
            text.append('\n').append(extension.statusDetail()).append('\n');
        }
        List<String> archived = manager.installer().availableVersions(extension.id());
        if (!archived.isEmpty()) {
            text.append("\nArchived versions available for rollback: ")
                    .append(String.join(", ", archived)).append('\n');
        }
        detailArea.setText(text.toString());
        detailArea.setCaretPosition(0);
    }

    private List<InstalledExtension> selectedExtensions() {
        int[] viewRows = table.getSelectedRows();
        return java.util.Arrays.stream(viewRows)
                .map(table::convertRowIndexToModel)
                .mapToObj(tableModel::rowAt)
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    // ---------------------------------------------------------------- actions

    private void addExtension() {
        Optional<AddRepoDialog.Result> choice = AddRepoDialog.show(this, manager);
        if (choice.isEmpty()) {
            return;
        }
        InstallRequest request = choice.get().request();
        ResolvedTarget target = choice.get().target();

        if (manager.snapshot().stream().anyMatch(e -> e.id().equals(request.repo().id()))) {
            Ui.error(this, "Already installed",
                    request.repo().slug() + " is already managed. Use Update or Uninstall instead.");
            return;
        }

        String interpreterWarning = "";
        if (target.type().needsInterpreter() && !manager.interpreterCheck().isConfigured(target.type())) {
            interpreterWarning = "\n\nWARNING: " + InterpreterCheck.warningFor(target.type());
        }

        String what = target.isArchive()
                ? "  Contents:    the whole repository at this commit\n"
                + "  Entry point: " + target.archiveEntryPath() + "\n"
                : "  File:        " + target.fileName() + "\n"
                + "  Size:        " + (target.expectedSize() > 0 ? target.expectedSize() + " bytes" : "unknown")
                + "\n";

        String archiveNote = target.isArchive()
                ? "\n\nThis is a script extension, so the whole repository is installed: its entry point "
                + "imports modules from alongside it and would fail on its own."
                : "";

        String message = "About to download and install:\n\n"
                + "  Repository:  " + request.repo().slug() + "\n"
                + "  Version:     " + target.version() + "\n"
                + what
                + "  Download:    " + target.downloadUrl() + "\n\n"
                + "This extension will run inside Burp with full access to your proxy history, your files and the "
                + "network. Only continue if you trust this repository and its maintainers."
                + archiveNote
                + "\n\nBurp's extension list will gain one entry. Adding it makes Burp reload its extensions."
                + interpreterWarning
                + "\n\nInstall it?";

        if (!Ui.confirm(this, "Confirm install", message)) {
            return;
        }

        setBusy(true);
        manager.submit(() -> {
            try {
                InstallOutcome outcome = manager.install(request, target, null);
                Ui.onEdt(() -> {
                    setBusy(false);
                    // A download that Burp was never told about is a half-done
                    // job; say so in a dialog the user cannot read as success.
                    if (registrationFellShort(outcome)) {
                        Ui.error(this, "Installed, but not added to Burp", installedMessage(outcome));
                    } else if (!outcome.warnings().isEmpty()) {
                        // The files are in place but the extension probably will
                        // not load; a plain "Installed" would be misleading.
                        Ui.error(this, "Installed, but probably will not work", installedMessage(outcome));
                    } else {
                        Ui.info(this, "Installed", installedMessage(outcome));
                    }
                });
            } catch (Exception e) {
                reportFailure("Install failed", request.repo().slug(), e);
            }
        });
    }

    private void checkForUpdates() {
        setBusy(true);
        manager.submit(() -> {
            List<UpdateChecker.Result> results = manager.checkForUpdates();
            long updates = results.stream().filter(UpdateChecker.Result::hasUpdate).count();
            List<String> skipped = UpdateChecker.rateLimited(results);
            Ui.onEdt(() -> {
                setBusy(false);
                if (!skipped.isEmpty()) {
                    // "No updates found" would be a lie: these were never checked.
                    Ui.error(this, "Update check incomplete",
                            manager.github().lastRateLimit().blockedMessage(
                                    skipped.size() + " of " + results.size()
                                            + " extension(s) could not be checked:\n\n  "
                                            + String.join("\n  ", skipped))
                                    + "\n\nWhether these have updates is unknown — they are marked \""
                                    + UpdateStatus.RATE_LIMITED.label() + "\" in the table.");
                } else if (updates == 0) {
                    Ui.info(this, "Update check",
                            "No updates found.\n\n" + manager.github().lastRateLimit());
                }
            });
        });
    }

    private void updateSelected() {
        List<InstalledExtension> selected = selectedExtensions();
        if (!selected.isEmpty()) {
            updateEach(selected);
        }
    }

    private void updateAll() {
        List<InstalledExtension> updatable = manager.snapshot().stream()
                .filter(e -> e.status() == UpdateStatus.UPDATE_AVAILABLE)
                .toList();
        if (updatable.isEmpty()) {
            Ui.info(this, "Update all", "Nothing is marked as having an update. Run a check first.");
            return;
        }
        updateEach(updatable);
    }

    /** Confirms and installs one extension at a time, so each is an explicit decision. */
    private void updateEach(List<InstalledExtension> extensions) {
        setBusy(true);
        manager.submit(() -> {
            List<String> notAttempted = new java.util.ArrayList<>();
            boolean rateLimited = false;

            for (InstalledExtension extension : extensions) {
                if (rateLimited) {
                    notAttempted.add(extension.displayName());
                    continue;
                }
                ResolvedTarget target;
                try {
                    target = manager.resolver().resolveLatest(extension);
                } catch (GitHubException e) {
                    if (e.isRateLimited()) {
                        // Every further call would fail the same way; stop and
                        // report once rather than one dialog per extension.
                        rateLimited = true;
                        notAttempted.add(extension.displayName());
                        continue;
                    }
                    Ui.onEdt(() -> Ui.error(this, "Update failed",
                            extension.displayName() + ": " + e.getMessage()));
                    continue;
                } catch (AssetSelector.AmbiguousAssetException e) {
                    Ui.onEdt(() -> Ui.error(this, "Update failed",
                            extension.displayName() + ": " + e.getMessage()));
                    continue;
                }

                if (target.version() != null && target.version().equals(extension.installedVersion())) {
                    continue;
                }

                String message = "Update " + extension.displayName() + "?\n\n"
                        + "  Repository:  " + extension.repoRef().slug() + "\n"
                        + "  Installed:   " + extension.installedVersion() + "\n"
                        + "  New version: " + target.version() + "\n"
                        + "  File:        " + target.fileName() + "\n"
                        + "  Download:    " + target.downloadUrl() + "\n\n"
                        + "The new code runs with the same privileges as the version you already trust. "
                        + "Review the release before you continue if the project changed hands.\n\n"
                        + "Burp's extension list is not touched by an update — the file is replaced in place. "
                        + "Burp will keep running the old code until you reload the extension or restart.";

                boolean[] approved = new boolean[1];
                runOnEdtAndWait(() -> approved[0] = Ui.confirm(this, "Confirm update", message));
                if (!approved[0]) {
                    continue;
                }
                try {
                    InstallOutcome outcome = manager.update(extension, target, null);
                    Ui.onEdt(() -> Ui.info(this, "Updated", installedMessage(outcome)));
                } catch (Exception e) {
                    reportFailure("Update failed", extension.displayName(), e);
                }
            }

            List<String> blocked = List.copyOf(notAttempted);
            Ui.onEdt(() -> {
                setBusy(false);
                if (!blocked.isEmpty()) {
                    Ui.error(this, "Not updated",
                            manager.github().lastRateLimit().blockedMessage(
                                    blocked.size() + " extension(s) were not updated:\n\n  "
                                            + String.join("\n  ", blocked))
                                    + "\n\nNothing was downloaded or changed for them.");
                }
            });
        });
    }

    private void reinstallSelected() {
        List<InstalledExtension> selected = selectedExtensions();
        if (selected.size() != 1) {
            return;
        }
        InstalledExtension extension = selected.get(0);
        if (!Ui.confirm(this, "Reinstall",
                "Download " + extension.displayName() + " " + extension.installedVersion()
                        + " again and replace the file on disk?")) {
            return;
        }
        setBusy(true);
        manager.submit(() -> {
            try {
                ResolvedTarget target = extension.sourceType() == SourceType.RELEASE_ASSET
                        ? manager.resolver().resolveVersion(extension, extension.installedVersion())
                        : manager.resolver().resolveLatest(extension);
                InstallOutcome outcome = manager.update(extension, target, null);
                Ui.onEdt(() -> {
                    setBusy(false);
                    Ui.info(this, "Reinstalled", installedMessage(outcome));
                });
            } catch (Exception e) {
                reportFailure("Reinstall failed", extension.displayName(), e);
            }
        });
    }

    private void rollbackSelected() {
        List<InstalledExtension> selected = selectedExtensions();
        if (selected.size() != 1) {
            return;
        }
        InstalledExtension extension = selected.get(0);
        List<String> versions = manager.installer().availableVersions(extension.id()).stream()
                .filter(version -> !version.equals(extension.installedVersion()))
                .toList();
        if (versions.isEmpty()) {
            Ui.info(this, "Roll back", "No other version of " + extension.displayName() + " is kept on disk.");
            return;
        }
        Object choice = JOptionPane.showInputDialog(this,
                "Roll " + extension.displayName() + " back to:", "Roll back",
                JOptionPane.QUESTION_MESSAGE, null, versions.toArray(), versions.get(0));
        if (choice == null) {
            return;
        }
        setBusy(true);
        manager.submit(() -> {
            try {
                InstalledExtension result = manager.rollback(extension.id(), choice.toString());
                Ui.onEdt(() -> {
                    setBusy(false);
                    Ui.info(this, "Rolled back", result.displayName() + " is now at " + result.installedVersion()
                            + ".\n\nSHA-256: " + Sha256.forDisplay(result.sha256())
                            + "\n\nBurp's extension list was not touched. Reload the extension under "
                            + "Settings > Extensions, or restart Burp, for the change to take effect.");
                });
            } catch (Exception e) {
                reportFailure("Roll back failed", extension.displayName(), e);
            }
        });
    }

    private void uninstallSelected() {
        List<InstalledExtension> selected = selectedExtensions();
        if (selected.isEmpty()) {
            return;
        }
        String names = selected.stream().map(InstalledExtension::displayName)
                .reduce((a, b) -> a + ", " + b).orElse("");
        if (!Ui.confirm(this, "Uninstall",
                "Remove " + names + " from Burp's extension list and delete the downloaded files?\n\n"
                        + "Burp reloads its extensions when its list changes, so expect a brief pause.\n\n"
                        + "If the list cannot be updated, nothing is deleted and the extension stays "
                        + "installed. Extensions you added yourself are not affected.")) {
            return;
        }
        setBusy(true);
        manager.submit(() -> {
            StringBuilder report = new StringBuilder();
            boolean allDone = true;
            for (InstalledExtension extension : selected) {
                try {
                    UninstallOutcome outcome = manager.uninstall(extension.id());
                    allDone &= outcome.completed();
                    report.append(outcome.message()).append("\n\n");
                } catch (Exception e) {
                    allDone = false;
                    reportFailure("Uninstall failed", extension.displayName(), e);
                }
            }
            String text = report.toString().trim();
            boolean completed = allDone;
            Ui.onEdt(() -> {
                setBusy(false);
                if (text.isEmpty()) {
                    return;
                }
                if (completed) {
                    Ui.info(this, "Uninstalled", text);
                } else {
                    Ui.error(this, "Not uninstalled", text);
                }
            });
        });
    }

    private void registerMissing() {
        if (manager.importGuard().isTripped()) {
            if (!Ui.confirm(this, "Clear the block",
                    "Changes to Burp's extension list are currently blocked:\n\n"
                            + manager.importGuard().trippedReason() + "\n\n"
                            + "Before clearing this, open Settings > Extensions and check the list is what you "
                            + "expect — in particular that no extension appears more than once, and that "
                            + "nothing you added yourself has gone.\n\n"
                            + "Clear the block and carry on registering?")) {
                return;
            }
            manager.importGuard().reset();
            onChanged();
            // Fall through: clearing the block on its own achieves nothing the
            // user wanted, and making them press the same button twice reads
            // like it did not work.
        }

        List<String> missing = manager.unregistered();
        if (missing.isEmpty()) {
            Ui.info(this, "Register with Burp", "Burp already lists everything this manager installed.");
            return;
        }
        if (!Ui.confirm(this, "Register with Burp",
                "Add " + missing.size() + " entry/entries to Burp's extension list?\n\n  "
                        + String.join("\n  ", missing) + "\n\n"
                        + "Burp reloads its extensions when the list changes, so expect a brief pause.")) {
            return;
        }
        setBusy(true);
        manager.submit(() -> {
            try {
                BurpExtensionRegistry.Report report = manager.registerMissing();
                Ui.onEdt(() -> {
                    setBusy(false);
                    if (report.outcome() == BurpExtensionRegistry.Outcome.UNEXPECTED_RESULT) {
                        Ui.error(this, "Something went wrong", report.message());
                    } else {
                        Ui.info(this, "Register with Burp", report.message());
                    }
                });
            } catch (Exception e) {
                reportFailure("Registration failed", "Burp's extension list", e);
            }
        });
    }

    private void openSelectedRepo() {
        selectedExtensions().stream().findFirst()
                .ifPresent(extension -> Ui.openInBrowser(this, extension.repoRef().htmlUrl()));
    }

    private void openSettings() {
        if (SettingsDialog.show(this, manager.settings())) {
            Ui.info(this, "Settings saved",
                    "Saved. Changes to the install directory or the outbound proxy take effect "
                            + "the next time this extension is loaded.");
        }
    }

    // ---------------------------------------------------------------- helpers

    private String installedMessage(InstallOutcome outcome) {
        InstalledExtension extension = outcome.extension();
        StringBuilder text = new StringBuilder();
        text.append(extension.displayName()).append(' ').append(extension.installedVersion())
                .append(" installed.\n\n");
        text.append("SHA-256: ").append(Sha256.forDisplay(extension.sha256())).append('\n');
        text.append("File:    ").append(extension.installedPath()).append("\n\n");

        for (String warning : outcome.warnings()) {
            text.append("WARNING: ").append(warning).append("\n\n");
        }

        BurpExtensionRegistry.Report report = outcome.registration();
        if (report == null) {
            text.append("Burp's extension list was not touched — the file was replaced at the same path. "
                    + "Reload the extension under Settings > Extensions, or restart Burp, to run the new code.");
        } else {
            switch (report.outcome()) {
                case REGISTERED:
                    text.append("Added to Burp's extension list (")
                            .append(report.totalBefore()).append(" -> ").append(report.totalAfter())
                            .append(" entries). If it does not appear under Settings > Extensions, restart Burp.");
                    break;
                case NO_CHANGE:
                    text.append("Burp already listed this path, so its list was left alone.");
                    break;
                default:
                    text.append("It has NOT been added to Burp's extension list:\n\n")
                            .append(report.message())
                            .append("\n\nThe files are downloaded and verified — nothing needs downloading "
                                    + "again. Press 'Register with Burp' in this tab once you are ready, or "
                                    + "add the file above yourself under Settings > Extensions.");
                    break;
            }
        }
        return text.toString();
    }

    /** True when the files landed but Burp was not told about them. */
    private static boolean registrationFellShort(InstallOutcome outcome) {
        BurpExtensionRegistry.Report report = outcome.registration();
        return report != null
                && report.outcome() != BurpExtensionRegistry.Outcome.REGISTERED
                && report.outcome() != BurpExtensionRegistry.Outcome.NO_CHANGE;
    }

    private void reportFailure(String title, String subject, Exception cause) {
        // A locked file is an ordinary, actionable situation, not a defect worth a stack trace.
        String detail = Installer.describe(cause);
        if (cause instanceof FileLockedException) {
            manager.log().warn(title + " for " + subject + ": " + detail);
        } else {
            manager.log().error(title + " for " + subject, cause);
        }
        Ui.onEdt(() -> {
            setBusy(false);
            Ui.error(this, title, subject + ":\n\n" + detail);
        });
    }

    private void setBusy(boolean busy) {
        Ui.onEdt(() -> {
            addButton.setEnabled(!busy);
            checkButton.setEnabled(!busy);
            settingsButton.setEnabled(!busy);
            if (busy) {
                updateButton.setEnabled(false);
                updateAllButton.setEnabled(false);
                rollbackButton.setEnabled(false);
                reinstallButton.setEnabled(false);
                uninstallButton.setEnabled(false);
                registerButton.setEnabled(false);
            } else {
                updateButtonState();
            }
            setCursor(busy
                    ? java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR)
                    : java.awt.Cursor.getDefaultCursor());
        });
    }

    /** Blocks the worker thread until a confirmation dialog has been answered. */
    private void runOnEdtAndWait(Runnable action) {
        try {
            if (javax.swing.SwingUtilities.isEventDispatchThread()) {
                action.run();
            } else {
                javax.swing.SwingUtilities.invokeAndWait(action);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            manager.log().error("Confirmation dialog failed", e);
        }
    }
}
