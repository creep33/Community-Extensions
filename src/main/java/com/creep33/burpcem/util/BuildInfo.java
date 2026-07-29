package com.creep33.burpcem.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Build-time constants, filled in by the {@code processResources} task. */
public final class BuildInfo {

    private static final String VERSION = readVersion();

    private BuildInfo() {
    }

    public static String version() {
        return VERSION;
    }

    /** Value sent as the {@code User-Agent} on every outbound request. */
    public static String userAgent() {
        return "burp-community-extensions/" + VERSION;
    }

    private static String readVersion() {
        try (InputStream in = BuildInfo.class.getResourceAsStream("/burpcem-build.properties")) {
            if (in == null) {
                return "dev";
            }
            Properties props = new Properties();
            props.load(in);
            return props.getProperty("version", "dev");
        } catch (IOException e) {
            return "dev";
        }
    }
}
