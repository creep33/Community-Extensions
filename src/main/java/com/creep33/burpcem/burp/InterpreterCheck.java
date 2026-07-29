package com.creep33.burpcem.burp;

import com.creep33.burpcem.model.ExtensionType;
import com.creep33.burpcem.util.Json;
import com.google.gson.JsonElement;

/**
 * Python and Ruby extensions only load when Burp has been pointed at a Jython or
 * JRuby standalone jar. Installing one without that configured leaves a broken
 * entry, so the user is warned up front rather than after the fact.
 */
public final class InterpreterCheck {

    private final ConfigBridge bridge;

    public InterpreterCheck(ConfigBridge bridge) {
        this.bridge = bridge;
    }

    /**
     * @return {@code true} when the interpreter for {@code type} is configured,
     *         or when the answer cannot be determined (in which case the caller
     *         should not block the install)
     */
    public boolean isConfigured(ExtensionType type) {
        if (!type.needsInterpreter()) {
            return true;
        }
        String settingsKey = type == ExtensionType.PYTHON ? "python_settings" : "ruby_settings";
        String jarKey = type == ExtensionType.PYTHON
                ? "location_of_jython_standalone_jar_file"
                : "location_of_jruby_jar_file";
        try {
            String raw = bridge.exportUserOptions("user_options.extender." + settingsKey);
            if (raw == null || raw.isBlank()) {
                return true;
            }
            JsonElement root = Json.parse(raw);
            JsonElement value = Json.path(root, "user_options", "extender", settingsKey, jarKey);
            if (value == null) {
                value = Json.path(root, "extender", settingsKey, jarKey);
            }
            if (value == null) {
                value = Json.path(root, settingsKey, jarKey);
            }
            if (value == null || value.isJsonNull()) {
                return false;
            }
            return !value.getAsString().isBlank();
        } catch (RuntimeException e) {
            // Unknown configuration shape: do not stand in the user's way.
            return true;
        }
    }

    public static String warningFor(ExtensionType type) {
        String interpreter = type == ExtensionType.PYTHON ? "Jython" : "JRuby";
        return "Burp has no " + interpreter + " standalone jar configured, so this "
                + type.burpValue() + " extension will not load until you set one under "
                + "Settings > Extensions > " + interpreter + ".";
    }
}
