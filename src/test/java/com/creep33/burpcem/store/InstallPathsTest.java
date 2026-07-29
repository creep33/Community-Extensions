package com.creep33.burpcem.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstallPathsTest {

    @TempDir
    Path tempDir;

    @Test
    void filesInsideTheInstallRootAreRecognisedAsManaged() {
        InstallPaths paths = new InstallPaths(tempDir);
        assertTrue(paths.isManagedPath(paths.versionDir("o__r", "v1").resolve("ext.jar").toString()));
    }

    @Test
    void filesElsewhereBelongToTheUser() {
        InstallPaths paths = new InstallPaths(tempDir.resolve("managed"));
        assertFalse(paths.isManagedPath(tempDir.resolve("elsewhere/ext.jar").toString()));
        assertFalse(paths.isManagedPath(null));
        assertFalse(paths.isManagedPath("   "));
    }

    @Test
    void aSiblingDirectoryWithTheSamePrefixIsNotManaged() {
        InstallPaths paths = new InstallPaths(tempDir.resolve("managed"));
        assertFalse(paths.isManagedPath(tempDir.resolve("managed-other/ext.jar").toString()),
                "prefix matching must be per path segment, not per character");
    }

    @Test
    void aTraversalOutOfTheRootIsNotManaged() {
        InstallPaths paths = new InstallPaths(tempDir.resolve("managed"));
        assertFalse(paths.isManagedPath(tempDir.resolve("managed/../elsewhere/ext.jar").toString()));
    }

    @Test
    void tagsWithSlashesCannotCreateNestedDirectories() {
        assertEquals("release_1.0", InstallPaths.sanitize("release/1.0"));
        assertEquals("_.._", InstallPaths.sanitize("/../"));
        assertEquals("_", InstallPaths.sanitize(""));
    }

    @Test
    void leadingDotsAndReservedWindowsNamesAreDefused() {
        assertEquals("_hidden", InstallPaths.sanitize(".hidden"));
        assertEquals("_CON", InstallPaths.sanitize("CON"));
        assertEquals("_COM1.jar", InstallPaths.sanitize("COM1.jar"));
    }

    @Test
    void aVersionDirectoryStaysInsideTheRootEvenForAHostileTag() {
        InstallPaths paths = new InstallPaths(tempDir);
        Path dir = paths.versionDir("o__r", "../../escape");
        assertTrue(dir.toAbsolutePath().normalize().startsWith(tempDir.toAbsolutePath().normalize()));
    }

    @Test
    void theLivePathDoesNotChangeWithTheVersion() {
        InstallPaths paths = new InstallPaths(tempDir);
        // Burp is registered against this path once and never again, so it must
        // not depend on the version or on the upstream asset's file name.
        assertEquals(paths.currentFile("o__r", ".jar"), paths.currentFile("o__r", ".jar"));
        assertTrue(paths.currentFile("o__r", ".jar").toString().endsWith("o__r.jar"));
        assertTrue(paths.isManagedPath(paths.currentFile("o__r", ".jar").toString()));
    }

    @Test
    void theLiveFileIsNotInsideTheVersionArchive() {
        InstallPaths paths = new InstallPaths(tempDir);
        assertFalse(paths.currentFile("o__r", ".jar").startsWith(paths.versionsDir("o__r")),
                "pruning old versions must never delete the file Burp loads");
    }
}
