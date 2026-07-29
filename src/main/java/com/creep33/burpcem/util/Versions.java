package com.creep33.burpcem.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares dotted version strings such as {@code 0.9.0} or {@code v1.2}.
 *
 * <p>Only used to decide whether a GitHub release is newer than the build that
 * is running, so that a locally built copy is never silently replaced by an
 * older published one.</p>
 */
public final class Versions {

    private static final Pattern NUMERIC = Pattern.compile("\\d+(?:\\.\\d+)*");

    private Versions() {
    }

    /**
     * Compares two versions.
     *
     * @return negative when {@code left} is older, zero when equal, positive
     *         when newer, and zero when either cannot be understood — an
     *         unparseable version must not be treated as older or newer by
     *         accident
     */
    public static int compare(String left, String right) {
        int[] a = parse(left);
        int[] b = parse(right);
        if (a == null || b == null) {
            return 0;
        }
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    /** True when {@code candidate} is the same version as {@code running}, or newer. */
    public static boolean isAtLeast(String candidate, String running) {
        return compare(candidate, running) >= 0;
    }

    /**
     * Digits out of a tag: {@code v1.2.3}, {@code 1.2.3}, {@code release-1.2}
     * all yield the same numbers.
     *
     * @return {@code null} when the text contains no version at all
     */
    static int[] parse(String version) {
        if (version == null || version.isBlank()) {
            return null;
        }
        Matcher matcher = NUMERIC.matcher(version);
        if (!matcher.find()) {
            return null;
        }
        String[] parts = matcher.group().split("\\.");
        int[] numbers = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                numbers[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return numbers;
    }
}
