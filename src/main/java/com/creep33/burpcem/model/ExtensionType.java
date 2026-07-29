package com.creep33.burpcem.model;

import java.util.Locale;

/**
 * Extension languages Burp can load. {@link #burpValue()} is the string written
 * into the {@code extension_type} field of the Burp user configuration.
 */
public enum ExtensionType {

    JAVA("java", ".jar"),
    PYTHON("python", ".py"),
    RUBY("ruby", ".rb");

    private final String burpValue;
    private final String fileSuffix;

    ExtensionType(String burpValue, String fileSuffix) {
        this.burpValue = burpValue;
        this.fileSuffix = fileSuffix;
    }

    public String burpValue() {
        return burpValue;
    }

    public String fileSuffix() {
        return fileSuffix;
    }

    /** True when this type needs a separate interpreter jar configured in Burp. */
    public boolean needsInterpreter() {
        return this != JAVA;
    }

    public static ExtensionType fromFileName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (ExtensionType type : values()) {
            if (lower.endsWith(type.fileSuffix)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unsupported extension file: " + fileName);
    }

    public static ExtensionType fromBurpValue(String value) {
        if (value == null) {
            return null;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        for (ExtensionType type : values()) {
            if (type.burpValue.equals(lower)) {
                return type;
            }
        }
        return null;
    }
}
