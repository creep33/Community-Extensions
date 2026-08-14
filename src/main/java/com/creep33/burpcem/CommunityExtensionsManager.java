package com.creep33.burpcem;

import burp.api.montoya.BurpExtension;
import burp.api.montoya.MontoyaApi;

import com.creep33.burpcem.burp.BurpLog;
import com.creep33.burpcem.burp.BurpPreferenceStore;
import com.creep33.burpcem.burp.MontoyaConfigBridge;
import com.creep33.burpcem.core.ExtensionManager;
import com.creep33.burpcem.store.FilePreferenceStore;
import com.creep33.burpcem.store.Settings;
import com.creep33.burpcem.ui.ManagerTab;
import com.creep33.burpcem.util.BuildInfo;

import javax.swing.SwingUtilities;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Entry point.
 *
 * <p>Burp loads extensions one after another, so this method has to return
 * quickly: it only reads the manifest and registers the UI. Verifying files and
 * contacting GitHub happen on a background thread.</p>
 */
public class CommunityExtensionsManager implements BurpExtension {

    @Override
    public void initialize(MontoyaApi api) {
        api.extension().setName("Community Extensions " + BuildInfo.version());

        // Settings live in a file this extension owns rather than in Burp's
        // preferences: Burp scopes those to the extension entry it loaded, and a
        // self-update registers a new jar under a new name, which used to drop
        // the GitHub token on every release. See FilePreferenceStore.
        FilePreferenceStore preferences = FilePreferenceStore.atDefaultLocation();
        int carried = preferences.migrateOnceFrom(new BurpPreferenceStore(api), Settings.keys());
        Settings settings = new Settings(preferences);

        AtomicReference<ManagerTab> tabRef = new AtomicReference<>();
        BurpLog log = new BurpLog(
                api.logging(),
                settings.paths().logsDir().resolve("community-extensions.log"),
                line -> {
                    ManagerTab tab = tabRef.get();
                    if (tab != null) {
                        tab.appendLog(line);
                    }
                });

        preferences.useLog(log);
        if (carried > 0) {
            log.info("Moved " + carried + " setting(s) from Burp's preferences into " + preferences.file());
        }

        ExtensionManager manager = new ExtensionManager(preferences, new MontoyaConfigBridge(api), log);
        // Where Burp loaded this jar from: the only way to tell a hand-added
        // copy from the one this manager installed for itself.
        manager.setOwnJarPath(api.extension().filename());
        manager.loadFromDisk();

        SwingUtilities.invokeLater(() -> {
            ManagerTab tab = new ManagerTab(manager);
            tabRef.set(tab);
            api.userInterface().applyThemeToComponent(tab);
            // The theme replaces the table's renderers, so the cell separators
            // have to be reinstated after it has run.
            tab.applyThemeTweaks();
            api.userInterface().registerSuiteTab("Community Extensions", tab);
        });

        api.extension().registerUnloadingHandler(manager::shutdown);

        log.info("Loaded. Install directory: " + manager.paths().root());
        manager.submit(manager::reconcileAndCheck);
    }
}
