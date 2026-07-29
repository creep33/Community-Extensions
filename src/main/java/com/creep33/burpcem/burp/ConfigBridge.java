package com.creep33.burpcem.burp;

/**
 * The two Montoya calls this extension needs in order to register other
 * extensions. Kept as an interface so the merge logic can be tested without a
 * running Burp.
 */
public interface ConfigBridge {

    /**
     * Result of {@code BurpSuite.exportUserOptionsAsJson(path)}.
     *
     * @param path dotted configuration path, e.g.
     *             {@code user_options.extender.extensions}
     * @return the raw JSON, or {@code null} when Burp returned nothing
     */
    String exportUserOptions(String path);

    /** Calls {@code BurpSuite.importUserOptionsFromJson(json)}. */
    void importUserOptions(String json);
}
