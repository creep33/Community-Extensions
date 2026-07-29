package com.creep33.burpcem.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionsTest {

    @Test
    void ordinaryVersionsCompareNumerically() {
        assertTrue(Versions.compare("1.0.0", "0.9.0") > 0);
        assertTrue(Versions.compare("0.9.0", "1.0.0") < 0);
        assertEquals(0, Versions.compare("0.9.0", "0.9.0"));
    }

    @Test
    void componentsAreNumbersNotText() {
        // The classic string-comparison bug: "0.10.0" sorts before "0.9.0".
        assertTrue(Versions.compare("0.10.0", "0.9.0") > 0);
        assertTrue(Versions.compare("1.2.10", "1.2.9") > 0);
    }

    @Test
    void aLeadingVAndOtherDecorationAreIgnored() {
        assertEquals(0, Versions.compare("v1.2.3", "1.2.3"));
        assertEquals(0, Versions.compare("release-1.2.3", "v1.2.3"));
    }

    @Test
    void missingComponentsCountAsZero() {
        assertEquals(0, Versions.compare("1.2", "1.2.0"));
        assertTrue(Versions.compare("1.2.1", "1.2") > 0);
    }

    @Test
    void anUnreadableVersionComparesEqualRatherThanGuessing() {
        // Returning "older" would silently downgrade; "newer" would silently
        // upgrade. Neither is defensible, so callers see "no opinion".
        assertEquals(0, Versions.compare("nightly", "1.0.0"));
        assertEquals(0, Versions.compare("1.0.0", null));
        assertEquals(0, Versions.compare("", "1.0.0"));
    }

    @Test
    void isAtLeastAcceptsEqualAndNewer() {
        assertTrue(Versions.isAtLeast("1.0.0", "1.0.0"));
        assertTrue(Versions.isAtLeast("1.0.1", "1.0.0"));
        assertFalse(Versions.isAtLeast("0.9.9", "1.0.0"));
    }

    @Test
    void anUnreadableVersionIsAcceptedByIsAtLeast() {
        // Consistent with compare() having no opinion: a tag this code cannot
        // parse should not block an adoption the user asked for.
        assertTrue(Versions.isAtLeast("nightly", "1.0.0"));
    }
}
